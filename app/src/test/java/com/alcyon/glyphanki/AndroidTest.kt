package com.alcyon.glyphanki

import android.content.Intent
import com.alcyon.glyphanki.prefs.FieldPreferences
import com.alcyon.glyphanki.service.ReviewForegroundService
import com.alcyon.glyphanki.session.ReviewSessionState
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.database.MatrixCursor
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import com.alcyon.glyphanki.input.VolumeKeys
import com.alcyon.glyphanki.anki.AnkiRepository
import com.alcyon.glyphanki.ui.MainActivity
import com.alcyon.glyphanki.ui.SettingsActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class AndroidTest {
    @Test fun noAnkiStillAllowsGlyphTestAndSettings() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            val main = it.get()
            assertEquals(main.getString(R.string.no_anki), main.findViewById<TextView>(R.id.deckStatus).text)
            assertEquals(View.GONE, main.findViewById<View>(R.id.startButton).visibility)
            assertEquals(View.VISIBLE, main.findViewById<View>(R.id.sendCustomTextButton).visibility)
        }
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            assertNotNull(it.get().findViewById<View>(R.id.toggleDimScreen))
        }
    }

    @Test fun unsupportedMatrixStopsWithActionableError() {
        val context: Context = RuntimeEnvironment.getApplication()
        ReviewForegroundService.start(context, text = "Test")
        val request: Intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedService
        val controller = Robolectric.buildService(ReviewForegroundService::class.java, request)
        controller.create().startCommand(0, 1)
        val state = ReviewSessionState.status.value
        assertFalse(state.running)
        assertEquals(context.getString(R.string.glyph_failed), state.message)
        controller.destroy()
    }

    @Test fun removedFieldsStayEmptyAndSettingsPreserveScrollSpeed() {
        val context: Context = RuntimeEnvironment.getApplication()
        val fields = FieldPreferences(context)
        fields.setFrontAudioFields(emptyList())
        val display = context.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)
        display.edit().putInt("scroll_ascii", 27).apply()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            assertEquals(27, display.getInt("scroll_ascii", 0))
            assertTrue(fields.getFrontAudioFields().isEmpty())
        }
    }

    @Test fun inactiveShortcutNeverConsumesInput() {
        val keys = VolumeKeys()
        for (code in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_A)) {
            assertFalse(keys.handle(KeyEvent(KeyEvent.ACTION_DOWN, code)))
            assertFalse(keys.handle(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 1)))
            assertFalse(keys.handle(KeyEvent(KeyEvent.ACTION_UP, code)))
        }
    }

    @Test fun providerUsesSelectedIdAndGradesOnlyOnce() {
        val context: Context = RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        val provider = object : ContentProvider() {
            var writes = 0
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri = error("Unexpected insert")
            override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = error("Unexpected delete")
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               args: Array<out String>?, order: String?) = MatrixCursor(projection!!).apply {
                when (uri.path) {
                    "/decks" -> addRow(arrayOf<Any>(42L, "Japanese", "[2,17,4]"))
                    "/schedule" -> {
                        assertEquals("deckID=?,limit=?", selection)
                        assertEquals(listOf("42", "1"), args!!.toList())
                        addRow(arrayOf<Any>(123L, 2))
                    }
                    "/notes/123" -> addRow(arrayOf<Any>(77L, "語\u001fword"))
                    "/models/77" -> addRow(arrayOf("Word\u001fMeaning"))
                    else -> error("Unexpected path $uri")
                }
            }

            override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
                assertEquals("/schedule", uri.path)
                assertEquals(123L, values!!["note_id"])
                assertEquals(2, values["ord"])
                assertEquals(3, values["answer_ease"])
                assertEquals(900L, values["time_taken"])
                writes++
                return 0
            }
        }
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", provider)
        runBlocking {
            val repo = AnkiRepository(context)
            val card = repo.nextCard(repo.listDecks().single().id)!!
            assertEquals("語", card.frontHtml)
            assertEquals("word", card.backHtml)
            assertFalse(repo.answer(card, 3, 900))
            assertEquals(1, provider.writes)
        }
    }
}
