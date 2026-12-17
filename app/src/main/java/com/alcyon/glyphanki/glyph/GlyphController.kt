package com.alcyon.glyphanki.glyph

import android.content.ComponentName
import android.content.Context
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

class GlyphUnavailable : Exception()

/** The session owns the SDK binding. Exactly one job writes the current side. */
class GlyphController(context: Context, private val scope: CoroutineScope) {
    internal companion object {
        // Nothing exposes a singleton binding shared by the review service and the settings preview.
        val matrixLock = Mutex()
    }

    private val app = context.applicationContext
    private val manager = GlyphMatrixManager.getInstance(app)
    private val prefs = app.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)
    // A successful binding alone does not mean the user can see the card yet.
    private val connection = MutableStateFlow<Any?>(null)
    @Volatile private var renderedOn: Any? = null
    internal val displayToken: Any? get() = connection.value?.takeIf { !closed && it === renderedOn }
    val available: Boolean get() = displayToken != null
    private val redraw = Channel<Unit>(Channel.CONFLATED)
    private var registered = false
    @Volatile private var closed = false
    private var renderer: Job? = null
    private var selection: Job? = null
    private var disconnectTimeout: Job? = null
    private val size = Common.getDeviceMatrixLength()

    private class Binding : GlyphMatrixManager.Callback {
        var owner: GlyphController? = null
        override fun onServiceConnected(name: ComponentName) { owner?.connected() }
        override fun onServiceDisconnected(name: ComponentName) { owner?.disconnected() }
    }

    private val binding = Binding()
    private val target = when {
        Common.is23112() -> Glyph.DEVICE_23112
        Common.is25111p() -> Glyph.DEVICE_25111p
        else -> null
    }

    private fun connected() {
        if (closed) return
        disconnectTimeout?.cancel()
        registered = runCatching { manager.register(requireNotNull(target)) }.getOrDefault(false)
        if (!registered) {
            scope.launch { throw GlyphUnavailable() }
            return
        }
        connection.value = Any()
        refresh()
    }

    private fun disconnected() {
        if (closed) return
        connection.value = null
        // Android may reconnect the existing binding after the vendor service restarts.
        disconnectTimeout?.cancel()
        disconnectTimeout = scope.launch {
            delay(5000)
            if (!closed && connection.value == null) throw GlyphUnavailable()
        }
    }

    suspend fun connect() {
        if ((size != 25 && size != 13) || target == null) throw GlyphUnavailable()
        try {
            binding.owner = this
            manager.init(binding)
            withTimeoutOrNull(5000) { connection.filterNotNull().first() } ?: throw GlyphUnavailable()
            selection = scope.launch {
                GlyphToyService.selected.collect { refresh() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw GlyphUnavailable()
        }
    }

    fun refresh() {
        if (!closed) redraw.trySend(Unit)
    }

    private suspend fun send(frame: IntArray) {
        val binding = connection.value ?: connection.filterNotNull().first()
        currentCoroutineContext().ensureActive()
        if (closed) return
        try {
            if (GlyphToyService.selected.value) manager.setMatrixFrame(frame)
            else manager.setAppMatrixFrame(frame)
            renderedOn = binding
        } catch (_: Exception) {
            // A disconnect can race an in-flight call. A new binding requests a redraw.
            if (connection.value === binding) throw GlyphUnavailable()
        }
    }

    suspend fun display(text: String) {
        renderer?.cancelAndJoin()
        redraw.tryReceive()
        // One buffer per side. The synchronous SDK call copies the frame before returning.
        val pixels = IntArray(size * size)
        val line = withContext(Dispatchers.Default) {
            val line = MatrixText(text, size, prefs)
            line.levels(0, pixels)
            send(pixels)
            line
        }
        renderer = scope.launch(Dispatchers.Default) {
            if (line.width <= size) {
                // An alert can replace the app layer without changing window focus. Reuse
                // the cached pixels, with immediate updates on focus or Toy selection.
                while (isActive) {
                    withTimeoutOrNull(2000) { redraw.receive() }
                    send(pixels)
                }
            } else {
                while (isActive) {
                    delay(350)
                    for (offset in 1..line.period) {
                        delay(line.delayMs)
                        line.levels(offset, pixels)
                        send(pixels)
                    }
                }
            }
        }
    }

    suspend fun close() {
        closed = true
        // The SDK singleton retains its last callback after unInit. Detach the review scope.
        binding.owner = null
        disconnectTimeout?.cancel()
        selection?.cancelAndJoin()
        renderer?.cancelAndJoin()
        if (registered) {
            if (GlyphToyService.selected.value) runCatching { manager.setMatrixFrame(IntArray(size * size)) }
            runCatching { manager.closeAppMatrix() }
        }
        runCatching { manager.unInit() }
    }
}
