package dev.odinportal.lumen.core.metadata

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

class CredentialStoreTest {
    private val key = "0123456789abcdef0123456789ABCDEF"

    private class XorCipher : SecretCipher {
        var broken = false
        override fun encrypt(plaintext: ByteArray) = Sealed(byteArrayOf(7), plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray())
        override fun decrypt(sealed: Sealed): ByteArray {
            if (broken) throw GeneralSecurityException("key invalidated")
            return sealed.ciphertext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private class MemoryStorage : SealedStorage {
        val values = mutableMapOf<String, Sealed>()
        override suspend fun read(name: String) = values[name]
        override suspend fun write(name: String, sealed: Sealed?) {
            if (sealed == null) values.remove(name) else values[name] = sealed
        }
    }

    @Test
    fun keyRoundTripsAndIsNeverStoredInPlainText() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)

        store.setSteamGridDbKey("  $key ")

        assertEquals(key, store.steamGridDbKey())
        assertEquals(CredentialState.PRESENT, store.steamGridDbState())
        val stored = storage.values.values.single()
        assertFalse(String(stored.ciphertext, Charsets.UTF_8).contains(key))
        assertArrayEquals(byteArrayOf(7), stored.iv)
    }

    @Test
    fun invalidKeyIsRejectedAndNothingIsStored() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)

        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.setSteamGridDbKey("not-a-key") } }
        assertEquals(CredentialState.ABSENT, store.steamGridDbState())
        assertEquals(0, storage.values.size)
    }

    @Test
    fun nullOrBlankRemovesTheKey() = runBlocking {
        val store = CredentialStore(XorCipher(), MemoryStorage())
        store.setSteamGridDbKey(key)

        store.setSteamGridDbKey(null)

        assertNull(store.steamGridDbKey())
        assertEquals(CredentialState.ABSENT, store.steamGridDbState())
    }

    @Test
    fun undecryptableKeyNeedsReentryInsteadOfCrashing() = runBlocking {
        val cipher = XorCipher()
        val store = CredentialStore(cipher, MemoryStorage())
        store.setSteamGridDbKey(key)

        cipher.broken = true

        assertNull(store.steamGridDbKey())
        assertEquals(CredentialState.NEEDS_REENTRY, store.steamGridDbState())
    }

    @Test
    fun keyFormatMatchesSteamGridDb() {
        assertEquals(true, SteamGridDb.isValidKey(key))
        assertEquals(false, SteamGridDb.isValidKey(key.dropLast(1)))
        assertEquals(false, SteamGridDb.isValidKey(key.dropLast(1) + "g"))
        assertEquals(mapOf("Authorization" to "Bearer $key"), SteamGridDb.authHeaders(" $key"))
    }

    @Test
    fun artServerAddressIsNormalizedStoredSealedAndRemovable() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)

        store.setArtServerUrl(" https://Lumen-Art.me.workers.dev/ ")

        assertEquals("https://lumen-art.me.workers.dev", store.artServerUrl())
        assertFalse(String(storage.values.getValue("art_server").ciphertext).contains("workers.dev"))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.setArtServerUrl("http://lumen-art.me.workers.dev") } }
        assertEquals("a refused address leaves the old one", "https://lumen-art.me.workers.dev", store.artServerUrl())
        store.setArtServerUrl(null)
        assertNull(store.artServerUrl())
    }

    @Test
    fun steamWebApiKeyIsValidatedSealedAndRemovable() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)
        assertEquals(CredentialState.ABSENT, store.steamWebApiKeyState())

        store.setSteamWebApiKey(" $key\n")

        assertEquals(key, store.steamWebApiKey())
        assertEquals(CredentialState.PRESENT, store.steamWebApiKeyState())
        assertFalse(String(storage.values.getValue("steam.webapi").ciphertext, Charsets.UTF_8).contains(key))
        assertNull("separate from the SteamGridDB key", store.steamGridDbKey())

        val refused = assertThrows(IllegalArgumentException::class.java) { runBlocking { store.setSteamWebApiKey(key.dropLast(1) + "g") } }
        assertFalse("the message never echoes the key", refused.message!!.contains(key.dropLast(1)))
        assertEquals("a refused key leaves the old one", key, store.steamWebApiKey())

        store.setSteamWebApiKey(null)
        assertNull(store.steamWebApiKey())
        assertEquals(CredentialState.ABSENT, store.steamWebApiKeyState())
    }

    @Test
    fun undecryptableSteamWebApiKeyNeedsReentry() = runBlocking {
        val cipher = XorCipher()
        val store = CredentialStore(cipher, MemoryStorage())
        store.setSteamWebApiKey(key)

        cipher.broken = true

        assertNull(store.steamWebApiKey())
        assertEquals(CredentialState.NEEDS_REENTRY, store.steamWebApiKeyState())
    }

    @Test
    fun discordRefreshTokenIsEncryptedAndRemovable() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)
        val token = "discord-refresh-token"

        store.setDiscordRefreshToken(token)

        assertEquals(token, store.discordRefreshToken())
        assertFalse(String(storage.values.getValue("discord.refresh_token").ciphertext, Charsets.UTF_8).contains(token))
        store.setDiscordRefreshToken(null)
        assertNull(store.discordRefreshToken())
        assertTrue(storage.values.isEmpty())
    }

    @Test
    fun discordAccessAndRefreshTokensRoundTripTogether() = runBlocking {
        val storage = MemoryStorage()
        val store = CredentialStore(XorCipher(), storage)
        val tokens = DiscordAuthTokens(
            "discord-access-token",
            "discord-refresh-token",
            "openid sdk.social_layer",
        )

        store.setDiscordAuthTokens(tokens)

        assertEquals(tokens, store.discordAuthTokens())
        val ciphertext = String(storage.values.getValue("discord.refresh_token").ciphertext, Charsets.UTF_8)
        assertFalse(ciphertext.contains(tokens.accessToken!!))
        assertFalse(ciphertext.contains(tokens.refreshToken))
    }

    @Test
    fun discordRefreshTokensFromOlderVersionsStillRestore() = runBlocking {
        val store = CredentialStore(XorCipher(), MemoryStorage())
        store.setDiscordRefreshToken("legacy-refresh-token")

        assertEquals(DiscordAuthTokens(null, "legacy-refresh-token"), store.discordAuthTokens())
    }

    @Test
    fun undecryptableDiscordRefreshTokenNeedsSignInAgain() = runBlocking {
        val cipher = XorCipher()
        val store = CredentialStore(cipher, MemoryStorage())
        store.setDiscordRefreshToken("discord-refresh-token")

        cipher.broken = true

        assertNull(store.discordRefreshToken())
    }

    @Test
    fun steamWebApiKeyFormat() {
        assertTrue(SteamWebApiKeys.isValid(key))
        assertTrue(SteamWebApiKeys.isValid(" $key "))
        assertFalse(SteamWebApiKeys.isValid(key.dropLast(1)))
        assertFalse(SteamWebApiKeys.isValid(key + "0"))
        assertFalse(SteamWebApiKeys.isValid(key.dropLast(1) + "z"))
    }
}
