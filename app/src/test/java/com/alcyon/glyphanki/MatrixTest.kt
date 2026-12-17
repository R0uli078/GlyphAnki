package com.alcyon.glyphanki

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.SeekBar
import com.alcyon.glyphanki.glyph.MAX_LED_LEVEL
import com.alcyon.glyphanki.glyph.THIN_TEXT
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixFrame
import com.nothing.ketchum.GlyphMatrixObject
import org.robolectric.shadows.ShadowBuild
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
    @Test fun smallerMatrixShowsEffectiveSizesWithoutOverwritingImportedSettings() {
        ShadowBuild.setModel(Glyph.DEVICE_25111p)
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("display_prefs", 0)
        prefs.edit().putFloat("font_ascii", 17f).apply()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val size = it.get().findViewById<SeekBar>(R.id.seekFontSizeAscii)
            assertEquals(13, size.max)
            assertEquals(13, size.progress)
            assertEquals(17f, prefs.getFloat("font_ascii", 0f), 0f)
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun classicLedLevelsMatchNothingSdkOnBothDevices() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("display_prefs", 0)
        for ((model, size) in listOf(Glyph.DEVICE_23112 to 25, Glyph.DEVICE_25111p to 13)) {
            ShadowBuild.setModel(model)
            val actual = IntArray(size * size)
            val line = MatrixText("Aé字あB", size, prefs)
            for (offset in 0..line.period) {
                val image = GlyphMatrixObject.Builder().setImageSource(line.frame(offset))
                    .setScale(100).setOrientation(0).setPosition(0, 0).setBrightness(255).build()
                val expected = GlyphMatrixFrame.Builder().addTop(image).build(app).render()
                line.levels(offset, actual)
                assertArrayEquals("size=$size, offset=$offset", expected, actual)
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun smoothTextPreservesPartialBrightnessAndClearsThePreviousFrame() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("display_prefs", 0)
        prefs.edit().putBoolean(THIN_TEXT, false).apply()
        val pixels = IntArray(625)
        MatrixText("Aa", 25, prefs).levels(0, pixels)
        assertTrue(pixels.all { it in 0..MAX_LED_LEVEL })
        assertTrue(pixels.any { it in 1 until MAX_LED_LEVEL })
        MatrixText(" ", 25, prefs).levels(0, pixels)
        assertTrue(pixels.all { it == 0 })
    }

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
    fun displayTabRendersLitPixelsAndScrollsWithoutTyping() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            settings.findViewById<View>(R.id.displayTab).performClick()
            val preview = settings.findViewById<View>(R.id.matrixPreview)
            val looper = shadowOf(Looper.getMainLooper())
            looper.idleFor(Duration.ofMillis(80))
            val deadline = System.nanoTime() + 3_000_000_000
            while (preview.contentDescription != "GlyphAnki" && System.nanoTime() < deadline) {
                Thread.sleep(5)
                looper.idle()
            }
            assertEquals("GlyphAnki", preview.contentDescription)
            fun frame(): Bitmap {
                val exact = View.MeasureSpec.makeMeasureSpec(250, View.MeasureSpec.EXACTLY)
                preview.measure(exact, exact)
                preview.layout(0, 0, 250, 250)
                return Bitmap.createBitmap(250, 250, Bitmap.Config.ARGB_8888).also { preview.draw(Canvas(it)) }
            }
            val initial = frame()
            val pixels = IntArray(250 * 250)
            initial.getPixels(pixels, 0, 250, 0, 0, 250, 250)
            assertTrue(pixels.any { it == Color.WHITE })
            looper.idleFor(Duration.ofMillis(500))
            assertFalse(initial.sameAs(frame()))
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun userCanPreviewBothScriptsWithoutAService() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            fun view(id: Int) = settings.findViewById<View>(id)
            val preview = view(R.id.matrixPreview)
            assertFalse(preview.isShown)
            view(R.id.displayTab).performClick()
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
            view(R.id.setupTab).performClick()
            assertFalse(preview.isShown)
            assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedService)
        }
    }
}
