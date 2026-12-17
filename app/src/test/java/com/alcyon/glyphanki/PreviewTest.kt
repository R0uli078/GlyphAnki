package com.alcyon.glyphanki

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Looper
import android.view.WindowManager
import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.widget.Switch
import android.view.View
import android.widget.LinearLayout
import android.text.Spanned
import android.text.style.StyleSpan
import android.graphics.Typeface
import org.robolectric.annotation.Config
import com.alcyon.glyphanki.ui.KeyTestActivity
import java.time.Duration
import android.widget.TextView
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.glyph.THIN_TEXT
import com.alcyon.glyphanki.session.*
import com.alcyon.glyphanki.ui.MainActivity
import com.alcyon.glyphanki.ui.SettingsActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class PreviewTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)

    @After fun resetSession() = ReviewSessionState.update(ReviewStatus())

    @Test fun audioGuideAndPickerStartAtTheAnkiDroidFolder() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            val guide = settings.findViewById<TextView>(R.id.folderGuide)
            assertTrue(guide.isShown)
            assertTrue(guide.text.contains("AnkiDroid/collection.media"))
            settings.findViewById<View>(R.id.btnPickMediaFolder).performClick()
            val request = shadowOf(settings).nextStartedActivityForResult.intent
            assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, request.action)
            val hint = request.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java)
            assertEquals("primary:AnkiDroid/collection.media", hint?.lastPathSegment)
            val audio = settings.findViewById<Switch>(R.id.toggleAudio)
            audio.performClick()
            assertFalse(guide.isShown)
            audio.performClick()
            assertTrue(guide.isShown)
        }
    }

    @Test fun capturedSequenceOnlyTriggersOnceEvenAcrossTransitions() {
        val actions = mutableListOf<Input>()
        val keys = VolumeKeys { actions.add(it) }
        fun down(time: Long, repeat: Int = 0) = KeyEvent(time, time + repeat, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeat)
        fun up(time: Long) = KeyEvent(time, time + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0)
        ReviewSessionState.update(ReviewStatus(Phase.FRONT))
        assertTrue(keys.handle(down(10)))
        assertTrue(keys.handle(down(10)))
        assertTrue(keys.handle(down(10, 1)))
        assertFalse(keys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)))
        assertTrue(actions.isEmpty())
        assertTrue(keys.handle(up(10)))
        ReviewSessionState.update(ReviewStatus(Phase.SAVING))
        assertTrue(keys.handle(down(30)))
        ReviewSessionState.update(ReviewStatus(Phase.IDLE))
        assertTrue(keys.handle(up(30)))
        assertFalse(keys.handle(down(50)))
        assertEquals(listOf(Input.UP), actions)
    }

    @Test fun foregroundWindowConsumesBothVolumeKeysDuringReview() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            val window = it.get().window
            ReviewSessionState.update(ReviewStatus(Phase.BACK))
            for (key in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) {
                assertTrue(window.callback.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
                assertTrue(window.callback.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
            }
        }
    }

    @Test fun overlaySuppressionFollowsTheVisibleReviewAndUserPreference() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val flag = ReflectionHelpers.getStaticField<Int>(
            WindowManager.LayoutParams::class.java, "SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS"
        )
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activity ->
            fun hiding(): Boolean {
                shadowOf(Looper.getMainLooper()).idle()
                return ReflectionHelpers.getField<Int>(activity.get().window.attributes, "privateFlags") and flag != 0
            }
            assertFalse(hiding())
            ReviewSessionState.update(ReviewStatus(Phase.LOADING))
            assertTrue(hiding())
            activity.pause()
            assertFalse(hiding())
            activity.resume()
            assertTrue(hiding())
            ReviewSessionState.update(ReviewStatus(Phase.IDLE))
            assertFalse(hiding())
            activity.pause()
            prefs.edit().putBoolean("hide_overlays", false).apply()
            ReviewSessionState.update(ReviewStatus(Phase.LOADING))
            activity.resume()
            assertFalse(hiding())
        }
    }

    @Test fun customTextDoesNotTakeOverVolume() {
        val keys = VolumeKeys { error("Unexpected review input") }
        for (phase in listOf(Phase.CONNECTING, Phase.CUSTOM, Phase.FINISHED)) {
            ReviewSessionState.update(ReviewStatus(phase))
            assertFalse(keys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        }
    }

    @Test fun settingsKeepKeyDiagnosticsWithoutAnAccessibilityService() {
        val app = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SERVICES)
        assertFalse(app.services.orEmpty().any { it.permission == android.Manifest.permission.BIND_ACCESSIBILITY_SERVICE })
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            val green = settings.getColor(R.color.success_green)
            assertTrue(settings.findViewById<View>(R.id.testKeys).isShown)
            assertNotEquals(green, settings.findViewById<TextView>(R.id.safStatus).currentTextColor)
            assertNotEquals(green, settings.findViewById<TextView>(R.id.ankiApiStatus).currentTextColor)
        }
    }

    @Test @Config(qualifiers = "fr-rFR")
    fun classicSettingsUseEnglishAndOriginalSizesEvenOnFrenchDevices() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val settings = it.get()
            fun text(id: Int) = settings.findViewById<TextView>(id)
            assertEquals("DISPLAY", text(R.id.labelDisplaySettings).text.toString())
            assertEquals("10", text(R.id.valueFontSizeAscii).text.toString())
            assertEquals("12", text(R.id.valueFontSizeBitmap).text.toString())
            assertEquals("24", text(R.id.valueScrollSpeedAscii).text.toString())
            assertEquals("30", text(R.id.valueScrollSpeedBitmap).text.toString())
            val hint = text(R.id.frontInput).hint as Spanned
            assertEquals(Typeface.ITALIC, hint.getSpans(0, hint.length, StyleSpan::class.java).single().style)
            val row = settings.findViewById<LinearLayout>(R.id.frontList).getChildAt(0)
            assertEquals(text(R.id.labelFontSize).typeface, row.findViewById<TextView>(R.id.fieldName).typeface)
            assertFalse(row.findViewById<View>(R.id.btnUp).isEnabled)
            assertEquals(View.VISIBLE, row.findViewById<View>(R.id.btnUp).visibility)
        }
    }

    @Test fun keyTestExercisesBothWindowPathsAndStopsOnPause() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            it.get().findViewById<View>(R.id.testKeys).performClick()
            assertEquals(KeyTestActivity::class.java.name, shadowOf(it.get()).nextStartedActivity.component!!.className)
        }
        Robolectric.buildActivity(KeyTestActivity::class.java).setup().use {
            val test = it.get()
            fun text(id: Int) = test.findViewById<TextView>(id).text.toString()
            assertEquals("2 + 2", text(R.id.example))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
            assertEquals(test.getString(R.string.test_missing), text(R.id.result))
            fun event(time: Long, action: Int) = KeyEvent(time, time, action, KeyEvent.KEYCODE_VOLUME_UP, 0)
            assertTrue(test.window.decorView.dispatchKeyEvent(event(100, KeyEvent.ACTION_DOWN)))
            assertTrue(test.window.decorView.dispatchKeyEvent(event(100, KeyEvent.ACTION_UP)))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Try the other volume key", text(R.id.result))
            assertEquals("4", text(R.id.example))
            assertTrue(test.window.decorView.dispatchKeyEventPreIme(event(120, KeyEvent.ACTION_DOWN)))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Try the other volume key", text(R.id.result))
            assertTrue(text(R.id.lastAction).contains("Good"))
            assertEquals("3 + 3", text(R.id.example))
            it.pause()
            assertTrue(VolumeKeys.shared.handle(event(120, KeyEvent.ACTION_UP)))
            assertFalse(VolumeKeys.shared.handle(event(150, KeyEvent.ACTION_DOWN)))
            assertFalse(ReviewSessionState.status.value.running)
        }
    }

    @Test fun keyCountersIgnoreRepeatsAndSurviveRotationUntilReset() {
        Robolectric.buildActivity(KeyTestActivity::class.java).setup().use { controller ->
            fun text(id: Int) = controller.get().findViewById<TextView>(id).text.toString()
            fun key(time: Long, code: Int) {
                val window = controller.get().window
                assertTrue(window.callback.dispatchKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0)))
                assertTrue(window.callback.dispatchKeyEvent(KeyEvent(time, time + 2, KeyEvent.ACTION_DOWN, code, 1)))
                assertTrue(window.callback.dispatchKeyEvent(KeyEvent(time, time + 5, KeyEvent.ACTION_UP, code, 0)))
                shadowOf(Looper.getMainLooper()).idle()
            }
            key(100, KeyEvent.KEYCODE_VOLUME_UP)
            assertEquals("1", text(R.id.upCount))
            assertEquals("0", text(R.id.downCount))
            assertEquals("4", text(R.id.example))
            controller.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("4", text(R.id.example))
            key(200, KeyEvent.KEYCODE_VOLUME_DOWN)
            assertEquals("1", text(R.id.downCount))
            assertEquals("1", text(R.id.upCount))
            assertEquals("Both keys detected", text(R.id.result))
            assertEquals("Last action · Volume Down · Again", text(R.id.lastAction))
            assertEquals("3 + 3", text(R.id.example))
            controller.get().findViewById<View>(R.id.resetTest).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("2 + 2", text(R.id.example))
            assertEquals("0", text(R.id.upCount))
            assertEquals("0", text(R.id.downCount))
            assertFalse(controller.get().findViewById<View>(R.id.lastAction).isShown)
            assertNull(shadowOf(controller.get()).nextStartedActivity)
            assertFalse(ReviewSessionState.status.value.running)
        }
    }

    @Test fun classicIsDefaultAndChangingItKeepsSavedSizes() {
        prefs.edit().putFloat("font_ascii", 13f).putFloat("font_bitmap", 15f).apply()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val toggle = it.get().findViewById<Switch>(R.id.thinText)
            assertTrue(toggle.isChecked)
            toggle.performClick()
            assertFalse(prefs.getBoolean(THIN_TEXT, true))
            assertEquals(13f, prefs.getFloat("font_ascii", 0f), 0f)
            assertEquals(15f, prefs.getFloat("font_bitmap", 0f), 0f)
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun classicDefaultsUseTheOldSettingsSizesAcrossTheMatrix() {
        val latin = MatrixText("Word", 25, prefs)
        val japanese = MatrixText("日本", 25, prefs)
        assertEquals(24, latin.width)
        assertEquals(24, japanese.width)
        assertEquals(25, japanese.frame(0).height)
        assertEquals(25, japanese.frame(0).width)
        prefs.edit().putFloat("font_ascii", 9f).putFloat("font_bitmap", 8f).apply()
        assertTrue(MatrixText("Word", 25, prefs).width < latin.width)
        assertTrue(MatrixText("日本", 25, prefs).width < japanese.width)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun classicHasSharpPixelsAndScrollsWithoutGhosting() {
        fun pixels(line: MatrixText, x: Int): IntArray {
            val bitmap = line.frame(x)
            val size = bitmap.width
            return IntArray(size * size).also { bitmap.getPixels(it, 0, size, 0, 0, size, size) }
        }
        for (size in listOf(13, 25)) {
            val line = MatrixText("Aé字あB", size, prefs)
            val frame = pixels(line, 0)
            assertTrue(frame.any { it == Color.WHITE })
            assertTrue(frame.all { it == Color.WHITE || it == Color.TRANSPARENT })
            assertTrue(line.width > size)
            val initial = frame.copyOf()
            for (offset in 1..line.period) {
                val next = pixels(line, offset)
                assertTrue(next.any { it == Color.WHITE })
                for (y in 0 until size) {
                    for (x in 1 until size) assertEquals(frame[y * size + x], next[y * size + x - 1])
                }
                next.copyInto(frame)
            }
            assertArrayEquals(initial, frame)
        }
        prefs.edit().putBoolean(THIN_TEXT, false).apply()
        val smooth = pixels(MatrixText("Aé", 25, prefs), 0)
        assertTrue(smooth.any { Color.alpha(it) in 1..254 })
    }
}
