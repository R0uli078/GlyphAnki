package com.alcyon.glyphanki.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

/** All player and provider work is serialized. Only the current side may report errors. */
class AudioPlayer(private val context: Context, tree: Uri) {
    private val thread = HandlerThread("GlyphAnki-Audio").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val directory by lazy { MediaDirectory(context.contentResolver, tree) }
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var focus: AudioFocusRequest? = null
    private var player: MediaPlayer? = null
    @Volatile private var generation = 0

    fun play(path: String?, onFailure: () -> Unit = {}) {
        val token = ++generation
        fun failed() {
            stopPlayer()
            main.post { if (token == generation) onFailure() }
        }
        worker.post {
            if (token != generation) return@post
            stopPlayer()
            if (path.isNullOrBlank()) return@post
            try {
                val uri = directory.find(path) { token == generation }
                if (token != generation) return@post
                if (uri == null) return@post failed()
                val current = MediaPlayer()
                player = current
                current.setAudioAttributes(attributes)
                current.setOnCompletionListener { if (it === player) stopPlayer() }
                current.setOnErrorListener { source, _, _ ->
                    if (source === player) failed()
                    true
                }
                current.setOnPreparedListener {
                    if (it !== player || token != generation) return@setOnPreparedListener
                    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attributes)
                        .setOnAudioFocusChangeListener({ change ->
                            if (change < 0 && current === player) stopPlayer()
                        }, worker)
                        .build()
                    try {
                        if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                            focus = request
                            if (token == generation) current.start() else stopPlayer()
                        } else failed()
                    } catch (_: RuntimeException) {
                        failed()
                    }
                }
                current.setDataSource(context, uri)
                if (token == generation) current.prepareAsync() else stopPlayer()
            } catch (_: Exception) {
                failed()
            }
        }
    }

    private fun stopPlayer() {
        val previous = player
        player = null
        runCatching { previous?.release() }
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
    }

    fun release() {
        generation++
        worker.removeCallbacksAndMessages(null)
        worker.post {
            stopPlayer()
            thread.quitSafely()
        }
    }
}
