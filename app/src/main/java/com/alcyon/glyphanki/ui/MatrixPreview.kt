package com.alcyon.glyphanki.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.glyph.MAX_LED_LEVEL
import com.nothing.ketchum.Common

/** LED row lengths from Nothing's Glyph Matrix Developer Kit allocation diagram. */
internal fun ledRows(size: Int): IntArray {
    val top = when (size) {
        13 -> intArrayOf(5, 9, 11, 11, 13, 13, 13)
        25 -> intArrayOf(7, 11, 15, 17, 19, 21, 21, 23, 23, 25, 25, 25, 25)
        else -> error("Unsupported matrix size")
    }
    return IntArray(size) { top[minOf(it, size - it - 1)] }
}

/** A local preview only. Never opens the Nothing service or schedules work while hidden. */
class MatrixPreview(context: Context, attrs: AttributeSet) : View(context, attrs) {
    internal val size = if (runCatching { Common.getDeviceMatrixLength() }.getOrNull() == 13) 13 else 25
    private val rows = ledRows(size)
    private val pixels = IntArray(size * size)
    private val led = Paint(Paint.ANTI_ALIAS_FLAG)
    private val visibleArea = Rect()
    private var line: MatrixText? = null
    private var started = 0L
    private var lastOffset = -1
    private val tick = Runnable { invalidate() }

    private val scrollListener = ViewTreeObserver.OnScrollChangedListener {
        if (line != null && isShown && getLocalVisibleRect(visibleArea)) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) invalidate() else removeCallbacks(tick)
    }

    internal fun show(text: String, rendered: MatrixText) {
        line = rendered
        contentDescription = text
        lastOffset = -1
        started = 0L
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val text = line ?: return
        val now = SystemClock.uptimeMillis()
        if (started == 0L) started = now
        val scrolling = text.width > size
        val elapsed = if (scrolling) (now - started) % (350L + text.period * text.delayMs) else 0L
        val offset = ((elapsed - 350L).coerceAtLeast(0L) / text.delayMs).toInt()
        if (offset != lastOffset) {
            text.levels(offset, pixels)
            lastOffset = offset
        }
        val cell = minOf(width, height).toFloat() / size
        val left = (width - cell * size) / 2f
        val top = (height - cell * size) / 2f
        for (row in rows.indices) {
            val skip = (size - rows[row]) / 2
            for (col in skip until size - skip) {
                val level = 50 + pixels[row * size + col] * 205 / MAX_LED_LEVEL
                led.color = Color.rgb(level, level, level)
                canvas.drawCircle(left + (col + .5f) * cell, top + (row + .5f) * cell, cell * .38f, led)
            }
        }
        // Scrolling or re-layout can trigger extra draws between ticks. Keep just one scheduled.
        removeCallbacks(tick)
        if (scrolling && windowVisibility == VISIBLE && isShown && getLocalVisibleRect(visibleArea)) {
            val delay = if (elapsed < 350) 350 + text.delayMs - elapsed else text.delayMs - (elapsed - 350) % text.delayMs
            postDelayed(tick, delay)
        }
    }
}
