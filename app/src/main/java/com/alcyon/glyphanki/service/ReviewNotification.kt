package com.alcyon.glyphanki.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.session.Input
import com.alcyon.glyphanki.session.Phase
import com.alcyon.glyphanki.ui.MainActivity
import java.util.UUID

/** No card text is exposed. Every action belongs to one session, every grade to one visible side. */
internal class ReviewNotification(private val context: Context) {
    companion object {
        const val ID = 1
        private const val CHANNEL = "review"
        private const val STOP = "stop"
        private const val SESSION = "session"
        private const val TURN = "turn"
    }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val session = UUID.randomUUID().toString()
    private var turn = 0L

    fun initial(custom: Boolean): Notification {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        )
        return build(if (custom) Phase.CUSTOM else Phase.LOADING)
    }

    fun show(phase: Phase) {
        turn++
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        // Notification delivery is optional. A denied update must not interrupt a card or a save.
        try {
            manager.notify(ID, build(phase))
        } catch (_: RuntimeException) {
            // The foreground notification can still be opened to access the controls.
        }
    }

    fun handle(intent: Intent, press: (Input) -> Unit, stop: () -> Unit) {
        if (intent.getStringExtra(SESSION) != session) return
        if (intent.action == STOP) {
            stop()
            return
        }
        if (intent.getLongExtra(TURN, -1) != turn) return
        when (intent.action) {
            Input.REVEAL.name -> press(Input.REVEAL)
            Input.GOOD.name -> press(Input.GOOD)
            Input.AGAIN.name -> press(Input.AGAIN)
        }
    }

    private fun action(label: Int, key: Input? = null): Notification.Action {
        val intent = Intent(context, ReviewForegroundService::class.java)
            .setAction(key?.name ?: STOP).putExtra(SESSION, session)
        if (key != null) intent.putExtra(TURN, turn)
        // Never update a previous button's extras to point at a new card.
        val flags = PendingIntent.FLAG_IMMUTABLE or if (key != null) PendingIntent.FLAG_CANCEL_CURRENT else 0
        if (key == null) intent.identifier = session
        val pending = PendingIntent.getService(context, 1, intent, flags)
        return Notification.Action.Builder(null, context.getString(label), pending)
            .setAuthenticationRequired(key != null).build()
    }

    private fun build(phase: Phase): Notification {
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val message = when (phase) {
            Phase.CUSTOM -> R.string.custom_active
            Phase.FINISHED -> R.string.finished
            Phase.FRONT -> R.string.front_side
            Phase.BACK -> R.string.back_side
            else -> R.string.review_active
        }
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_review)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(message))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        when (phase) {
            Phase.FRONT -> builder.addAction(action(R.string.reveal, Input.REVEAL))
            Phase.BACK -> {
                builder.addAction(action(R.string.again, Input.AGAIN))
                builder.addAction(action(R.string.good, Input.GOOD))
            }
            else -> Unit
        }
        return builder.addAction(action(R.string.stop)).build()
    }
}
