package com.alcyon.glyphanki.glyph

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import com.nothing.ketchum.Common
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Nothing OS binds a Phone (3) Toy when selected in the rear button carousel.
 * Selection only routes an existing display. This endpoint neither returns card
 * data nor accepts commands to start, reveal, grade or stop a session.
 */
class GlyphToyService : Service() {
    companion object {
        const val ACTION = "com.nothing.glyph.TOY"
        private val selection = MutableStateFlow(false)
        val selected = selection.asStateFlow()
    }

    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { true })

    override fun onBind(intent: Intent?): IBinder? {
        if (!Common.is23112() || (intent?.action != null && intent.action != ACTION)) return null
        selection.value = true
        return endpoint.binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        selection.value = false
        return false
    }

    override fun onDestroy() {
        selection.value = false
        super.onDestroy()
    }
}
