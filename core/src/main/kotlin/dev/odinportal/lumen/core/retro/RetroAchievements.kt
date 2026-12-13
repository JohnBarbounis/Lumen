package dev.odinportal.lumen.core.retro

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.metadata.CredentialStore
import dev.odinportal.lumen.core.metadata.RetroAchievementsKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

sealed interface RaAccountState {
    data object Loading : RaAccountState

    /** [username] fills in the sign-in (the last one used, or one from a backup); [reason] explains a sign-out Lumen did itself. */
    data class SignedOut(val username: String? = null, val reason: String? = null) : RaAccountState

    data class SignedIn(val username: String) : RaAccountState
}

/** The optional RetroAchievements account and the progress of the library's ROMs. Lumen works the same without it. */
interface RetroAchievements {
    val state: StateFlow<RaAccountState>

    /** Checks [username] and [key] with RetroAchievements, then keeps them. Throws [RaException] or [IllegalArgumentException]. */
    suspend fun signIn(username: String, key: String)

    /** Forgets the key and the username, and every progress read. */
    suspend fun signOut()

    /** A restored backup's username fills in the sign-in, unless an account is signed in already. */
    suspend fun restoreUsername(username: String)

    /** The username to back up (never the key). */
    fun backupUsername(): String?

    /** The progress last read for [libraryId], if any. */
    fun cached(libraryId: String): RaResult?

    /**
     * [rom]'s RetroAchievements game and the player's progress, or null when signed out or RetroAchievements has no game for
     * it. Throws [RaException] when RetroAchievements can't be read.
     */
    suspend fun progress(rom: RomRef, force: Boolean = false): RaResult?
}

/** No account: every ROM reads as signed out. */
object NoRetroAchievements : RetroAchievements {
    override val state: StateFlow<RaAccountState> = MutableStateFlow(RaAccountState.SignedOut())
    override suspend fun signIn(username: String, key: String) = throw RaException(RetroAchievementsApi.UNREACHABLE)
    override suspend fun signOut() = Unit
    override suspend fun restoreUsername(username: String) = Unit
    override fun backupUsername(): String? = null
    override fun cached(libraryId: String): RaResult? = null
    override suspend fun progress(rom: RomRef, force: Boolean): RaResult? = null
}

/** How a ROM was found on RetroAchievements: by RA's own hash of the file, or by its title (less certain). */
enum class RaMatch { HASH, TITLE }

/** A ROM's RetroAchievements game and the player's progress in it. */
data class RaResult(val raGameId: Int, val raTitle: String, val match: RaMatch, val achievements: GameAchievements) {
    val unlocked: Int get() = achievements.items.count { it.unlocked }
    val total: Int get() = achievements.items.size
}

/** A ROM in the library, as RetroAchievements needs it. */
data class RomRef(val libraryId: String, val systemId: String, val documentUri: String, val documentId: String, val title: String) {
    companion object {
        /** The ROM [game] stands for, or null when it isn't a ROM. */
        fun of(game: GameEntry): RomRef? {
            if (game.source != GameSource.EMULATION) return null
            val system = game.launchExtras[Emulation.EXTRA_SYSTEM] ?: return null
            val uri = game.launchExtras[Emulation.EXTRA_DOCUMENT_URI] ?: return null
            val documentId = game.launchExtras[Emulation.EXTRA_DOCUMENT_ID] ?: return null
            return RomRef(game.id, system, uri, documentId, game.title)
        }
    }
}

data class RomFileInfo(val name: String, val size: Long, val lastModified: Long)

/** The ROM files, read through the folder grant (SAF). */
interface RomFiles {
    /** The file's name, size and last change; null when it can't be read. */
    suspend fun info(documentUri: String): RomFileInfo?

    /** Opens the file; null when it can't be. The caller closes it. */
    fun open(documentUri: String): InputStream?
}

