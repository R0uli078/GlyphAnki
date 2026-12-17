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
    private var files = LruCache<String, String>(512)
    private val local = tree.authority == "com.android.externalstorage.documents"
    private val localFolder by lazy {
        if (root.substringAfterLast('/').substringAfterLast(':').equals(MEDIA, true)) root
        else childId(root, MEDIA).takeIf { typeOf(it) == Document.MIME_TYPE_DIR } ?: root
    }
    private var providerFolder: String? = null

    fun find(path: String, isCurrent: () -> Boolean = { true }): Uri? {
        val names = listOf(path, Uri.decode(path)).distinct().filter { name ->
            name.isNotBlank() && name != "." && name != ".." &&
                name.none { it == '/' || it == '\\' || it.isISOControl() }
        }
        if (names.isEmpty()) return null
        files[path]?.let { return document(it) }
        val match = if (local) {
            // ExternalStorageProvider has path IDs. Never enumerate a local collection.
            names.firstNotNullOfOrNull { name ->
                if (!isCurrent()) return null
                val id = childId(localFolder, name)
                val type = typeOf(id)
                id.takeIf { type != null && type != Document.MIME_TYPE_DIR }
            }
        } else findProviderId(names, isCurrent)
        if (match == null) return null
        // Keep the requested clip hot even if a large listing evicted its early rows.
        // An encoded name may be a literal filename, so cache its own resolution.
        files.put(path, match)
        return document(match)
    }

    private fun findProviderId(names: List<String>, isCurrent: () -> Boolean): String? {
        val parent = providerFolder ?: root
        val scan = scan(parent, names, isCurrent) ?: return null
        providerFolder = scan.mediaFolder ?: parent
        if (scan.mediaFolder == null) return scan.match
        return scan(scan.mediaFolder, names, isCurrent)?.match
    }

    private data class Scan(val mediaFolder: String?, val match: String?)

    private fun scan(parent: String, names: List<String>, isCurrent: () -> Boolean): Scan? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        // Don't expose root files if discovery is interrupted before collection.media.
        val discovering = providerFolder == null
        val index = if (discovering) LruCache<String, String>(files.maxSize()) else files
        val matches = mutableMapOf<String, String>()
        val listing = resolver.query(children, columns, null, null, null) ?: return null
        listing.use { cursor ->
            while (cursor.moveToNext()) {
                if (!isCurrent()) return null
                val name = cursor.getString(1) ?: continue
                val id = cursor.getString(0) ?: continue
                if (cursor.getString(2) == Document.MIME_TYPE_DIR) {
                    if (discovering && name.equals(MEDIA, true)) return Scan(id, null)
                    continue
                }
                index.put(name, id)
                if (name in names) matches[name] = id
                if (!discovering && name == names.first()) break
            }
            if (discovering && cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) return null
        }
        files = index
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
