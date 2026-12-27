package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Process
import android.util.Log
import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.MetadataEntity
import dev.odinportal.lumen.core.db.GameMetadataOverrideEntity
import dev.odinportal.lumen.core.db.MetadataMatchEntity
import dev.odinportal.lumen.core.db.MetadataStatus
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.LibraryRepository
import dev.odinportal.lumen.core.library.steamSiblingId
import dev.odinportal.lumen.core.settings.MediaDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object MetadataProviders {
    const val STEAM = "steam"
    const val STEAMGRIDDB = "steamgriddb"
    const val IGDB = "igdb"
    const val LOCAL = "local"
    const val NONE = "none"
}

/**
 * Keyless-first metadata and artwork ingest (ADR-0008, ADR-0015, ADR-0017). One low-priority background worker
 * resolves each game to a Steam app (known appid, else a title search), else to an exactly named IGDB game; a Steam
 * game missing a hero or logo gets IGDB's, SteamGridDB (the user's own key, else the artwork server) fills what is still
 * missing, and the game's own icon is the last resort.
 * Derivatives are WebP files in `filesDir/art/<gameId>/`, the result is stored in Room, and the UI only ever reads
 * local files. New and never-fetched games are queued automatically, recently played first. A matched game left
 * without a logo looks for one again on a growing backoff ([IngestPolicy.isLogoRetryDue]), so no state is permanent.
 *
 * Nothing reaches a provider until [mediaDownloads] allows it (Selene's DownloadConsent): with Game art off no image is
 * downloaded (the game's own icon still makes its art). Withdrawn consent drops the queue and
 * stops the game in progress at its next request; what was downloaded stays.
 */
