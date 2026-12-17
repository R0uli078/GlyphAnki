package com.alcyon.glyphanki

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.alcyon.glyphanki.audio.MediaDirectory
import com.alcyon.glyphanki.prefs.MediaPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class MediaDirectoryTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val reads = mutableListOf<String>()
    private val storage = "com.android.externalstorage.documents"
    private var loading = false
    private val provider = object : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = Document.MIME_TYPE_DIR
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Unexpected insert")
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = error("Unexpected delete")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int =
            error("Unexpected write")

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                           args: Array<out String>?, order: String?) = MatrixCursor(projection!!).apply {
            val id = DocumentsContract.getDocumentId(uri)
            reads.add(id)
            if (uri.authority == storage) {
                check(uri.lastPathSegment != "children")
                when (id) {
                    "primary:custom/collection.media" -> throw IllegalArgumentException("Child not found")
                    "primary:Anki/collection.media" -> addRow(arrayOf(Document.MIME_TYPE_DIR))
                    "primary:Anki/collection.media/A 猫.mp3", "primary:custom/猫.mp3",
                    "primary:custom/A B.mp3", "primary:custom/A%20B.mp3" -> addRow(arrayOf("audio/mpeg"))
                }
            } else {
                when (id) {
                    "large" -> repeat(700) { addRow(arrayOf("id-$it", "$it.mp3", "audio/mpeg")) }
                    "root" -> {
                        addRow(arrayOf("wrong", "猫.mp3", "audio/mpeg"))
                        if (loading) setExtras(Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) })
                        else addRow(arrayOf("nested", "collection.media", Document.MIME_TYPE_DIR))
                    }
                    "nested" -> {
                        addRow(arrayOf("correct", "猫.mp3", "audio/mpeg"))
                        addRow(arrayOf("another", "犬.mp3", "audio/mpeg"))
                    }
                }
            }
        }
    }

    private fun directory(authority: String, root: String): MediaDirectory {
        ShadowContentResolver.registerProviderInternal(authority, provider)
        return MediaDirectory(app.contentResolver, DocumentsContract.buildTreeDocumentUri(authority, root))
    }

    @Test fun resolvesEncodedNameAndReplaysWithoutEnumeratingTheLocalFolder() {
        val media = directory(storage, "primary:Anki")
        val found = media.find("A%20猫.mp3")
        assertEquals("primary:Anki/collection.media/A 猫.mp3", DocumentsContract.getDocumentId(found!!))
        val before = reads.size
        assertEquals(found, media.find("A%20猫.mp3"))
        assertEquals(before, reads.size)
        assertNull(media.find("../outside.mp3"))
        assertNull(media.find("sub\\path.ogg"))
        assertEquals(before, reads.size)
    }

    @Test fun arbitraryFolderAndMissingFileAreSupported() {
        val media = directory(storage, "primary:custom")
        assertNotNull(media.find("猫.mp3"))
        assertNull(media.find("absent.mp3"))
        assertEquals(1, reads.count { it.endsWith("/collection.media") })
    }

    @Test fun cachedDecodedNameCannotOverrideALiteralFilename() {
        val media = directory(storage, "primary:custom")
        val plain = media.find("A B.mp3")
        val literal = media.find("A%20B.mp3")
        assertNotNull(plain)
        assertEquals("primary:custom/A%20B.mp3", DocumentsContract.getDocumentId(literal!!))
        assertNotEquals(plain, literal)
    }

    @Test fun replayOfAnEarlyMatchDoesNotRescanLargeCollections() {
        val media = directory("test.documents", "large")
        val first = media.find("0.mp3")
        assertEquals("id-0", DocumentsContract.getDocumentId(first!!))
        assertEquals(first, media.find("0.mp3"))
        assertEquals(listOf("large"), reads)
    }

    @Test fun interruptedDiscoveryNeverCachesFilesFromTheParent() {
        val media = directory("test.documents", "root")
        var rows = 0
        assertNull(media.find("猫.mp3") { ++rows < 2 })
        assertEquals(2, rows)
        loading = true
        assertNull(media.find("猫.mp3"))
        loading = false
        assertEquals("correct", DocumentsContract.getDocumentId(media.find("猫.mp3")!!))
        assertEquals(listOf("root", "root", "root", "nested"), reads)
    }

    @Test fun opaqueDocumentIdsUseOneListingPerFolderAndPreferNestedCollection() {
        val media = directory("test.documents", "root")
        val found = media.find("猫.mp3")
        assertEquals("correct", DocumentsContract.getDocumentId(found!!))
        assertEquals(listOf("root", "nested"), reads)
        assertEquals(found, media.find("猫.mp3"))
        assertEquals(2, reads.size)
    }

    @Test fun unreadableReplacementKeepsThePreviousTree() {
        val old = DocumentsContract.buildTreeDocumentUri(storage, "primary:custom")
        app.getSharedPreferences("media_prefs", 0).edit().putString("media_tree_uri", old.toString()).apply()
        val media = MediaPreferences(app)
        assertFalse(media.selectFolder(DocumentsContract.buildTreeDocumentUri("unavailable.provider", "denied")))
        assertEquals(old, media.getMediaTreeUri())
    }
}
