package com.alcyon.glyphanki.input

import android.view.KeyEvent
import com.alcyon.glyphanki.service.ReviewForegroundService
import com.alcyon.glyphanki.session.Input
import com.alcyon.glyphanki.session.ReviewSessionState
import com.alcyon.glyphanki.session.ReviewStatus

/** Shared by pre-IME dispatch and the window callback. Both deliver events on the main thread. */
class VolumeKeys(private val press: (Input) -> Unit = { ReviewForegroundService.press(it) }) {
    companion object {
        val shared = VolumeKeys()
        private const val HOLD_MS = 1500L
        private const val TAP_MS = 650L
    }

    private data class Pending(
        val code: Int, val down: Long, val side: ReviewStatus,
        val display: Any? = ReviewForegroundService.displayToken
    )
    private var pending: Pending? = null
    private val held = mutableMapOf<Int, Long>()
    private val completed = mutableMapOf<Int, Long>()

    // Use the same gesture for every review. Never carry a grade across a focus change.
    internal var onBlackPress: (() -> Unit)? = null
    internal var onHold: (() -> Unit)? = null
        set(value) {
            cancelPending()
            field = value
        }

    internal fun cancelPending() { pending = null }

    // Each review and practice run owns its own sequence of key events.
    internal fun beginSession() {
        cancelPending()
        completed.clear()
        held.clear()
    }

    internal var testListener: ((Input) -> Unit)? = null
        set(value) {
            if (value != null) beginSession()
            field = value
        }

    fun handle(event: KeyEvent): Boolean {
        val code = event.keyCode
        val key = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP -> Input.UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> Input.DOWN
            else -> return false
        }
        val state = ReviewSessionState.status.value
        val test = testListener.takeUnless { state.running }
        val capture = test != null || state.capturesVolume
        val down = event.downTime
        val samePress = held[code] == down
        if (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0) {
            if (samePress) {
                if (event.action == KeyEvent.ACTION_UP) {
                    held.remove(code)
                    completed[code] = down
                }
                finishOrHold(event, key, state)
            }
            return capture || samePress
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (samePress) return true
        if (down > 0 && down <= (completed[code] ?: -1L)) return capture
        if (!capture) return false
        held[code] = down
        if (!event.isCanceled) {
            if (test != null) {
                test(key)
            } else {
                onBlackPress?.invoke()
                // Defer all review actions until release. The same key may become a stop gesture.
                // Ignore chords, but recover if Android dropped the previous key-up entirely.
                val previous = pending
                pending = if (previous != null && previous.code != code && down - previous.down <= HOLD_MS) {
                    null
                } else Pending(code, down, state)
            }
        }
        return true
    }

    private fun finishOrHold(event: KeyEvent, key: Input, state: ReviewStatus) {
        val start = pending ?: return
        if (start.code != event.keyCode || start.down != event.downTime) return
        val elapsed = event.eventTime - start.down
        // Require an actual repeat or release. A missing UP must never end a session on a timer.
        if (event.isCanceled || !state.capturesVolume) {
            cancelPending()
        } else if (elapsed >= HOLD_MS) {
            cancelPending()
            onHold?.invoke()
        } else if (event.action == KeyEvent.ACTION_UP) {
            cancelPending()
            // A release after a Matrix reconnection must not grade a newly visible card.
            if (start.display !== ReviewForegroundService.displayToken) return
            if (elapsed in 0..TAP_MS && state.reviewing && start.side.phase == state.phase &&
                start.side.counts == state.counts && start.side.card == state.card) press(key)
        }
    }
}
