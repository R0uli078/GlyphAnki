package com.alcyon.glyphanki.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.anki.AnkiAccessManager
import com.alcyon.glyphanki.anki.AnkiRepository
import com.alcyon.glyphanki.anki.Deck
import com.alcyon.glyphanki.databinding.ActivityMainBinding
import com.alcyon.glyphanki.glyph.GlyphToyService
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.prefs.BLACK_SCREEN
import com.alcyon.glyphanki.prefs.HIDE_OVERLAYS
import com.alcyon.glyphanki.service.ReviewForegroundService
import com.alcyon.glyphanki.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine

internal fun Window.hideAppOverlays(hide: Boolean) {
    // This install-time permission may be absent on a restricted build.
    if (context.checkSelfPermission(Manifest.permission.HIDE_OVERLAY_WINDOWS) == PackageManager.PERMISSION_GRANTED) {
        setHideOverlayWindows(hide)
    }
}

internal fun ComponentActivity.applyInsets() {
    val root = findViewById<View>(android.R.id.content)
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
            WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}

internal fun ComponentActivity.appPermissions() {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
}

// Retain the current black surface only across configuration changes, never process death.
internal class ReviewDisplay : ViewModel() {
    var black: BlackScreenStats? = null
    var search: DeckSearch? = null
    var bright = false
}

