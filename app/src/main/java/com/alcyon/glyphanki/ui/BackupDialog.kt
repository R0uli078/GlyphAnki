package com.alcyon.glyphanki.ui

import android.app.AlertDialog
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.alcyon.glyphanki.R
import com.alcyon.glyphanki.prefs.SettingsBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BackupDialog(private val activity: ComponentActivity, private val restored: () -> Unit) {
    private var dialog: AlertDialog? = null

    init {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                dialog?.dismiss()
            }
        })
    }

    private val save = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) transfer(R.string.export_failed, {
            val data = SettingsBackup.export(activity)
            checkNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
        }) { toast(R.string.exported) }
    }

    private val load = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer(R.string.import_failed, { read(uri) }) { settings ->
            showDialog(AlertDialog.Builder(activity)
                .setTitle(R.string.restore_title)
                .setMessage(R.string.replace_settings)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.restore) { _, _ ->
                    settings.restore(activity)
                    toast(R.string.restored)
                    restored()
                })
        }
    }

    private fun read(uri: Uri) = checkNotNull(activity.contentResolver.openInputStream(uri)).use(SettingsBackup::read)

    private fun <T> transfer(error: Int, action: () -> T, done: (T) -> Unit) {
        activity.lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toast(error)
                return@launch
            }
            if (!activity.isFinishing && !activity.isDestroyed) done(result)
        }
    }

    private fun toast(message: Int) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private fun showDialog(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = builder.show().also { it.window?.decorView?.applyTypography() }
    }

    fun chooseBackup() {
        runCatching { load.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            .onFailure { toast(R.string.import_failed) }
    }

    fun open() {
        showDialog(AlertDialog.Builder(activity)
            .setTitle(R.string.backup_title)
            .setMessage(R.string.backup_explanation)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.restore) { _, _ -> chooseBackup() }
            .setPositiveButton(R.string.export_file) { _, _ ->
                runCatching { save.launch("GlyphAnki-settings.json") }.onFailure { toast(R.string.export_failed) }
            })
    }
}
