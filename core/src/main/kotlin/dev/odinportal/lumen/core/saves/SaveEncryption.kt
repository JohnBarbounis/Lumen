package dev.odinportal.lumen.core.saves

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable, authenticated envelope for a save archive. Decryption returns bytes only after authentication succeeds.
 * The caller owns the passphrase and should clear it when finished. Run on a background dispatcher.
 */
object SaveEncryption {
    const val MAX_ARCHIVE_BYTES = 16 * 1024 * 1024

    private val magic = byteArrayOf(0x4c, 0x55, 0x4d, 0x53, 0x01)
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val HEADER_BYTES = 5 + SALT_BYTES + NONCE_BYTES
    private const val ITERATIONS = 600_000
    private const val KEY_BITS = 256
    private val random = SecureRandom()

    fun encrypt(archive: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.isNotEmpty()) { "A passphrase is required" }
        require(archive.size <= MAX_ARCHIVE_BYTES) { "Save archive is too large" }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = magic + salt + nonce
        val cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, nonce)
        cipher.updateAAD(header)
        return header + cipher.doFinal(archive)
    }

    /** Throws [GeneralSecurityException] if the envelope is invalid or cannot be authenticated. */
    fun decrypt(envelope: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.isNotEmpty()) { "A passphrase is required" }
        if (envelope.size < HEADER_BYTES + TAG_BYTES ||
            envelope.size > HEADER_BYTES + MAX_ARCHIVE_BYTES + TAG_BYTES ||
            !envelope.copyOfRange(0, magic.size).contentEquals(magic)
        ) {
            throw GeneralSecurityException("Invalid save backup")
        }

        val header = envelope.copyOfRange(0, HEADER_BYTES)
        val salt = header.copyOfRange(magic.size, magic.size + SALT_BYTES)
        val nonce = header.copyOfRange(magic.size + SALT_BYTES, HEADER_BYTES)
        val cipher = cipher(Cipher.DECRYPT_MODE, passphrase, salt, nonce)
        cipher.updateAAD(header)
        return cipher.doFinal(envelope, HEADER_BYTES, envelope.size - HEADER_BYTES)
    }

    private fun cipher(mode: Int, passphrase: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, KEY_BITS)
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            }
        } finally {
            keyBytes.fill(0)
        }
    }
}