class MainActivity : ComponentActivity() {
    private val sessionDisplay: ReviewDisplay by viewModels()
    private lateinit var ui: ActivityMainBinding
    private val displayPrefs by lazy { getSharedPreferences("display_prefs", MODE_PRIVATE) }
    private val prefs by lazy { getSharedPreferences("deck_prefs", MODE_PRIVATE) }
    private var decks = emptyList<Deck>()
    private var selectedDeck: Deck? = null
    private val closePicker = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = hideDeckPicker()
    }
    private var preview: Job? = null
    private var darkenOnReady = false
    private lateinit var picker: DeckPicker
    private var lastPhase: Phase? = null
    private val bars by lazy { WindowCompat.getInsetsController(window, window.decorView) }
    private val wakeOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = wake()
    }
    private var refresh: Job? = null
    private val backup = BackupDialog(this) {
        prefs.edit { putBoolean("restored", true) }
        ui.blackSwitch.isChecked = displayPrefs.getBoolean(BLACK_SCREEN, false)
        ui.restoreSettings.isVisible = false
        updatePreview()
    }
    private val database = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.edit { putBoolean("permission_denied", !granted) }
        loadDecks()
    }
    private var pendingStart: Bundle? = null
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Both answers are valid. Do not start a dimmed review behind a system dialog.
        pendingStart?.let { launchSession(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBundle("pending_start", pendingStart)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        applyInsets()
        pendingStart = savedInstanceState?.getBundle("pending_start")
        ui.root.applyTypography(ui.title)
        listOf(ui.deckPicker.pickerTitle, ui.totalCount, ui.newCount, ui.learnCount, ui.reviewCount).forEach { it.typeface = ui.title.typeface }
        onBackPressedDispatcher.addCallback(this, wakeOnBack)
        onBackPressedDispatcher.addCallback(this, closePicker)
        picker = DeckPicker(ui.deckPicker, { deck ->
            selected(deck)
            prefs.edit { putLong("last_deck_id", deck.id) }
            hideDeckPicker()
        }, ::hideDeckPicker)
        ui.pickDeck.setOnClickListener { showDeckPicker() }
        ui.curtain.setOnClickListener { wake() }
        if (sessionDisplay.black != null) {
            val current = ReviewSessionState.status.value
            if (current.capturesVolume && !current.phoneOnly) setBlack(true) else sessionDisplay.black = null
        }
        ui.blackSwitch.setOnCheckedChangeListener { _, checked ->
            displayPrefs.edit { putBoolean(BLACK_SCREEN, checked) }
        }
        ui.blackOption.setOnClickListener { ui.blackSwitch.toggle() }
        ui.blackNow.setOnClickListener {
            val state = ReviewSessionState.status.value
            if (state.reviewing && !state.phoneOnly) setBlack(true)
        }
        ui.restoreSettings.setOnClickListener { backup.chooseBackup() }
        ui.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        ui.mode.check(if (prefs.getBoolean("phone", false)) R.id.phone else R.id.matrix)
        ui.mode.setOnCheckedChangeListener { _, id ->
            prefs.edit { putBoolean("phone", id == R.id.phone) }
            ui.blackOption.isVisible = decks.isNotEmpty() && id == R.id.matrix
        }
        ui.startButton.setOnClickListener {
            val deck = selectedDeck ?: return@setOnClickListener
            start(deck.id)
        }
        ui.customTextInput.doAfterTextChanged {
            updatePreview()
            updateTextButton(ReviewSessionState.status.value)
        }
        ui.sendCustomTextButton.setOnClickListener {
            if (ReviewSessionState.status.value.showingText) stopSession() else start(text = sample())
        }
        ui.stopButton.setOnClickListener { stopSession() }
        ui.replay.setOnClickListener { ReviewForegroundService.replay() }
        ui.reveal.setOnClickListener { ReviewForegroundService.press(Input.REVEAL) }
        ui.good.setOnClickListener { ReviewForegroundService.press(Input.GOOD) }
        ui.again.setOnClickListener { ReviewForegroundService.press(Input.AGAIN) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (displayPrefs.getBoolean(HIDE_OVERLAYS, true)) {
                    try {
                        ReviewSessionState.status.collect { window.hideAppOverlays(it.capturesVolume) }
                    } finally {
                        window.hideAppOverlays(false)
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(GlyphToyService.selected, ReviewSessionState.status) { selected, state ->
                        selected && state.running && !state.phoneOnly
                    }.collect { ui.toyStatus.isVisible = it }
                }
                var homeLoaded = false
                ReviewSessionState.status.collect { state ->
                    render(state)
                    val home = !state.running || state.showingText
                    if (home && !homeLoaded) {
                        loadDecks()
                        updatePreview()
                    } else if (!home) {
                        preview?.cancel()
                        refresh?.cancel()
                    }
                    homeLoaded = home
                }
            }
        }
    }

    private fun start(deck: Long = -1, text: String? = null) {
        if (pendingStart != null || ReviewSessionState.status.value.running) return
        val request = Bundle().apply {
            putLong("deck", deck)
            putBoolean("phone", text == null && ui.phone.isChecked)
            putString("text", text)
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit { putBoolean("asked_notifications", true) }
            pendingStart = request
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchSession(request)
        }
    }

    private fun launchSession(request: Bundle) {
        pendingStart = null
        bars.hide(WindowInsetsCompat.Type.ime())
        ui.customTextInput.clearFocus()
        darkenOnReady = !request.getBoolean("phone") && request.getString("text") == null && ui.blackSwitch.isChecked
        ReviewForegroundService.start(this, request.getLong("deck"), request.getBoolean("phone"), request.getString("text"))
    }

    private fun sample() = ui.customTextInput.text.toString().trim().ifBlank { getString(R.string.title) }

    private fun updateTextButton(state: ReviewStatus) = with(ui) {
        sendCustomTextButton.setText(when {
            state.showingText -> R.string.stop
            customTextInput.text.isNullOrBlank() -> R.string.test
            else -> R.string.send
        })
        sendCustomTextButton.setTextColor(getColor(if (state.showingText) R.color.due_learn else R.color.white))
        sendCustomTextButton.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (state.showingText) R.drawable.ic_stop else 0, 0, 0, 0)
    }

    private fun updatePreview() {
        preview?.cancel()
        val state = ReviewSessionState.status.value
        if (state.running && !state.showingText) return
        val text = sample()
        val size = ui.homePreview.size
        preview = lifecycleScope.launch {
            delay(65)
            val line = withContext(Dispatchers.Default) { MatrixText(text, size, displayPrefs) }
            ui.homePreview.show(text, line)
        }
    }

    private val holdToStop: () -> Unit = {
        if (ReviewSessionState.status.value.capturesVolume) {
            ui.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            stopSession()
        }
    }

    private fun stopSession() {
        wake()
        ReviewForegroundService.stop(this)
    }

    private fun focusReview() {
        // Keep pre-IME events routed through ReviewRoot after the home input loses focus.
        if (ui.curtain.isVisible || !ReviewSessionState.status.value.capturesVolume) return
        if (!ui.root.hasFocus()) {
            ui.root.isFocusableInTouchMode = true
            ui.root.requestFocus()
        }
    }

    private fun focusBlackScreen() {
        window.captureReviewKeys()
        ui.curtain.isFocusableInTouchMode = true
        ui.curtain.requestFocus()
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
    }

    private fun releaseHold() {
        if (VolumeKeys.shared.onHold === holdToStop) {
            VolumeKeys.shared.onHold = null
            VolumeKeys.shared.onBlackPress = null
        }
    }

    private fun setBlack(enabled: Boolean) {
        if (ui.curtain.isVisible == enabled) return
        VolumeKeys.shared.cancelPending()
        wakeOnBack.isEnabled = enabled
        ui.curtain.isVisible = enabled
        ui.surface.visibility = if (enabled) View.INVISIBLE else View.VISIBLE
        if (enabled) {
            if (sessionDisplay.black == null) sessionDisplay.black = BlackScreenStats.start()
            focusBlackScreen()
        } else {
            sessionDisplay.black = null
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            ui.page.scrollTo(0, 0)
            ui.page.requestFocus()
        }
        updateBrightness(ReviewSessionState.status.value)
    }

    private fun wake() {
        darkenOnReady = false
        sessionDisplay.bright = true
        setBlack(false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::ui.isInitialized) return
        if (hasFocus && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            window.captureReviewKeys()
            focusReview()
            ReviewForegroundService.refreshDisplay()
        }
        if (!hasFocus) {
            sessionDisplay.black?.lostFocus()
            VolumeKeys.shared.cancelPending()
        } else if (ui.curtain.isVisible && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            focusBlackScreen()
            updateBrightness(ReviewSessionState.status.value)
        }
    }

    override fun onResume() {
        super.onResume()
        VolumeKeys.shared.onHold = holdToStop
        VolumeKeys.shared.onBlackPress = { sessionDisplay.black?.received() }
        window.captureReviewKeys()
        ReviewForegroundService.refreshDisplay()
        val current = ReviewSessionState.status.value
        if (ui.curtain.isVisible) {
            focusBlackScreen()
        } else if (darkenOnReady && current.reviewing && !current.phoneOnly) {
            darkenOnReady = false
            setBlack(true)
        }
        focusReview()
        updateBrightness(current)
    }

    override fun onPause() {
        // A temporary dialog may pause the activity without hiding the window.
        releaseHold()
        super.onPause()
    }

    override fun onStop() {
        refresh?.cancel()
        if (closePicker.isEnabled) {
            sessionDisplay.search = picker.snapshot()
            hideDeckPicker()
        }
        darkenOnReady = false
        if (ui.curtain.isVisible && !isChangingConfigurations) {
            sessionDisplay.black?.leftApp()
            wake()
        }
        releaseHold()
        super.onStop()
    }

    override fun onDestroy() {
        releaseHold()
        super.onDestroy()
    }

    private fun updateBrightness(state: ReviewStatus) {
        val dim = !state.phoneOnly && !state.stopping &&
            (state.reviewing || state.phase == Phase.SAVING || (state.phase == Phase.LOADING && state.counts.total > 0)) &&
            displayPrefs.getBoolean("dim_screen_during_session", true)
        val keepOn = dim || ui.curtain.isVisible
        ui.root.keepScreenOn = keepOn
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (keepOn) window.addFlags(flag) else window.clearFlags(flag)
        val level = if (ui.curtain.isVisible || (dim && !sessionDisplay.bright)) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window.attributes.screenBrightness != level) {
            window.attributes = window.attributes.apply { screenBrightness = level }
        }
    }

    private fun showDeckPicker(search: DeckSearch? = null) {
        val current = selectedDeck ?: return
        bars.hide(WindowInsetsCompat.Type.ime())
        ui.customTextInput.clearFocus()
        ui.surface.isVisible = false
        closePicker.isEnabled = true
        picker.show(decks, current, search)
    }

    private fun hideDeckPicker() {
        if (!closePicker.isEnabled) return
        closePicker.isEnabled = false
        bars.hide(WindowInsetsCompat.Type.ime())
        ui.deckPicker.root.isVisible = false
        ui.surface.isVisible = true
        ui.page.requestFocus()
    }

    private fun selected(deck: Deck) {
        selectedDeck = deck
        ui.pickDeck.text = deck.title
        ui.deckGroup.text = deck.group.ifBlank { getString(R.string.deck) }
        val counts = deck.counts
        ui.due.isVisible = counts != null
        if (counts == null) return
        ui.dial.show(counts)
        ui.totalCount.text = getString(R.string.numeric_value, counts.total)
        ui.newCount.text = getString(R.string.numeric_value, counts.new)
        ui.learnCount.text = getString(R.string.numeric_value, counts.learning)
        ui.reviewCount.text = getString(R.string.numeric_value, counts.review)
    }

    private fun loadDecks() {
        ui.blackSwitch.isChecked = displayPrefs.getBoolean(BLACK_SCREEN, false)
        refresh?.cancel()
        decks = emptyList()
        selectedDeck = null
        ui.pickDeck.isVisible = false
        ui.mode.isVisible = false
        ui.deckGroup.setText(R.string.deck)
        ui.connected.isVisible = false
        ui.due.isVisible = false
        ui.blackOption.isVisible = false
        ui.startButton.isVisible = false
        ui.deckStatus.isVisible = true
        ui.connectButton.isVisible = true
        val access = AnkiAccessManager(this)
        if (!access.granted) sessionDisplay.search = null
        ui.restoreSettings.isVisible = !access.granted && !prefs.getBoolean("restored", false)
        ui.connectButton.setText(R.string.refresh)
        ui.connectButton.setOnClickListener { loadDecks() }
        if (access.packageName == null) {
            ui.deckStatus.setText(R.string.no_anki)
            return
        }
        if (!access.granted) {
            ui.deckStatus.setText(R.string.need_permission)
            val settings = prefs.getBoolean("permission_denied", false) &&
                !shouldShowRequestPermissionRationale(access.permission)
            ui.connectButton.setText(if (settings) R.string.permissions else R.string.connect)
            ui.connectButton.setOnClickListener {
                if (settings) appPermissions() else database.launch(access.permission)
            }
            return
        }
        ui.deckStatus.setText(R.string.loading)
        ui.connectButton.isVisible = false
        refresh = lifecycleScope.launch {
            try {
                decks = AnkiRepository(this@MainActivity).listDecks()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ui.deckStatus.setText(R.string.anki_failed)
                ui.connectButton.isVisible = true
                return@launch
            }
            if (decks.isEmpty()) {
                ui.deckStatus.setText(R.string.no_decks)
                ui.connectButton.isVisible = true
                return@launch
            }
            ui.deckStatus.isVisible = false
            ui.pickDeck.isVisible = true
            ui.mode.isVisible = true
            ui.connected.isVisible = true
            ui.blackOption.isVisible = ui.matrix.isChecked
            ui.startButton.isVisible = true
            val last = prefs.getLong("last_deck_id", -1)
            selected(decks.firstOrNull { it.id == last } ?: decks.first())
            sessionDisplay.search?.let {
                sessionDisplay.search = null
                showDeckPicker(it)
            }
        }
    }

    private fun render(state: ReviewStatus) = with(ui) {
        val home = !state.running || state.showingText
        if (!home) {
            sessionDisplay.search = null
            hideDeckPicker()
        }
        // Long reviews start each side at the top. Audio status changes keep the reading position.
        if (state.reviewing && state.phase != lastPhase) page.scrollTo(0, 0)
        lastPhase = state.phase
        counts.isVisible = state.counts.total > 0
        if (counts.isVisible) {
            counts.text = buildSpannedString {
                append(getString(R.string.reviewed_total, state.counts.total))
                append("   ·   ")
                color(getColor(R.color.due_review)) { append(getString(R.string.reviewed_good, state.counts.good)) }
                append("   ·   ")
                color(getColor(R.color.due_learn)) { append(getString(R.string.reviewed_again, state.counts.again)) }
            }
        }
        replay.isVisible = state.reviewing && state.canReplay
        audioIssue.isVisible = state.reviewing && state.audioFailed
        status.text = state.message
        status.isVisible = !state.showingText && state.message.isNotEmpty()
        reviewPanel.isVisible = home
        customPanel.isVisible = home
        settingsButton.isVisible = home
        settingsButton.isEnabled = !state.showingText
        startButton.isEnabled = !state.showingText
        startButton.alpha = if (state.showingText) .4f else 1f
        settingsButton.alpha = startButton.alpha
        if (state.showingText && state.card.isNotBlank() && sample() != state.card) {
            customTextInput.setText(state.card)
        }
        customTextInput.isEnabled = !state.showingText
        updateTextButton(state)
        stopButton.isVisible = !home && !state.stopping
        holdHint.isVisible = state.reviewing
        sidePanel.isVisible = state.reviewing
        side.setText(if (state.phase == Phase.BACK) R.string.back_side else R.string.front_side)
        blackNow.isVisible = state.reviewing && !state.phoneOnly
        gradeBar.isVisible = state.phase == Phase.BACK
        card.isVisible = state.reviewing
        card.text = if (state.reviewing) state.card else ""
        reveal.isVisible = state.phase == Phase.FRONT
        again.isVisible = state.phase == Phase.BACK
        good.isVisible = again.isVisible
        if (!state.capturesVolume || state.phoneOnly) {
            darkenOnReady = false
            sessionDisplay.bright = false
            setBlack(false)
        } else if (darkenOnReady && state.reviewing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            darkenOnReady = false
            setBlack(true)
        }
        focusReview()
        updateBrightness(state)
    }
}
