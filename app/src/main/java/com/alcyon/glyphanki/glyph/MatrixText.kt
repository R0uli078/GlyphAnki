package com.alcyon.glyphanki.glyph

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Rect
import android.icu.text.BreakIterator
import androidx.core.graphics.createBitmap
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

internal const val MAX_LED_LEVEL = 4095
internal const val THIN_TEXT = "thin_text"
internal const val LATIN_DEFAULT = 10
internal const val MIXED_DEFAULT = 12
internal fun usesLatinSettings(text: String) = text.all { it.code < 0x3000 }

/** Lay out a side once. Scrolling only moves the visible window by whole LEDs. */
internal class MatrixText(text: String, size: Int, preferences: SharedPreferences) {
    private val thin = preferences.getBoolean(THIN_TEXT, true)
    private val latin = usesLatinSettings(text)
    private val suffix = if (latin) "ascii" else "bitmap"
    private val defaultSize = if (latin) LATIN_DEFAULT else MIXED_DEFAULT
    val delayMs = preferences.getInt("scroll_$suffix", if (latin) 24 else 30).coerceIn(10, 60).toLong()
    private val paint = Paint().apply {
        color = Color.WHITE
        textSize = preferences.getFloat("font_$suffix", defaultSize.toFloat()).coerceIn(6f, minOf(18f, size.toFloat()))
        typeface = if (latin || thin) Typeface.MONOSPACE else Typeface.SANS_SERIF
        isAntiAlias = !thin
        isFilterBitmap = false
        isSubpixelText = false
        isDither = false
        isFakeBoldText = false
    }
    private val baseline = ((size - paint.fontMetrics.bottom - paint.fontMetrics.top) / 2f).roundToInt()
    private data class Run(val x: Int, val text: String, val face: Typeface)
    private val runs = mutableListOf<Run>()
    val width: Int
    // Separate repeats without scrolling a whole empty frame past the user.
    val period get() = width + if (latin) 6 else 8
    private val bitmap: Bitmap = createBitmap(size, size)
    private val canvas = Canvas(bitmap)
    private val destination = Rect(0, 0, size, size)
    private val source = Rect()
    private var stripStart = -1
    // Repaint at most one short strip at a time, even for an entire paragraph.
    private val strip by lazy { createBitmap(minOf(period + size, 512), size) }

    init {
        var advance = 0f
        fun append(value: String, face: Typeface) {
            runs.add(Run(advance.roundToInt(), value, face))
            paint.typeface = face
            advance += paint.measureText(value)
        }
        if (thin && !latin) {
            // Keep combining marks, emoji and surrogate pairs together. Only split at CJK glyphs.
            val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
            val faces = listOf(Typeface.MONOSPACE, Typeface.SANS_SERIF,
                Typeface.create("sans-serif-light", Typeface.NORMAL),
                Typeface.create("sans-serif-thin", Typeface.NORMAL))
            val cache = mutableMapOf<String, Typeface>()
            val pixels = IntArray(size * size)
            var start = 0
            var index = boundaries.first()
            var end = boundaries.next()
            while (end != BreakIterator.DONE) {
                when (Character.UnicodeScript.of(text.codePointAt(index))) {
                    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> {
                        if (start < index) append(text.substring(start, index), Typeface.MONOSPACE)
                        val glyph = text.substring(index, end)
                        append(glyph, cache.getOrPut(glyph) { thinnest(glyph, pixels, faces) })
                        start = end
                    }
                    else -> Unit
                }
                index = end
                end = boundaries.next()
            }
            if (start < text.length) append(text.substring(start), Typeface.MONOSPACE)
        } else {
            append(text, paint.typeface)
        }
        width = ceil(advance).toInt()
    }

    // Reuse the frame buffer and measure at the selected size. Ignore missing or blank glyphs.
    private fun thinnest(glyph: String, pixels: IntArray, faces: List<Typeface>): Typeface {
        val size = bitmap.width
        return faces.minBy { face ->
            paint.typeface = face
            if (!paint.hasGlyph(glyph)) return@minBy Int.MAX_VALUE
            bitmap.eraseColor(Color.TRANSPARENT)
            canvas.drawText(glyph, ((size - paint.measureText(glyph)) / 2).roundToInt().toFloat(), baseline.toFloat(), paint)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            pixels.count { it == Color.WHITE }.takeIf { it > 0 } ?: Int.MAX_VALUE
        }
    }

    // The SDK accepts row-major 12-bit LEDs. Read the bitmap in bulk and composite onto black
    // so the preview and the rear panel use the same coverage at antialiased edges.
    fun levels(offset: Int, pixels: IntArray) {
        val size = bitmap.width
        require(pixels.size == size * size)
        frame(offset).getPixels(pixels, 0, size, 0, 0, size, size)
        for (i in pixels.indices) {
            val color = pixels[i]
            val intensity = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3
            pixels[i] = intensity * Color.alpha(color) * MAX_LED_LEVEL / (255 * 255)
        }
    }

    fun frame(offset: Int): Bitmap {
        bitmap.eraseColor(Color.TRANSPARENT)
        val size = bitmap.width
        if (width <= size) {
            draw(canvas, (size - width) / 2)
            return bitmap
        }
        val position = offset.mod(period)
        if (stripStart < 0 || position < stripStart || position + size > stripStart + strip.width) {
            stripStart = position
            strip.eraseColor(Color.TRANSPARENT)
            val target = Canvas(strip)
            draw(target, -position)
            if (period - position < strip.width) draw(target, period - position)
        }
        val left = position - stripStart
        source.set(left, 0, left + size, size)
        canvas.drawBitmap(strip, source, destination, null)
        return bitmap
    }

    private fun draw(canvas: Canvas, x: Int) {
        // The previous run may start outside the window but still overlap its left edge.
        val first = runs.binarySearchBy(-x) { it.x }
        val index = if (first < 0) -first - 1 else first
        for (i in (index - 1).coerceAtLeast(0) until runs.size) {
            val run = runs[i]
            if (run.x + x > canvas.width) break
            paint.typeface = run.face
            canvas.drawText(run.text, (run.x + x).toFloat(), baseline.toFloat(), paint)
        }
    }
}
