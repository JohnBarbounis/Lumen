package dev.odinportal.lumen.core.metadata

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Sealed(val iv: ByteArray, val ciphertext: ByteArray)

/** Encrypts small secrets. The production implementation never lets the key leave the Android Keystore. */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray): Sealed

    /** Throws [GeneralSecurityException] when the key is gone or the data was tampered with. */
    fun decrypt(sealed: Sealed): ByteArray
}

/** AES-256-GCM with a non-exportable AndroidKeyStore key; StrongBox when the device has it, else the TEE. */
class AndroidKeystoreCipher(private val alias: String = DEFAULT_ALIAS) : SecretCipher {
    /**
     * Throws [GeneralSecurityException] when nothing can be sealed on this device. A key the Keystore refuses (invalidated, or
     * a StrongBox that fails in a way other than "unavailable") is replaced once; Keystore faults arrive as unchecked
     * exceptions on some firmware and must not take the app down.
     */
    override fun encrypt(plaintext: ByteArray): Sealed = try {
        seal(key(), plaintext)
    } catch (_: GeneralSecurityException) {
        // a key the Keystore refuses (invalidated): replaced once. Secrets sealed with it ask to be entered again.
        replaceKey()
        seal(key(), plaintext)
    } catch (e: RuntimeException) {
        throw GeneralSecurityException("The Keystore can't seal a secret: ${e.javaClass.simpleName}", e)
    }

    private fun replaceKey() {
        runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias) }
    }

    private fun seal(key: SecretKey, plaintext: ByteArray): Sealed {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Sealed(cipher.iv, cipher.doFinal(plaintext))
    }

    override fun decrypt(sealed: Sealed): ByteArray {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val key = keyStore.getKey(alias, null) as? SecretKey ?: throw GeneralSecurityException("Keystore key $alias is missing")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed.iv))
        return cipher.doFinal(sealed.ciphertext)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        return try {
            generate(strongBox = true)
        } catch (_: java.security.ProviderException) {
            // StrongBox unavailable (StrongBoxUnavailableException is one), or failing some other way: the TEE then
            generate(strongBox = false)
        }
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setIsStrongBoxBacked(strongBox)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val DEFAULT_ALIAS = "lumen.credentials.v1"
    }
}

/** Ciphertext persistence, separate from Room and from the settings file. */
interface SealedStorage {
    suspend fun read(name: String): Sealed?
    suspend fun write(name: String, sealed: Sealed?)
}

/** [storage] with every name under [prefix]: one profile's secrets beside the device's own. */
class PrefixedSealedStorage(private val storage: SealedStorage, private val prefix: String) : SealedStorage {
    override suspend fun read(name: String): Sealed? = storage.read(prefix + name)
    override suspend fun write(name: String, sealed: Sealed?) = storage.write(prefix + name, sealed)
}

private val Context.credentialStore: DataStore<Preferences> by preferencesDataStore(
    name = "credentials",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreSealedStorage(private val context: Context) : SealedStorage {
    private val store get() = context.applicationContext.credentialStore

    override suspend fun read(name: String): Sealed? {
        val prefs = store.data.first()
        val iv = prefs[stringPreferencesKey("$name.iv")] ?: return null
        val data = prefs[stringPreferencesKey("$name.data")] ?: return null
        return Sealed(Base64.decode(iv, Base64.NO_WRAP), Base64.decode(data, Base64.NO_WRAP))
    }

    override suspend fun write(name: String, sealed: Sealed?) {
        store.edit { prefs ->
            if (sealed == null) {
                prefs.remove(stringPreferencesKey("$name.iv"))
                prefs.remove(stringPreferencesKey("$name.data"))
            } else {
                prefs[stringPreferencesKey("$name.iv")] = Base64.encodeToString(sealed.iv, Base64.NO_WRAP)
                prefs[stringPreferencesKey("$name.data")] = Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP)
            }
        }
    }
}

enum class CredentialState { ABSENT, PRESENT, NEEDS_REENTRY }

