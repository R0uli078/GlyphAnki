package com.alcyon.glyphanki

import android.view.KeyEvent
import android.view.KeyEvent.*
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.session.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlackKeyTest {
    private val taps = mutableListOf<Input>()
    private var stops = 0
    private val keys = VolumeKeys { taps.add(it) }.apply { onHold = { stops++ } }

    @Before fun back() = ReviewSessionState.update(ReviewStatus(Phase.BACK, card = "test"))
    @After fun reset() = ReviewSessionState.update(ReviewStatus())

    private fun send(time: Long, delta: Long = 0, code: Int = KEYCODE_VOLUME_UP,
                     repeat: Int = 0, flags: Int = 0) {
        val action = if (delta == 0L || repeat > 0) ACTION_DOWN else ACTION_UP
        val event = KeyEvent(time, time + delta, action, code, repeat, 0, 0, 0, flags)
        assertTrue(keys.handle(event))
        assertTrue(keys.handle(event))
    }

    @Test fun delayedDuplicateAndAutoRepeatNeverGradeTwice() {
        send(100)
        send(100, 400, repeat = 1)
        assertTrue(taps.isEmpty())
        send(100, 440)
        send(100)
        send(100, 440)
        assertEquals(listOf(Input.UP), taps)
        assertEquals(0, stops)
    }

    @Test fun eitherKeyStopsWithOrWithoutRepeatAndNeverGrades() {
        send(10)
        send(10, 1499, repeat = 9)
        assertEquals(0, stops)
        send(10, 1500, repeat = 10)
        assertEquals(1, stops)
        send(10, 1600, repeat = 11)
        send(10, 2500)
        send(3000, code = KEYCODE_VOLUME_DOWN)
        send(3000, 1600, KEYCODE_VOLUME_DOWN)
        assertEquals(2, stops)
        assertTrue(taps.isEmpty())
    }

    @Test fun incompleteHoldCanceledKeyChordAndFocusLossDoNothing() {
        send(10)
        send(10, 1100)
        send(2000)
        send(2000, 1700, flags = FLAG_CANCELED)
        send(4000)
        send(4001, code = KEYCODE_VOLUME_DOWN)
        send(4001, 120, KEYCODE_VOLUME_DOWN)
        send(4000, 150)
        send(5000)
        keys.cancelPending()
        send(5000, 1900)
        send(7000)
        ReviewSessionState.update(ReviewStatus(Phase.FRONT, card = "test"))
        send(7000, 60)
        send(8000)
        keys.onHold = null
        send(8000, 80)
        assertEquals(0, stops)
        assertTrue(taps.isEmpty())
    }

    @Test fun orphanedDownDoesNotSwallowTheOppositeStopOrGradeOnALateRelease() {
        send(10)
        send(3010, code = KEYCODE_VOLUME_DOWN)
        send(10, 3100) // The orphaned release arrives during the new gesture.
        send(3010, 1540, KEYCODE_VOLUME_DOWN)
        assertEquals(1, stops)
        assertTrue(taps.isEmpty())
    }

    @Test fun missingReleaseDoesNotBlockLaterTapsOrLeaveKeysCapturedAfterStop() {
        send(20)
        keys.cancelPending()
        repeat(1500) {
            val time = 100L + it * 3000L
            val code = if (it % 2 == 0) KEYCODE_VOLUME_UP else KEYCODE_VOLUME_DOWN
            send(time, code = code)
            send(time, 80, code)
        }
        assertEquals(1500, taps.size)
        assertEquals(750, taps.count { it == Input.DOWN })
        assertEquals(0, stops)
        reset()
        assertFalse(keys.handle(KeyEvent(5000000L, 5000000L, ACTION_DOWN, KEYCODE_VOLUME_DOWN, 0)))
    }
}
