package dev.odinportal.lumen.home

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import dev.odinportal.lumen.core.library.SafLocation
import dev.odinportal.lumen.core.saves.SaveEncryption
import dev.odinportal.lumen.core.saves.SaveFileArchive
import dev.odinportal.lumen.core.saves.SavedFile
import java.io.IOException
import java.util.UUID

/** Manual transfers create new documents only; they never replace the selected save or an existing backup. */
internal class ManualSaveFiles(private val resolver: ContentResolver) {
    fun readSave(uri: Uri): SavedFile {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: throw IOException("Couldn't read the save file name")
        val first = read(uri, SaveFileArchive.MAX_FILE_BYTES)
        val second = read(uri, SaveFileArchive.MAX_FILE_BYTES)
        if (!first.contentEquals(second)) throw IOException("The save changed while it was being read")
        return SavedFile(name, first)
    }

    fun readBackup(uri: Uri): ByteArray = read(uri, SaveEncryption.MAX_ARCHIVE_BYTES + ENVELOPE_OVERHEAD)

    fun writeNew(tree: Uri, source: Uri?, bytes: ByteArray, suffix: String): String {
        val treeUri = SafLocation.grantUri(tree)
        val parentId = SafLocation.documentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val existing = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null)
            ?.use { cursor -> buildSet<String> { while (cursor.moveToNext()) add(cursor.getString(0)) } }
            ?: throw IOException("Couldn't check the destination folder")
        val name = "Lumen-${UUID.randomUUID()}-${suffix.takeLast(170)}"
        val created = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
            ?: throw IOException("Couldn't create the file")
        val id = DocumentsContract.getDocumentId(created)
        val sameSource = if (source != null && created.authority == source.authority) {
            val sourceId = try {
                DocumentsContract.getDocumentId(source)
            } catch (e: IllegalArgumentException) {
                throw IOException("Couldn't verify the source file", e)
            }
            sourceId == id
        } else {
            false
        }
        if (id in existing || sameSource) throw IOException("The provider didn't create a new file")
        val actualName = resolver.query(created, arrayOf(OpenableColumns.DISPLAY_NAME), null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: throw IOException("Couldn't read the new file name")
        val output = resolver.openOutputStream(created, "w") ?: throw IOException("Couldn't open the new file")
        output.use { it.write(bytes) }
        if (!read(created, bytes.size).contentEquals(bytes)) throw IOException("The new file couldn't be verified")
        return actualName
    }

    private fun read(uri: Uri, maxBytes: Int): ByteArray {
        val stream = resolver.openInputStream(uri) ?: throw IOException("Couldn't open the file")
        return stream.use {
            val bytes = it.readNBytes(maxBytes + 1)
            if (bytes.size > maxBytes) throw IOException("The file is too large")
            bytes
        }
    }

    private companion object {
        const val ENVELOPE_OVERHEAD = 64
    }
}