data class DiscordAuthTokens(
    val accessToken: String?,
    val refreshToken: String,
    val scope: String = "",
)

/** What a RetroAchievements username and Web API key (retroachievements.org/settings) look like. */
object RetroAchievementsKeys {
    private val USERNAME = Regex("[A-Za-z0-9_.-]{2,32}")
    private val KEY = Regex("[A-Za-z0-9]{16,64}")

    fun isValidUsername(name: String): Boolean = USERNAME.matches(name.trim())

    fun isValidKey(key: String): Boolean = KEY.matches(key.trim())
}

/** What a Steam Web API key (steamcommunity.com/dev/apikey) looks like: 32 hexadecimal characters. */
object SteamWebApiKeys {
    private val KEY = Regex("[0-9A-Fa-f]{32}")

    fun isValid(key: String): Boolean = KEY.matches(key.trim())
}

/** User-supplied provider keys (ADR-0015). Keys are validated, encrypted at rest and never logged. */
class CredentialStore(private val cipher: SecretCipher, private val storage: SealedStorage) {
    suspend fun setSteamGridDbKey(key: String?) {
        if (key.isNullOrBlank()) {
            storage.write(STEAMGRIDDB, null)
            return
        }
        require(SteamGridDb.isValidKey(key)) { "A SteamGridDB API key is 32 hexadecimal characters" }
        storage.write(STEAMGRIDDB, cipher.encrypt(key.trim().toByteArray(Charsets.UTF_8)))
    }

