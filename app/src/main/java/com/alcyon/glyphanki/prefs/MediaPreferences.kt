package com.alcyon.glyphanki.prefs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile

class MediaPreferences(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
    private val resolver = app.contentResolver

    fun getMediaTreeUri(): Uri? = prefs.getString("media_tree_uri", null)?.toUri()
    fun setAudioEnabled(enabled: Boolean) = prefs.edit { putBoolean("audio_enabled", enabled) }
    fun isAudioEnabled(): Boolean = prefs.getBoolean("audio_enabled", true)

    /** Run on an IO dispatcher. A failed replacement must leave the working folder intact. */
    fun selectFolder(tree: Uri): Boolean {
        val old = getMediaTreeUri()
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(tree, read)
        } catch (_: RuntimeException) {
            return false
        }
        if (!canRead(tree)) {
            if (tree != old) runCatching { resolver.releasePersistableUriPermission(tree, read) }
            return false
        }
        prefs.edit { putString("media_tree_uri", tree.toString()) }
        if (old != null && old != tree) runCatching { resolver.releasePersistableUriPermission(old, read) }
        return true
    }

    fun canRead(tree: Uri): Boolean = try {
        val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
        val folder = DocumentFile.fromTreeUri(app, tree)
        granted && folder != null && folder.isDirectory && folder.canRead()
    } catch (_: RuntimeException) {
        false
    }
}
