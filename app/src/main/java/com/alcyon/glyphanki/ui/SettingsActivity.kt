package com.alcyon.glyphanki.ui

import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.alcyon.glyphanki.BuildConfig
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.anki.AnkiAccessManager
import com.alcyon.glyphanki.anki.AnkiRepository
import com.alcyon.glyphanki.databinding.ActivitySettingsBinding
import com.alcyon.glyphanki.databinding.ItemFieldRowBinding
import com.alcyon.glyphanki.glyph.LATIN_DEFAULT
import com.alcyon.glyphanki.glyph.MIXED_DEFAULT
import com.alcyon.glyphanki.glyph.MatrixText
import com.alcyon.glyphanki.glyph.THIN_TEXT
import com.alcyon.glyphanki.prefs.FieldPreferences
import com.alcyon.glyphanki.prefs.HIDE_OVERLAYS
import com.alcyon.glyphanki.prefs.MediaPreferences
import java.util.Collections
import kotlinx.coroutines.*

class SettingsActivity : ComponentActivity() {
    private lateinit var ui: ActivitySettingsBinding
    private val media by lazy { MediaPreferences(this) }
    private val preferences by lazy { getSharedPreferences("display_prefs", MODE_PRIVATE) }
    private var previewJob: Job? = null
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
            toggleAudio.setOnCheckedChangeListener { _, checked ->
                media.setAudioEnabled(checked)
                audioSection.isVisible = checked
            }
            btnPickMediaFolder.setOnClickListener {
                runCatching { picker.launch(media.getMediaTreeUri()) }.onFailure {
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
            sampleText.setText(R.string.sample_latin)
            sampleText.doAfterTextChanged { refreshPreview() }
            sampleLatin.setOnClickListener { sampleText.setText(R.string.sample_latin) }
            sampleBitmap.setOnClickListener { sampleText.setText(R.string.sample_bitmap) }
            togglePreview.setOnClickListener { setPreviewOpen(!previewPanel.isVisible) }
            setPreviewOpen(savedInstanceState?.getBoolean("preview_open") == true)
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
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("preview_open", ui.display.previewPanel.isVisible)
        super.onSaveInstanceState(outState)
    }

    private fun setPreviewOpen(open: Boolean) = with(ui.display) {
        previewPanel.isVisible = open
        togglePreview.setText(if (open) R.string.hide_preview else R.string.preview)
        refreshPreview()
    }

    private fun refreshPreview() = with(ui.display) {
        previewJob?.cancel()
        if (!previewPanel.isVisible) return@with
        val value = sampleText.text.toString().ifBlank { getString(R.string.sample_latin) }
        val size = matrixPreview.size
        previewJob = lifecycleScope.launch {
            delay(65)
            val line = withContext(Dispatchers.Default) { MatrixText(value, size, preferences) }
            matrixPreview.show(value, line)
        }
    }

    private fun slider(bar: SeekBar, label: TextView, marker: android.view.View, key: String, default: Int, font: Boolean = false) {
        bar.min = if (font) 6 else 10
        bar.max = if (font) 18 else 60
        bar.progress = if (font) preferences.getFloat(key, default.toFloat()).toInt() else preferences.getInt(key, default)
        label.text = getString(R.string.numeric_value, bar.progress)
        bar.post {
            val ratio = (default - bar.min).toFloat() / (bar.max - bar.min)
            marker.x = bar.paddingStart + ratio * (bar.width - bar.paddingStart - bar.paddingEnd)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, value: Int, fromUser: Boolean) {
                label.text = getString(R.string.numeric_value, value)
                if (fromUser) {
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
                row.btnUp.setOnClickListener { move(index - 1) }
                row.btnDown.setOnClickListener { move(index + 1) }
                row.btnDelete.setOnClickListener {
                    names.removeAt(index)
                    save(names)
                    render()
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
            message == R.string.checking_access -> R.color.caption_gray
            else -> R.color.nothing_red
        }
        setTextColor(getColor(color))
    }

    private fun checkFolder() {
        if (!ui.btnPickMediaFolder.isEnabled) return
        folderProbe?.cancel()
        val tree = media.getMediaTreeUri()
        if (tree == null) {
            ui.safStatus.showStatus(R.string.folder_off)
            return
        }
        ui.safStatus.showStatus(R.string.checking_access)
        folderProbe = lifecycleScope.launch {
            val readable = withContext(Dispatchers.IO) { media.canRead(tree) }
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
