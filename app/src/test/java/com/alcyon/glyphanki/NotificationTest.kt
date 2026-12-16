package com.alcyon.glyphanki

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import com.alcyon.glyphanki.service.ReviewForegroundService
import com.alcyon.glyphanki.service.ReviewNotification
import com.alcyon.glyphanki.session.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NotificationTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val manager get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private fun Notification.Action.intent() = shadowOf(actionIntent).savedIntent

    @Test fun notificationButtonsRequireUnlockAndOnlyWorkOnTheIntendedSide() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val session = ReviewNotification(app)
        val presses = mutableListOf<Input>()
        var stops = 0
        fun dispatch(intent: Intent) = session.handle(intent, { presses.add(it) }, { stops++ })
        assertEquals(1, session.initial(custom = true).actions.size)
        session.show(Phase.FRONT)
        val front = manager.getNotification(ReviewNotification.ID)
        assertEquals(2, front.actions.size)
        assertTrue(front.actions[0].isAuthenticationRequired)
        val reveal = front.actions[0].intent()
        dispatch(reveal)
        assertEquals(listOf(Input.REVEAL), presses)
        session.show(Phase.BACK)
        val back = manager.getNotification(ReviewNotification.ID)
        assertEquals(3, back.actions.size)
        assertTrue(back.actions[0].isAuthenticationRequired)
        assertTrue(back.actions[1].isAuthenticationRequired)
        val good = back.actions[1].intent()
        val again = back.actions[0].intent()
        dispatch(reveal)
        dispatch(good)
        session.show(Phase.FRONT)
        session.show(Phase.BACK)
        dispatch(again)
        dispatch(good)
        assertEquals(listOf(Input.REVEAL, Input.GOOD), presses)
        dispatch(manager.getNotification(ReviewNotification.ID).actions[0].intent())
        assertEquals(Input.AGAIN, presses.last())
        val stop = back.actions[2].intent()
        ReviewNotification(app).handle(stop, { fail() }, { fail() })
        dispatch(stop)
        assertEquals(1, stops)
        session.show(Phase.FINISHED)
        assertEquals(1, manager.getNotification(ReviewNotification.ID).actions.size)
    }

    @Test fun staleActionCannotRestartAReviewAfterProcessDeath() {
        val status = ReviewSessionState.status.value
        val intent = Intent(app, ReviewForegroundService::class.java).setAction("GOOD")
        val controller = Robolectric.buildService(ReviewForegroundService::class.java, intent)
        controller.create().startCommand(0, 1)
        try {
            assertEquals(status, ReviewSessionState.status.value)
            assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }
}
