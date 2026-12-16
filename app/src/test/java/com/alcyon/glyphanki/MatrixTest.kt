package com.alcyon.glyphanki

import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.EditText
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.ui.SettingsActivity
import com.alcyon.glyphanki.ui.ledRows
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class MatrixTest {
    @Test fun physicalLayoutHasTheExpectedSymmetry() {
        assertEquals(489, ledRows(25).sum())
        assertEquals(137, ledRows(13).sum())
        for (size in listOf(25, 13)) {
            val rows = ledRows(size)
            assertArrayEquals(rows, rows.reversedArray())
            assertTrue(rows.all { it in 1..size && it % 2 == 1 })
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cachedStripsJoinSeamlesslyAndRepeatAcrossLongCards() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("display_prefs", 0)
        val line = MatrixText("Glyph 日本語 ".repeat(18), 25, prefs)
        assertTrue(line.width > 1024)
        fun pixels(offset: Int) = IntArray(625).also { line.frame(offset).getPixels(it, 0, 25, 0, 0, 25, 25) }
        val initial = pixels(0)
        var last = initial
        for (offset in 1..line.period) {
            val next = pixels(offset)
            for (row in 0..24) {
                val start = row * 25
                for (col in 1..24) {
                    if (last[start + col] != next[start + col - 1]) fail("Scroll jump at $offset")
                }
            }
            last = next
        }
        assertArrayEquals(initial, last)
        assertTrue(last.any { it == Color.WHITE })
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun userCanPreviewBothScriptsWithoutAService() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            fun view(id: Int) = settings.findViewById<View>(id)
            val preview = view(R.id.matrixPreview)
            assertFalse(preview.isShown)
            view(R.id.togglePreview).performClick()
            assertTrue(preview.isShown)
            view(R.id.sampleBitmap).performClick()
            val input = view(R.id.sampleText) as EditText
            assertEquals("日本語", input.text.toString())
            input.setText("日本")
            val looper = shadowOf(Looper.getMainLooper())
            looper.idleFor(Duration.ofMillis(70))
            val deadline = System.nanoTime() + 2_000_000_000
            while (preview.contentDescription != "日本" && System.nanoTime() < deadline) {
                Thread.sleep(5)
                looper.idle()
            }
            assertEquals("日本", preview.contentDescription)
            view(R.id.sampleLatin).performClick()
            assertEquals("GlyphAnki", input.text.toString())
            view(R.id.togglePreview).performClick()
            assertFalse(preview.isShown)
            assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
        }
    }
}
