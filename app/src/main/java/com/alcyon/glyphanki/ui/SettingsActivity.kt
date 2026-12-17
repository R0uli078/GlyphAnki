package com.alcyon.glyphanki.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.view.inputmethod.EditorInfo
import android.provider.DocumentsContract
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.alcyon.glyphanki.BuildConfig
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.anki.AnkiAccessManager
import com.alcyon.glyphanki.anki.AnkiRepository
import com.alcyon.glyphanki.databinding.ActivitySettingsBinding
import com.alcyon.glyphanki.databinding.ItemFieldRowBinding
import com.alcyon.glyphanki.glyph.GlyphController
import com.alcyon.glyphanki.glyph.usesLatinSettings
import com.alcyon.glyphanki.glyph.LATIN_DEFAULT
import com.alcyon.glyphanki.glyph.MIXED_DEFAULT
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.glyph.THIN_TEXT
import com.alcyon.glyphanki.prefs.FieldPreferences
import com.alcyon.glyphanki.prefs.HIDE_OVERLAYS
import com.alcyon.glyphanki.prefs.MediaPreferences
import com.google.android.material.snackbar.Snackbar
import java.util.Collections
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.withLock

class SettingsActivity : ComponentActivity() {
    private lateinit var ui: ActivitySettingsBinding
    private val media by lazy { MediaPreferences(this) }
    private val preferences by lazy { getSharedPreferences("display_prefs", MODE_PRIVATE) }
    private var previewJob: Job? = null
    private var livePreview: Job? = null
    private var requests: Channel<String>? = null
    private var undoRemoval: Snackbar? = null
    private var probe: Job? = null
    private var folderProbe: Job? = null
    private val backup = BackupDialog(this) {
        // Do not let the old switch/slider state overwrite freshly imported preferences.
        ui.root.isSaveFromParentEnabled = false
        recreate()
    }
    private val database = registerForActivityResult(ActivityResultContracts.RequestPermission()) { checkAnki() }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        folderProbe?.cancel()
        ui.btnPickMediaFolder.isEnabled = false
        ui.safStatus.showStatus(R.string.checking_access)
        lifecycleScope.launch {
            val selected = withContext(Dispatchers.IO) { media.selectFolder(uri) }
            ui.btnPickMediaFolder.isEnabled = true
            if (!selected) Toast.makeText(this@SettingsActivity, R.string.folder_error, Toast.LENGTH_LONG).show()
            checkFolder()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(ui.root)
        applyInsets()
        ui.root.applyTypography(ui.settingsTitle)
        val fields = FieldPreferences(this)
        with(ui) {
            closeSettings.setOnClickListener { finish() }
            versionLabel.text = getString(R.string.version_label, BuildConfig.VERSION_NAME)
            backupButton.setOnClickListener { backup.open() }
            bindFields(frontList, frontInput, addFront, fields.getFrontFields(), fields::setFrontFields)
            bindFields(backList, backInput, addBack, fields.getBackFields(), fields::setBackFields)
            bindFields(frontAudioList, frontAudioInput, addFrontAudio, fields.getFrontAudioFields(), fields::setFrontAudioFields)
            bindFields(backAudioList, backAudioInput, addBackAudio, fields.getBackAudioFields(), fields::setBackAudioFields)
            switchReverseMode.isChecked = preferences.getBoolean("reverse_mode", false)
            switchReverseMode.setOnCheckedChangeListener { _, checked -> preferences.edit { putBoolean("reverse_mode", checked) } }
            toggleAudio.isChecked = media.isAudioEnabled()
            audioSection.isVisible = toggleAudio.isChecked
            audioDisabled.isVisible = !toggleAudio.isChecked
            toggleAudio.setOnCheckedChangeListener { _, checked ->
                media.setAudioEnabled(checked)
                audioSection.isVisible = checked
                audioDisabled.isVisible = !checked
                if (checked) checkFolder()
            }
            btnPickMediaFolder.setOnClickListener {
                // Suggest the usual public path. Android still requires the user's choice.
                val start = media.getMediaTreeUri() ?: DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:AnkiDroid/collection.media")
                runCatching { picker.launch(start) }.onFailure {
                    Toast.makeText(this@SettingsActivity, R.string.folder_error, Toast.LENGTH_LONG).show()
                }
            }
            hideOverlays.isChecked = preferences.getBoolean(HIDE_OVERLAYS, true)
            hideOverlays.setOnCheckedChangeListener { _, checked ->
                preferences.edit { putBoolean(HIDE_OVERLAYS, checked) }
            }
            val supportsToy = com.nothing.ketchum.Common.is23112()
            toyHelp.isVisible = supportsToy
            manageToys.isVisible = supportsToy
            manageToys.setOnClickListener {
                val manager = Intent().setClassName("com.nothing.thirdparty",
                    "com.nothing.thirdparty.matrix.toys.manager.ToysManagerActivity")
                runCatching { startActivity(manager) }.onFailure {
                    Toast.makeText(this@SettingsActivity, R.string.toys_unavailable, Toast.LENGTH_LONG).show()
                }
            }
            testKeys.setOnClickListener {
                startActivity(Intent(this@SettingsActivity, KeyTestActivity::class.java))
            }
            btnGrantAnkiApi.setOnClickListener {
                val access = AnkiAccessManager(this@SettingsActivity)
                when {
                    access.packageName == null -> checkAnki()
                    !access.granted -> database.launch(access.permission)
                    else -> packageManager.getLaunchIntentForPackage(access.packageName)?.let { startActivity(it) }
                }
            }
            btnOpenAnki.setOnClickListener { appPermissions() }
        }
        with(ui.display) {
            matrixSize.text = getString(R.string.matrix_size, matrixPreview.size)
            sampleText.styleFieldHint()
            sampleText.doAfterTextChanged {
                sampleScripts.check(if (usesLatinSettings(it.toString())) R.id.sampleLatin else R.id.sampleBitmap)
                refreshPreview()
            }
            sampleText.setText(R.string.sample_latin)
            sampleLatin.setOnClickListener { sampleText.setText(R.string.sample_latin) }
            sampleBitmap.setOnClickListener { sampleText.setText(R.string.sample_bitmap) }
            showSample.setOnClickListener {
                if (livePreview == null) startLivePreview() else stopLivePreview()
            }
            displayDefaults.setOnClickListener {
                preferences.edit {
                    remove("font_ascii")
                    remove("font_bitmap")
                    remove("scroll_ascii")
                    remove("scroll_bitmap")
                    remove(THIN_TEXT)
                }
                seekFontSizeAscii.progress = LATIN_DEFAULT
                seekFontSizeBitmap.progress = MIXED_DEFAULT
                seekScrollSpeedAscii.progress = 24
                seekScrollSpeedBitmap.progress = 30
                thinText.isChecked = true
                refreshPreview()
                Toast.makeText(this@SettingsActivity, R.string.display_reset, Toast.LENGTH_SHORT).show()
            }
            thinText.isChecked = preferences.getBoolean(THIN_TEXT, true)
            thinText.setOnCheckedChangeListener { _, checked ->
                preferences.edit { putBoolean(THIN_TEXT, checked) }
                refreshPreview()
            }
            toggleDimScreen.isChecked = preferences.getBoolean("dim_screen_during_session", true)
            toggleDimScreen.setOnCheckedChangeListener { _, checked ->
                preferences.edit { putBoolean("dim_screen_during_session", checked) }
            }
            slider(seekFontSizeAscii, valueFontSizeAscii, markerFontAscii, "font_ascii", LATIN_DEFAULT, true)
            slider(seekFontSizeBitmap, valueFontSizeBitmap, markerFontBitmap, "font_bitmap", MIXED_DEFAULT, true)
            slider(seekScrollSpeedAscii, valueScrollSpeedAscii, markerScrollAscii, "scroll_ascii", 24)
            slider(seekScrollSpeedBitmap, valueScrollSpeedBitmap, markerScrollBitmap, "scroll_bitmap", 30)
        }
        ui.settingsTabs.setOnCheckedChangeListener { _, id -> selectPage(id) }
        ui.settingsTabs.check(savedInstanceState?.getInt("settings_tab", R.id.setupTab) ?: R.id.setupTab)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("settings_tab", ui.settingsTabs.checkedRadioButtonId)
        super.onSaveInstanceState(outState)
    }

