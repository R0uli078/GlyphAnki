package com.alcyon.glyphanki

import android.app.AlertDialog
import android.app.Activity
import android.net.Uri
import android.os.Looper
import android.widget.Switch
import android.content.Intent
import android.view.View
import com.alcyon.glyphanki.prefs.*
import com.alcyon.glyphanki.ui.MainActivity
import com.alcyon.glyphanki.ui.SettingsActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
class SettingsBackupTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val display get() = app.getSharedPreferences("display_prefs", 0)
    private val media get() = app.getSharedPreferences("media_prefs", 0)
    private val fields get() = FieldPreferences(app)

    @Test fun restorePreservesOrderEmptyListsAndLocalPermissions() {
        fields.setFrontFields(listOf("日本語", "Expression", "Word"))
        fields.setBackFields(emptyList())
        fields.setFrontAudioFields(listOf("Voice"))
        fields.setBackAudioFields(listOf("Sentence", "WordAudio"))
        MediaPreferences(app).setAudioEnabled(false)
        media.edit().putString("media_tree_uri", "content://private").apply()
        app.getSharedPreferences("deck_prefs", 0).edit().putString("deck", "private").apply()
        display.edit().putFloat("font_bitmap", 16f).putInt("scroll_ascii", 45)
            .putBoolean("reverse_mode", true).putBoolean(HIDE_OVERLAYS, false)
            .putString("extra", "private").apply()
        val data = SettingsBackup.export(app)
        assertFalse(data.decodeToString().contains("private"))
        fields.setFrontFields(listOf("Current"))
        fields.setBackFields(listOf("Glossary"))
        fields.setFrontAudioFields(emptyList())
        fields.setBackAudioFields(emptyList())
        display.edit().clear().apply()
        media.edit().putString("media_tree_uri", "content://current").putBoolean("audio_enabled", true).apply()
        val pending = SettingsBackup.read(data.inputStream())
        assertEquals(listOf("Current"), fields.getFrontFields())
        pending.restore(app)
        assertEquals(listOf("日本語", "Expression", "Word"), fields.getFrontFields())
        assertEquals(emptyList<String>(), fields.getBackFields())
        assertEquals(listOf("Voice"), fields.getFrontAudioFields())
        assertEquals(listOf("Sentence", "WordAudio"), fields.getBackAudioFields())
        assertEquals("content://current", MediaPreferences(app).getMediaTreeUri().toString())
        assertFalse(MediaPreferences(app).isAudioEnabled())
        assertTrue(display.getBoolean("reverse_mode", false))
        assertFalse(display.getBoolean(HIDE_OVERLAYS, true))
        assertEquals(16f, display.getFloat("font_bitmap", 0f))
        assertEquals(45, display.getInt("scroll_ascii", 0))
        assertArrayEquals(data, SettingsBackup.export(app))
    }

    @Test fun rejectsBadFilesBeforeApplyingAnyField() {
        val saved = SettingsBackup.export(app).decodeToString()
        val invalid = listOf(
            saved + "extra", saved.dropLast(10), saved + " ".repeat(65536),
            JSONObject(saved).put("version", 2).toString(),
            JSONObject(saved).put("front", JSONArray().put("a\u001fb")).toString(),
            JSONObject(saved).put("back", JSONArray().put(3)).toString(),
            JSONObject(saved).put("scroll_bitmap", 0).toString(),
            JSONObject(saved).put("audio", "true").toString(),
            JSONObject(saved).put("font_ascii", 19).toString()
        )
        fields.setFrontFields(listOf("Keep"))
        for (contents in invalid) {
            assertThrows(Exception::class.java) { SettingsBackup.read(contents.byteInputStream()) }
            assertEquals(listOf("Keep"), fields.getFrontFields())
        }
    }

    @Test fun oldBackupsKeepTheLocalBlackScreenChoiceAndNewOnesRestoreIt() {
        display.edit().putBoolean(BLACK_SCREEN, true).apply()
        val backup = SettingsBackup.export(app)
        val old = JSONObject(backup.decodeToString()).apply { remove(BLACK_SCREEN) }
        display.edit().putBoolean(BLACK_SCREEN, false).apply()
        SettingsBackup.read(old.toString().byteInputStream()).restore(app)
        assertFalse(display.getBoolean(BLACK_SCREEN, true))
        SettingsBackup.read(backup.inputStream()).restore(app)
        assertTrue(display.getBoolean(BLACK_SCREEN, false))
    }

    @Test fun legacySetsRemainAvailableUntilExplicitlyCleared() {
        app.getSharedPreferences("field_prefs", 0).edit().putStringSet("front_fields", setOf("Legacy")).apply()
        assertEquals(listOf("Legacy"), fields.getFrontFields())
        fields.setFrontFields(emptyList())
        assertTrue(fields.getFrontFields().isEmpty())
    }

    @Test fun backupUsesSystemFilePickerAndCanBeCancelled() {
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val a = it.get()
            fun click(button: Int) {
                a.findViewById<View>(R.id.backupButton).performClick()
                ShadowAlertDialog.getLatestAlertDialog().getButton(button).performClick()
                shadowOf(android.os.Looper.getMainLooper()).idle()
            }
            click(AlertDialog.BUTTON_NEGATIVE)
            assertNull(shadowOf(a).nextStartedActivity)
            click(AlertDialog.BUTTON_POSITIVE)
            val save = shadowOf(a).nextStartedActivity
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.action)
            assertEquals("application/json", save.type)
            click(AlertDialog.BUTTON_NEUTRAL)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadowOf(a).nextStartedActivity.action)
        }
    }

    @Test fun firstLaunchRestoresOnlyAfterConfirmationWithoutAnkiAccess() {
        display.edit().putBoolean(BLACK_SCREEN, true).apply()
        val data = SettingsBackup.export(app)
        display.edit().putBoolean(BLACK_SCREEN, false).apply()
        val looper = shadowOf(Looper.getMainLooper())
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val shortcut = activity.findViewById<View>(R.id.restoreSettings)
            assertTrue(shortcut.isShown)
            shortcut.performClick()
            val picker = shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
            val uri = Uri.parse("content://documents/settings.json")
            shadowOf(activity.contentResolver).registerInputStream(uri, data.inputStream())
            assertTrue(activity.activityResultRegistry.dispatchResult(
                picker.requestCode, Activity.RESULT_OK, Intent().setData(uri)
            ))
            val deadline = System.nanoTime() + 5_000_000_000
            do {
                looper.idle()
                if (ShadowAlertDialog.getLatestAlertDialog()?.isShowing == true) break
                Thread.sleep(5)
            } while (System.nanoTime() < deadline)
            val confirm = checkNotNull(ShadowAlertDialog.getLatestAlertDialog())
            assertTrue(confirm.isShowing)
            assertFalse(display.getBoolean(BLACK_SCREEN, false))
            confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            looper.idle()
            assertTrue(display.getBoolean(BLACK_SCREEN, false))
            assertFalse(shortcut.isShown)
            controller.recreate()
            assertFalse(controller.get().findViewById<View>(R.id.restoreSettings).isShown)
        }
    }

    @Test fun restoreFromPickerWaitsForConfirmationAndRefreshesSwitches() {
        fields.setFrontFields(listOf("Imported"))
        MediaPreferences(app).setAudioEnabled(false)
        val data = SettingsBackup.export(app)
        fields.setFrontFields(listOf("Before"))
        MediaPreferences(app).setAudioEnabled(true)
        val looper = shadowOf(Looper.getMainLooper())
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            fun selectBackup(): AlertDialog {
                activity.findViewById<View>(R.id.backupButton).performClick()
                val choice = ShadowAlertDialog.getLatestAlertDialog()
                choice.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
                looper.idle()
                val picker = shadowOf(activity).nextStartedActivityForResult
                val uri = Uri.parse("content://documents/settings.json")
                shadowOf(activity.contentResolver).registerInputStream(uri, data.inputStream())
                assertTrue(activity.activityResultRegistry.dispatchResult(
                    picker.requestCode, Activity.RESULT_OK, Intent().setData(uri)
                ))
                val deadline = System.nanoTime() + 5_000_000_000
                do {
                    looper.idle()
                    val dialog = ShadowAlertDialog.getLatestAlertDialog()
                    if (dialog != null && dialog !== choice && dialog.isShowing) return dialog
                    Thread.sleep(5)
                } while (System.nanoTime() < deadline)
                error("Missing restore confirmation")
            }
            selectBackup().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            looper.idle()
            assertEquals(listOf("Before"), fields.getFrontFields())
            assertTrue(MediaPreferences(app).isAudioEnabled())
            val confirm = selectBackup()
            assertEquals(listOf("Before"), fields.getFrontFields())
            confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            looper.idle()
            assertEquals(listOf("Imported"), fields.getFrontFields())
            assertFalse(MediaPreferences(app).isAudioEnabled())
            assertFalse(controller.get().findViewById<Switch>(R.id.toggleAudio).isChecked)
        }
    }
}