    /** Null when no key is stored or it can no longer be decrypted (see [steamGridDbState]). */
    suspend fun steamGridDbKey(): String? {
        val sealed = storage.read(STEAMGRIDDB) ?: return null
        return try {
            String(cipher.decrypt(sealed), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun steamGridDbState(): CredentialState = when {
        storage.read(STEAMGRIDDB) == null -> CredentialState.ABSENT
        steamGridDbKey() == null -> CredentialState.NEEDS_REENTRY
        else -> CredentialState.PRESENT
    }

    /** The player's own Steam Web API key, or removed with null/blank. Throws [IllegalArgumentException] when malformed. */
    suspend fun setSteamWebApiKey(key: String?) {
        if (key.isNullOrBlank()) {
            storage.write(STEAM_WEB_API, null)
            return
        }
        require(SteamWebApiKeys.isValid(key)) { "A Steam Web API key is 32 hexadecimal characters" }
        storage.write(STEAM_WEB_API, cipher.encrypt(key.trim().toByteArray(Charsets.UTF_8)))
    }

    /** Null when no key is stored or it can no longer be decrypted (see [steamWebApiKeyState]). */
    suspend fun steamWebApiKey(): String? = open(STEAM_WEB_API)?.takeIf(SteamWebApiKeys::isValid)

    suspend fun steamWebApiKeyState(): CredentialState = when {
        storage.read(STEAM_WEB_API) == null -> CredentialState.ABSENT
        steamWebApiKey() == null -> CredentialState.NEEDS_REENTRY
        else -> CredentialState.PRESENT
    }

    /**
     * The artwork server address ([ArtServer]), normalized, or removed with null/blank. Kept like a key: whoever has the
     * address spends its SteamGridDB quota. Throws [IllegalArgumentException] when it isn't an https address.
     */
    suspend fun setArtServerUrl(url: String?) {
        if (url.isNullOrBlank()) {
            storage.write(ART_SERVER, null)
            return
        }
        val normalized = requireNotNull(ArtServer.normalize(url)) { "Use an https:// address." }
        storage.write(ART_SERVER, cipher.encrypt(normalized.toByteArray(Charsets.UTF_8)))
    }

    /** Null when none is stored or it can no longer be decrypted. */
    suspend fun artServerUrl(): String? {
        val sealed = storage.read(ART_SERVER) ?: return null
        return try {
            ArtServer.normalize(String(cipher.decrypt(sealed), Charsets.UTF_8))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * The RetroAchievements username and Web API key, or both removed with nulls. Throws [IllegalArgumentException] when
     * either is malformed. The username alone (from a restored backup) may be stored with a null key.
     */
    suspend fun setRetroAchievements(username: String?, key: String?) {
        val user = username?.trim().orEmpty()
        val apiKey = key?.trim().orEmpty()
        if (user.isNotEmpty()) require(RetroAchievementsKeys.isValidUsername(user)) { "That isn't a RetroAchievements username." }
        if (apiKey.isNotEmpty()) require(RetroAchievementsKeys.isValidKey(apiKey)) { "A Web API key is letters and digits only." }
        storage.write(RA_USER, if (user.isEmpty()) null else cipher.encrypt(user.toByteArray(Charsets.UTF_8)))
        storage.write(RA_KEY, if (apiKey.isEmpty() || user.isEmpty()) null else cipher.encrypt(apiKey.toByteArray(Charsets.UTF_8)))
    }

    /** Null when none is stored or it can no longer be decrypted. */
    suspend fun retroAchievementsUser(): String? = open(RA_USER)

    /** Null when none is stored or it can no longer be decrypted (see [retroAchievementsState]). */
    suspend fun retroAchievementsKey(): String? = open(RA_KEY)

    suspend fun retroAchievementsState(): CredentialState = when {
        storage.read(RA_KEY) == null -> CredentialState.ABSENT
        retroAchievementsKey() == null || retroAchievementsUser() == null -> CredentialState.NEEDS_REENTRY
        else -> CredentialState.PRESENT
    }

    /** Discord's OAuth tokens, encrypted together and deliberately excluded from settings backups. */
    suspend fun setDiscordAuthTokens(tokens: DiscordAuthTokens?) {
        val refresh = tokens?.refreshToken?.trim().orEmpty()
        if (refresh.isEmpty()) {
            storage.write(DISCORD_REFRESH_TOKEN, null)
            return
        }
        val access = tokens?.accessToken?.trim().orEmpty()
        val encoded = "$DISCORD_TOKEN_VERSION\n$access\n$refresh\n${tokens?.scope.orEmpty()}"
        storage.write(DISCORD_REFRESH_TOKEN, cipher.encrypt(encoded.toByteArray(Charsets.UTF_8)))
    }

    /** Reads current tokens and supports the refresh-token-only value stored by older Lumen versions. */
    suspend fun discordAuthTokens(): DiscordAuthTokens? {
        val stored = open(DISCORD_REFRESH_TOKEN)?.takeIf(String::isNotBlank) ?: return null
        if (!stored.startsWith("$DISCORD_TOKEN_VERSION\n")) {
            return DiscordAuthTokens(accessToken = null, refreshToken = stored)
        }
        val parts = stored.split('\n', limit = 4)
        if (parts.size < 3 || parts[2].isBlank()) return null
        return DiscordAuthTokens(
            accessToken = parts[1].takeIf(String::isNotBlank),
            refreshToken = parts[2],
            scope = parts.getOrElse(3) { "" },
        )
    }

    /** Backward-compatible access to the refresh token. */
    suspend fun setDiscordRefreshToken(token: String?) {
        if (token.isNullOrBlank()) {
            setDiscordAuthTokens(null)
            return
        }
        val existing = discordAuthTokens()
        setDiscordAuthTokens(DiscordAuthTokens(existing?.accessToken, token, existing?.scope.orEmpty()))
    }

    /** Null when no Discord token is stored or the Keystore can no longer decrypt it. */
    suspend fun discordRefreshToken(): String? = discordAuthTokens()?.refreshToken

    private suspend fun open(name: String): String? {
        val sealed = storage.read(name) ?: return null
        return try {
            String(cipher.decrypt(sealed), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val STEAMGRIDDB = "steamgriddb"
        const val ART_SERVER = "art_server"
        const val RA_USER = "retroachievements.user"
        const val RA_KEY = "retroachievements.key"
        const val STEAM_WEB_API = "steam.webapi"
        const val DISCORD_REFRESH_TOKEN = "discord.refresh_token"
        const val DISCORD_TOKEN_VERSION = "discord-tokens-v2"
    }
}
