package com.alcyon.glyphanki.audio

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.LruCache
import java.io.FileNotFoundException

/** Confined to the audio worker. Only resolve immediate children of the granted media folder. */
internal class MediaDirectory(private val resolver: ContentResolver, val tree: Uri) {
    private val root = DocumentsContract.getTreeDocumentId(tree)
    private val files = LruCache<String, Uri>(512)
    private val local = tree.authority == "com.android.externalstorage.documents"
    private val localFolder by lazy {
        if (root.substringAfterLast('/').substringAfterLast(':').equals(MEDIA, true)) root
        else childId(root, MEDIA).takeIf { typeOf(it) == Document.MIME_TYPE_DIR } ?: root
    }
    private var providerFolder: String? = null

    fun find(path: String): Uri? {
        val names = listOf(path, Uri.decode(path)).distinct().filter { name ->
            name.isNotBlank() && name != "." && name != ".." &&
                name.none { it == '/' || it == '\\' || it.isISOControl() }
        }
        if (names.isEmpty()) return null
        names.firstNotNullOfOrNull(files::get)?.let { return it }
        if (local) {
            // ExternalStorageProvider has path IDs. Never enumerate a local collection.
            for (name in names) {
                val id = childId(localFolder, name)
                val type = typeOf(id)
                if (type != null && type != Document.MIME_TYPE_DIR) {
                    return document(id).also { files.put(name, it) }
                }
            }
            return null
        }

        // Other providers have opaque IDs. Query names and IDs together, never once per file.
        val parent = providerFolder ?: root
        val scan = scan(parent, names)
        providerFolder = scan.mediaFolder ?: parent
        if (scan.mediaFolder == null) return scan.match
        files.evictAll()
        return scan(scan.mediaFolder, names).match
    }

    private data class Scan(val mediaFolder: String?, val match: Uri?)

    private fun scan(parent: String, names: List<String>): Scan {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val matches = mutableMapOf<String, Uri>()
        resolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val id = cursor.getString(0) ?: continue
                if (cursor.getString(2) == Document.MIME_TYPE_DIR) {
                    if (parent == root && name.equals(MEDIA, true)) return Scan(id, null)
                    continue
                }
                val uri = document(id)
                files.put(name, uri)
                if (name in names) matches[name] = uri
                if (parent != root && name == names.first()) break
            }
        }
        return Scan(null, names.firstNotNullOfOrNull(matches::get))
    }

    private fun document(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    private fun childId(id: String, name: String) = if (id.endsWith(':')) "$id$name" else "$id/$name"

    // A missing child can produce an empty cursor or an exception, depending on the provider.
    private fun typeOf(id: String): String? = try {
        resolver.query(document(id), arrayOf(Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: FileNotFoundException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object { const val MEDIA = "collection.media" }
}
