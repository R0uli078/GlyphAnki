package com.alcyon.glyphanki

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Switch
import android.widget.TextView
import com.alcyon.glyphanki.glyph.GlyphToyService
import com.alcyon.glyphanki.service.ReviewForegroundService
import com.alcyon.glyphanki.session.*
import com.alcyon.glyphanki.ui.MainActivity
import com.alcyon.glyphanki.ui.SettingsActivity
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager
import com.nothing.thirdparty.IGlyphService
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class VolumeReviewTest {
    private var updateResult = 1
    private var queries = 0
    private val grades = mutableListOf<Pair<Long, Int>>()

    private val cards = object : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Unexpected insert")
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = error("Unexpected delete")
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                           args: Array<out String>?, order: String?) = MatrixCursor(projection!!).apply {
            when (uri.path) {
                "/decks" -> addRow(arrayOf<Any>(42L, "Test", "[2,7,5]"))
                "/schedule" -> {
                    queries++
                    if (grades.size < 2) addRow(arrayOf<Any>(10L + grades.size, 0))
                }
                "/notes/10" -> addRow(arrayOf<Any>(77L, "one\u001fun"))
                "/notes/11" -> addRow(arrayOf<Any>(77L, "two\u001fdeux"))
                "/models/77" -> addRow(arrayOf("Word\u001fMeaning"))
                else -> error("Unexpected path $uri")
            }
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            check(uri.path == "/schedule")
            grades.add(values!!.getAsLong("note_id") to values.getAsInteger("answer_ease"))
            return updateResult
        }
    }

    private fun settle(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(5)
        } while (System.nanoTime() < deadline)
        fail("Timed out at ${ReviewSessionState.status.value}")
    }

    private fun stopAfterGood() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", cards)
        ReviewForegroundService.start(app, 42L, phone = true)
        val service = Robolectric.buildService(ReviewForegroundService::class.java, shadowOf(app).nextStartedService)
        service.create().startCommand(0, 1)
        try {
            settle { ReviewSessionState.status.value.phase == Phase.FRONT }
            ReviewForegroundService.press(Input.UP)
            settle { ReviewSessionState.status.value.phase == Phase.BACK }
            ReviewForegroundService.press(Input.GOOD)
            ReviewForegroundService.stop(app)
            ReviewForegroundService.press(Input.AGAIN)
            settle { !ReviewSessionState.status.value.running }
            assertEquals(1, queries)
            assertEquals(listOf(10L to 3), grades)
        } finally {
            service.destroy()
        }
    }

    @Test fun stopImmediatelyAfterGradingWaitsForConfirmationAndDoesNotFetchAgain() {
        stopAfterGood()
        val state = ReviewSessionState.status.value
        assertEquals(ReviewCounts(good = 1), state.counts)
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.stopped), state.message)
    }

    @Test fun unconfirmedGradeDuringStopIsReportedAndNeverCounted() {
        updateResult = 0
        stopAfterGood()
        val state = ReviewSessionState.status.value
        assertEquals(0, state.counts.total)
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.grade_failed), state.message)
    }

    @Test fun visiblePhoneReviewHoldsStopWithoutGradingOrRevealing() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", cards)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activity ->
            val main = activity.get()
            ReviewForegroundService.start(app, 42L, phone = true)
            val service = Robolectric.buildService(ReviewForegroundService::class.java, shadowOf(app).nextStartedService)
            service.create().startCommand(0, 1)
            fun key(time: Long, elapsed: Long, code: Int) {
                val event = KeyEvent(time, time + elapsed, if (elapsed == 0L) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0)
                assertTrue(main.window.callback.dispatchKeyEvent(event))
                shadowOf(Looper.getMainLooper()).idle()
            }
            try {
                settle { ReviewSessionState.status.value.phase == Phase.FRONT }
                assertFalse(main.findViewById<View>(R.id.curtain).isShown)
                key(100, 0, KeyEvent.KEYCODE_VOLUME_UP)
                key(100, 1200, KeyEvent.KEYCODE_VOLUME_UP)
                assertEquals(Phase.FRONT, ReviewSessionState.status.value.phase)
                key(1500, 0, KeyEvent.KEYCODE_VOLUME_UP)
                key(1500, 60, KeyEvent.KEYCODE_VOLUME_UP)
                settle { ReviewSessionState.status.value.phase == Phase.BACK }
                key(1800, 0, KeyEvent.KEYCODE_VOLUME_DOWN)
                main.onWindowFocusChanged(false)
                main.onWindowFocusChanged(true)
                key(1800, 55, KeyEvent.KEYCODE_VOLUME_DOWN)
                key(2000, 0, KeyEvent.KEYCODE_VOLUME_DOWN)
                assertEquals(Phase.BACK, ReviewSessionState.status.value.phase)
                key(2000, 1500, KeyEvent.KEYCODE_VOLUME_DOWN)
                settle { shadowOf(service.get()).isStoppedBySelf }
                assertTrue(grades.isEmpty())
            } finally {
                service.destroy()
                ReviewSessionState.update(ReviewStatus())
            }
        }
    }

    @Test fun volumeKeysRevealGradeAndAdvanceThroughTheServiceExactlyOnce() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", cards)
        shadowOf(app).grantPermissions("com.ichi2.anki.permission.READ_WRITE_DATABASE")
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activity ->
            val main = activity.get()
            val start = main.findViewById<View>(R.id.startButton)
            settle { start.isShown }
            main.findViewById<View>(R.id.phone).performClick()
            start.performClick()
            val request = shadowOf(main).lastRequestedPermission
            assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions)
            assertNull(shadowOf(app).nextStartedService)
            assertTrue(main.activityResultRegistry.dispatchResult(request.requestCode, false))
            val service = Robolectric.buildService(ReviewForegroundService::class.java, shadowOf(app).nextStartedService)
            service.create().startCommand(0, 1)
            fun card(text: String) = settle { main.findViewById<TextView>(R.id.card).text.toString() == text }
            fun tap(time: Long, code: Int, dispatch: (KeyEvent) -> Boolean) {
                assertTrue(dispatch(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0)))
                assertTrue(dispatch(KeyEvent(time, time + 2, KeyEvent.ACTION_DOWN, code, 1)))
                assertTrue(dispatch(KeyEvent(time, time + 5, KeyEvent.ACTION_UP, code, 0)))
            }
            try {
                card("one")
                tap(100, KeyEvent.KEYCODE_VOLUME_DOWN, main.window.decorView::dispatchKeyEventPreIme)
                card("un")
                // A delayed copy arriving through another route cannot grade this card.
                tap(100, KeyEvent.KEYCODE_VOLUME_DOWN, main.window.decorView::dispatchKeyEvent)
                tap(140, KeyEvent.KEYCODE_VOLUME_UP, main.window.decorView::dispatchKeyEvent)
                card("two")
                assertEquals(listOf(10L to 3), grades)
                assertEquals(ReviewCounts(good = 1), ReviewSessionState.status.value.counts)
                assertTrue(main.findViewById<TextView>(R.id.counts).text.contains("1 Good"))
                activity.pause().stop().restart().start().resume()
                main.onWindowFocusChanged(true)
                tap(180, KeyEvent.KEYCODE_VOLUME_UP, main.window.callback::dispatchKeyEvent)
                settle { ReviewSessionState.status.value.card == "deux" }
                tap(220, KeyEvent.KEYCODE_VOLUME_DOWN, main.window.callback::dispatchKeyEvent)
                settle { ReviewSessionState.status.value.phase == Phase.FINISHED }
                assertEquals(listOf(10L to 3, 11L to 1), grades)
                assertEquals(ReviewCounts(1, 1), ReviewSessionState.status.value.counts)
                assertFalse(com.alcyon.glyphanki.input.VolumeKeys.shared.handle(KeyEvent(260, 260, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)))
            } finally {
                service.destroy()
                shadowOf(Looper.getMainLooper()).idle()
                ReviewSessionState.update(ReviewStatus())
            }
        }
    }
    // Exercise the real Nothing SDK and renderer, substituting only the device's Binder endpoint.
    private class MatrixService : IGlyphService.Stub() {
        val frames = CopyOnWriteArrayList<IntArray>()
        val toyFrames = CopyOnWriteArrayList<IntArray>()
        @Volatile var alert = false
        @Volatile var closed = false
        override fun registerMatrixSDK(device: String) = device == Glyph.DEVICE_23112
        override fun setAppMatrixColors(colors: IntArray) {
            if (!alert) frames.add(colors.copyOf())
        }
        override fun closeAppMatrix() { closed = true }
        override fun setGlyphMatrixTimeout(enabled: Boolean) = Unit
        override fun setMatrixColors(colors: IntArray) { toyFrames.add(colors.copyOf()) }
        override fun setFrameColors(colors: IntArray) = error("Unexpected rear light request")
        override fun openSession() = Unit
        override fun closeSession() = Unit
        override fun register(device: String) = false
        override fun registerSDK(key: String, device: String) = false
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun blackScreenReviewsThroughNothingSdkWithNoAccessibilityService() = runBlackScreen(false)

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun holdAfterInterruptionStopsWithoutGradingTheAnswer() = runBlackScreen(true)

    @Test fun onlyPhone3OffersTheOfficialToyPickerOnRequest() {
        ShadowBuild.setModel(Glyph.DEVICE_23112)
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            val manage = it.get().findViewById<View>(R.id.manageToys)
            assertTrue(manage.isShown)
            assertNull(shadowOf(it.get()).nextStartedActivity)
            manage.performClick()
            val picker = shadowOf(it.get()).nextStartedActivity.component!!
            assertEquals("com.nothing.thirdparty", picker.packageName)
            assertEquals("com.nothing.thirdparty.matrix.toys.manager.ToysManagerActivity", picker.className)
        }
        ShadowBuild.setModel(Glyph.DEVICE_25111p)
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
            assertFalse(it.get().findViewById<View>(R.id.manageToys).isShown)
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun notificationRecoveryAndToySelectionNeverSubmitAGrade() = runBlackScreen(false, true)

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun visibleMatrixReviewStopsOnHold() = runBlackScreen(true, black = false)

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun settingsSendEditsAndSizeChangesThenReleaseTheMatrix() {
        val app = RuntimeEnvironment.getApplication()
        val matrix = MatrixService()
        ShadowBuild.setModel(Glyph.DEVICE_23112)
        ReflectionHelpers.setStaticField(GlyphMatrixManager::class.java, "mInstance", null)
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName("com.nothing.thirdparty", "com.nothing.thirdparty.GlyphService"), matrix
        )
        app.getSharedPreferences("display_prefs", 0).edit().putFloat("font_ascii", 17f).apply()
        try {
            Robolectric.buildActivity(SettingsActivity::class.java).setup().use {
                val settings = it.get()
                settings.findViewById<View>(R.id.displayTab).performClick()
                val input = settings.findViewById<android.widget.EditText>(R.id.sampleText)
                input.setText("A")
                val show = settings.findViewById<TextView>(R.id.showSample)
                show.performClick()
                settle { matrix.frames.isNotEmpty() }
                val first = matrix.frames.last()
                assertEquals("Stop", show.text.toString())
                input.setText("B")
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
                settle { !first.contentEquals(matrix.frames.last()) }
                val second = matrix.frames.last()
                settings.findViewById<View>(R.id.displayDefaults).performClick()
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
                settle { !second.contentEquals(matrix.frames.last()) }
                settings.findViewById<View>(R.id.fieldsTab).performClick()
                settle { matrix.closed }
                assertFalse(ReviewSessionState.status.value.running)
                assertTrue(grades.isEmpty())
                assertEquals("Show on Glyph", show.text.toString())
            }
        } finally {
            ReflectionHelpers.setStaticField(GlyphMatrixManager::class.java, "mInstance", null)
        }
    }

    private fun runBlackScreen(stopOnBack: Boolean, checkPriority: Boolean = false, black: Boolean = true) {
        val app = RuntimeEnvironment.getApplication()
        val matrix = MatrixService()
        ShadowBuild.setModel(Glyph.DEVICE_23112)
        ReflectionHelpers.setStaticField(GlyphMatrixManager::class.java, "mInstance", null)
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName("com.nothing.thirdparty", "com.nothing.thirdparty.GlyphService"), matrix
        )
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.ichi2.anki" })
        ShadowContentResolver.registerProviderInternal("com.ichi2.anki.flashcards", cards)
        shadowOf(app).grantPermissions("com.ichi2.anki.permission.READ_WRITE_DATABASE", Manifest.permission.POST_NOTIFICATIONS)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activity ->
            val main = activity.get()
            val cover = main.findViewById<View>(R.id.curtain)
            val start = main.findViewById<View>(R.id.startButton)
            settle { start.isShown }
            main.findViewById<Switch>(R.id.blackSwitch).isChecked = black
            start.performClick()
            val service = Robolectric.buildService(ReviewForegroundService::class.java, shadowOf(app).nextStartedService)
            service.create().startCommand(0, 1)
            fun press(time: Long, code: Int) {
                assertEquals(black, cover.isShown)
                for (event in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    assertTrue(main.window.decorView.dispatchKeyEventPreIme(KeyEvent(time, time, event, code, 0)))
                }
            }
            try {
                settle { ReviewSessionState.status.value.card == "one" && cover.isShown == black && matrix.frames.isNotEmpty() }
                if (checkPriority) {
                    val question = matrix.frames.last()
                    // A heads-up alert may replace a static frame without taking window focus.
                    matrix.alert = true
                    matrix.frames.clear()
                    matrix.alert = false
                    settle { matrix.frames.isNotEmpty() }
                    assertArrayEquals(question, matrix.frames.last())
                    assertTrue(matrix.toyFrames.isEmpty())
                    val toy = Robolectric.buildService(GlyphToyService::class.java).create()
                    val select = Intent(GlyphToyService.ACTION)
                    try {
                        matrix.alert = true
                        matrix.frames.clear()
                        assertNull(toy.get().onBind(Intent("unrelated.action")))
                        assertNotNull(toy.get().onBind(select))
                        settle { matrix.toyFrames.isNotEmpty() }
                        assertArrayEquals(question, matrix.toyFrames.last())
                        settle { main.findViewById<View>(R.id.toyStatus).visibility == View.VISIBLE }
                        assertTrue(matrix.frames.isEmpty())
                        press(850, KeyEvent.KEYCODE_VOLUME_DOWN)
                        settle { ReviewSessionState.status.value.phase == Phase.BACK }
                        val answer = matrix.toyFrames.last()
                        assertFalse(question.contentEquals(answer))
                        matrix.alert = false
                        toy.get().onUnbind(select)
                        settle { matrix.frames.isNotEmpty() }
                        assertArrayEquals(answer, matrix.frames.last())
                        assertFalse(GlyphToyService.selected.value)
                        settle { main.findViewById<View>(R.id.toyStatus).visibility == View.GONE }

                        val manager = GlyphMatrixManager.getInstance(app)
                        val connection = ReflectionHelpers.getField<ServiceConnection>(manager, "mConnection")
                        val name = ComponentName("com.nothing.thirdparty", "com.nothing.thirdparty.GlyphService")
                        connection.onServiceDisconnected(name)
                        matrix.frames.clear()
                        press(900, KeyEvent.KEYCODE_VOLUME_UP)
                        shadowOf(Looper.getMainLooper()).idle()
                        assertTrue(grades.isEmpty())
                        val key = KeyEvent.KEYCODE_VOLUME_UP
                        fun dispatch(time: Long, action: Int) {
                            val event = KeyEvent(time, time + action, action, key, 0)
                            assertTrue(main.window.callback.dispatchKeyEvent(event))
                        }
                        // A key pressed while the card was invisible must not grade on release.
                        dispatch(950, KeyEvent.ACTION_DOWN)
                        connection.onServiceConnected(name, matrix)
                        settle { matrix.frames.isNotEmpty() && ReviewForegroundService.displayToken != null }
                        dispatch(950, KeyEvent.ACTION_UP)
                        shadowOf(Looper.getMainLooper()).idle()
                        assertEquals(Phase.BACK, ReviewSessionState.status.value.phase)
                        // A full disconnect and rebind can also fit between DOWN and UP.
                        dispatch(970, KeyEvent.ACTION_DOWN)
                        val before = ReviewForegroundService.displayToken
                        connection.onServiceDisconnected(name)
                        connection.onServiceConnected(name, matrix)
                        settle { ReviewForegroundService.displayToken?.let { it !== before } == true }
                        dispatch(970, KeyEvent.ACTION_UP)
                        shadowOf(Looper.getMainLooper()).idle()
                        assertArrayEquals(answer, matrix.frames.last())
                        assertEquals(Phase.BACK, ReviewSessionState.status.value.phase)
                        assertTrue(grades.isEmpty())
                    } finally {
                        toy.destroy()
                    }
                } else {
                    press(1000, KeyEvent.KEYCODE_VOLUME_DOWN)
                    settle { ReviewSessionState.status.value.card == "un" && matrix.frames.size >= 2 }
                    assertFalse(matrix.frames.first().contentEquals(matrix.frames.last()))
                    assertTrue(matrix.toyFrames.isEmpty())
                }
                if (stopOnBack) {
                    main.onWindowFocusChanged(false)
                    activity.pause().resume()
                    main.onWindowFocusChanged(true)
                    assertEquals(black, cover.isShown)
                    val key = KeyEvent.KEYCODE_VOLUME_UP
                    assertTrue(main.window.decorView.dispatchKeyEventPreIme(KeyEvent(1400, 1400, KeyEvent.ACTION_DOWN, key, 0)))
                    assertTrue(main.window.callback.dispatchKeyEvent(KeyEvent(1400, 2900, KeyEvent.ACTION_DOWN, key, 12)))
                    assertTrue(main.window.callback.dispatchKeyEvent(KeyEvent(1400, 3100, KeyEvent.ACTION_UP, key, 0)))
                    settle { shadowOf(service.get()).isStoppedBySelf && !cover.isShown }
                    assertTrue(grades.isEmpty())
                } else {
                    val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
                    val oldAction = shadowOf(notifications.getNotification(1).actions[0].actionIntent).savedIntent
                    press(1500, KeyEvent.KEYCODE_VOLUME_UP)
                    settle { ReviewSessionState.status.value.card == "two" }
                    assertEquals(listOf(10L to 3), grades)
                    press(2000, KeyEvent.KEYCODE_VOLUME_UP)
                    settle { ReviewSessionState.status.value.card == "deux" }
                    service.get().onStartCommand(oldAction, 0, 2)
                    shadowOf(Looper.getMainLooper()).idle()
                    assertEquals(Phase.BACK, ReviewSessionState.status.value.phase)
                    assertEquals(1, grades.size)
                    press(2500, KeyEvent.KEYCODE_VOLUME_DOWN)
                    settle { ReviewSessionState.status.value.phase == Phase.FINISHED && !cover.isShown }
                    assertEquals(listOf(10L to 3, 11L to 1), grades)
                }
            } finally {
                service.destroy()
                shadowOf(Looper.getMainLooper()).idle()
                ReflectionHelpers.setStaticField(GlyphMatrixManager::class.java, "mInstance", null)
                ReviewSessionState.update(ReviewStatus())
            }
            settle { matrix.closed }
        }
    }
}