class SteamMetadataRepository(
    private val context: Context,
    private val database: LumenDatabase,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
    /** The user's download choices; null until they have been read, which counts as no consent. */
    private val mediaDownloads: StateFlow<MediaDownloads?>,
    /** The build's artwork server ([ArtServer], D-6), used while the user has set none; null or blank for none. */
    private val artServerDefault: String? = null,
    private val artServerHosts: ArtServerHosts = ArtServerHosts(),
    /** The build's game-info relay ([GameInfoRelay], `server/game-info`); null or blank for none (no game info outside Steam). */
    gameInfoServer: String? = null,
    private val http: MetadataHttp = ArtServer.normalize(gameInfoServer)?.let(ArtServer::host).let { relayHost ->
        UrlConnectionHttp(userAgent(context), extraHosts = { artServerHosts.hosts + setOfNotNull(relayHost) })
    },
    private val credentials: CredentialStore = CredentialStore(AndroidKeystoreCipher(), DataStoreSealedStorage(context)),
    private val localArt: LocalArtLoader = AndroidLocalArtLoader(context),
    private val artRoot: File = File(context.filesDir, "art"),
    private val storageCapBytes: Long = ArtMath.STORAGE_CAP_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ingestDispatcher: CoroutineDispatcher = lowPriorityDispatcher(),
    private val autoIngest: Boolean = true,
    igdbProvider: (MetadataHttp) -> IgdbProvider = { GameInfoRelay(it, ArtServer.normalize(gameInfoServer), clock = clock) },
) : MetadataRepository {
    private val gameDao = database.gameDao()
    private val metadataDao = database.metadataDao()

    private val userFiles = UserArtFiles(File(context.filesDir, "user_art"))
    private val customScreenshotsRoot = File(context.filesDir, "user_game_screenshots")
    private val providerArtLock = Mutex()

    /** The pictures the player chose, by game and kind, as file URIs: laid over the downloaded art in [all]. */
    private val userUris = MutableStateFlow<Map<String, Map<ArtKind, String>>>(emptyMap())

    override val userArt: StateFlow<Map<String, Set<ArtKind>>> = userUris
        .map { all -> all.mapValues { it.value.keys } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    override val gameOverrides: StateFlow<Map<String, GameMetadataOverrides>> = metadataDao.observeOverrides()
        .map { rows -> rows.associate { it.gameId to it.toOverrides() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    init {
        scope.launch(Dispatchers.IO) {
            providerArtLock.withLock {
                userUris.value = userFiles.scan().keys.associateWith(userFiles::uris)
            }
        }
    }

    override val all: StateFlow<Map<String, GameMetadata>> = combine(
        metadataDao.observeAll(),
        metadataDao.observeSteamMatches(),
        userUris,
        metadataDao.observeOverrides(),
    ) { rows, steamMatches, chosen, overrideRows ->
        val steamApps = steamMatches.mapNotNull { m -> m.providerId.toIntOrNull()?.takeIf { it > 0 }?.let { m.gameId to it } }.toMap()
        val downloaded = rows.filter { it.status == MetadataStatus.OK }.associate { row ->
            val wide = File(gameDir(row.gameId), WIDE_GRID_FILE).takeIf { !row.artEvicted && it.isFile }
            val metadata = MetadataMapping.toMetadata(row).copy(
                steamAppId = steamApps[row.gameId],
                wideGridUri = wide?.let { Uri.fromFile(it).buildUpon().appendQueryParameter("v", it.lastModified().toString()).build().toString() },
            )
            row.gameId to metadata
        }
        val merged = downloaded.toMutableMap()
        for ((gameId, uris) in chosen) {
            val blur = uris[ArtKind.BACKGROUND]?.let { UserArtFiles.blurUri(userFiles.dir(gameId), it) }
            merged[gameId] = (merged[gameId] ?: GameMetadata(gameId)).withUserArt(uris, blur)
        }
        for (row in overrideRows) {
            val override = row.toOverrides()
            val current = merged[row.gameId] ?: GameMetadata(row.gameId)
            merged[row.gameId] = current.copy(
                description = override.description ?: current.description,
                developer = override.developer ?: current.developer,
                publisher = override.publisher ?: current.publisher,
                releaseDate = override.releaseDate ?: current.releaseDate,
                genres = override.genres ?: current.genres,
                screenshotUris = override.screenshots ?: current.screenshotUris,
                screenshotFullUris = override.screenshots ?: current.screenshotFullUris,
                discordArtworkUrl = override.discordArtworkUrl,
            )
        }
        merged
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val ingest = MutableStateFlow<IngestState>(IngestState.Idle)
    override val ingestState: StateFlow<IngestState> = ingest.asStateFlow()

    private val failure = MutableStateFlow<String?>(null)

    /** The last game that failed to ingest and why; it is retried with backoff. */
    val lastFailure: StateFlow<String?> = failure.asStateFlow()

    private val queue = ArrayDeque<String>()
    private val forced = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val pauseReason = MutableStateFlow<String?>(null)
    @Volatile private var completed = 0

    /** The game being fetched's progress, shown again when a pause in the middle of it ends. */
    @Volatile private var lastRunning: IngestState.Running? = null

    /** The game being fetched; a pass that sees it without a row yet must not queue it a second time. */
    @Volatile private var inFlight: String? = null

    private val pending = MutableStateFlow<Set<String>>(emptySet())
    override val artPending: StateFlow<Set<String>> = pending.asStateFlow()

    /**
     * Failed fetches of rows that keep their details while waiting for art (after Clear downloaded media, lost files or
     * Game art turned on): such a row stays OK, so its backoff is kept here rather than in Room.
     */
    private val pendingFailures = ConcurrentHashMap<String, IngestPolicy.PendingFailure>()

    /** The network was unreachable: the queue waits (nothing is marked failed) until [retryDue]. */
    @Volatile private var offline = false
    private var offlineRetries = 0

    /** One look for due games when the earliest backoff ends; only while ingest isn't paused. Guarded by [queue]. */
    private var retryJob: Job? = null
    private var retryAt = Long.MAX_VALUE

    /** Every provider request waits while ingest is paused and stops when downloads are no longer allowed. */
    private val pausingHttp = object : MetadataHttp {
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            awaitRunnable()
            checkAllowed()
            return http.get(url, headers, maxBytes)
        }

        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            awaitRunnable()
            checkAllowed()
            return http.post(url, body, contentType, headers, maxBytes)
        }
    }
    private val igdb: IgdbProvider = igdbProvider(pausingHttp)
    private val steamAppInfo = SteamAppInfoSource(pausingHttp, clock)

    init {
        scope.launch(ingestDispatcher) {
            runCatching { refreshArtForNewRules() }.onFailure { if (it is CancellationException) throw it else LumenLog.w(TAG, "Art rules refresh failed", it.message) }
            for (signal in wake) if (!offline) drain()
        }
        if (autoIngest) {
            scope.launch {
                val kinds = mediaDownloads.map { it?.takeIf(MediaDownloads::allowed)?.let { d -> Pair(d.gameArt, d.installedOnly) } }.distinctUntilChanged()
                combine(library.games, kinds) { games, wanted -> games to wanted }
                    .collect { (games, wanted) ->
                        if (wanted != null) {
                            if (wanted.first) sgdbAccess()
                            enqueueDue(games)
                        }
                    }
            }
        }
        scope.launch {
            mediaDownloads.collect { if (it?.allowed != true) dropQueue() }
        }
        // the player's Pause in Settings > Downloads: the queue holds where it is and carries on from there
        scope.launch {
            mediaDownloads.map { it?.allowed == true && it.paused }.distinctUntilChanged().collect { paused ->
                if (paused) {
                    cancelRetry()
                    if (!offline) ingest.value = pausedState() ?: return@collect
                } else {
                    val shown = ingest.value
                    if (shown is IngestState.Paused && shown.reason == IngestPolicy.PAUSE_USER) {
                        // a game paused mid-fetch shows its progress again; with games queued the next one shows in a moment
                        val next = pausedState()
                            ?: lastRunning?.takeIf { inFlight != null }
                            ?: IngestState.Paused(IngestPolicy.PAUSE_OFFLINE).takeIf { offline }
                            ?: IngestState.Idle.takeIf { synchronized(queue) { queue.isEmpty() && inFlight == null } }
                        if (next != null) ingest.compareAndSet(shown, next)
                    }
                    wake.trySend(Unit)
                    if (pauseReason.value == null) retryDue()
                }
            }
        }
    }

    override fun metadata(gameId: String): Flow<GameMetadata?> = all.map { it[gameId] }.distinctUntilChanged()

    /**
     * The public artwork URL for Discord, preferring a game-specific player override. Discord cannot fetch local files.
     */
    suspend fun discordArtworkUrl(gameId: String): String? = withContext(Dispatchers.IO + PresenceArtworkRequest()) {
        metadataDao.getOverride(gameId)?.discordArtworkUrl?.takeIf(::isDiscordArtworkUrl)?.let { return@withContext it }
        val pause = pauseReason.value
        if (wanted()?.gameArt != true || userPaused() ||
            (pause != null && pause != IngestPolicy.PAUSE_GAME_RUNNING)
        ) return@withContext null
        val game = gameDao.get(gameId) ?: return@withContext null
        val title = metadataDao.getOverride(gameId)?.lookupName?.takeIf { it.isNotBlank() }
            ?: game.customTitle?.takeIf { it.isNotBlank() }
            ?: game.title
        val sgdb = sgdbAccess()
        val match = resolveMatch(game, title, sgdb, force = false)
        val collected = collect(match, title, sgdb) ?: return@withContext null
        (collected.coverUrls + collected.heroUrls + collected.squareUrls + listOfNotNull(collected.headerUrl))
            .firstOrNull(::isDiscordArtworkUrl)
    }

    private fun isDiscordArtworkUrl(value: String): Boolean {
        if (value.length !in 1..300) return false
        val uri = try {
            URI(value)
        } catch (_: java.net.URISyntaxException) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null
    }

    /**
     * Queues games ahead of the automatic backlog; ignored while downloads are not allowed. Without [force] only games
     * with work to do are queued, so the progress counts real downloads. [force] refetches even when metadata exists
     * (manual matches still win).
     */
    override fun requestIngest(gameIds: Collection<String>, force: Boolean) {
        if (gameIds.isEmpty() || wanted() == null) return
        if (force) {
            enqueueFront(gameIds.distinct(), force = true)
            return
        }
        scope.launch(ingestDispatcher) {
            val rows = metadataDao.getAll().associateBy { it.gameId }
            val now = clock()
            val wanted = wanted() ?: return@launch
            val room = roomForEvicted()
            val known = library.games.value.associateBy { it.id }
            enqueueFront(
                gameIds.distinct().filter { it != inFlight && known[it]?.let { g -> wanted.covers(g) } != false && isDueFor(rows[it], now, wanted, room) },
                force = false,
            )
        }
    }

    /** With "Installed games only", a game that isn't installed gets no downloads (only a forced refresh fetches it). */
    private fun MediaDownloads.covers(game: GameEntry): Boolean = !installedOnly || game.installState == InstallState.INSTALLED

    private fun enqueueFront(front: List<String>, force: Boolean) {
        if (front.isEmpty()) return
        synchronized(queue) {
            queue.removeAll(front.toSet())
            front.asReversed().forEach { queue.addFirst(it) }
            if (force) forced += front
            publishPending()
        }
        wake.trySend(Unit)
    }

    private fun dropQueue() = synchronized(queue) {
        queue.clear()
        forced.clear()
        publishPending()
    }

    /** Publishes [artPending]; call while holding the queue's lock. */
    private fun publishPending() {
        val ids = inFlight?.let { queue.toSet() + it } ?: queue.toSet()
        if (ids != pending.value) pending.value = ids
    }

    /** The current download choices while downloads are allowed, else null. */
    private fun wanted(): MediaDownloads? = mediaDownloads.value?.takeIf { it.allowed }

    private fun checkAllowed() {
        if (wanted() == null) throw DownloadsStopped()
    }

    /** Downloads were withdrawn while a game was being fetched: it stops there without recording a failure. */
    private class DownloadsStopped : Exception("Downloads are off")

    private class PresenceArtworkRequest : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<PresenceArtworkRequest>
    }

    /** The player paused background downloads (Settings > Downloads > Pause downloads). */
    private fun userPaused(): Boolean = mediaDownloads.value?.let { it.allowed && it.paused } == true

    private fun paused(): Boolean = pauseReason.value != null || userPaused()

    /**
     * Why ingest waits now, or null when it may run. The player's pause comes first (it outlasts a game or the screen
     * going off) and keeps the pass's count so Settings and the card can say how far it got.
     */
    private fun pausedState(): IngestState.Paused? = when {
        userPaused() -> {
            val left = synchronized(queue) { queue.size + if (inFlight != null) 1 else 0 }
            IngestState.Paused(IngestPolicy.PAUSE_USER, completed, completed + left)
        }
        else -> pauseReason.value?.let { IngestState.Paused(it) }
    }

    /** Bytes of downloaded and generated art on disk. */
    suspend fun artBytesOnDisk(): Long = withContext(Dispatchers.IO) {
        artRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Deletes every art file and forgets it in Room; details stay. While Game art is on the art is downloaded again,
     * otherwise each game is fetched again once art is turned back on.
     */
    suspend fun clearArt() {
        withContext(ingestDispatcher) {
            artRoot.listFiles()?.forEach { it.deleteRecursively() }
            pendingFailures.clear()
            for (row in metadataDao.getAll()) {
                if (row.status != MetadataStatus.OK) continue
                // evicted art comes back too: the cache is empty now
                metadataDao.upsert(MetadataMapping.withoutArt(row).copy(artEvicted = false))
            }
        }
        offline = false
        if (autoIngest) enqueueDue(library.games.value)
    }

    /**
     * Forgets the art of games whose files are gone (app data restored without `files/art`, or files lost), so the
     * library shows the source's own art instead of empty files, and queues those games to be fetched again. One pass
     * of file checks on the ingest thread; run it after a library refresh. Returns the games that lost their art.
     */
    override suspend fun recoverMissingArt(): List<String> {
        val recovered = withContext(ingestDispatcher) {
            metadataDao.getAll()
                .filter { it.status == MetadataStatus.OK && !it.artEvicted && MetadataMapping.hasMissingArt(it) }
                .mapNotNull { stale ->
                    // Re-read: the worker may have rewritten this game since the scan.
                    val row = metadataDao.get(stale.gameId)?.takeIf { it == stale && it.gameId != inFlight } ?: return@mapNotNull null
                    gameDir(row.gameId).deleteRecursively()
                    metadataDao.upsert(MetadataMapping.withoutArt(row))
                    row.gameId
                }
        }
        if (recovered.isNotEmpty()) {
            Log.i(TAG, "Art files missing for ${recovered.size} games; fetching again")
            requestIngest(recovered)
        }
        return recovered
    }

    override fun setPaused(paused: Boolean, reason: String) {
        if (paused) {
            val why = reason.ifBlank { "Paused" }
            pauseReason.value = why
            ingest.value = pausedState() ?: IngestState.Paused(why)
            cancelRetry()
        } else {
            val wasPaused = pauseReason.value != null
            pauseReason.value = null
            if (ingest.value is IngestState.Paused && !offline) ingest.value = pausedState() ?: IngestState.Idle
            // back from a game or the screen: look again for games whose retry came due meanwhile
            if (wasPaused) retryDue() else wake.trySend(Unit)
        }
    }

    /**
     * Queues every game that is due now and restarts a queue that stopped offline. Event-driven (Lumen back in front,
     * a failure's backoff ending while Lumen stays open); nothing is fetched while ingest is paused.
     */
    override fun retryDue() {
        if (!autoIngest) return
        offline = false
        if (ingest.value == IngestState.Paused(IngestPolicy.PAUSE_OFFLINE) && pauseReason.value == null) {
            ingest.value = pausedState() ?: IngestState.Idle
        }
        scope.launch(ingestDispatcher) { enqueueDue(library.games.value) }
        wake.trySend(Unit)
    }

    /** Looks for due games again at [at], unless a look is already set for no later. */
    private fun scheduleRetry(at: Long) {
        if (!autoIngest || paused()) return
        synchronized(queue) {
            if (retryJob?.isActive == true && retryAt <= at) return
            retryJob?.cancel()
            retryAt = at
            retryJob = scope.launch {
                delay((at - clock()).coerceAtLeast(0))
                synchronized(queue) { retryAt = Long.MAX_VALUE }
                if (!paused()) retryDue()
            }
        }
    }

    private fun cancelRetry() = synchronized(queue) {
        retryJob?.cancel()
        retryJob = null
        retryAt = Long.MAX_VALUE
    }

    /** Applies [IngestPolicy.pauseReason]: paused while a game is in front, and with the screen off unless charging. */
    fun updateDeviceState(gameInForeground: Boolean, screenOn: Boolean, charging: Boolean) {
        val reason = IngestPolicy.pauseReason(gameInForeground, screenOn, charging)
        setPaused(reason != null, reason.orEmpty())
    }

    /** Stores the user's SteamGridDB key (or removes it with null) and refetches games Steam could not match. */
    suspend fun setSteamGridDbKey(key: String?) {
        credentials.setSteamGridDbKey(key)
        sgdbAccess()
        if (key.isNullOrBlank()) return
        val retry = metadataDao.getAll()
            .filter { it.status != MetadataStatus.OK || it.source == MetadataProviders.LOCAL }
            .map { it.gameId }
        resetWideGridChecks()
        requestIngest(retry, force = true)
        retryDue()
    }

    /**
     * Stores the user's artwork server address (or removes it with null, leaving the build's default if any) and refetches
     * games Steam could not match. Throws [IllegalArgumentException] for an address that isn't https.
     */
    suspend fun setArtServerUrl(url: String?) {
        credentials.setArtServerUrl(url)
        sgdbAccess()
        if (url.isNullOrBlank()) return
        val retry = metadataDao.getAll()
            .filter { it.status != MetadataStatus.OK || it.source == MetadataProviders.LOCAL }
            .map { it.gameId }
        resetWideGridChecks()
        requestIngest(retry, force = true)
        retryDue()
    }

    /** The address the user set; null when none (the build's default may still be in use, see [artServerDefault]). */
    suspend fun artServerUrl(): String? = credentials.artServerUrl()

    private suspend fun resetWideGridChecks() {
        metadataDao.getAll().forEach { row ->
            val dir = gameDir(row.gameId)
            if (!File(dir, WIDE_GRID_FILE).isFile || File(dir, WIDE_GRID_FALLBACK).isFile) {
                File(dir, WIDE_GRID_CHECKED).delete()
            }
        }
    }

    /** The user's key, else the artwork server (theirs, else the build's), else null: SteamGridDB is not asked. */
    private suspend fun sgdbAccess(): SgdbAccess? {
        val server = credentials.artServerUrl() ?: ArtServer.normalize(artServerDefault)
        artServerHosts.hosts = setOfNotNull(server?.let(ArtServer::host))
        return SgdbAccess.resolve(credentials.steamGridDbKey(), server)
    }

    suspend fun hasSteamGridDbKey(): Boolean = credentials.steamGridDbState() == CredentialState.PRESENT

    /** [CredentialState.NEEDS_REENTRY] when a stored key can no longer be decrypted (e.g. after a device restore). */
    suspend fun steamGridDbKeyState(): CredentialState = credentials.steamGridDbState()

    /** Pins a game to a Steam app, or to "no match" with null, and refetches it. */
    suspend fun setManualMatch(gameId: String, steamAppId: Int?) {
        require(steamAppId == null || steamAppId > 0) { "Steam app ids are positive" }
        metadataDao.upsertMatch(
            MetadataMatchEntity(
                gameId = gameId,
                provider = if (steamAppId == null) MetadataProviders.NONE else MetadataProviders.STEAM,
                providerId = steamAppId?.toString(),
                matchedTitle = null,
                manual = true,
                updatedAt = clock(),
            ),
        )
        requestIngest(listOf(gameId), force = true)
    }

    suspend fun clearManualMatch(gameId: String) {
        metadataDao.deleteMatch(gameId)
        requestIngest(listOf(gameId), force = true)
    }

    /**
     * Once per [ART_RULES] change, the games' art is fetched again under the new rules (2: official covers, logos and
     * tiles before SteamGridDB's community art and Steam's stale unhashed files, every game; 3: IGDB's narrower key art as
     * the background, IGDB's games). The art on screen stays until its
     * replacement is written; the queue takes the games as usual (Downloads' choices, pause and progress).
     */
    private suspend fun refreshArtForNewRules() {
        val marker = File(artRoot, ART_RULES_FILE)
        val done = runCatching { marker.readText().trim().toInt() }.getOrDefault(0)
        if (done >= ART_RULES) return
        // 4: tiles as a console store's (key art and logo), made again from the art already on the device
        val tiles = File(artRoot, ".tiles")
        if (done < 4 || tiles.takeIf { it.isFile }?.readText()?.trim() != TILES_VERSION) {
            rebuildTilesLocally()
            artRoot.mkdirs()
            tiles.writeText(TILES_VERSION)
            if (done in 3 until 4) marker.writeText("4")
        }
        // 5: SteamGridDB's squares whole, as Selene's; kept at 4 until SteamGridDB answers
        if (done >= 3) {
            if (fetchSquaresFromSgdb()) {
                artRoot.mkdirs()
                marker.writeText(ART_RULES.toString())
            }
            return
        }
        // 3 changed only IGDB's backgrounds (its key art less wide than a screen counts): after 2, only IGDB's games again
        val sources = if (done >= 2) setOf(MetadataProviders.IGDB) else null
        val stale = metadataDao.getAll().filter { row ->
            row.status == MetadataStatus.OK && !row.artEvicted && row.artBytes > 0 &&
                row.source != null && row.source != MetadataProviders.LOCAL && row.fetchedAtMillis != IngestPolicy.ART_PENDING_FETCHED_AT &&
                (sources == null || row.source in sources)
        }
        stale.forEach { metadataDao.upsert(it.copy(fetchedAtMillis = IngestPolicy.ART_PENDING_FETCHED_AT)) }
        artRoot.mkdirs()
        marker.writeText(ART_RULES.toString())
        if (stale.isNotEmpty() && wanted() != null) enqueueDue(library.games.value)
    }

    private val squarePicksFile get() = File(artRoot, "square-picks.json")

    /** Which SteamGridDB square [gameId] shows (0: the best voted), moved on by [nextSquareArt]. */
    private fun squarePick(gameId: String): Int =
        runCatching { org.json.JSONObject(squarePicksFile.readText()).optInt(gameId, 0) }.getOrDefault(0)

    /**
     * The square [gameId] shows now: when the one picked couldn't be used and a later one was, the next Next square art
     * goes on from that one (it went on from the one picked, landing on the square already shown).
     */
    private fun saveSquarePick(gameId: String, pick: Int) {
        val picks = runCatching { org.json.JSONObject(squarePicksFile.readText()) }.getOrDefault(org.json.JSONObject())
        if (picks.optInt(gameId, 0) == pick) return
        picks.put(gameId, pick)
        artRoot.mkdirs()
        squarePicksFile.writeText(picks.toString())
    }

    /** Which SteamGridDB picture of each kind a game is on (Game options > Artwork > Next ...), by `gameId|kind`. */
    private val userPicksFile get() = File(File(context.filesDir, "user_art"), "picks.json")

    private fun userPick(gameId: String, kind: ArtKind): Int =
        runCatching { org.json.JSONObject(userPicksFile.readText()).optInt("$gameId|${kind.name}", 0) }.getOrDefault(0)

    private fun savePick(gameId: String, kind: ArtKind, pick: Int) {
        val picks = runCatching { org.json.JSONObject(userPicksFile.readText()) }.getOrDefault(org.json.JSONObject())
        picks.put("$gameId|${kind.name}", pick)
        userPicksFile.parentFile?.mkdirs()
        userPicksFile.writeText(picks.toString())
    }

    private fun publishUserArt(gameId: String) {
        val uris = userFiles.uris(gameId)
        userUris.value = if (uris.isEmpty()) userUris.value - gameId else userUris.value + (gameId to uris)
    }

    override suspend fun setUserArt(gameId: String, kind: ArtKind, uri: String): Boolean = providerArtLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val bytes = context.contentResolver.openInputStream(Uri.parse(uri))
                    ?.use { it.readNBytes(MetadataHttp.MAX_IMAGE_BYTES + 1) }
                    ?: return@withContext false
                bytes.size <= MetadataHttp.MAX_IMAGE_BYTES && keepUserArt(gameId, kind, bytes)
            } catch (e: IOException) {
                LumenLog.w(TAG, "Device art failed", e.message)
                false
            } catch (e: SecurityException) {
                LumenLog.w(TAG, "Device art failed", e.message)
                false
            }
        }
    }

    /** [bytes] as [kind]'s picture for [gameId], cut to size as the downloaded art is; false when they aren't a picture. */
    private fun keepUserArt(gameId: String, kind: ArtKind, bytes: ByteArray): Boolean {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val size = ArtMath.decodeTarget(bounds.outWidth, bounds.outHeight, kind.derivative)
        val source = ArtProcessor.decode(bytes, size.width, size.height) ?: return false
        val d = kind.derivative
        val out = if (d.fit) ArtProcessor.fitTo(source, d.width, d.height) else ArtProcessor.centerCropTo(source, d.width, d.height)
        userFiles.dir(gameId).mkdirs()
        ArtProcessor.writeWebp(out, userFiles.file(gameId, kind), alpha = kind == ArtKind.LOGO)
        if (kind == ArtKind.BACKGROUND) {
            val blur = ArtProcessor.blurred(out, Derivative.HERO_BLUR.width, Derivative.HERO_BLUR.height, HERO_BLUR_RADIUS)
            ArtProcessor.writeWebp(blur, File(userFiles.dir(gameId), UserArtFiles.BLUR))
        }
        publishUserArt(gameId)
        return true
    }

    override suspend fun nextProviderArt(gameId: String, kind: ArtKind): Boolean = providerArtLock.withLock { nextProviderArtNow(gameId, kind) }

    /**
     * SteamGridDB's pictures of [kind] for [gameId], best first (Next art's order); empty with the downloads off, no access to
     * SteamGridDB or no game there. Throws [IOException], [JSONException] or [DownloadsStopped].
     */
    private suspend fun providerImages(gameId: String, kind: ArtKind): List<SgdbImage> {
        // the downloads are off (or paused for good): nothing to fetch
        if (wanted()?.gameArt != true) return emptyList()
        val sgdb = sgdbAccess() ?: return emptyList()
        val game = gameDao.get(gameId) ?: return emptyList()
        val title = metadataDao.getOverride(gameId)?.lookupName?.takeIf { it.isNotBlank() }
            ?: game.customTitle?.takeIf { it.isNotBlank() }
            ?: game.title
        val match = metadataDao.match(gameId)
        val sgdbGameId = if (kind == ArtKind.WIDE_GRID) {
            wideGridGameId(game, title, sgdb, match)
        } else {
            match?.takeIf { it.provider == MetadataProviders.STEAMGRIDDB }?.providerId?.toLongOrNull()
                ?: searchSgdb(title, sgdb)?.providerId?.toLongOrNull()
        } ?: return emptyList()
        return when (kind) {
            ArtKind.COVER -> sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb.apiBase), sgdb)
            ArtKind.TILE -> sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb)
            ArtKind.WIDE_GRID -> sgdbImages(SteamGridDb.wideGridsUrl(sgdbGameId, sgdb.apiBase), sgdb).filter(::isWideGrid)
            ArtKind.BACKGROUND -> SteamGridDb.sharpestHeroesFirst(sgdbImages(SteamGridDb.heroesUrl(sgdbGameId, sgdb.apiBase), sgdb))
            ArtKind.LOGO -> sgdbImages(SteamGridDb.logosUrl(sgdbGameId, sgdb.apiBase), sgdb)
        }.take(MAX_ART_CHOICES)
    }

    override suspend fun providerArtChoices(gameId: String, kind: ArtKind): List<ArtChoice> = withContext(Dispatchers.IO) {
        try {
            providerChoices(gameId, kind)
        } catch (_: DownloadsStopped) {
            emptyList()
        } catch (e: JSONException) {
            throw IOException("The artwork provider sent something Lumen can't read", e)
        }
    }

    private suspend fun providerChoices(gameId: String, kind: ArtKind): List<ArtChoice> {
        val images = providerImages(gameId, kind)
        if (images.isNotEmpty() || wanted()?.gameArt != true) {
            return images.mapIndexed { index, image ->
                ArtChoice(index, image.url, image.thumb ?: image.url, image.width, image.height)
            }
        }
        val game = gameDao.get(gameId) ?: return emptyList()
        val title = metadataDao.getOverride(gameId)?.lookupName?.takeIf { it.isNotBlank() }
            ?: game.customTitle?.takeIf { it.isNotBlank() }
            ?: game.title
        val fallback = fallbackGame(game, title, metadataDao.match(gameId)) ?: return emptyList()
        val urls = when (kind) {
            ArtKind.COVER, ArtKind.TILE -> listOfNotNull(fallback.coverUrl) + fallback.keyArtUrls
            ArtKind.WIDE_GRID -> fallback.keyArtUrls
            ArtKind.BACKGROUND -> fallback.heroUrls
            ArtKind.LOGO -> fallback.logoUrls
        }
        return urls.distinct().take(MAX_ART_CHOICES).mapIndexed { index, url ->
            ArtChoice(index, url, url, kind.derivative.width, kind.derivative.height)
        }
    }

    override suspend fun useProviderArt(gameId: String, kind: ArtKind, choice: ArtChoice): Boolean = providerArtLock.withLock {
        withContext(ingestDispatcher) {
            if (wanted()?.gameArt != true) return@withContext false
            try {
                val bytes = fetch(choice.url, maxBytes = MetadataHttp.MAX_IMAGE_BYTES)
                keepUserArt(gameId, kind, bytes).also { kept -> if (kept) savePick(gameId, kind, choice.index) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: DownloadsStopped) {
                false
            } catch (e: IOException) {
                LumenLog.w(TAG, "Provider art failed", e.message)
                false
            }
        }
    }

    private suspend fun nextProviderArtNow(gameId: String, kind: ArtKind): Boolean = withContext(ingestDispatcher) {
        try {
            val images = providerChoices(gameId, kind).map { it.url }
            if (images.isEmpty()) return@withContext false
            // the next one after the last chosen; a picture that can't be had or read is passed over
            val start = (userPick(gameId, kind) + 1).mod(images.size)
            for (step in images.indices) {
                val index = (start + step) % images.size
                val bytes = try {
                    fetch(images[index], maxBytes = MetadataHttp.MAX_IMAGE_BYTES)
                } catch (e: IOException) {
                    if (isOffline(e) || (e as? HttpStatusException)?.code == 429) throw e
                    LumenLog.w(TAG, "Provider art passed over", e.message)
                    continue
                }
                if (keepUserArt(gameId, kind, bytes)) {
                    savePick(gameId, kind, index)
                    return@withContext true
                }
            }
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: DownloadsStopped) {
            false
        } catch (e: IOException) {
            LumenLog.w(TAG, "Provider art failed", e.message)
            false
        } catch (e: JSONException) {
            LumenLog.w(TAG, "Provider art failed", e.message)
            false
        }
    }

    override suspend fun clearUserArt(gameId: String, kind: ArtKind?) = providerArtLock.withLock {
        withContext(Dispatchers.IO) {
            userFiles.clear(gameId, kind)
            if (kind == null) {
                val picks = runCatching { org.json.JSONObject(userPicksFile.readText()) }.getOrNull()
                if (picks != null) {
                    ArtKind.entries.forEach { picks.remove("$gameId|${it.name}") }
                    userPicksFile.writeText(picks.toString())
                }
            }
            publishUserArt(gameId)
        }
    }

    override suspend fun setGameOverrides(gameId: String, overrides: GameMetadataOverrides) = withContext(Dispatchers.IO) {
        val previous = metadataDao.getOverride(gameId)?.toOverrides()
        if (overrides.isEmpty) {
            metadataDao.deleteOverride(gameId)
            screenshotDirectory(gameId).deleteRecursively()
        } else {
            metadataDao.upsertOverride(overrides.toEntity(gameId))
        }
        if (previous?.screenshots != null && overrides.screenshots == null) {
            screenshotDirectory(gameId).deleteRecursively()
        }
        if (previous?.lookupName != overrides.lookupName) {
            metadataDao.match(gameId)?.takeIf { !it.manual }?.let { metadataDao.deleteMatch(gameId) }
        }
    }

    override suspend fun clearGameOverrides(gameId: String) = withContext(Dispatchers.IO) {
        metadataDao.deleteOverride(gameId)
        screenshotDirectory(gameId).deleteRecursively()
        Unit
    }

    override suspend fun addGameScreenshot(gameId: String, uri: String): Boolean = withContext(Dispatchers.IO) {
        val bytes = try {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readNBytes(MetadataHttp.MAX_IMAGE_BYTES + 1) }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: return@withContext false
        if (bytes.isEmpty() || bytes.size > MetadataHttp.MAX_IMAGE_BYTES) return@withContext false
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext false

        val directory = screenshotDirectory(gameId)
        if (!directory.exists() && !directory.mkdirs()) return@withContext false
        val bitmap = ArtProcessor.decode(bytes, Derivative.SCREENSHOT_FULL.width, Derivative.SCREENSHOT_FULL.height)
            ?: return@withContext false
        val file = File(directory, "${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.webp")
        ArtProcessor.writeWebp(bitmap, file, alpha = false)

        val current = metadataDao.getOverride(gameId)?.toOverrides() ?: GameMetadataOverrides()
        val base = current.screenshots.orEmpty()
        if (base.size >= MAX_SCREENSHOTS) {
            file.delete()
            return@withContext false
        }
        val updated = current.copy(screenshots = base + Uri.fromFile(file).toString())
        metadataDao.upsertOverride(updated.toEntity(gameId))
        true
    }

    override suspend fun removeGameScreenshot(gameId: String, uri: String) = withContext(Dispatchers.IO) {
        val current = metadataDao.getOverride(gameId)?.toOverrides() ?: GameMetadataOverrides()
        val base = current.screenshots ?: return@withContext
        val updatedScreenshots = base.filterNot { it == uri }
        val file = Uri.parse(uri).path?.let(::File)
        val directory = screenshotDirectory(gameId).canonicalFile
        if (file != null && file.canonicalFile.parentFile == directory) file.delete()
        metadataDao.upsertOverride(current.copy(screenshots = updatedScreenshots).toEntity(gameId))
    }

    private fun screenshotDirectory(gameId: String): File =
        File(customScreenshotsRoot, URLEncoder.encode(gameId, Charsets.UTF_8))

    private fun GameMetadataOverrideEntity.toOverrides() = GameMetadataOverrides(
        lookupName = lookupName,
        description = description,
        developer = developer,
        publisher = publisher,
        releaseDate = releaseDate,
        genres = genresJson?.let(MetadataMapping::decodeStrings),
        screenshots = screenshotsJson?.let(MetadataMapping::decodeStrings),
        discordArtworkUrl = discordArtworkUrl,
    )

    private fun GameMetadataOverrides.toEntity(gameId: String) = GameMetadataOverrideEntity(
        gameId = gameId,
        lookupName = lookupName,
        description = description,
        developer = developer,
        publisher = publisher,
        releaseDate = releaseDate,
        genresJson = genres?.let(MetadataMapping::encodeStrings),
        screenshotsJson = screenshots?.let(MetadataMapping::encodeStrings),
        discordArtworkUrl = discordArtworkUrl,
    )

    /** Game options > Next square art (Selene's): the next of SteamGridDB's squares for [gameId], fetched now. */
    override fun nextSquareArt(gameId: String) {
        scope.launch(ingestDispatcher) {
            val picks = runCatching { org.json.JSONObject(squarePicksFile.readText()) }.getOrDefault(org.json.JSONObject())
            picks.put(gameId, picks.optInt(gameId, 0) + 1)
            artRoot.mkdirs()
            squarePicksFile.writeText(picks.toString())
            requestIngest(listOf(gameId), force = true)
        }
    }

    /**
     * Every game's SteamGridDB square, fetched once SteamGridDB answers (rules 5: the tile as Selene's, whole). False while
     * it doesn't (the artwork server's key refused, offline): tried again at the next start. A game it has none for keeps
     * its tile.
     */
    private suspend fun fetchSquaresFromSgdb(): Boolean {
        // (at Lumen's start the download choices are still being read: wait for them, or this never ran, 2026-12-07)
        val downloads = withTimeoutOrNull(30_000) { mediaDownloads.filterNotNull().first() } ?: return false
        if (!downloads.allowed || !downloads.gameArt) return false
        val sgdb = sgdbAccess() ?: return true
        val answers = try {
            fetchTextOrNull(SteamGridDb.searchUrl("Portal", sgdb.apiBase), sgdb.headers) != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (!answers) return false
        for (row in metadataDao.getAll()) {
            if (row.status != MetadataStatus.OK || row.artEvicted) continue
            val game = gameDao.get(row.gameId) ?: continue
            val title = metadataDao.getOverride(row.gameId)?.lookupName?.takeIf { it.isNotBlank() }
                ?: game.customTitle?.takeIf { it.isNotBlank() }
                ?: game.title
            val dir = (row.heroUri ?: row.coverUri)?.let { Uri.parse(it).path }?.let(::File)?.parentFile?.takeIf { it.isDirectory } ?: continue
            val bitmap = try {
                val appId = IngestPolicy.steamAppIdOf(game) ?: metadataDao.match(row.gameId)?.takeIf { it.provider == MetadataProviders.STEAM }?.providerId?.toIntOrNull()
                val sgdbId = appId?.let { fetchTextOrNull(SteamGridDb.steamGameUrl(it, sgdb.apiBase), sgdb.headers)?.let(SteamGridDb::parseGameId) }
                    ?: searchSgdb(title, sgdb)?.providerId?.toLongOrNull()
                    ?: continue
                val urls = sgdbExtras(SteamGridDb.gridsUrl(sgdbId, square = true, sgdb.apiBase), sgdb).map { it.url }.take(MAX_ART_CHOICES)
                if (urls.isEmpty()) continue
                downloadFrom(urls, squarePick(row.gameId), Derivative.SQUARE)?.let { (index, square) ->
                    saveSquarePick(row.gameId, index)
                    square
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LumenLog.w(TAG, "Square art failed", e.message)
                null
            } ?: continue
            val target = File(dir, "square_sgdb.webp")
            val bytes = ArtProcessor.writeWebp(ArtProcessor.centerCropTo(bitmap, Derivative.SQUARE.width, Derivative.SQUARE.height), target, false)
            val old = row.squareUri?.let { Uri.parse(it).path }?.let(::File)?.takeIf { it.isFile && it != target }
            val freed = old?.length() ?: 0L
            old?.delete()
            val current = metadataDao.get(row.gameId) ?: continue
            metadataDao.upsert(current.copy(squareUri = Uri.fromFile(target).toString(), artBytes = (current.artBytes - freed + bytes).coerceAtLeast(0)))
        }
        return true
    }

    /** Every game's square tile again from its key art and logo files (else its cover), no download ([ArtProcessor.keyArtTile]). */
    private suspend fun rebuildTilesLocally() {
        for (row in metadataDao.getAll()) {
            if (row.status != MetadataStatus.OK || row.artEvicted) continue
            fun file(uri: String?) = uri?.let { Uri.parse(it).path }?.let(::File)?.takeIf { it.isFile }
            val hero = file(row.heroUri)
            val logo = file(row.logoUri)
            val cover = file(row.coverUri)
            val dir = (hero ?: cover)?.parentFile ?: continue
            val tile = try {
                val heroBitmap = hero?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
                val logoBitmap = logo?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
                val coverBitmap = cover?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
                when {
                    coverBitmap != null -> ArtProcessor.centerCropTo(coverBitmap, Derivative.SQUARE.width, Derivative.SQUARE.height)
                    heroBitmap != null && logoBitmap != null -> ArtProcessor.keyArtTile(heroBitmap, logoBitmap, Derivative.SQUARE.width)
                    else -> null
                }
            } catch (e: OutOfMemoryError) {
                null
            } ?: continue
            // a new name, so a picture already on screen from the old file isn't kept from its cache
            val target = File(dir, "tile.webp")
            val bytes = ArtProcessor.writeWebp(tile, target, false)
            val old = file(row.squareUri)?.takeIf { it != target }
            val freed = old?.length() ?: 0L
            old?.delete()
            val current = metadataDao.get(row.gameId) ?: continue
            metadataDao.upsert(current.copy(squareUri = Uri.fromFile(target).toString(), artBytes = (current.artBytes - freed + bytes).coerceAtLeast(0)))
        }
    }

    private suspend fun enqueueDue(games: List<GameEntry>) {
        if (games.isEmpty()) return
        val rows = metadataDao.getAll().associateBy { it.gameId }
        val now = clock()
        val wanted = wanted() ?: return
        val room = roomForEvicted()
        val due = games
            .filter { wanted.covers(it) }
            .filter { isDueFor(rows[it.id], now, wanted, room) || IngestPolicy.isStaleStreamHostApp(it.source.name, it.title, rows[it.id]) }
            .sortedWith(compareByDescending<GameEntry> { it.lastPlayedAtMillis ?: Long.MIN_VALUE })
            .map { it.id }
        // a failure still in its backoff: look again when it ends (only while Lumen stays open)
        val ids = games.mapTo(HashSet()) { it.id }
        nextRetryAt(rows.values.filter { it.gameId in ids }, now)?.let(::scheduleRetry)
        if (due.isEmpty()) return
        synchronized(queue) {
            due.filterNot { it in queue || it == inFlight }.forEach { queue.addLast(it) }
            publishPending()
        }
        wake.trySend(Unit)
    }

    /** The earliest time a failed game of [rows] is due again, or null when none is waiting. */
    private fun nextRetryAt(rows: Collection<MetadataEntity>, now: Long): Long? {
        val errors = rows.filter { it.status == MetadataStatus.ERROR }.map(IngestPolicy::errorRetryAt)
        val pendingArt = rows.mapNotNull { row ->
            pendingFailures[row.gameId]
                ?.takeIf {
                    row.status == MetadataStatus.OK &&
                        (row.fetchedAtMillis == IngestPolicy.ART_PENDING_FETCHED_AT || wideGridDue(row.gameId))
                }
                ?.let { it.atMillis + IngestPolicy.errorBackoff(it.attempts) }
        }
        return (errors + pendingArt).filter { it > now }.minOrNull()
    }

    /** Whether evicted art may come back: the art on disk is well under the cap ([IngestPolicy.EVICTED_REFETCH_SHARE]). */
    private suspend fun roomForEvicted(): Boolean =
        metadataDao.artUsage().sumOf { it.artBytes } < storageCapBytes * IngestPolicy.EVICTED_REFETCH_SHARE

    private fun poll(): Pair<String, Boolean>? = synchronized(queue) {
        val id = queue.removeFirstOrNull() ?: return null
        inFlight = id
        publishPending()
        id to forced.remove(id)
    }

    private fun finishInFlight() = synchronized(queue) {
        inFlight = null
        lastRunning = null
        publishPending()
    }

    /** Puts [gameId] back at the front of the queue: it wasn't fetched (the network was down). */
    private fun requeue(gameId: String, force: Boolean) = synchronized(queue) {
        queue.remove(gameId)
        queue.addFirst(gameId)
        if (force) forced += gameId
        publishPending()
    }

    private fun queued(): Int = synchronized(queue) { queue.size }

    private suspend fun drain() {
        while (true) {
            awaitRunnable()
            val wanted = wanted()
            if (wanted == null) {
                dropQueue()
                break
            }
            val (gameId, force) = poll() ?: break
            var wentOffline = false
            try {
                val row = metadataDao.get(gameId)
                val game = gameDao.get(gameId)
                val title = game?.let { it.customTitle ?: it.title }
                val staleHostApp = game != null &&
                    IngestPolicy.isStaleStreamHostApp(game.source, game.customTitle?.takeIf { it.isNotBlank() } ?: game.title, row)
                if (!force && !staleHostApp && !isDueFor(row, clock(), wanted, roomForEvicted())) continue
                val running = IngestState.Running(completed, completed + queued() + 1, title)
                lastRunning = running
                ingest.value = running
                try {
                    ingestOne(gameId, force)
                    pendingFailures.remove(gameId)
                    offlineRetries = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DownloadsStopped) {
                    dropQueue()
                    break
                } catch (e: Exception) {
                    if (isOffline(e)) {
                        // every game would fail the same way: keep the queue for later instead of marking them all failed
                        Log.i(TAG, "Network unreachable; media downloads wait")
                        wentOffline = true
                    } else {
                        failure.value = "${title ?: gameId}: ${e.message ?: e.javaClass.simpleName}"
                        recordError(gameId)
                    }
                }
            } finally {
                finishInFlight()
            }
            if (wentOffline) {
                requeue(gameId, force)
                offline = true
                completed = 0
                ingest.value = IngestState.Paused(IngestPolicy.PAUSE_OFFLINE)
                scheduleRetry(clock() + IngestPolicy.offlineRetryDelay(offlineRetries++))
                return
            }
            completed++
        }
        completed = 0
        if (pauseReason.value == null) ingest.value = pausedState() ?: IngestState.Idle
    }

    /** A failure saying the device couldn't reach the network at all, rather than one provider failing. */
    private fun isOffline(e: Throwable): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is UnknownHostException || cause is ConnectException || cause is NoRouteToHostException) return true
            if (cause is SocketTimeoutException && cause.message?.contains("connect", ignoreCase = true) == true) return true
            cause = cause.cause
        }
        return false
    }

    /**
     * Waits while ingest is paused (a game, the screen, or the player's Pause). Also returns when downloads are
     * withdrawn, so the caller's consent check stops a game that was in flight instead of leaving it in [artPending]
     * until the pause ends. A game paused between two requests just waits: its files go to a new folder and its row is
     * written only once all of them are in, so nothing half-fetched counts as done, and it carries on where it was.
     */
    private suspend fun awaitRunnable() {
        val presenceArtworkRequest = currentCoroutineContext()[PresenceArtworkRequest] != null
        ingest.value = pausedState() ?: return
        combine(pauseReason, mediaDownloads) { paused, downloads ->
            downloads?.allowed != true ||
                (!downloads.paused && (paused == null || presenceArtworkRequest && paused == IngestPolicy.PAUSE_GAME_RUNNING))
        }.first { it }
        val running = lastRunning
        if (!presenceArtworkRequest && inFlight != null && running != null) {
            ingest.update { if (it is IngestState.Paused || it == IngestState.Idle) running else it }
        }
    }

    private fun isDueFor(row: MetadataEntity?, now: Long, wanted: MediaDownloads, roomForEvicted: Boolean): Boolean =
        IngestPolicy.isDue(row, now, wanted.gameArt, roomForEvicted, row?.let { pendingFailures[it.gameId] }) ||
            (wanted.gameArt && row != null && IngestPolicy.isLogoRetryDue(row, now)) ||
            (wanted.gameArt && row?.status == MetadataStatus.OK && !row.artEvicted && wideGridDue(row.gameId) &&
                pendingFailures[row.gameId]?.let { now - it.atMillis >= IngestPolicy.errorBackoff(it.attempts) } != false)

    private fun wideGridDue(gameId: String): Boolean {
        val dir = gameDir(gameId)
        if (File(dir, WIDE_GRID_FILE).isFile && !File(dir, WIDE_GRID_FALLBACK).isFile) return false
        val checked = File(dir, WIDE_GRID_CHECKED)
        if (!checked.isFile) return true
        val checkedAt = checked.readText().toLongOrNull() ?: return true
        return clock() - checkedAt >= IngestPolicy.NOT_FOUND_RETRY_MS
    }

    private suspend fun wideGridGameId(game: GameEntity, title: String, sgdb: SgdbAccess, match: MetadataMatchEntity?): Long? =
        match?.takeIf { it.provider == MetadataProviders.STEAMGRIDDB }?.providerId?.toLongOrNull()
            ?: (IngestPolicy.steamAppIdOf(game) ?: match?.takeIf { it.provider == MetadataProviders.STEAM }?.providerId?.toIntOrNull())
                ?.let { fetchTextOrNull(SteamGridDb.steamGameUrl(it, sgdb.apiBase), sgdb.headers)?.let(SteamGridDb::parseGameId) }
            ?: searchSgdb(title, sgdb)?.providerId?.toLongOrNull()

    private fun isWideGrid(image: SgdbImage): Boolean =
        image.width == 920 && image.height == 430 || image.width == 460 && image.height == 215

    private suspend fun fallbackGame(game: GameEntity, title: String, match: MetadataMatchEntity?): IgdbGame? {
        if (match?.manual == true && match.provider == MetadataProviders.NONE) return null
        if (match?.manual != true && IngestPolicy.isStreamHostApp(game.source, title)) return null
        val platforms = dev.odinportal.lumen.core.library.Emulation.igdbPlatformsFor(game.source, game.launchExtras)
        val id = match?.igdbId
            ?: match?.takeIf { it.provider == MetadataProviders.IGDB }?.providerId?.toLongOrNull()
            ?: (if (platforms != null) searchIgdb(title, platforms) else searchIgdbFor(game, title))?.igdbId
        return id?.let { igdb.game(it) }
    }

    private suspend fun refreshWideGrid(row: MetadataEntity, game: GameEntity, title: String) {
        if (!wideGridDue(row.gameId)) return
        val sgdb = sgdbAccess()
        val match = metadataDao.match(row.gameId)
        val sgdbId = sgdb?.let { wideGridGameId(game, title, it, match) }
        val images = if (sgdb != null && sgdbId != null) sgdbImages(SteamGridDb.wideGridsUrl(sgdbId, sgdb.apiBase), sgdb) else emptyList()
        var bitmap: Bitmap? = null
        for (image in images.filter(::isWideGrid).take(MAX_CANDIDATES)) {
            val candidate = downloadFirst(listOf(image.url), Derivative.WIDE_GRID) ?: continue
            if (candidate.width.toLong() * 430 == candidate.height.toLong() * 920) {
                bitmap = candidate
                break
            }
            candidate.recycle()
        }
        val fallback = bitmap == null
        if (fallback) {
            for (url in fallbackGame(game, title, match)?.keyArtUrls.orEmpty().distinct().take(MAX_IGDB_HEROES)) {
                val candidate = downloadFirst(listOf(url), Derivative.WIDE_GRID) ?: continue
                if (candidate.width.toLong() * 4 >= candidate.height.toLong() * 5) {
                    bitmap = candidate
                    break
                }
                candidate.recycle()
            }
        }
        val current = metadataDao.get(row.gameId)
        if (current == null || current.status != MetadataStatus.OK || current.artEvicted || metadataDao.match(row.gameId) != match) {
            bitmap?.recycle()
            return
        }
        val dir = gameDir(row.gameId)
        dir.mkdirs()
        val target = File(dir, WIDE_GRID_FILE)
        val oldBytes = target.takeIf { it.isFile }?.length() ?: 0L
        if (bitmap == null) {
            val checkedAt = clock()
            File(dir, WIDE_GRID_CHECKED).writeText(checkedAt.toString())
            scheduleRetry(checkedAt + IngestPolicy.NOT_FOUND_RETRY_MS)
            return
        }
        val output = if (fallback) {
            ArtProcessor.centerCropTo(bitmap, Derivative.WIDE_GRID.width, Derivative.WIDE_GRID.height)
        } else {
            ArtProcessor.fitTo(bitmap, Derivative.WIDE_GRID.width, Derivative.WIDE_GRID.height)
        }
        val bytes = ArtProcessor.writeWebp(output, target, alpha = false)
        if (output !== bitmap) output.recycle()
        bitmap.recycle()
        if (fallback) {
            File(dir, WIDE_GRID_FALLBACK).writeText("1")
            val checkedAt = clock()
            File(dir, WIDE_GRID_CHECKED).writeText(checkedAt.toString())
            scheduleRetry(checkedAt + IngestPolicy.NOT_FOUND_RETRY_MS)
        } else {
            File(dir, WIDE_GRID_FALLBACK).delete()
            File(dir, WIDE_GRID_CHECKED).delete()
        }
        evictFor(row.gameId, (current.artBytes - oldBytes + bytes).coerceAtLeast(0))
        metadataDao.upsert(current.copy(artBytes = (current.artBytes - oldBytes + bytes).coerceAtLeast(0)))
    }

    private suspend fun recordError(gameId: String) {
        val existing = metadataDao.get(gameId)
        if (existing?.status == MetadataStatus.OK) {
            // the row keeps its details; one still waiting for its art backs off in memory instead
            if (existing.fetchedAtMillis == IngestPolicy.ART_PENDING_FETCHED_AT || existing.artEvicted ||
                wideGridDue(gameId)
            ) {
                val attempts = (pendingFailures[gameId]?.attempts ?: 0) + 1
                val at = clock()
                pendingFailures[gameId] = IngestPolicy.PendingFailure(attempts, at)
                scheduleRetry(at + IngestPolicy.errorBackoff(attempts))
            }
            return
        }
        scheduleRetry(clock() + IngestPolicy.errorBackoff((existing?.attempts ?: 0) + 1))
        metadataDao.upsert(MetadataMapping.statusRow(gameId, MetadataStatus.ERROR, (existing?.attempts ?: 0) + 1, clock()))
    }

    private data class Match(
        val provider: String,
        val providerId: String?,
        val title: String?,
        val byTitle: Boolean,
        val igdbId: Long? = null,
    )

    private data class Collected(
        val source: String,
        val description: String? = null,
        val developer: String? = null,
        val publisher: String? = null,
        val releaseDate: String? = null,
        val genres: List<String> = emptyList(),
        val coverUrls: List<String> = emptyList(),
        val heroUrls: List<String> = emptyList(),
        val logoUrls: List<String> = emptyList(),
        val squareUrls: List<String> = emptyList(),
        val headerUrl: String? = null,
        val screenshotUrls: List<String> = emptyList(),
        val sgdbGameId: Long? = null,
        val criticScore: Int? = null,
        val communityScore: Int? = null,
        /** The Steam app the game is (or IGDB links it to), whose app info can name art the store doesn't. */
        val steamAppId: Int? = null,
    ) {
        /** The text without a single image URL: what is kept with Game art off. */
        fun withoutImages(): Collected = copy(
            coverUrls = emptyList(),
            heroUrls = emptyList(),
            logoUrls = emptyList(),
            squareUrls = emptyList(),
            headerUrl = null,
            screenshotUrls = emptyList(),
            sgdbGameId = null,
            steamAppId = null,
        )
    }

    private suspend fun ingestOne(gameId: String, force: Boolean) {
        val wanted = wanted() ?: throw DownloadsStopped()
        val game = gameDao.get(gameId) ?: return
        val existing = metadataDao.get(gameId)
        val title = metadataDao.getOverride(gameId)?.lookupName?.takeIf { it.isNotBlank() }
            ?: game.customTitle?.takeIf { it.isNotBlank() }
            ?: game.title
        val staleHostApp = IngestPolicy.isStaleStreamHostApp(game.source, title, existing) && metadataDao.match(gameId)?.manual != true
        if (!force && !staleHostApp && !IngestPolicy.isDue(existing, clock(), wanted.gameArt, roomForEvicted())) {
            if (wanted.gameArt && existing != null && IngestPolicy.isLogoRetryDue(existing, clock())) {
                refreshLogo(existing, game, title, sgdbAccess())
            }
            if (wanted.gameArt) {
                val latest = metadataDao.get(gameId)
                if (latest != null && latest.status == MetadataStatus.OK && !latest.artEvicted) refreshWideGrid(latest, game, title)
            }
            return
        }
        if (!force && copySiblingArt(game, wanted)) {
            metadataDao.get(gameId)?.let { refreshWideGrid(it, game, title) }
            return
        }
        val sgdb = if (wanted.gameArt) sgdbAccess() else null

        var match = resolveMatch(game, title, sgdb, force)
        var collected = collect(match, title, sgdb)
        if (collected == null && match.provider == MetadataProviders.STEAM && match.byTitle) {
            match = searchIgdbFor(game, title)
                ?: sgdb?.let { searchSgdb(title, it) }
                ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
            saveMatch(gameId, match)
            collected = collect(match, title, sgdb)
        }
        if (!wanted.gameArt) collected = collected?.withoutImages()
        val igdbGap = if (wanted.gameArt && collected?.source == MetadataProviders.STEAM) steamGapFiller(gameId, title, match.igdbId) else null

        val local = localArt.load(game)
        if (collected == null && local == null) {
            // a host app's old store data goes even with no box art to replace it
            if (existing?.status != MetadataStatus.OK || staleHostApp) {
                metadataDao.upsert(MetadataMapping.statusRow(gameId, MetadataStatus.NOT_FOUND, 0, clock()))
            }
            return
        }

        val now = clock()
        val stamp = now.toString(36)
        val gameDir = gameDir(gameId)
        val dir = File(gameDir, stamp)
        val built = try {
            buildArt(dir, collected, local, sgdb, igdbGap, squarePick(gameId))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
        built.squarePick?.let { saveSquarePick(gameId, it) }
        val wideFile = File(gameDir, WIDE_GRID_FILE)
        val wideBytes = if (force) {
            wideFile.delete()
            File(gameDir, WIDE_GRID_CHECKED).delete()
            File(gameDir, WIDE_GRID_FALLBACK).delete()
            0L
        } else {
            wideFile.takeIf { it.isFile }?.length() ?: 0L
        }
        evictFor(gameId, built.bytes + wideBytes)
        val metadata = GameMetadata(
            gameId = gameId,
            description = collected?.description,
            developer = collected?.developer,
            publisher = collected?.publisher,
            releaseDate = collected?.releaseDate,
            genres = collected?.genres.orEmpty(),
            coverUri = built.cover,
            squareUri = built.square,
            heroUri = built.hero,
            heroBlurUri = built.heroBlur,
            logoUri = built.logo,
            screenshotUris = built.screenshots,
            screenshotFullUris = built.screenshotsFull,
            dominantColor = built.dominantColor,
            heroBrightness = built.heroBrightness,
            source = collected?.source ?: MetadataProviders.LOCAL,
            fetchedAtMillis = if (wanted.gameArt) now else IngestPolicy.ART_PENDING_FETCHED_AT,
            criticScore = collected?.criticScore,
            communityScore = collected?.communityScore,
        )
        metadataDao.upsert(MetadataMapping.toEntity(metadata, built.bytes + wideBytes))
        gameDir.listFiles()?.filter { it.isDirectory && it.name != stamp }?.forEach { it.deleteRecursively() }
        if (wanted.gameArt) metadataDao.get(gameId)?.let { refreshWideGrid(it, game, title) }
    }

    /**
     * GameNative's and DroidDeck's copies of a Steam game (a player on Reddit, 2026-12-09: a big library in both fetched
     * every game's art twice): when the other copy has fresh Steam art, and neither was renamed, matched by hand or moved
     * to another square, that art is copied over on the device instead of fetched again. Both copies need art: the tile
     * shows whichever copy [dev.odinportal.lumen.core.library.GameCopies.rank] puts first. False when it can't be copied.
     */
    private suspend fun copySiblingArt(game: GameEntity, wanted: MediaDownloads): Boolean {
        val siblingId = steamSiblingId(game.id) ?: return false
        if (!wanted.gameArt || !game.customTitle.isNullOrBlank()) return false
        val sibling = gameDao.get(siblingId) ?: return false
        if (!sibling.customTitle.isNullOrBlank()) return false
        val row = metadataDao.get(siblingId) ?: return false
        if (row.status != MetadataStatus.OK || row.source != MetadataProviders.STEAM || row.artEvicted) return false
        if (IngestPolicy.isDue(row, clock(), artWanted = true)) return false
        if (metadataDao.match(game.id)?.manual == true || metadataDao.match(siblingId)?.manual == true) return false
        if (squarePick(game.id) != squarePick(siblingId)) return false
        val files = MetadataMapping.artFiles(row)
        val from = files.firstOrNull()?.parentFile ?: return false
        if (files.any { it.parentFile != from || !it.isFile }) return false
        val stamp = clock().toString(36)
        val gameDir = gameDir(game.id)
        val dir = File(gameDir, stamp)
        val copied = withContext(Dispatchers.IO) {
            try {
                dir.mkdirs()
                files.distinct().forEach { it.copyTo(File(dir, it.name), overwrite = true) }
                listOf(WIDE_GRID_FILE, WIDE_GRID_CHECKED, WIDE_GRID_FALLBACK).forEach { name ->
                    File(gameDir, name).delete()
                    File(gameDir(siblingId), name).takeIf { it.isFile }?.copyTo(File(gameDir, name), overwrite = true)
                }
                true
            } catch (e: IOException) {
                dir.deleteRecursively()
                false
            }
        }
        if (!copied) return false
        fun moved(uri: String?): String? = uri?.let { u ->
            MetadataMapping.localFile(u)?.let { Uri.fromFile(File(dir, it.name)).toString() } ?: u
        }
        fun movedList(json: String) = MetadataMapping.encodeStrings(MetadataMapping.decodeStrings(json).map { moved(it) ?: it })
        evictFor(game.id, row.artBytes)
        metadataDao.upsert(
            row.copy(
                gameId = game.id,
                coverUri = moved(row.coverUri),
                squareUri = moved(row.squareUri),
                heroUri = moved(row.heroUri),
                heroBlurUri = moved(row.heroBlurUri),
                logoUri = moved(row.logoUri),
                screenshotsJson = movedList(row.screenshotsJson),
                screenshotsFullJson = movedList(row.screenshotsFullJson),
            ),
        )
        metadataDao.match(siblingId)?.let { metadataDao.upsertMatch(it.copy(gameId = game.id, updatedAt = clock())) }
        gameDir.listFiles()?.filter { it.isDirectory && it.name != stamp }?.forEach { it.deleteRecursively() }
        return true
    }

    private suspend fun resolveMatch(game: GameEntity, title: String, sgdb: SgdbAccess?, force: Boolean): Match {
        val hasCustomLookupName = metadataDao.getOverride(game.id)?.lookupName?.isNotBlank() == true
        val knownAppId = if (hasCustomLookupName) null else IngestPolicy.steamAppIdOf(game)
        val stored = metadataDao.match(game.id)
        // a streaming host's own app (Desktop...): Moonlight's box art only, never a game of the same name
        if (stored?.manual != true && IngestPolicy.isStreamHostApp(game.source, title)) {
            return Match(MetadataProviders.NONE, null, null, byTitle = true).also { saveMatch(game.id, it) }
        }
        if (stored != null && (stored.manual || (!force && stored.provider != MetadataProviders.NONE))) {
            return Match(
                stored.provider,
                stored.providerId,
                stored.matchedTitle,
                byTitle = !stored.manual && knownAppId == null,
                igdbId = stored.igdbId,
            )
        }
        // a ROM's art comes only from games on its console (Steam's store and SteamGridDB don't know consoles)
        val romPlatforms = dev.odinportal.lumen.core.library.Emulation.igdbPlatformsFor(game.source, game.launchExtras)
        val match = when {
            knownAppId != null -> Match(MetadataProviders.STEAM, knownAppId.toString(), title, byTitle = false)
            romPlatforms != null -> searchIgdb(title, romPlatforms) ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
            else -> searchSteam(title)
                ?: searchIgdbFor(game, title)
                ?: sgdb?.let { searchSgdb(title, it) }
                ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
        }
        saveMatch(game.id, match)
        return match
    }

    private suspend fun saveMatch(gameId: String, match: Match) {
        val stored = metadataDao.match(gameId)
        if (stored?.manual == true) return
        metadataDao.upsertMatch(
            MetadataMatchEntity(gameId, match.provider, match.providerId, match.title, manual = false, updatedAt = clock(), igdbId = match.igdbId),
        )
    }

    private suspend fun collect(match: Match, title: String, sgdb: SgdbAccess?): Collected? = when (match.provider) {
        MetadataProviders.STEAM -> collectSteam(match.providerId!!.toInt(), sgdb, match.byTitle)
        MetadataProviders.IGDB -> collectIgdb(match.providerId!!.toLong(), title, sgdb)
        MetadataProviders.STEAMGRIDDB -> sgdb?.let { collectSgdb(match.providerId!!.toLong(), it) }
        else -> null
    }

    /** The exactly named IGDB game (Selene's normalisation), trying the name without tags or marks second. */
    private suspend fun searchIgdb(title: String, platforms: Set<String>? = null): Match? {
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val id = igdb.findExact(name, platforms) ?: continue
            return Match(MetadataProviders.IGDB, id.toString(), name, byTitle = true, igdbId = id)
        }
        return null
    }

    /**
     * [searchIgdb], then for an Android app the IGDB game that links to its package on Google Play, so a launcher label
     * that differs from IGDB's name still finds the game (and only that game).
     */
    private suspend fun searchIgdbFor(game: GameEntity, title: String): Match? {
        searchIgdb(title)?.let { return it }
        if (game.source != GameSource.ANDROID_NATIVE.name || game.packageName.isBlank()) return null
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val id = igdb.findByPackage(name, game.packageName) ?: continue
            return Match(MetadataProviders.IGDB, id.toString(), name, byTitle = true, igdbId = id)
        }
        return null
    }

    /**
     * IGDB's hero and logo for a Steam game whose own are missing, fetched only when a gap shows up and at most once.
     * IGDB failing here must not lose the Steam metadata, so it is reported and treated as no fill.
     */
    private fun steamGapFiller(gameId: String, title: String, knownIgdbId: Long?): suspend () -> IgdbGame? {
        var fetched = false
        var result: IgdbGame? = null
        return gap@{
            if (fetched) return@gap result
            fetched = true
            val game = try {
                val id = knownIgdbId ?: searchIgdb(title)?.igdbId
                id?.let { igdb.game(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                reportSideFailure("IGDB gap fill for $title", e)
                null
            }
            if (game != null && game.id != knownIgdbId) metadataDao.setIgdbId(gameId, game.id)
            result = game
            game
        }
    }

    private fun reportSideFailure(what: String, e: Exception) {
        LumenLog.w(TAG, "Side lookup failed", what, e)
        failure.value = "$what: ${e.message ?: e.javaClass.simpleName}"
    }

    private suspend fun searchSteam(title: String): Match? {
        val names = listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()
        for (name in names) {
            val candidates = SteamStore.parseSearch(fetchText(SteamStore.searchUrl(name)))
            val id = TitleMatcher.select(name, candidates) ?: continue
            return Match(MetadataProviders.STEAM, id, candidates.first { it.id == id }.name, byTitle = true)
        }
        return null
    }

    private suspend fun searchSgdb(title: String, sgdb: SgdbAccess): Match? {
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val json = fetchTextOrNull(SteamGridDb.searchUrl(name, sgdb.apiBase), sgdb.headers) ?: continue
            val id = SteamGridDb.parseSearchExact(json, name) ?: continue
            return Match(MetadataProviders.STEAMGRIDDB, id.toString(), name, byTitle = true)
        }
        return null
    }

    private suspend fun collectSteam(appId: Int, sgdb: SgdbAccess?, byTitle: Boolean): Collected? {
        val details = fetchTextOrNull(SteamStore.appDetailsUrl(appId))?.let { SteamStore.parseAppDetails(appId, it) }
        if (byTitle && (details == null || (details.type != null && details.type != "game"))) return null
        val assets = fetchTextOrNull(SteamStore.getItemsUrl(appId))?.let(SteamStore::parseAssets)
        val sgdbGameId = sgdb?.let {
            optional("SteamGridDB lookup") { fetchTextOrNull(SteamGridDb.steamGameUrl(appId, it.apiBase), it.headers)?.let(SteamGridDb::parseGameId) }
        }
        val squares = if (sgdb != null && sgdbGameId != null) sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb) else emptyList()
        return Collected(
            source = MetadataProviders.STEAM,
            description = details?.description,
            developer = details?.developer,
            publisher = details?.publisher,
            releaseDate = details?.releaseDate,
            genres = details?.genres.orEmpty(),
            coverUrls = SteamStore.assetCandidates(
                appId, assets, listOf("library_capsule_2x", "library_capsule"), listOf("library_600x900_2x.jpg", "library_600x900.jpg"),
            ),
            heroUrls = SteamStore.assetCandidates(
                appId, assets, listOf("library_hero_2x", "library_hero"), listOf("library_hero_2x.jpg", "library_hero.jpg"),
            ),
            logoUrls = SteamStore.assetCandidates(appId, assets, listOf("library_logo_2x", "library_logo"), STEAM_LOGO_FILES),
            squareUrls = squares.map { it.url }.take(MAX_ART_CHOICES),
            headerUrl = details?.headerUrl ?: SteamStore.assetCandidates(appId, assets, listOf("header"), listOf("header.jpg")).first(),
            screenshotUrls = details?.screenshots.orEmpty(),
            sgdbGameId = sgdbGameId,
            criticScore = details?.metacritic,
            steamAppId = appId,
        )
    }

    private suspend fun collectSgdb(sgdbGameId: Long, sgdb: SgdbAccess): Collected {
        val grids = sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb.apiBase), sgdb)
        val squares = sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb)
        val heroes = SteamGridDb.sharpestHeroesFirst(sgdbImages(SteamGridDb.heroesUrl(sgdbGameId, sgdb.apiBase), sgdb))
        val logos = sgdbImages(SteamGridDb.logosUrl(sgdbGameId, sgdb.apiBase), sgdb).filter { it.mime != "image/jpeg" }
        return Collected(
            source = MetadataProviders.STEAMGRIDDB,
            coverUrls = grids.map { it.url }.take(MAX_CANDIDATES),
            heroUrls = heroes.map { it.url }.take(MAX_CANDIDATES),
            logoUrls = logos.map { it.url }.take(MAX_CANDIDATES),
            squareUrls = squares.map { it.url }.take(MAX_ART_CHOICES),
            sgdbGameId = sgdbGameId,
        )
    }

    private suspend fun collectIgdb(igdbId: Long, title: String, sgdb: SgdbAccess?): Collected? {
        val game = igdb.game(igdbId) ?: return null
        val sgdbGameId = sgdb?.let { optional("SteamGridDB search") { searchSgdb(title, it)?.providerId?.toLong() } }
        val squares = if (sgdb != null && sgdbGameId != null) sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb) else emptyList()
        // the background as a console shows it: the game's key art (IGDB's artworks, then SteamGridDB's heroes, made from
        // the official art), a screenshot only when neither has one (user, 2026-12-07: BotW's was a screenshot)
        val keyArt = game.keyArtUrls.take(MAX_IGDB_HEROES)
        val sgdbHeroes = if (keyArt.isEmpty() && sgdb != null && sgdbGameId != null) {
            SteamGridDb.sharpestHeroesFirst(sgdbExtras(SteamGridDb.heroesUrl(sgdbGameId, sgdb.apiBase), sgdb)).map { it.url }.take(MAX_CANDIDATES)
        } else {
            emptyList()
        }
        val screenshotHeroes = game.heroUrls.filter { it !in game.keyArtUrls }
        // the cover as a console store shows it: the official one, the Steam store's library capsule when IGDB links the
        // game to Steam, then IGDB's; SteamGridDB's community grids only when neither has one, as its most voted are often
        // fan-made console cases and Steam templates (user, 2026-12-07: Forza Horizon 6 got a Nintendo DS case)
        val steamCovers = game.steamAppId?.let { appId ->
            val assets = optional("Steam assets") { fetchTextOrNull(SteamStore.getItemsUrl(appId))?.let(SteamStore::parseAssets) }
            SteamStore.assetCandidates(appId, assets, listOf("library_capsule_2x", "library_capsule"), listOf("library_600x900_2x.jpg", "library_600x900.jpg"))
        }.orEmpty()
        val englishCovers = if (sgdb != null && sgdbGameId != null) {
            sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb.apiBase), sgdb).filter { it.english }.map { it.url }.take(MAX_CANDIDATES)
        } else {
            emptyList()
        }
        val igdbCover = listOfNotNull(game.coverUrl)
        return Collected(
            source = MetadataProviders.IGDB,
            description = game.summary,
            developer = game.developer,
            publisher = game.publisher,
            releaseDate = game.releaseDate,
            genres = game.genres,
            coverUrls = steamCovers + igdbCover + englishCovers,
            heroUrls = (keyArt + sgdbHeroes + screenshotHeroes).take(MAX_IGDB_HEROES + MAX_CANDIDATES),
            // IGDB's logos, then the unhashed logo of the Steam app IGDB links the game to (an Android port of a Steam game)
            logoUrls = game.logoUrls + game.steamAppId?.let { SteamStore.assetCandidates(it, null, emptyList(), STEAM_LOGO_FILES) }.orEmpty(),
            squareUrls = squares.map { it.url }.take(MAX_ART_CHOICES),
            screenshotUrls = game.screenshotUrls,
            sgdbGameId = sgdbGameId,
            criticScore = game.criticScore,
            communityScore = game.communityScore,
            steamAppId = game.steamAppId,
        )
    }

    private suspend fun sgdbImages(url: String, sgdb: SgdbAccess): List<SgdbImage> =
        fetchTextOrNull(url, sgdb.headers)?.let(SteamGridDb::parseImages).orEmpty()

    /** [sgdbImages] filling a gap another provider left: SteamGridDB (or the artwork server) failing costs nothing. */
    private suspend fun sgdbExtras(url: String, sgdb: SgdbAccess): List<SgdbImage> =
        optional("SteamGridDB images") { sgdbImages(url, sgdb) }.orEmpty()

    /**
     * [block], or null when it fails for any reason but the network being down: an extra (a screenshot,
     * a SteamGridDB gap fill) that fails once never costs the game its cover. The network being down still stops the
     * game, so the queue waits for it instead of storing a game without its pictures.
     */
    private suspend fun <T> optional(what: String, block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        if (isOffline(e)) throw e
        LumenLog.w(TAG, "$what failed", e.message)
        null
    } catch (e: JSONException) {
        LumenLog.w(TAG, "$what failed", e.message)
        null
    }

    private class BuiltArt(
        val cover: String?,
        val square: String?,
        val hero: String?,
        val heroBlur: String?,
        val logo: String?,
        val screenshots: List<String>,
        val screenshotsFull: List<String>,
        val dominantColor: Int?,
        val heroBrightness: Float?,
        val bytes: Long,
        /** Which of SteamGridDB's squares the tile is, when it is one. */
        val squarePick: Int?,
    )

    private suspend fun buildArt(
        dir: File,
        collected: Collected?,
        local: LocalArt?,
        sgdb: SgdbAccess?,
        igdbGap: (suspend () -> IgdbGame?)?,
        /** Which of SteamGridDB's squares (Game options > Next square art), counted from the best voted. */
        squarePick: Int = 0,
    ): BuiltArt {
        var bytes = 0L
        fun write(bitmap: Bitmap, name: String, alpha: Boolean = false): String {
            val file = File(dir, name)
            bytes += ArtProcessor.writeWebp(bitmap, file, alpha)
            return Uri.fromFile(file).toString()
        }

        val c = collected
        val sgdbGameId = c?.sgdbGameId?.takeIf { sgdb != null && c.source != MetadataProviders.STEAMGRIDDB }
        var coverSource = c?.let { officialFirst(it, it.coverUrls, SteamLibraryArt::capsule, Derivative.COVER) }
        if (coverSource == null && sgdbGameId != null) {
            val grids = sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb!!.apiBase), sgdb)
            coverSource = optional("SteamGridDB cover") { downloadFirst(grids.map { it.url }.take(MAX_CANDIDATES), Derivative.COVER) }
        }
        if (coverSource == null) coverSource = local?.takeIf { it.isCover }?.bitmap
        val screenshotUrls = c?.screenshotUrls.orEmpty().take(MAX_SCREENSHOTS)
        var firstScreenshot: Bitmap? = null
        var heroSource = c?.let { officialFirst(it, it.heroUrls, SteamLibraryArt::hero, Derivative.HERO) }
        if (heroSource == null && igdbGap != null) {
            heroSource = igdbGap()?.let { downloadFirst(it.heroUrls.take(MAX_IGDB_HEROES), Derivative.HERO) }
        }
        if (heroSource == null && sgdbGameId != null) {
            val heroes = SteamGridDb.sharpestHeroesFirst(sgdbExtras(SteamGridDb.heroesUrl(sgdbGameId, sgdb!!.apiBase), sgdb))
            heroSource = optional("SteamGridDB hero") { downloadFirst(heroes.map { it.url }.take(MAX_CANDIDATES), Derivative.HERO) }
        }
        if (heroSource == null && screenshotUrls.isNotEmpty()) {
            firstScreenshot = optional("Screenshot") { downloadFirst(listOf(screenshotUrls.first()), Derivative.SCREENSHOT_FULL) }
            heroSource = firstScreenshot
        }
        // the tile as Selene's (SquareFetch, user 2026-12-07): SteamGridDB's square picture whole, the best voted (a JPEG on a
        // tie: a PNG is often the app's icon), or the one Next square art moved on to; never a cut
        val squareChoice = c?.squareUrls?.takeIf { it.isNotEmpty() }?.let { urls ->
            optional("Square art") { downloadFrom(urls, squarePick, Derivative.SQUARE) }
        }
        val squareSource = squareChoice?.value
        val logoSource = findLogo(c, igdbGap, sgdb)
        val header = if (coverSource == null || heroSource == null) c?.headerUrl?.let { optional("Header") { downloadFirst(listOf(it), Derivative.SQUARE) } } else null
        val icon = local?.takeIf { !it.isCover }?.bitmap

        val tintSource = coverSource ?: heroSource ?: squareSource ?: icon ?: header
        val tint = tintSource?.let { ArtMath.dominantColor(ArtProcessor.samplePixels(it, 32, 32)) }

        val coverOut = when {
            coverSource != null -> ArtProcessor.centerCropTo(coverSource, Derivative.COVER.width, Derivative.COVER.height)
            icon != null -> ArtProcessor.composed(icon, Derivative.COVER.width, Derivative.COVER.height, tint, ICON_FRACTION)
            header != null -> ArtProcessor.composed(header, Derivative.COVER.width, Derivative.COVER.height, tint, WIDE_FRACTION)
            squareSource != null -> ArtProcessor.composed(squareSource, Derivative.COVER.width, Derivative.COVER.height, tint, WIDE_FRACTION)
            else -> null
        }
        // a console store's tile: the key art with the game's logo; else the whole cover; a community square only without both
        val keyArt = heroSource?.takeIf { it !== firstScreenshot }
        val squareOut = when {
            // exactly Selene's (GameFacts.SquarePath, else "the cover filling the square", UniformToFill): SteamGridDB's square,
            // else the cover filling the square from its middle
            squareSource != null -> ArtProcessor.centerCropTo(squareSource, Derivative.SQUARE.width, Derivative.SQUARE.height)
            coverSource != null -> ArtProcessor.centerCropTo(coverSource, Derivative.SQUARE.width, Derivative.SQUARE.height)
            keyArt != null && logoSource != null -> ArtProcessor.keyArtTile(keyArt, logoSource, Derivative.SQUARE.width)
            icon != null -> ArtProcessor.centerCropTo(icon, Derivative.SQUARE.width, Derivative.SQUARE.height)
            header != null -> ArtProcessor.composed(header, Derivative.SQUARE.width, Derivative.SQUARE.height, tint, WIDE_FRACTION)
            else -> null
        }
        val heroOut = when {
            heroSource != null -> ArtProcessor.centerCropTo(heroSource, Derivative.HERO.width, Derivative.HERO.height)
            else -> (icon ?: coverSource ?: header ?: squareSource)
                ?.let { ArtProcessor.backdrop(it, Derivative.HERO.width, Derivative.HERO.height, tint) }
        }

        val cover = coverOut?.let { write(it, "cover.webp") }
        val square = squareOut?.let { write(it, "square.webp") }
        val hero = heroOut?.let { write(it, "hero.webp") }
        val heroBlur = heroOut?.let {
            write(ArtProcessor.blurred(it, Derivative.HERO_BLUR.width, Derivative.HERO_BLUR.height, HERO_BLUR_RADIUS), "hero_blur.webp")
        }
        val heroBrightness = heroOut?.let { ArtMath.brightness(ArtProcessor.samplePixels(it, 64, 36)) }
        val logo = logoSource?.let { write(ArtProcessor.fitTo(it, Derivative.LOGO.width, Derivative.LOGO.height), "logo.webp", alpha = true) }
        if (heroSource !== firstScreenshot) heroSource?.recycle()

        val thumbs = mutableListOf<String>()
        val fulls = mutableListOf<String>()
        screenshotUrls.forEachIndexed { index, url ->
            val shot = (if (index == 0) firstScreenshot?.takeUnless { it.isRecycled } else null)
                ?: optional("Screenshot") { downloadFirst(listOf(url), Derivative.SCREENSHOT_FULL) }
                ?: return@forEachIndexed
            thumbs += write(
                ArtProcessor.centerCropTo(shot, Derivative.SCREENSHOT_THUMB.width, Derivative.SCREENSHOT_THUMB.height),
                "shot_$index.webp",
            )
            if (index < MAX_FULL_SCREENSHOTS) {
                fulls += write(
                    ArtProcessor.centerCropTo(shot, Derivative.SCREENSHOT_FULL.width, Derivative.SCREENSHOT_FULL.height),
                    "shot_${index}_full.webp",
                )
            }
            shot.recycle()
        }

        return BuiltArt(
            cover = cover,
            square = square,
            hero = hero,
            heroBlur = heroBlur,
            logo = logo,
            screenshots = thumbs,
            screenshotsFull = fulls,
            dominantColor = tint,
            heroBrightness = heroBrightness,
            bytes = bytes,
            squarePick = squareChoice?.index,
        )
    }

    /**
     * The first see-through logo: the provider's own, then the one Steam's app info names (hashed folders), then IGDB's
     * for a Steam game ([igdbGap]), then SteamGridDB's with the user's key.
     */
    private suspend fun findLogo(c: Collected?, igdbGap: (suspend () -> IgdbGame?)?, sgdb: SgdbAccess?): Bitmap? {
        var logo = c?.let { officialFirst(it, it.logoUrls, SteamLibraryArt::logo, Derivative.LOGO) }
        if (logo == null && igdbGap != null) {
            logo = igdbGap()?.let { downloadFirst(it.logoUrls, Derivative.LOGO) }
        }
        val sgdbGameId = c?.sgdbGameId?.takeIf { sgdb != null && c.source != MetadataProviders.STEAMGRIDDB }
        if (logo == null && sgdbGameId != null) {
            val logos = sgdbExtras(SteamGridDb.logosUrl(sgdbGameId, sgdb!!.apiBase), sgdb).filter { it.mime != "image/jpeg" }
            logo = optional("SteamGridDB logo") { downloadFirst(logos.map { it.url }.take(MAX_CANDIDATES), Derivative.LOGO) }
        }
        return logo
    }

    /**
     * A logo-only look for a matched game whose art has none ([IngestPolicy.isLogoRetryDue]). It asks the same sources
     * as a full fetch (text and image lists only, no other picture is downloaded) and writes the logo beside the game's
     * art. A look that finds nothing, or fails, is counted in [MetadataEntity.attempts] so the next one waits longer.
     */
    private suspend fun refreshLogo(row: MetadataEntity, game: GameEntity, title: String, sgdb: SgdbAccess?) {
        val logo = try {
            val match = resolveMatch(game, title, sgdb, force = false)
            val collected = collect(match, title, sgdb)
            val gap = if (collected?.source == MetadataProviders.STEAM) steamGapFiller(game.id, title, match.igdbId) else null
            collected?.let { findLogo(it, gap, sgdb) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadsStopped) {
            throw e
        } catch (e: Exception) {
            countLogoLook(row.gameId)
            throw e
        }
        if (logo == null) {
            countLogoLook(row.gameId)
            return
        }
        val current = metadataDao.get(row.gameId)
            ?.takeIf { it.status == MetadataStatus.OK && it.logoUri == null && !it.artEvicted }
        if (current == null) {
            logo.recycle()
            return
        }
        val dir = MetadataMapping.artFiles(current).firstOrNull()?.parentFile?.takeIf { it.isDirectory }
            ?: File(gameDir(row.gameId), clock().toString(36))
        dir.mkdirs()
        val file = File(dir, "logo.webp")
        val bytes = ArtProcessor.writeWebp(ArtProcessor.fitTo(logo, Derivative.LOGO.width, Derivative.LOGO.height), file, true)
        logo.recycle()
        evictFor(row.gameId, bytes)
        metadataDao.upsert(current.copy(logoUri = Uri.fromFile(file).toString(), artBytes = current.artBytes + bytes, attempts = 0))
    }

    private suspend fun countLogoLook(gameId: String) {
        val current = metadataDao.get(gameId)?.takeIf { it.status == MetadataStatus.OK } ?: return
        metadataDao.upsert(current.copy(attempts = current.attempts + 1))
    }

    /**
     * The [pick]ed art Steam's app info lists for [c]'s Steam app, minus the URLs already [tried]; empty when the game
     * has no Steam app or the mirror has nothing (it never fails the ingest).
     */
    /**
     * The first of [urls] that downloads, the current official art first: the providers' named files, then the hashed
     * ones Steam's app info names, and only then Steam's unhashed files (an app's first upload, which Steam keeps serving
     * after the art changed: Hades II's still says Early Access) and SteamGridDB's community art.
     */
    private suspend fun officialFirst(c: Collected, urls: List<String>, pick: (SteamLibraryArt) -> List<String>, target: Derivative): Bitmap? {
        val community = urls.filter { SteamGridDb.isCommunityArt(it) }
        val plain = c.steamAppId?.let { appId -> urls.filter { SteamStore.isUnhashedAsset(it, appId) } }.orEmpty()
        val official = urls.filter { it !in community && it !in plain }
        downloadFirst(official, target)?.let { return it }
        downloadFirst(appInfoUrls(c, pick, official), target)?.let { return it }
        return downloadFirst(plain + community, target)
    }

    private suspend fun appInfoUrls(c: Collected, pick: (SteamLibraryArt) -> List<String>, tried: List<String>): List<String> {
        val appId = c.steamAppId ?: return emptyList()
        val art = steamAppInfo.art(appId) ?: return emptyList()
        val seen = tried.map { it.substringBefore('?') }.toSet()
        return SteamAppInfo.urls(appId, pick(art)).filterNot { it in seen }
    }

    /** The first URL that downloads and decodes. A 404/403 moves on to the next; anything else is a transient failure. */
    /**
     * The first of [urls] that is a picture, going round from [start] (Next square art's pick), with its place in [urls];
     * at most [MAX_CANDIDATES] are tried.
     */
    private suspend fun downloadFrom(urls: List<String>, start: Int, target: Derivative): IndexedValue<Bitmap>? {
        val from = start.mod(urls.size)
        for (step in 0 until minOf(urls.size, MAX_CANDIDATES)) {
            val index = (from + step) % urls.size
            downloadFirst(listOf(urls[index]), target)?.let { return IndexedValue(index, it) }
        }
        return null
    }

    private suspend fun downloadFirst(urls: List<String>, target: Derivative): Bitmap? {
        for (url in urls) {
            val bytes = try {
                fetch(url, maxBytes = MetadataHttp.MAX_IMAGE_BYTES)
            } catch (_: HttpNotFoundException) {
                continue
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
            val size = ArtMath.decodeTarget(bounds.outWidth, bounds.outHeight, target)
            val bitmap = ArtProcessor.decode(bytes, size.width, size.height) ?: continue
            // a logo with no clear background would draw a box over the art: try the next one
            if (target == Derivative.LOGO && !ArtProcessor.isSeeThrough(bitmap)) {
                bitmap.recycle()
                continue
            }
            return bitmap
        }
        return null
    }

    private suspend fun evictFor(gameId: String, incomingBytes: Long) {
        val usage = metadataDao.artUsage().filter { it.gameId != gameId }
        val victims = ArtMath.evictionOrder(usage, storageCapBytes, incomingBytes, keep = setOf(gameId))
        for (victim in victims) {
            gameDir(victim).deleteRecursively()
            metadataDao.markArtEvicted(victim)
        }
    }

    private fun gameDir(gameId: String): File = File(artRoot, URLEncoder.encode(gameId, Charsets.UTF_8))

    private suspend fun fetch(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = MetadataHttp.MAX_JSON_BYTES): ByteArray {
        awaitRunnable()
        checkAllowed()
        return http.get(url, headers, maxBytes)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String =
        String(fetch(url, headers), Charsets.UTF_8)

    private suspend fun fetchTextOrNull(url: String, headers: Map<String, String> = emptyMap()): String? = try {
        fetchText(url, headers)
    } catch (_: HttpNotFoundException) {
        null
    }

    companion object {
        private const val WIDE_GRID_FILE = "wide_grid.webp"
        private const val WIDE_GRID_CHECKED = ".wide_grid_checked_v2"
        private const val WIDE_GRID_FALLBACK = ".wide_grid_fallback"
        private const val MAX_SCREENSHOTS = 8
        private const val MAX_FULL_SCREENSHOTS = 8
        private const val MAX_CANDIDATES = 3

        /** SteamGridDB's pictures of a kind that Next art goes through (and Choose shows), best first. */
        private const val MAX_ART_CHOICES = 50
        private const val MAX_IGDB_HEROES = 4
        private const val TAG = "LumenMetadata"
        private const val HERO_BLUR_RADIUS = 6
        private const val ICON_FRACTION = 0.55f
        private const val WIDE_FRACTION = 0.9f
        private val STEAM_LOGO_FILES = listOf("logo_2x.png", "logo.png")

        /** The art rules' version: a higher one fetches every game's art again once ([refreshArtForNewRules]). */
        private const val ART_RULES = 5

        /** The tiles made on the device from art already there ([rebuildTilesLocally]): 3, Selene's (the cover filling the square). */
        private const val TILES_VERSION = "3"
        private const val ART_RULES_FILE = ".art-rules"

        fun userAgent(context: Context): String {
            val version = try {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            return "Lumen/${version ?: "dev"} (Android launcher)"
        }

        private fun lowPriorityDispatcher(): CoroutineDispatcher =
            Executors.newSingleThreadExecutor { task ->
                Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    task.run()
                }, "lumen-ingest").apply { isDaemon = true }
            }.asCoroutineDispatcher()
    }
}
