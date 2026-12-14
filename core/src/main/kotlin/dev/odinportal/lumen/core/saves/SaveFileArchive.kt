package dev.odinportal.lumen.core.saves

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

data class SavedFile(val name: String, val contents: ByteArray)

/** A single file inside the authenticated envelope; the name is data, never a path. */
object SaveFileArchive {
    const val MAX_FILE_BYTES = SaveEncryption.MAX_ARCHIVE_BYTES - 1024
    private const val MAGIC = 0x4c534631

    fun encode(file: SavedFile): ByteArray {
        require(validName(file.name)) { "Invalid save file name" }
        require(file.contents.size <= MAX_FILE_BYTES) { "Save file is too large" }
        return ByteArrayOutputStream().use { output ->
            DataOutputStream(output).use {
                it.writeInt(MAGIC)
                it.writeUTF(file.name)
                it.writeInt(file.contents.size)
                it.write(file.contents)
            }
            output.toByteArray()
        }
    }

    @Throws(IOException::class)
    fun decode(archive: ByteArray): SavedFile {
        if (archive.size > SaveEncryption.MAX_ARCHIVE_BYTES) throw IOException("Save archive is too large")
        val input = DataInputStream(ByteArrayInputStream(archive))
        if (input.readInt() != MAGIC) throw IOException("Invalid save archive")
        val name = input.readUTF()
        if (!validName(name)) throw IOException("Invalid save file name")
        val size = input.readInt()
        if (size < 0 || size > MAX_FILE_BYTES || size != input.available()) throw IOException("Invalid save file size")
        return SavedFile(name, ByteArray(size).also(input::readFully))
    }

    private fun validName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 255 && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.isISOControl() }
}
