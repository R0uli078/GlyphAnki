package com.alcyon.glyphanki

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ListView
import android.widget.EditText
import com.alcyon.glyphanki.anki.Deck
import com.alcyon.glyphanki.ui.DeckIndex
import android.widget.Switch
import android.widget.TextView
import com.alcyon.glyphanki.anki.DueCounts
import com.alcyon.glyphanki.prefs.BLACK_SCREEN
import com.alcyon.glyphanki.session.*
import com.alcyon.glyphanki.ui.MainActivity
import com.alcyon.glyphanki.ui.KeyTestActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class HomeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val loop get() = shadowOf(Looper.getMainLooper())
    private var legacy = false

    @After fun reset() = ReviewSessionState.update(ReviewStatus())

    private fun decks() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        shadowOf(app).grantPermissions("com.ichi2.anki.permission.READ_WRITE_DATABASE")
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri = error("Unexpected insert")
            override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = error("Unexpected delete")
            override fun update(uri: Uri, v: ContentValues?, s: String?, args: Array<out String>?) = error("Unexpected grade")
            override fun query(uri: Uri, columns: Array<out String>?, selection: String?,
                               args: Array<out String>?, order: String?) = MatrixCursor(columns!!).apply {
                check(uri.path == "/decks")
                if (legacy) {
                    require(columns.size == 2)
                    addRow(arrayOf<Any>(42L, "Test"))
                } else {
                    addRow(arrayOf<Any>(42L, "Japanese::Core", "[8,126,20]"))
                    addRow(arrayOf<Any>(76L, "French", "[0,2,3]"))
                }
            }
        })
    }

    private fun await(ready: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000
        do {
            loop.idle()
            if (ready()) return
            Thread.sleep(5)
        } while (System.nanoTime() < deadline)
        fail("View not ready")
    }

    private fun state(phase: Phase, phone: Boolean = false) {
        ReviewSessionState.update(ReviewStatus(phase, phoneOnly = phone, card = "test"))
        loop.idle()
    }

    @Test fun customTextStaysInlineUntilStoppedAndRestoresTheDraft() {
        decks()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val main = controller.get()
            val start = main.findViewById<View>(R.id.startButton)
            val field = main.findViewById<EditText>(R.id.customTextInput)
            val send = main.findViewById<TextView>(R.id.sendCustomTextButton)
            await { start.isShown }
            field.setText("Hello!")
            send.performClick()
            assertEquals("Hello!", shadowOf(app).nextStartedService.getStringExtra("text"))
            for (phase in listOf(Phase.CONNECTING, Phase.CUSTOM)) {
                ReviewSessionState.update(ReviewStatus(phase, card = "Hello!"))
                loop.idle()
                assertTrue(start.isShown && !start.isEnabled)
                assertTrue(send.isShown && send.isEnabled)
                assertFalse(field.isEnabled)
                assertEquals("Stop", send.text.toString())
                assertFalse(main.findViewById<View>(R.id.stopButton).isShown)
                assertFalse(main.findViewById<View>(R.id.sidePanel).isShown)
            }
            send.performClick()
            assertNotNull(shadowOf(app).nextStoppedService)
            state(Phase.IDLE)
            assertTrue(start.isEnabled && field.isEnabled)
            assertEquals("Hello!", field.text.toString())
            assertEquals("Show on Glyph", send.text.toString())
        }
    }

    @Test fun countsFollowTheDeckAndNeverInventProgress() {
        decks()
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val main = controller.get()
            fun text(id: Int) = main.findViewById<TextView>(id).text.toString()
            await { main.findViewById<View>(R.id.startButton).isShown }
            assertEquals("Japanese", text(R.id.deckGroup))
            assertEquals("154", text(R.id.totalCount))
            assertEquals("20", text(R.id.newCount))
            assertEquals("8", text(R.id.learnCount))
            assertEquals("126", text(R.id.reviewCount))
            main.findViewById<View>(R.id.pickDeck).performClick()
            val list = main.findViewById<ListView>(R.id.deckResults)
            val search = main.findViewById<EditText>(R.id.searchDecks)
            assertEquals(2, list.count)
            search.setText("CORE JAPAN")
            assertEquals(42L, list.getItemIdAtPosition(0))
            search.setText("no match")
            assertTrue(main.findViewById<View>(R.id.noMatches).isShown)
            main.findViewById<View>(R.id.clearSearch).performClick()
            assertEquals(2, list.count)
            search.setText("fr")
            assertEquals(1, list.count)
            val row = list.adapter.getView(0, null, list)
            assertEquals("5 due", row.findViewById<TextView>(R.id.dueLabel).text.toString())
            list.performItemClick(row, 0, list.getItemIdAtPosition(0))
            assertEquals("French", text(R.id.pickDeck))
            assertEquals(76L, app.getSharedPreferences("deck_prefs", 0).getLong("last_deck_id", -1))
            await { text(R.id.reviewCount) == "2" }
            assertEquals("0", text(R.id.learnCount))
            assertEquals("5", text(R.id.totalCount))
            assertEquals("3", text(R.id.newCount))
            assertEquals("DECK", text(R.id.deckGroup))
            main.findViewById<View>(R.id.phone).performClick()
            assertFalse(main.findViewById<View>(R.id.blackOption).isShown)
            main.findViewById<View>(R.id.matrix).performClick()
            assertTrue(main.findViewById<View>(R.id.blackOption).isShown)
        }
        assertEquals(6442450941L, DueCounts(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE).total)
        for (invalid in listOf(null, "[]", "false", "[0,-1,1]", "[4,1]", "[1,null,3]", "[1.2,2,3]")) {
            assertNull(DueCounts.parse(invalid))
        }
    }

    @Test fun searchPreservesParentAndIdentityOfSimilarlyNamedDecks() {
        val decks = listOf(Deck(1, "Français::Base", null), Deck(2, "日本語::Base", null),
            Deck(3, "日本語::が", null), Deck(4, "日本語::か", null))
        val index = DeckIndex(decks)
        assertEquals(decks, index.find("   "))
        assertEquals(decks.take(2), index.find("BASE"))
        assertEquals(decks.take(1), index.find("francais / base"))
        assertEquals(listOf(decks[1]), index.find("base 日本"))
        assertEquals(listOf(decks[2]), index.find("が"))
        assertEquals(listOf(decks[3]), index.find("か"))
        assertEquals(listOf(decks[2]), index.find("か\u3099"))
    }

    @Test fun cancellingSearchKeepsSelectionAndDoesNotStartReview() {
        decks()
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            val main = it.get()
            val selector = main.findViewById<TextView>(R.id.pickDeck)
            await { selector.isShown && selector.text.isNotEmpty() }
            selector.performClick()
            main.findViewById<EditText>(R.id.searchDecks).setText("French")
            main.onBackPressedDispatcher.onBackPressed()
            assertEquals("Core", selector.text.toString())
            assertTrue(selector.isShown)
            assertNull(shadowOf(app).nextStartedService)
        }
    }

    @Test fun rotationAndResumeKeepSearchWithoutChangingDeckOrStartingSession() {
        decks()
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val before = controller.get()
            await { before.findViewById<View>(R.id.startButton).isShown }
            before.findViewById<View>(R.id.pickDeck).performClick()
            before.findViewById<EditText>(R.id.searchDecks).setText("fr")
            controller.recreate()
            val main = controller.get()
            val search = main.findViewById<EditText>(R.id.searchDecks)
            val list = main.findViewById<ListView>(R.id.deckResults)
            await { search.isShown && list.count == 1 }
            assertEquals("fr", search.text.toString())
            assertEquals(76L, list.getItemIdAtPosition(0))
            controller.pause().stop().restart().start().resume()
            await { search.isShown && list.count == 1 }
            main.onBackPressedDispatcher.onBackPressed()
            assertEquals("Core", main.findViewById<TextView>(R.id.pickDeck).text.toString())
            main.findViewById<View>(R.id.pickDeck).performClick()
            assertEquals("", search.text.toString())
            assertEquals(2, list.count)
            assertNull(shadowOf(app).nextStartedService)
        }
    }

    @Test fun wakingTheBlackScreenKeepsControlsBrightAcrossRotation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            state(Phase.FRONT)
            val main = controller.get()
            main.findViewById<View>(R.id.blackNow).performClick()
            main.onBackPressedDispatcher.onBackPressed()
            controller.recreate()
            loop.idle()
            val after = controller.get()
            assertTrue(after.findViewById<View>(R.id.stopButton).isShown)
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, after.window.attributes.screenBrightness)
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun longAnswersStartAtTheTopButReplayKeepsTheReadingPosition() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val page = controller.get().findViewById<android.widget.ScrollView>(R.id.page)
            val front = ReviewStatus(Phase.FRONT, phoneOnly = true, card = "Long question ".repeat(120))
            ReviewSessionState.update(front)
            loop.idle()
            // Simulate a compact viewport even on a large test display.
            page.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY))
            page.layout(0, 0, 360, 480)
            page.scrollTo(0, 500)
            assertTrue(page.scrollY > 0)
            ReviewSessionState.update(front.copy(audioFailed = true))
            loop.idle()
            assertTrue(page.scrollY > 0)
            ReviewSessionState.update(front.copy(phase = Phase.BACK, card = "Long answer ".repeat(120)))
            loop.idle()
            assertEquals(0, page.scrollY)
        }
    }

    @Test fun missingDeckCountsStillAllowReview() {
        legacy = true
        decks()
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            val main = it.get()
            await { main.findViewById<View>(R.id.startButton).isShown }
            assertFalse(main.findViewById<View>(R.id.due).isShown)
        }
    }

    @Test fun unprivilegedGlyphSessionStaysBlackUntilDoubleTapThenRestoresBrightness() {
        decks()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("display_prefs", 0).edit().putBoolean("dim_screen_during_session", false).apply()
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val main = controller.get()
            fun view(id: Int) = main.findViewById<View>(id)
            await { view(R.id.startButton).isShown }
            assertFalse((view(R.id.blackSwitch) as Switch).isChecked)
            view(R.id.blackOption).performClick()
            assertTrue(app.getSharedPreferences("display_prefs", 0).getBoolean(BLACK_SCREEN, false))
            view(R.id.startButton).performClick()
            assertFalse(shadowOf(app).nextStartedService.getBooleanExtra("phone", true))
            val cover = view(R.id.curtain)
            state(Phase.LOADING)
            assertFalse(cover.isShown)
            state(Phase.FRONT)
            assertTrue(cover.isShown)
            assertFalse(view(R.id.page).isShown)
            assertTrue((cover.parent as View).keepScreenOn)
            assertEquals(.01f, main.window.attributes.screenBrightness)
            for (code in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) {
                val time = SystemClock.uptimeMillis()
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    assertTrue(main.window.decorView.dispatchKeyEventPreIme(KeyEvent(time, time, action, code, 0)))
                }
            }
            state(Phase.BACK)
            state(Phase.SAVING)
            state(Phase.LOADING)
            state(Phase.FRONT)
            assertTrue(cover.isShown)
            fun tap() {
                val start = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 50f, 50f, 0)
                    assertTrue(cover.dispatchTouchEvent(event))
                    event.recycle()
                    loop.idleFor(Duration.ofMillis(45))
                }
            }
            tap()
            assertTrue(cover.isShown)
            tap()
            assertFalse(cover.isShown)
            assertTrue(view(R.id.page).isShown)
            assertFalse((cover.parent as View).keepScreenOn)
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, main.window.attributes.screenBrightness)
            state(Phase.BACK)
            assertFalse(cover.isShown)
            view(R.id.blackNow).performClick()
            assertTrue(cover.isShown)
            main.onBackPressedDispatcher.onBackPressed()
            assertFalse(cover.isShown)
            view(R.id.blackNow).performClick()
            state(Phase.FINISHED)
            assertFalse(cover.isShown)
            assertFalse((cover.parent as View).keepScreenOn)
        }
    }

    @Test fun blackScreenRearmsAfterInterruptionAndSingleTapRevealsStop() {
        app.getSharedPreferences("display_prefs", 0).edit().putBoolean("dim_screen_during_session", false).apply()
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val main = controller.get()
            fun view(id: Int) = main.findViewById<View>(id)
            val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            state(Phase.BACK)
            view(R.id.blackNow).performClick()
            val cover = view(R.id.curtain)
            assertFalse(view(R.id.stopButton).isShown)
            main.onWindowFocusChanged(false)
            controller.pause().resume()
            // Simulate the OS replacing the window callback during a transient interruption.
            main.window.callback = main
            main.window.clearFlags(flag)
            main.onWindowFocusChanged(true)
            loop.idleFor(Duration.ofMinutes(20))
            assertTrue(cover.isShown)
            assertEquals(flag, main.window.attributes.flags and flag)
            assertEquals(.01f, main.window.attributes.screenBrightness)
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                assertTrue(main.window.callback.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_VOLUME_DOWN, 0)))
            }
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, 50f, 50f, 0)
                assertTrue(cover.dispatchTouchEvent(event))
                event.recycle()
                loop.idleFor(Duration.ofMillis(35))
            }
            loop.idleFor(Duration.ofMillis(400))
            assertFalse(cover.isShown)
            assertTrue(view(R.id.stopButton).isShown)
            assertEquals(Phase.BACK, ReviewSessionState.status.value.phase)
            assertEquals(0, main.window.attributes.flags and flag)
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, main.window.attributes.screenBrightness)
            state(Phase.IDLE)
        }
        Robolectric.buildActivity(KeyTestActivity::class.java).setup().use {
            val stats = it.get().findViewById<TextView>(R.id.lastBlack)
            assertTrue(stats.isShown)
            assertEquals(app.getString(R.string.last_black, 1, 1, ""), stats.text.toString())
        }
    }

    @Test fun rotationKeepsBlackAndReleasesAKeyStartedBeforeTheRotation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            state(Phase.FRONT)
            val before = controller.get()
            before.findViewById<View>(R.id.blackNow).performClick()
            val key = KeyEvent.KEYCODE_VOLUME_DOWN
            assertTrue(before.window.callback.dispatchKeyEvent(KeyEvent(1000, 1000, KeyEvent.ACTION_DOWN, key, 0)))
            controller.recreate()
            loop.idle()
            val after = controller.get()
            assertTrue(after.window.callback.dispatchKeyEvent(KeyEvent(1000, 2800, KeyEvent.ACTION_UP, key, 0)))
            assertTrue(after.findViewById<View>(R.id.curtain).isShown)
            assertEquals(.01f, after.window.attributes.screenBrightness)
            after.onBackPressedDispatcher.onBackPressed()
            assertTrue(after.findViewById<View>(R.id.stopButton).isShown)
        }
    }

    @Test fun returningFromBackgroundOrErrorDoesNotTrapTheUser() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val main = controller.get()
            val cover = main.findViewById<View>(R.id.curtain)
            val blackNow = main.findViewById<View>(R.id.blackNow)
            state(Phase.FRONT, phone = true)
            assertFalse(blackNow.isShown)
            state(Phase.FRONT)
            blackNow.performClick()
            assertTrue(cover.isShown)
            controller.pause().stop().restart().start().resume()
            loop.idle()
            assertFalse(cover.isShown)
            blackNow.performClick()
            state(Phase.IDLE)
            assertFalse(cover.isShown)
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, main.window.attributes.screenBrightness)
            assertFalse((cover.parent as View).keepScreenOn)
        }
    }
}
