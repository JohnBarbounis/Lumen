package dev.odinportal.lumen.core.saves

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException

class SaveFileArchiveTest {
    @Test
    fun preservesFileNameAndBytes() {
        val file = SavedFile("save 1.srm", byteArrayOf(0, -1, 42))
        val restored = SaveFileArchive.decode(SaveFileArchive.encode(file))
        assertEquals(file.name, restored.name)
        assertArrayEquals(file.contents, restored.contents)
    }

    @Test
    fun rejectsNamesThatCouldEscapeTheRecoveryFolder() {
        listOf("", ".", "..", "../save", "folder\\save", "bad\u0000name").forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { SaveFileArchive.encode(SavedFile(name, byteArrayOf())) }
        }
        val malformed = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use {
                it.writeInt(0x4c534631)
                it.writeUTF("../save")
                it.writeInt(0)
            }
        }.toByteArray()
        assertThrows(IOException::class.java) { SaveFileArchive.decode(malformed) }
    }

    @Test
    fun rejectsTruncatedAndTrailingBytes() {
        val encoded = SaveFileArchive.encode(SavedFile("save", byteArrayOf(1, 2)))
        assertThrows(IOException::class.java) { SaveFileArchive.decode(encoded.dropLast(1).toByteArray()) }
        assertThrows(IOException::class.java) { SaveFileArchive.decode(encoded + byteArrayOf(3)) }
    }

    @Test
    fun rejectsOversizedFiles() {
        assertThrows(IllegalArgumentException::class.java) {
            SaveFileArchive.encode(SavedFile("save", ByteArray(SaveFileArchive.MAX_FILE_BYTES + 1)))
        }
    }
}
