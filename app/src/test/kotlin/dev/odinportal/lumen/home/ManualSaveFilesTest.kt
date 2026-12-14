package dev.odinportal.lumen.home

import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import dev.odinportal.lumen.core.saves.SaveEncryption
import dev.odinportal.lumen.core.saves.SaveFileArchive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ManualSaveFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var provider: SaveDocumentsProvider
    private lateinit var files: ManualSaveFiles
    private val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
    private val source = DocumentsContract.buildDocumentUri(AUTHORITY, "source")

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        provider = SaveDocumentsProvider(folder.root)
        provider.attachInfo(context, ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = "android.permission.MANAGE_DOCUMENTS"
            writePermission = "android.permission.MANAGE_DOCUMENTS"
        })
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)
        files = ManualSaveFiles(context.contentResolver)
    }

    @Test
    fun writesAndVerifiesANewFileWithoutChangingTheSource() {
        val sourceBytes = byteArrayOf(1, 2, 3)
        provider.content.getValue("source").writeBytes(sourceBytes)
        val saved = files.readSave(source)
        assertEquals("game.srm", saved.name)
        assertArrayEquals(sourceBytes, saved.contents)

        val name = files.writeNew(tree, source, byteArrayOf(4, 5), "save.lumensave")
        assertEquals(name, provider.createdName)
        assertArrayEquals(byteArrayOf(4, 5), provider.content.getValue("created").readBytes())
        assertArrayEquals(sourceBytes, provider.content.getValue("source").readBytes())
    }

    @Test
    fun refusesAProviderThatReturnsAnExistingFile() {
        val original = byteArrayOf(1, 2, 3)
        provider.content.getValue("source").writeBytes(original)
        provider.returnExisting = true

        assertThrows(IOException::class.java) { files.writeNew(tree, source, byteArrayOf(9), "save.lumensave") }
        assertArrayEquals(original, provider.content.getValue("source").readBytes())
    }

    @Test
    fun encryptedBackupCanBeRecoveredToANewFile() {
        val original = byteArrayOf(2, 4, 6)
        provider.content.getValue("source").writeBytes(original)
        val passphrase = "portable passphrase".toCharArray()
        val encrypted = SaveEncryption.encrypt(SaveFileArchive.encode(files.readSave(source)), passphrase)
        files.writeNew(tree, source, encrypted, "save.lumensave")

        val backupUri = DocumentsContract.buildDocumentUri(AUTHORITY, "created")
        val restored = SaveFileArchive.decode(SaveEncryption.decrypt(files.readBackup(backupUri), passphrase))
        files.writeNew(tree, backupUri, restored.contents, restored.name)
        assertArrayEquals(original, provider.content.getValue("created2").readBytes())
        assertArrayEquals(original, provider.content.getValue("source").readBytes())
        assertArrayEquals(encrypted, provider.content.getValue("created").readBytes())
    }

    @Test
    fun refusesToBackUpAFileThatChangesDuringReading() {
        provider.changeOnSecondRead = true
        assertThrows(IOException::class.java) { files.readSave(source) }
    }

    private companion object {
        const val AUTHORITY = "dev.odinportal.lumen.test.saves"
    }
}

private class SaveDocumentsProvider(private val root: File) : DocumentsProvider() {
    val content = mutableMapOf("source" to File(root, "source").apply { writeBytes(byteArrayOf()) })
    var returnExisting = false
    var changeOnSecondRead = false
    private var sourceReads = 0
    private var createdCount = 0
    var createdName: String? = null

    override fun onCreate() = true

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        parentDocumentId == "root" && documentId in content

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: emptyArray())

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val columns = projection ?: arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        return MatrixCursor(columns).apply {
            addRow(columns.map {
                when (it) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> documentId
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME -> if (documentId == "source") "game.srm" else createdName
                    DocumentsContract.Document.COLUMN_MIME_TYPE -> "application/octet-stream"
                    else -> null
                }
            })
        }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection ?: arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        return MatrixCursor(columns).apply {
            content.keys.forEach { id ->
                addRow(columns.map { if (it == DocumentsContract.Document.COLUMN_DOCUMENT_ID) id else null })
            }
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        if (returnExisting) return "source"
        createdName = displayName
        createdCount++
        val id = if (createdCount == 1) "created" else "created$createdCount"
        content[id] = File(root, id).apply { createNewFile() }
        return id
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (documentId == "source" && mode == "r" && ++sourceReads == 2 && changeOnSecondRead) {
            content.getValue(documentId).writeBytes(byteArrayOf(1))
        }
        return ParcelFileDescriptor.open(content.getValue(documentId), ParcelFileDescriptor.parseMode(mode))
    }
}