    private fun selectPage(id: Int) = with(ui) {
        undoRemoval?.dismiss()
        currentFocus?.clearFocus()
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        setupPage.isVisible = id == R.id.setupTab
        fieldsPage.isVisible = id == R.id.fieldsTab
        display.root.isVisible = id == R.id.displayTab
        if (!display.root.isVisible) stopLivePreview()
        settingsScroll.scrollTo(0, 0)
        refreshPreview()
    }

    private fun refreshPreview() = with(ui.display) {
        previewJob?.cancel()
        if (!root.isVisible) return@with
        val value = sampleText.text.toString().ifBlank { getString(R.string.sample_latin) }
        val size = matrixPreview.size
        previewJob = lifecycleScope.launch {
            delay(65)
            val line = withContext(Dispatchers.Default) { MatrixText(value, size, preferences) }
            matrixPreview.show(value, line)
            requests?.trySend(value)
        }
    }

    private fun startLivePreview() = with(ui.display) {
        val updates = Channel<String>(Channel.CONFLATED)
        requests = updates
        updates.trySend(sampleText.text.toString().ifBlank { getString(R.string.sample_latin) })
        showSample.setText(R.string.stop)
        showSample.setTextColor(getColor(R.color.due_learn))
        previewStatus.isVisible = true
        previewStatus.showStatus(R.string.starting)
        livePreview = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            try {
                GlyphController.matrixLock.withLock {
                    coroutineScope {
                        val glyph = GlyphController(applicationContext, this)
                        try {
                            glyph.connect()
                            for (text in updates) {
                                glyph.display(text)
                                previewStatus.showStatus(R.string.active_preview, true)
                            }
                        } finally {
                            withContext(NonCancellable) { glyph.close() }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (requests === updates) {
                    stopLivePreview()
                    previewStatus.isVisible = true
                    previewStatus.showStatus(R.string.glyph_failed)
                }
            }
        }
        livePreview?.start()
    }

    private fun stopLivePreview() = with(ui.display) {
        livePreview?.cancel()
        livePreview = null
        requests?.close()
        requests = null
        showSample.setText(R.string.send)
        showSample.setTextColor(getColor(R.color.white))
        previewStatus.isVisible = false
    }

    override fun onPause() {
        undoRemoval?.dismiss()
        stopLivePreview()
        super.onPause()
    }

    private fun slider(bar: SeekBar, label: TextView, marker: android.view.View, key: String, default: Int, font: Boolean = false) {
        bar.min = if (font) 6 else 10
        bar.max = if (font) minOf(18, ui.display.matrixPreview.size) else 60
        bar.progress = if (font) preferences.getFloat(key, default.toFloat()).toInt() else preferences.getInt(key, default)
        label.text = getString(R.string.numeric_value, bar.progress)
        marker.isVisible = bar.progress != default
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val ratio = (default - bar.min).toFloat() / (bar.max - bar.min)
            marker.x = bar.paddingStart + ratio * (bar.width - bar.paddingStart - bar.paddingEnd)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, value: Int, fromUser: Boolean) {
                marker.isVisible = value != default
                label.text = getString(R.string.numeric_value, value)
                if (fromUser) {
                    val sample = ui.display.sampleText
                    val latin = key.endsWith("_ascii")
                    if (latin != usesLatinSettings(sample.text.toString()) &&
                        sample.text.toString() in listOf("", getString(R.string.sample_latin), getString(R.string.sample_bitmap))) {
                        sample.setText(if (latin) R.string.sample_latin else R.string.sample_bitmap)
                    }
                    preferences.edit { if (font) putFloat(key, value.toFloat()) else putInt(key, value) }
                    refreshPreview()
                }
            }
            override fun onStartTrackingTouch(view: SeekBar) = Unit
            override fun onStopTrackingTouch(view: SeekBar) = Unit
        })
    }

    private fun bindFields(list: LinearLayout, input: EditText, add: Button, names: MutableList<String>, save: (List<String>) -> Unit) {
        input.styleFieldHint()
        input.setOnEditorActionListener { _, action, _ ->
            action == EditorInfo.IME_ACTION_DONE && add.performClick()
        }
        fun render() {
            list.removeAllViews()
            names.forEachIndexed { index, name ->
                val row = ItemFieldRowBinding.inflate(layoutInflater, list, true)
                row.fieldName.applyTypography()
                row.fieldName.text = name
                row.btnUp.contentDescription = getString(R.string.move_up_field, name)
                row.btnDown.contentDescription = getString(R.string.move_down_field, name)
                row.btnDelete.contentDescription = getString(R.string.delete_field, name)
                fun move(to: Int) {
                    if (to !in names.indices) return
                    Collections.swap(names, index, to)
                    save(names)
                    render()
                }
                row.btnUp.isEnabled = index > 0
                row.btnDown.isEnabled = index < names.lastIndex
                row.btnUp.alpha = if (row.btnUp.isEnabled) 1f else .24f
                row.btnDown.alpha = if (row.btnDown.isEnabled) 1f else .24f
                row.btnUp.setOnClickListener { move(index - 1) }
                row.btnDown.setOnClickListener { move(index + 1) }
                row.btnDelete.setOnClickListener {
                    names.removeAt(index)
                    save(names)
                    render()
                    undoRemoval = Snackbar.make(ui.root, getString(R.string.field_removed, name), Snackbar.LENGTH_LONG)
                        .setAction(R.string.undo) {
                            if (names.none { it.equals(name, true) }) {
                                names.add(index.coerceAtMost(names.size), name)
                                save(names)
                                render()
                            }
                        }.also { bar ->
                            bar.view.applyTypography()
                            bar.show()
                        }
                }
            }
        }
        add.setOnClickListener {
            val name = input.text.toString().trim()
            if (name.isEmpty() || name.length > 256 || name.any { it.isISOControl() }) {
                input.error = getString(R.string.invalid_field)
            } else if (names.any { it.equals(name, true) }) {
                input.error = getString(R.string.duplicate_field)
            } else {
                names.add(name)
                input.text.clear()
                save(names)
                render()
            }
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        checkFolder()
        checkAnki()
    }

    private fun TextView.showStatus(message: Int, ready: Boolean = false) {
        setText(message)
        val color = when {
            ready -> R.color.success_green
            message == R.string.checking_access || message == R.string.starting -> R.color.caption_gray
            else -> R.color.due_learn
        }
        setTextColor(getColor(color))
        compoundDrawableTintList = ColorStateList.valueOf(getColor(color))
    }

    private fun checkFolder() {
        if (!ui.btnPickMediaFolder.isEnabled) return
        folderProbe?.cancel()
        val tree = media.getMediaTreeUri()
        ui.btnPickMediaFolder.setText(R.string.folder)
        ui.folderGuide.isVisible = true
        if (tree == null) {
            ui.safStatus.showStatus(R.string.folder_off)
            return
        }
        ui.safStatus.showStatus(R.string.checking_access)
        folderProbe = lifecycleScope.launch {
            val readable = withContext(Dispatchers.IO) { media.canRead(tree) }
            ui.folderGuide.isVisible = !readable
            ui.btnPickMediaFolder.setText(if (readable) R.string.folder_change else R.string.folder)
            ui.safStatus.showStatus(if (readable) R.string.folder_on else R.string.folder_error, readable)
        }
    }

    private fun checkAnki() {
        probe?.cancel()
        ui.ankiApiStatus.showStatus(R.string.checking_access)
        probe = lifecycleScope.launch {
            val access = AnkiAccessManager(this@SettingsActivity)
            ui.btnGrantAnkiApi.isVisible = access.packageName != null
            ui.btnGrantAnkiApi.setText(if (access.granted) R.string.open_anki else R.string.connect)
            val message = when {
                access.packageName == null -> R.string.anki_missing
                !access.granted -> R.string.anki_unconfigured
                else -> try {
                    AnkiRepository(this@SettingsActivity).listDecks()
                    R.string.connected
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    R.string.anki_failed
                }
            }
            ui.ankiApiStatus.showStatus(message, message == R.string.connected)
        }
    }
}
