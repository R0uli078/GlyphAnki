package com.alcyon.glyphanki.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.anki.AnkiRepository
import com.alcyon.glyphanki.audio.AudioPlayer
import com.alcyon.glyphanki.glyph.GlyphController
import com.alcyon.glyphanki.glyph.GlyphUnavailable
import com.alcyon.glyphanki.session.*
import com.alcyon.glyphanki.prefs.MediaPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ReviewForegroundService : Service() {
    companion object {
        private const val DECK = "deck"
        private const val TEXT = "text"
        private const val PHONE = "phone"

        // UI and key callbacks run on the main thread in this process.
        private var active: ReviewForegroundService? = null
        // The Nothing SDK is a singleton. Finish closing the previous binding before reopening it.
        private val matrixLock = Mutex()
        internal val displayToken: Any? get() = active?.matrix?.displayToken
        fun press(key: Input) { active?.accept(key) }
        fun refreshDisplay() { active?.matrix?.refresh() }
        fun replay() { active?.playClip() }

        fun start(context: Context, deck: Long = -1, phone: Boolean = false, text: String? = null) {
            val request = Intent(context, ReviewForegroundService::class.java)
                .putExtra(DECK, deck).putExtra(PHONE, phone).putExtra(TEXT, text)
            try {
                context.startForegroundService(request)
            } catch (_: RuntimeException) {
                ReviewSessionState.update(ReviewStatus(message = context.getString(R.string.start_failed)))
            }
        }

        fun stop(context: Context) {
            active?.requestStop() ?: context.stopService(Intent(context, ReviewForegroundService::class.java))
        }
    }

    // All session state is owned by this service instance. A closing session cannot reset
    // the engine or replay a sound belonging to a later session.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var matrix: GlyphController? = null
    private var engine: ReviewEngine? = null
    private var audio: AudioPlayer? = null
    private var clip: String? = null
    private var counts = ReviewCounts()
    private var pendingGrade = false
    private var stopping = false
    private var phone = false
    private val notification by lazy { ReviewNotification(this) }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action != null) {
            // A stale notification must never create a new review after process death.
            if (active !== this) stopSelf()
            else if (intent != null) notification.handle(intent, ::accept, ::requestStop)
            return START_NOT_STICKY
        }
        if (active != null || stopping) return START_NOT_STICKY
        active = this
        VolumeKeys.shared.beginSession()
        val custom = intent.getStringExtra(TEXT)
        phone = intent.getBooleanExtra(PHONE, false)
        try {
            startForeground(ReviewNotification.ID, notification.initial(custom != null))
        } catch (_: RuntimeException) {
            finishSession(R.string.start_failed)
            return START_NOT_STICKY
        }
        publish(if (custom == null) Phase.LOADING else Phase.CONNECTING, R.string.starting)
        scope.launch {
            val result = try {
                val deck = intent.getLongExtra(DECK, -1)
                if (phone) session(deck, custom) else matrixLock.withLock { session(deck, custom) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: GlyphUnavailable) {
                R.string.glyph_failed
            } catch (_: GradeUnconfirmed) {
                R.string.grade_failed
            } catch (_: SecurityException) {
                R.string.need_permission
            } catch (_: EmptyCard) {
                R.string.empty_card
            } catch (_: Exception) {
                R.string.anki_failed
            }
            finishSession(result)
        }
        return START_NOT_STICKY
    }

    private fun publish(phase: Phase, message: Int, text: String = "") {
        if (active !== this) return
        ReviewSessionState.update(ReviewStatus(
            phase, getString(message), phone, text, counts,
            canReplay = clip != null && audio != null, stopping = stopping
        ))
        if (phase == Phase.FRONT || phase == Phase.BACK || phase == Phase.FINISHED) notification.show(phase)
    }

    private fun accept(key: Input) {
        if (stopping || matrix?.available == false) return
        val grading = ReviewSessionState.status.value.phase == Phase.BACK
        if (engine?.press(key) == true) {
            // The review resumes on the next main-loop turn. Remember an accepted grade
            // immediately in case Stop is pressed before the provider call starts.
            pendingGrade = grading
            clip = null
            audio?.play(null)
        }
    }

    private fun playClip() {
        val path = clip ?: return
        val player = audio ?: return
        val status = ReviewSessionState.status.value
        if (!status.reviewing || stopping) return
        if (status.audioFailed) ReviewSessionState.update(status.copy(audioFailed = false))
        player.play(path) {
            if (active === this && clip == path && !stopping) {
                val state = ReviewSessionState.status.value
                if (state.reviewing) ReviewSessionState.update(state.copy(audioFailed = true))
            }
        }
    }

    private fun requestStop() {
        if (active !== this || !pendingGrade) {
            stopping = true
            stopSelf()
            return
        }
        if (stopping) return
        stopping = true
        publish(Phase.SAVING, R.string.finishing_save)
        // Do not retry an ambiguous provider write, even if Android stops us mid-save.
        scope.launch {
            delay(6000)
            if (pendingGrade) finishSession(R.string.grade_failed)
        }
    }

    private class EmptyCard : Exception()

    private suspend fun session(deck: Long, custom: String?): Int = coroutineScope {
        val glyph = if (phone) null else GlyphController(applicationContext, this)
        try {
            matrix = glyph
            glyph?.connect()
            if (custom != null) {
                glyph?.display(custom)
                publish(Phase.CUSTOM, R.string.custom_sent)
                awaitCancellation()
            }
            val repo = AnkiRepository(applicationContext)
            val media = MediaPreferences(applicationContext)
            val tree = media.getMediaTreeUri()?.takeIf { media.isAudioEnabled() }
            var visibleText = ""
            val review = ReviewEngine(
                next = { if (stopping) null else repo.nextCard(deck) },
                answer = { card, ease, elapsed ->
                    try {
                        repo.answer(card, ease, elapsed)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        throw GradeUnconfirmed()
                    }
                },
                display = { card, back ->
                    val text = withContext(Dispatchers.Default) {
                        if (back) card.getBackText(applicationContext) else card.getFrontText(applicationContext)
                    }
                    if (text.isBlank()) throw EmptyCard()
                    glyph?.display(text)
                    visibleText = text
                    clip = if (back) card.getBackAudio(applicationContext) else card.getFrontAudio(applicationContext)
                    if (clip != null && tree != null && audio == null) audio = AudioPlayer(applicationContext, tree)
                },
                ready = { back ->
                    publish(if (back) Phase.BACK else Phase.FRONT,
                        if (back) R.string.back_help else R.string.front_help, visibleText)
                    playClip()
                },
                saving = { publish(Phase.SAVING, if (stopping) R.string.finishing_save else R.string.saving) },
                confirmed = { ease ->
                    pendingGrade = false
                    counts = counts.confirmed(ease)
                    if (!stopping) publish(Phase.LOADING, R.string.next_card)
                },
                now = SystemClock::elapsedRealtime
            )
            engine = review
            // Dispatch the waiting review after onKeyEvent has acknowledged the press to Android.
            val reviewed = withContext(Dispatchers.Main) { review.run() }
            when {
                stopping -> R.string.stopped
                !reviewed -> R.string.no_due
                else -> {
                    publish(Phase.FINISHED, R.string.finished)
                    glyph?.display("End")
                    delay(2000)
                    R.string.finished
                }
            }
        } finally {
            matrix = null
            engine = null
            clip = null
            audio?.release()
            audio = null
            withContext(NonCancellable) { glyph?.close() }
        }
    }

    private fun finishSession(message: Int) {
        if (active !== this) return
        stopping = true
        val result = if (pendingGrade) R.string.grade_failed else message
        ReviewSessionState.update(ReviewStatus(message = getString(result), counts = counts))
        stopSelf()
    }

    override fun onDestroy() {
        if (active === this) {
            active = null
            if (ReviewSessionState.status.value.running) {
                val message = if (pendingGrade) R.string.grade_failed else R.string.stopped
                ReviewSessionState.update(ReviewStatus(message = getString(message), counts = counts))
            }
        }
        scope.cancel()
        super.onDestroy()
    }
}