class SafRomFiles(private val context: Context) : RomFiles {
    override suspend fun info(documentUri: String): RomFileInfo? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(
                Uri.parse(documentUri),
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                RomFileInfo(
                    name = cursor.getString(0).orEmpty(),
                    size = if (cursor.isNull(1)) -1L else cursor.getLong(1),
                    lastModified = if (cursor.isNull(2)) 0L else cursor.getLong(2),
                )
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun open(documentUri: String): InputStream? = try {
        context.contentResolver.openInputStream(Uri.parse(documentUri))
    } catch (_: SecurityException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** ROM hashes by document id, size and last change, so a library refresh doesn't read the files again. */
class RaHashCache(private val file: File) {
    private var loaded: JSONObject? = null

    @Synchronized
    fun get(key: String): String? = load().optString(key, null as String?)

    @Synchronized
    fun put(key: String, hash: String) {
        val json = load()
        json.put(key, hash)
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            // kept in memory; hashed again on the next start
        }
    }

    private fun load(): JSONObject = loaded ?: run {
        val json = try {
            if (file.exists()) JSONObject(file.readText()) else JSONObject()
        } catch (_: JSONException) {
            JSONObject()
        } catch (_: IOException) {
            JSONObject()
        }
        loaded = json
        json
    }

    companion object {
        fun key(documentId: String, info: RomFileInfo): String = "$documentId|${info.size}|${info.lastModified}"
    }
}

/** Consoles' game lists as fetched, one file each (no user data). */
class RaGameListCache(private val folder: File) {
    fun read(consoleId: Int): Pair<Long, List<RaGame>>? = try {
        val file = File(folder, "games_$consoleId.json")
        if (!file.exists()) {
            null
        } else {
            val json = JSONObject(file.readText())
            val games = json.getJSONArray("games")
            json.optLong("fetched_at") to (0 until games.length()).map { i ->
                val g = games.getJSONObject(i)
                val hashes = g.optJSONArray("hashes") ?: JSONArray()
                RaGame(g.getInt("id"), g.optString("title"), (0 until hashes.length()).map { hashes.getString(it) }.toSet(), g.optInt("count"))
            }
        }
    } catch (_: JSONException) {
        null
    } catch (_: IOException) {
        null
    }

    fun write(consoleId: Int, fetchedAt: Long, games: List<RaGame>) {
        val array = JSONArray()
        games.forEach { g ->
            array.put(JSONObject().put("id", g.id).put("title", g.title).put("hashes", JSONArray(g.hashes.toList())).put("count", g.numAchievements))
        }
        try {
            folder.mkdirs()
            val file = File(folder, "games_$consoleId.json")
            val temp = File(folder, "${file.name}.tmp")
            temp.writeText(JSONObject().put("fetched_at", fetchedAt).put("games", array).toString())
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            // fetched again next time
        }
    }
}

/**
 * The optional RetroAchievements account and ROM progress. The username and Web API key live encrypted in
 * [credentials]; ROMs are matched by RA's hash where [RaConsoles] has one (hashes kept in [hashes]), else by title
 * against the console's game list (kept a day in [lists]). Progress is kept [PROGRESS_FRESH_MS] in memory.
 */
class RetroAchievementsManager(
    private val api: RetroAchievementsApi,
    private val credentials: CredentialStore,
    private val files: RomFiles,
    private val hashes: RaHashCache,
    private val lists: RaGameListCache,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : RetroAchievements {
    private val mutableState = MutableStateFlow<RaAccountState>(RaAccountState.Loading)
    override val state: StateFlow<RaAccountState> = mutableState.asStateFlow()
    private val loaded = CompletableDeferred<Unit>()

    @Volatile private var account: Pair<String, String>? = null
    private val listLock = Mutex()
    private val memoryLists = HashMap<Int, Pair<Long, List<RaGame>>>()
    private val results = ConcurrentHashMap<String, Pair<Long, RaResult>>()

    init {
        scope.launch { load() }
    }

    private suspend fun load() {
        try {
            val user = credentials.retroAchievementsUser()
            mutableState.value = when (credentials.retroAchievementsState()) {
                CredentialState.PRESENT -> {
                    val key = credentials.retroAchievementsKey()
                    if (user != null && key != null) {
                        account = user to key
                        RaAccountState.SignedIn(user)
                    } else {
                        RaAccountState.SignedOut(user)
                    }
                }
                CredentialState.NEEDS_REENTRY -> {
                    credentials.setRetroAchievements(user, null)
                    RaAccountState.SignedOut(user, "Lumen couldn't read the saved key. Enter it again.")
                }
                CredentialState.ABSENT -> RaAccountState.SignedOut(user)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // unreadable stored credentials: signed out, to enter them again
            mutableState.value = RaAccountState.SignedOut(null, "Lumen couldn't read the saved key. Enter it again.")
        } finally {
            loaded.complete(Unit)
        }
    }

    /** Checks [username] and [key] with RetroAchievements, then keeps them. Throws [RaException] or [IllegalArgumentException]. */
    override suspend fun signIn(username: String, key: String) {
        loaded.await()
        val user = username.trim()
        val apiKey = key.trim()
        require(RetroAchievementsKeys.isValidUsername(user)) { "That isn't a RetroAchievements username." }
        require(RetroAchievementsKeys.isValidKey(apiKey)) { "A Web API key is letters and digits only." }
        val canonical = api.profile(user, apiKey)
        credentials.setRetroAchievements(canonical, apiKey)
        account = canonical to apiKey
        results.clear()
        mutableState.value = RaAccountState.SignedIn(canonical)
    }

    /** Forgets the key and the username, and every progress read. */
    override suspend fun signOut() {
        loaded.await()
        credentials.setRetroAchievements(null, null)
        account = null
        results.clear()
        mutableState.value = RaAccountState.SignedOut()
    }

    /** A restored backup's username fills in the sign-in, unless an account is signed in already. */
    override suspend fun restoreUsername(username: String) {
        loaded.await()
        if (mutableState.value is RaAccountState.SignedIn || !RetroAchievementsKeys.isValidUsername(username)) return
        credentials.setRetroAchievements(username, null)
        mutableState.value = RaAccountState.SignedOut(username.trim())
    }

    /** The username to back up (never the key). */
    override fun backupUsername(): String? = when (val s = mutableState.value) {
        is RaAccountState.SignedIn -> s.username
        is RaAccountState.SignedOut -> s.username
        RaAccountState.Loading -> null
    }

    /** The progress last read for [libraryId], if any (for the Details page while it reads again). */
    override fun cached(libraryId: String): RaResult? = results[libraryId]?.second

    /**
     * [rom]'s RetroAchievements game and the player's progress, or null when signed out or RetroAchievements has no game for
     * it. Throws [RaException] when RetroAchievements can't be read.
     */
    override suspend fun progress(rom: RomRef, force: Boolean): RaResult? {
        loaded.await()
        val (user, key) = account ?: return null
        val known = results[rom.libraryId]
        if (!force && known != null && clock() - known.first < PROGRESS_FRESH_MS) return known.second
        val (game, match) = match(rom, key) ?: return null
        val progress = api.gameProgress(game.id, user, key)
        val result = RaResult(game.id, progress.title.ifEmpty { game.title }, match, progress.achievements)
        if (account?.first == user) results[rom.libraryId] = clock() to result
        return result
    }

    /** [rom]'s RetroAchievements game: by hash first where its system has one, else by title. */
    internal suspend fun match(rom: RomRef, key: String): Pair<RaGame, RaMatch>? {
        val info = files.info(rom.documentUri)
        val fileName = info?.name?.takeIf { it.isNotEmpty() } ?: rom.documentId.substringAfterLast('/').substringAfterLast(':')
        val system = RaConsoles.forSystem(rom.systemId, fileName) ?: return null
        val games = system.consoleIds.flatMap { gameList(it, key) }
        val hash = when (system.method) {
            RaHashMethod.TITLE -> null
            RaHashMethod.ARCADE -> RaHasher.arcadeHash(fileName, parentFolder(rom.documentId))
            else -> info?.let { hashOf(rom, it, system.method) }
        }
        if (hash != null) games.firstOrNull { hash in it.hashes }?.let { return it to RaMatch.HASH }
        val wanted = RaTitles.normalize(rom.title)
        if (wanted.isEmpty()) return null
        return games.firstOrNull { wanted in RaTitles.raNames(it.title) }?.let { it to RaMatch.TITLE }
    }

    private suspend fun hashOf(rom: RomRef, info: RomFileInfo, method: RaHashMethod): String? {
        if (info.size < 0 || info.size > RaHasher.MAX_HASH_BYTES) return null
        val cacheKey = "${method.name}|" + RaHashCache.key(rom.documentId, info)
        withContext(Dispatchers.IO) { hashes.get(cacheKey) }?.let { return it.ifEmpty { null } }
        return withContext(Dispatchers.IO) {
            val hash = try {
                files.open(rom.documentUri)?.use { RaHasher.hash(method, info.size, it) } ?: return@withContext null
            } catch (e: IOException) {
                return@withContext null
            }
            hashes.put(cacheKey, hash)
            hash
        }
    }

    private suspend fun gameList(consoleId: Int, key: String): List<RaGame> = listLock.withLock {
        val now = clock()
        memoryLists[consoleId]?.takeIf { now - it.first < LIST_FRESH_MS }?.let { return@withLock it.second }
        val stored = withContext(Dispatchers.IO) { lists.read(consoleId) }
        if (stored != null && now - stored.first in 0 until LIST_FRESH_MS) {
            memoryLists[consoleId] = stored
            return@withLock stored.second
        }
        val fetched = try {
            api.gameList(consoleId, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RaException) {
            // a day-old list still matches: better than nothing while RetroAchievements is busy
            if (stored != null) return@withLock stored.second
            throw e
        }
        withContext(Dispatchers.IO) { lists.write(consoleId, now, fetched) }
        memoryLists[consoleId] = now to fetched
        fetched
    }

    companion object {
        const val LIST_FRESH_MS = 24L * 60 * 60 * 1000
        const val PROGRESS_FRESH_MS = 10L * 60 * 1000

        /** The folder a document sits in (`primary:ROMs/arcade/nes/x.zip` is `nes`), from a path-like document id. */
        fun parentFolder(documentId: String): String? {
            val path = documentId.substringAfter(':')
            val parts = path.split('/')
            return if (parts.size >= 2) parts[parts.size - 2] else null
        }
    }
}
