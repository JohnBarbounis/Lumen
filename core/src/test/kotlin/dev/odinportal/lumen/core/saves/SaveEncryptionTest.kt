package dev.odinportal.lumen.core.saves

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.GeneralSecurityException

class SaveEncryptionTest {
    private val passphrase = "a portable passphrase".toCharArray()

    @Test
    fun encryptsAndAuthenticatesOnAnotherCall() {
        val archive = byteArrayOf(0, 1, 2, -1, 10)
        val encrypted = SaveEncryption.encrypt(archive, passphrase)
        assertArrayEquals(archive, SaveEncryption.decrypt(encrypted, passphrase))
    }

    @Test
    fun usesFreshSaltAndNonceForEveryBackup() {
        val archive = "save".toByteArray()
        val first = SaveEncryption.encrypt(archive, passphrase)
        val second = SaveEncryption.encrypt(archive, passphrase)
        assertFalse(first.contentEquals(second))
        assertArrayEquals(archive, SaveEncryption.decrypt(second, passphrase))
    }

    @Test
    fun rejectsWrongPassphraseAndTamperedData() {
        val encrypted = SaveEncryption.encrypt("save".toByteArray(), passphrase)
        assertThrows(GeneralSecurityException::class.java) {
            SaveEncryption.decrypt(encrypted, "wrong passphrase".toCharArray())
        }
        for (index in listOf(0, 5, 21, encrypted.lastIndex)) {
            val tampered = encrypted.copyOf()
            tampered[index] = (tampered[index].toInt() xor 1).toByte()
            assertThrows(GeneralSecurityException::class.java) { SaveEncryption.decrypt(tampered, passphrase) }
        }
    }

    @Test
    fun rejectsTruncatedAndInvalidEnvelopes() {
        val encrypted = SaveEncryption.encrypt(byteArrayOf(), passphrase)
        assertArrayEquals(byteArrayOf(), SaveEncryption.decrypt(encrypted, passphrase))
        assertThrows(GeneralSecurityException::class.java) { SaveEncryption.decrypt(encrypted.dropLast(1).toByteArray(), passphrase) }
        assertThrows(GeneralSecurityException::class.java) { SaveEncryption.decrypt(byteArrayOf(), passphrase) }
    }

    @Test
    fun rejectsEmptyPassphrasesAndOversizedArchives() {
        assertThrows(IllegalArgumentException::class.java) { SaveEncryption.encrypt(byteArrayOf(), charArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) {
            SaveEncryption.encrypt(ByteArray(SaveEncryption.MAX_ARCHIVE_BYTES + 1), passphrase)
        }
        assertThrows(IllegalArgumentException::class.java) { SaveEncryption.decrypt(byteArrayOf(), charArrayOf()) }
        assertThrows(GeneralSecurityException::class.java) {
            SaveEncryption.decrypt(ByteArray(SaveEncryption.MAX_ARCHIVE_BYTES + 50), passphrase)
        }
    }
}
