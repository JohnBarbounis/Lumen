package dev.odinportal.lumen.core.library

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.odinportal.lumen.core.db.DiscoveredGameRow
import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.db.GameWithStats
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.MetadataArtRow
import dev.odinportal.lumen.core.pchost.HostLibrary
import dev.odinportal.lumen.core.pchost.PcHostApi
import dev.odinportal.lumen.core.settings.AppPreferences
import dev.odinportal.lumen.core.settings.DataStoreUiSettingsRepository
import dev.odinportal.lumen.core.steam.OwnedSteamGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [folderProblem]: the source's folder is readable but looks like the wrong one ([LibrarySource.folderProblem]). */
data class SourceRefreshResult(val source: GameSource, val gameCount: Int, val error: String?, val folderProblem: String? = null)

/** [error] is set when the refresh itself failed before every source was handled. */
data class RefreshReport(
    val finishedAtMillis: Long,
    val results: List<SourceRefreshResult>,
    val error: String? = null,
) {
    val failures: List<SourceRefreshResult> get() = results.filter { it.error != null }
}

class AndroidLibraryRepository(
    private val context: Context,
    private val database: LumenDatabase,
    private val scope: CoroutineScope,
    private val settings: DataStoreUiSettingsRepository = DataStoreUiSettingsRepository(context),
    sources: List<LibrarySource>? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    ownedSteamGames: suspend () -> List<OwnedSteamGame>? = { null },
    /** Lumen's own evidence of which owned Steam games GameNative has installed ([GameNativeInstallStore]). */
    gameNativeInstalls: () -> Map<Int, InstallEvidence> = { emptyMap() },
    /** The games the player's Steam Family shares with them, for GameNative's installed ones. */
    familySteamGames: () -> List<OwnedSteamGame> = { emptyList() },
    /** Games on a RomM server for the Emulators tab ([dev.odinportal.lumen.core.romm.RomMLibrary.discover]). */
    serverGames: suspend (Map<String, Set<String>>) -> List<DiscoveredGame> = { emptyList() },
) : LibraryRepository, HostLibrary {
    private val gameDao = database.gameDao()
    private val sources: List<LibrarySource> = sources ?: listOf(
        AndroidNativeSource(context),
        GameNativeSource(context, { settings.currentAppPreferences().gameNativeTreeUri }, ownedSteamGames, familySteamGames, gameNativeInstalls),
        MoonlightSource(context),
        DroidDeckSource(context, { settings.currentAppPreferences().droidDeckTreeUri }, ownedSteamGames),
        EmulationSource(context, { settings.currentEmulatorChoices() }, serverGames) { settings.currentAppPreferences().romsTreeUris },
    )
    private val refreshMutex = Mutex()
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val lastRefreshState = MutableStateFlow<RefreshReport?>(null)

    /** PC streaming hosts that don't answer now (their uniqueid): their games are "PC offline". */
    private val offlineHosts = MutableStateFlow<Set<String>>(emptySet())

    /** The PC streaming host's import ([dev.odinportal.lumen.core.pchost.PcHostManager.syncLocked]), run in each refresh. */
    @Volatile
    var pcHostSync: (suspend () -> Unit)? = null

    private val library = combine(gameDao.observeLibrary(), database.metadataDao().observeArt(), offlineHosts) { rows, art, offline ->
        val artById = art.associateBy { it.gameId }
        // a Steam game's GameNative and DroidDeck copies show the same history (QA 2026-12-05)
        withSharedSteamHistory(rows.map { toEntry(it, artById[it.game.id]).withHostState(offline) })
    }
        .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /** Visible games, most recently played first, then by title. */
    override val games: StateFlow<List<GameEntry>> = library
        .map { entries -> entries.filterNot { it.isHidden || it.isRemoved || it.isAppOnly } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val hiddenGames: StateFlow<List<GameEntry>> = library
        .map { entries -> entries.filter { it.isHidden && !it.isRemoved } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** App-only rows are retained so a hidden-app setting can be restored. */
    val appOnlyIds: StateFlow<Set<String>> = library
        .map { entries -> entries.filter { it.isAppOnly && !it.isRemoved }.mapTo(HashSet()) { it.id } }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Games taken out of the library (Remove from library), still installed, to put back. */
    val removedGames: StateFlow<List<GameEntry>> = library
        .map { entries -> entries.filter { it.isRemoved } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Outcome of the last refresh, including per-source errors such as a revoked SAF grant. */
    val lastRefresh: StateFlow<RefreshReport?> = lastRefreshState.asStateFlow()

    init {
        scope.launch {
            for (request in refreshRequests) {
                try {
                    refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastRefreshState.value = RefreshReport(clock(), emptyList(), e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    override fun game(id: String): GameEntry? =
        games.value.firstOrNull { it.id == id } ?: hiddenGames.value.firstOrNull { it.id == id }

    override suspend fun refresh() {
        withContext(ioDispatcher) {
            refreshMutex.withLock {
                adoptHeldGrantsOnce()
                val results = sources.map { refreshSource(it) }
                lastRefreshState.value = RefreshReport(clock(), results)
                try {
                    pcHostSync?.invoke()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // the host's own state says what went wrong; never in the way of the library
                }
            }
        }
    }

    /**
     * Rescans GameNative's source only (local reads: its sync folder and the Steam games already fetched), for a change
     * in Lumen's own evidence of what it installed; no other source is touched and nothing goes over the network, so it
     * may run with a game in front.
     */
    fun refreshGameNative() {
        scope.launch(ioDispatcher) {
            try {
                refreshMutex.withLock {
                    sources.firstOrNull { it.source == GameSource.GAMENATIVE }?.let { refreshSource(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the next full refresh tries again
            }
        }
    }

    /** Coalesces bursts of requests (e.g. install = added + changed) into one refresh. */
    fun requestRefresh() {
        refreshRequests.trySend(Unit)
    }

    fun createPackageChangeMonitor(): PackageChangeMonitor = PackageChangeMonitor(context) { requestRefresh() }

    /** Persists read access to the tree picked with `ACTION_OPEN_DOCUMENT_TREE` and rescans. */
    suspend fun setGameNativeSyncFolder(uri: Uri) =
        setFolder(uri, { it.gameNativeTreeUri }, settings::setGameNativeTreeUri)

    suspend fun clearGameNativeSyncFolder() = clearFolder({ it.gameNativeTreeUri }, settings::setGameNativeTreeUri)


    /** The folder DroidDeck's "Frontend files" sync writes to, picked with `ACTION_OPEN_DOCUMENT_TREE`. */
    suspend fun setDroidDeckFolder(uri: Uri) = setFolder(uri, { it.droidDeckTreeUri }, settings::setDroidDeckTreeUri)

    suspend fun clearDroidDeckFolder() = clearFolder({ it.droidDeckTreeUri }, settings::setDroidDeckTreeUri)

    /** The ROMs folder (a folder per system), picked with `ACTION_OPEN_DOCUMENT_TREE`. */
    suspend fun setRomsFolder(uri: Uri) = setFolder(uri, { it.romsTreeUri }, settings::setRomsTreeUri)

    suspend fun clearRomsFolder() = clearFolder({ it.romsTreeUri }, settings::setRomsTreeUri)

    /** Another folder read for ROMs beside the ROMs folder, picked with `ACTION_OPEN_DOCUMENT_TREE`. Rescans. */
    suspend fun addRomsFolder(uri: Uri) {
        withContext(ioDispatcher) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val location = uri.toString()
            if (location != settings.currentAppPreferences().romsTreeUri) settings.updateExtraRomsTreeUris { (it + location).distinct() }
        }
        refresh()
    }

    /** [location], one of the folders added with [addRomsFolder], no longer read. Rescans. */
    suspend fun removeRomsFolder(location: String) {
        withContext(ioDispatcher) {
            settings.updateExtraRomsTreeUris { it - location }
            releaseReadGrantIfUnused(Uri.parse(location))
        }
        refresh()
    }

    private suspend fun setFolder(uri: Uri, current: (AppPreferences) -> String?, save: suspend (String?) -> Unit) {
        withContext(ioDispatcher) {
            // write too when the picker gave it (the ROMs folder takes games downloaded from RomM)
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: SecurityException) {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val previous = current(settings.currentAppPreferences())
            save(uri.toString())
            if (previous != null && previous != uri.toString()) releaseReadGrantIfUnused(Uri.parse(previous))
        }
        refresh()
    }

    private suspend fun clearFolder(current: (AppPreferences) -> String?, save: suspend (String?) -> Unit) {
        withContext(ioDispatcher) {
            val previous = current(settings.currentAppPreferences())
            save(null)
            previous?.let { releaseReadGrantIfUnused(Uri.parse(it)) }
        }
        refresh()
    }

    /**
     * The library folder ([LibraryFolders]) picked with `ACTION_OPEN_DOCUMENT_TREE`: read and write access is kept (write
     * only to make its source folders), and every source without a folder gets its folder in it. Sources that have one
     * keep it. Rescans.
     */
    suspend fun setLibraryFolder(uri: Uri): LibraryFolderSetup {
        val setup = withContext(ioDispatcher) {
            val resolver = context.contentResolver
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: SecurityException) {
                // a picker that granted read only: existing folders can still be used
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val previous = settings.currentAppPreferences().libraryTreeUri
            settings.setLibraryTreeUri(uri.toString())
            if (previous != null && previous != uri.toString()) releaseReadGrantIfUnused(Uri.parse(previous))
            assignLibraryFolders(uri)
        }
        refresh()
        return setup
    }

    /**
     * Gives sources without a folder their folder in the library folder already granted, with no picker; null when there
     * is no library folder or access to it was lost (the caller asks for it then).
     */
    suspend fun useLibraryFolder(): LibraryFolderSetup? {
        val setup = withContext(ioDispatcher) {
            val root = settings.currentAppPreferences().libraryTreeUri?.let(Uri::parse) ?: return@withContext null
            if (!SafTree(context, root).hasReadGrant()) return@withContext null
            assignLibraryFolders(root)
        } ?: return null
        refresh()
        return setup
    }

    suspend fun clearLibraryFolder() {
        withContext(ioDispatcher) {
            val previous = settings.currentAppPreferences().libraryTreeUri ?: return@withContext
            settings.setLibraryTreeUri(null)
            releaseReadGrantIfUnused(Uri.parse(previous))
        }
    }

    /**
     * Where the picker opens for the library folder: an existing `Lumen` folder at the top of internal storage, else
     * `Documents/Lumen`, made here (with a folder for each installed source app) so choosing it is one press.
     */
    suspend fun suggestedLibraryFolder(): Uri = withContext(ioDispatcher) {
        @Suppress("DEPRECATION")
        val storage = android.os.Environment.getExternalStorageDirectory()
        val path = when {
            java.io.File(storage, LibraryFolders.TOP_LEVEL_PATH).isDirectory -> LibraryFolders.TOP_LEVEL_PATH
            else -> {
                val folder = java.io.File(storage, LibraryFolders.DEFAULT_PATH)
                runCatching {
                    folder.mkdirs()
                    neededSourceFolders().forEach { java.io.File(folder, it).mkdirs() }
                }
                if (folder.isDirectory) LibraryFolders.DEFAULT_PATH else android.os.Environment.DIRECTORY_DOCUMENTS
            }
        }
        SafLocation.storageFolder("primary:$path")
    }

    /** An ES-DE ROMs folder (`ROMs` at the top of internal storage or an SD card) to offer for the ROMs, or null. */
    suspend fun suggestedRomsFolder(): Uri? = withContext(ioDispatcher) { findRomsFolder() }

    /** Whether Lumen still holds read access for [location] (a granted tree or a folder inside one). */
    fun hasAccess(location: String): Boolean =
        runCatching { SafTree(context, Uri.parse(location)).hasReadGrant() }.getOrDefault(false)

    private fun findRomsFolder(): Uri? {
        val volumes = context.getSystemService(android.os.storage.StorageManager::class.java)?.storageVolumes.orEmpty()
        for (volume in volumes) {
            val top = volume.directory ?: continue
            val name = LibraryFolders.ROM_FOLDER_NAMES.firstOrNull { java.io.File(top, it).isDirectory } ?: continue
            return SafLocation.storageFolder("${if (volume.isPrimary) "primary" else volume.uuid}:$name")
        }
        return null
    }

    /** The source folders worth making: GameNative's and DroidDeck's only when the app is installed. */
    private fun neededSourceFolders(): List<String> = listOfNotNull(
        LibraryFolders.GAMENATIVE.takeIf { Integrations.isInstalled(context.packageManager, Integrations.GAMENATIVE_PACKAGE) },
        LibraryFolders.DROIDDECK.takeIf { Integrations.isInstalled(context.packageManager, Integrations.DROIDDECK_PACKAGE) },
    )

    /** [create] false: only folders already in the library folder are used (nothing is made). */
    private suspend fun assignLibraryFolders(root: Uri, create: Boolean = true): LibraryFolderSetup {
        val prefs = settings.currentAppPreferences()
        val tree = SafTree(context, root)
        val subfolders = tree.children(tree.rootId, "library").filter { it.isDirectory }.map { LibraryFolders.Folder(it.id, it.name) }
        val installed = neededSourceFolders()
        val needs = LibraryFolders.Needs(
            gameNative = prefs.gameNativeTreeUri == null && LibraryFolders.GAMENATIVE in installed,
            droidDeck = prefs.droidDeckTreeUri == null && LibraryFolders.DROIDDECK in installed,
            roms = prefs.romsTreeUri == null,
        )
        val plan = LibraryFolders.plan(subfolders, needs, romsElsewhere = needs.roms && findRomsFolder() != null)
        suspend fun assign(target: LibraryFolders.Target?, save: suspend (String?) -> Unit): Boolean {
            val location = when (target) {
                null -> return false
                LibraryFolders.Target.Root -> root
                is LibraryFolders.Target.Existing -> SafLocation.folderInside(root, target.documentId)
                is LibraryFolders.Target.Create -> if (!create) return false else createFolder(tree, target.name)?.let { SafLocation.folderInside(root, it) } ?: return false
            }
            save(location.toString())
            return true
        }
        return LibraryFolderSetup(
            gameNative = assign(plan.gameNative, settings::setGameNativeTreeUri),
            droidDeck = assign(plan.droidDeck, settings::setDroidDeckTreeUri),
            roms = assign(plan.roms, settings::setRomsTreeUri),
        )
    }

    /**
     * Folder grants Android still holds for Lumen whose settings are gone (a settings reset, or data restored from before
     * the folders were chosen) become the folders again ([LibraryFolders.adopt]); a library folder taken back also gives
     * sources without a folder the ones already in it. Once per settings data, so a folder cleared later stays cleared.
     */
    private suspend fun adoptHeldGrantsOnce() {
        try {
            val prefs = settings.currentAppPreferences()
            if (prefs.heldGrantsAdopted) return
            val grants = context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .mapNotNull { held ->
                    runCatching { LibraryFolders.Grant(held.uri.toString(), android.provider.DocumentsContract.getTreeDocumentId(held.uri)) }.getOrNull()
                }
            val adoption = LibraryFolders.adopt(
                grants,
                library = prefs.libraryTreeUri == null,
                needs = LibraryFolders.Needs(
                    gameNative = prefs.gameNativeTreeUri == null,
                    droidDeck = prefs.droidDeckTreeUri == null,
                    roms = prefs.romsTreeUri == null,
                ),
            )
            adoption.gameNative?.let { settings.setGameNativeTreeUri(it) }
            adoption.droidDeck?.let { settings.setDroidDeckTreeUri(it) }
            adoption.roms?.let { settings.setRomsTreeUri(it) }
            adoption.library?.let {
                settings.setLibraryTreeUri(it)
                // a folder that can't be listed now is given on the next Set up instead
                try {
                    assignLibraryFolders(Uri.parse(it), create = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            settings.setHeldGrantsAdopted(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // never in the way of a refresh; tried again next time
        }
    }

    /** Makes [name] in the library folder; null without write access or when the provider refuses. */
    private fun createFolder(tree: SafTree, name: String): String? = try {
        android.provider.DocumentsContract.createDocument(
            context.contentResolver,
            tree.documentUri(tree.rootId),
            android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
            name,
        )?.let(android.provider.DocumentsContract::getDocumentId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * Adds a Moonlight app launched through ShortcutTrampoline. [appId] is the Sunshine app id
     * (Moonlight parses it as an Int). Returns the game id.
     */
    suspend fun addMoonlightApp(hostUuid: String, hostName: String, appId: String, appName: String, hdr: Boolean): String {
        require(hostUuid.isNotBlank()) { "Moonlight host UUID is required" }
        require(appId.isNotEmpty() && appId.all(Char::isDigit) && appId.toIntOrNull() != null) {
            "Moonlight app id must be a number, was \"$appId\""
        }
        require(appName.isNotBlank()) { "Moonlight app name is required" }
        val discovered = MoonlightSource.entry(hostUuid.trim(), hostName.trim(), appId, appName.trim(), hdr)
        return withContext(ioDispatcher) {
            val providerInstalled = Integrations.isInstalled(context.packageManager, Integrations.refreshMoonlightClient(context.packageManager))
            gameDao.upsertManual(discovered.toEntity(installed = providerInstalled, manual = true))
            discovered.id
        }
    }

    /**
     * Any app as a game, added by the player from Apps (an emulator, a recomp, a port that doesn't call itself a game): a
     * hand-added row, kept by every scan. One taken out before comes back. Its library id, or null without a launcher.
     */
    suspend fun addAndroidApp(packageName: String): String? {
        val discovered = AndroidNativeSource(context).entryFor(packageName) ?: return null
        return withContext(ioDispatcher) {
            gameDao.putAndroidApp(discovered.toEntity(installed = true, manual = true), appOnly = false, hidden = false)
            discovered.id
        }
    }

    /** Hides a tool without making it a game when it is later unhidden. */
    suspend fun hideAndroidApp(packageName: String): String? {
        val discovered = AndroidNativeSource(context).entryFor(packageName) ?: return null
        return withContext(ioDispatcher) {
            gameDao.putAndroidApp(discovered.toEntity(installed = true, manual = true), appOnly = true, hidden = true)
            discovered.id
        }
    }

    /**
     * An app pinned to Home taken back out: the row [addAndroidApp] made goes; a row a scan found (a game removed before it
     * was pinned) is removed again instead, so a rescan doesn't bring it back.
     */
    suspend fun unpinAndroidApp(id: String) {
        withContext(ioDispatcher) {
            if (gameDao.deleteManual(id) == 0) gameDao.setRemoved(id, true)
        }
    }

    override val moonlightInstalled: Boolean
        get() = Integrations.isInstalled(context.packageManager, Integrations.refreshMoonlightClient(context.packageManager))

    override suspend fun <T> locked(block: suspend () -> T): T = withContext(ioDispatcher) { refreshMutex.withLock { block() } }

    override suspend fun applyHostApps(hostUuid: String, games: List<DiscoveredGame>, hideIfNew: Set<String>, hideNow: Set<String>) {
        withContext(ioDispatcher) {
            val now = clock()
            // an app the host gave a new id keeps the game Lumen already has for it ([HostIdContinuity])
            val known = gameDao.moonlightRows(GameIds.moonlight(hostUuid, ""))
                .filter { it.launchExtras[PcHostApi.EXTRA_HOST] == hostUuid }
                .map { dev.odinportal.lumen.core.pchost.KnownHostGame(it.id, it.title, it.addedAt) }
            val remap = dev.odinportal.lumen.core.pchost.HostIdContinuity.remap(games, known)
            val kept = games.map { game -> remap[game.id]?.let { game.copy(id = it) } ?: game }
            val hide = hideIfNew.map { remap[it] ?: it }.toSet()
            val ids = kept.map { it.id }.toSet()
            val gone = hostRows(hostUuid).map { it.id }.filter { it !in ids }
            gameDao.replaceHostRows(kept.map { it.toRow(now) }, gone, hide, hideNow.map { remap[it] ?: it }.toSet())
        }
    }

    override suspend fun forgetHost(hostUuid: String) {
        withContext(ioDispatcher) { gameDao.markUninstalled(hostRows(hostUuid).map { it.id }) }
    }

    override fun setOfflineHosts(hostUuids: Set<String>) {
        offlineHosts.value = hostUuids
    }

    /** The host's imported games in the library; pins of its apps (no host mark) aren't. */
    private suspend fun hostRows(hostUuid: String): List<GameEntity> =
        gameDao.installedMoonlightRows(GameIds.moonlight(hostUuid, "")).filter { it.launchExtras[PcHostApi.EXTRA_HOST] == hostUuid }

    /** Every imported PC host game in the library, kept by a rescan of Moonlight's pins. */
    private suspend fun importedHostGames(): List<DiscoveredGame> =
        gameDao.installedMoonlightRows().filter { it.launchExtras[PcHostApi.EXTRA_HOST] != null }.map { row ->
            DiscoveredGame(
                id = row.id,
                title = row.title,
                packageName = row.packageName,
                componentClass = row.componentClass,
                source = GameSource.MOONLIGHT,
                artwork = GameArtwork(row.iconUri, row.coverUri, row.heroUri, row.logoUri),
                launchExtras = row.launchExtras,
            )
        }

    /** Adds one game a source reported outside a refresh, e.g. an accepted pin request. */
    internal suspend fun upsertDiscoveredGame(game: DiscoveredGame) {
        withContext(ioDispatcher) { gameDao.upsertDiscovered(listOf(game.toRow(clock()))) }
    }

    /**
     * Takes a game out of the library ([removed] true) or puts it back. Only a flag: the game stays installed, and its
     * favourite, name and play history stay; a rescan doesn't bring it back.
     */
    suspend fun setRemoved(id: String, removed: Boolean) = updateGame(id) { gameDao.setRemoved(id, removed) }

    suspend fun setHidden(id: String, hidden: Boolean) = updateGame(id) { gameDao.setHidden(id, hidden) }

    suspend fun setFavourite(id: String, favourite: Boolean) = updateGame(id) { gameDao.setFavourite(id, favourite) }

    /** Which emulator plays each system and game the player chose one for ([EmulatorChoices]). */
    val emulatorChoices: Flow<EmulatorChoices> get() = settings.emulatorChoices

    /** The installed emulators for the system [systemId], best first (none for a system Lumen doesn't know). */
    fun installedEmulators(systemId: String, fileName: String? = null): List<String> {
        val system = Emulation.system(systemId) ?: return emptyList()
        return Emulation.installedEmulators(system, context.packageManager, fileName).map { it.packageName }
    }

    /** [packageName] null: the first installed again. Rescans, so each ROM's emulator follows. */
    suspend fun setSystemEmulator(systemId: String, packageName: String?) =
        setEmulatorChoices { it.withSystem(systemId, packageName) }

    /** [packageName] null: the system's default again. */
    suspend fun setGameEmulator(gameId: String, packageName: String?) =
        setEmulatorChoices { it.withGame(gameId, packageName) }

    suspend fun setEmulatorChoices(transform: (EmulatorChoices) -> EmulatorChoices) {
        withContext(ioDispatcher) { settings.updateEmulatorChoices(transform) }
        refresh()
    }

    /**
     * ES-DE's favourites and hidden games for the ROMs Lumen has, from the ES-DE folder (or its `gamelists` folder) picked
     * with `ACTION_OPEN_DOCUMENT_TREE`. Only adds: nothing is un-favourited or shown again, and play history is left alone.
     */
    suspend fun importEsDe(location: Uri): EsDeImportResult = withContext(ioDispatcher) {
        val tree = SafTree(context, location)
        val top = tree.children(tree.rootId, ES_DE_LABEL)
        val gamelists = top.firstOrNull { it.isDirectory && it.name.equals("gamelists", ignoreCase = true) }
        val systems = (if (gamelists != null) tree.children(gamelists.id, ES_DE_LABEL) else top).filter { it.isDirectory }
        val lists = mutableMapOf<String, List<EsDeGame>>()
        for (folder in systems) {
            if (Emulation.systemForFolder(folder.name) == null) continue
            val file = tree.children(folder.id, ES_DE_LABEL).firstOrNull { !it.isDirectory && it.name.equals("gamelist.xml", ignoreCase = true) }
                ?: continue
            // one unreadable list doesn't stop the others
            val games = runCatching { EsDeGamelist.parse(tree.readBytes(file.id, MAX_GAMELIST_BYTES)) }.getOrNull() ?: continue
            lists[folder.name] = games
        }
        val roms = (games.value + hiddenGames.value).filter { it.source == GameSource.EMULATION }.mapNotNull { game ->
            val system = game.launchExtras[Emulation.EXTRA_SYSTEM] ?: return@mapNotNull null
            val document = game.launchExtras[Emulation.EXTRA_DOCUMENT_ID] ?: return@mapNotNull null
            EsDeRom(game.id, system, document, game.isFavourite, game.isHidden)
        }
        val plan = EsDeMatcher.plan(lists, roms)
        plan.favourites.forEach { setFavourite(it, true) }
        plan.hidden.forEach { setHidden(it, true) }
        EsDeImportResult(lists.size, plan.matched, plan.favourites.size, plan.hidden.size)
    }

    /** ES-DE's folder on storage (`ES-DE` at the top of a volume) to open the picker at, or null. */
    suspend fun suggestedEsDeFolder(): Uri? = withContext(ioDispatcher) {
        val volumes = context.getSystemService(android.os.storage.StorageManager::class.java)?.storageVolumes.orEmpty()
        volumes.firstNotNullOfOrNull { volume ->
            val top = volume.directory ?: return@firstNotNullOfOrNull null
            if (!java.io.File(top, ES_DE_LABEL).isDirectory) return@firstNotNullOfOrNull null
            SafLocation.storageFolder("${if (volume.isPrimary) "primary" else volume.uuid}:$ES_DE_LABEL")
        }
    }

    /** A blank or null title restores the discovered title. */
    suspend fun setCustomTitle(id: String, title: String?) =
        updateGame(id) { gameDao.setCustomTitle(id, title?.trim()?.ifEmpty { null }) }

    private suspend fun updateGame(id: String, update: suspend () -> Int) {
        val changed = withContext(ioDispatcher) { update() }
        require(changed == 1) { "Unknown game id $id" }
    }

    private suspend fun refreshSource(source: LibrarySource): SourceRefreshResult {
        val discovered = try {
            source.discover()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SourceRefreshResult(source.source, 0, e.message ?: e.javaClass.simpleName)
        }
        val providerInstalled = source.providerPackage
            ?.let { Integrations.isInstalled(context.packageManager, it) }
            ?: true
        // the PC host's imported apps are Moonlight games too: a rescan of the pins keeps them while Moonlight is there; an
        // imported app the player also pinned is one game (same id) and keeps its host mark
        val games = if (source.source == GameSource.MOONLIGHT && providerInstalled) (importedHostGames() + discovered).distinctBy { it.id } else discovered
        val (manualAndroidLaunches, hiddenAndroidLaunches) = if (source.source == GameSource.ANDROID_NATIVE) {
            val native = AndroidNativeSource(context)
            val discoveredById = games.associateBy { it.id }
            val manual = gameDao.manualAndroidGames()
                .filter { it.id == GameIds.android(it.packageName) && PinnedShortcuts.shortcutId(it.launchExtras) == null }
                .associate { game ->
                    game.id to (discoveredById[game.id] ?: native.entryFor(game.packageName))?.componentClass
                }
            val hidden = gameDao.hiddenDiscoveredAndroidGames()
                .filter { it.id == GameIds.android(it.packageName) && it.id !in discoveredById }
                .mapNotNull { game -> native.entryFor(game.packageName)?.componentClass?.let { game.id to it } }
                .toMap()
            manual to hidden
        } else emptyMap<String, String?>() to emptyMap()
        val now = clock()
        gameDao.replaceDiscovered(source.source.name, games.map { it.toRow(now) }, providerInstalled, manualAndroidLaunches, hiddenAndroidLaunches)
        return SourceRefreshResult(source.source, discovered.size, null, source.folderProblem)
    }

    /**
     * Several sources may share one grant (one picked folder, or folders inside the library folder); it goes only when
     * none of them uses it any more.
     */
    private suspend fun releaseReadGrantIfUnused(uri: Uri) {
        val prefs = settings.currentAppPreferences()
        val locations = listOf(prefs.gameNativeTreeUri, prefs.droidDeckTreeUri, prefs.libraryTreeUri) + prefs.romsTreeUris
        if (locations.none { SafLocation.sameGrant(it, uri.toString()) }) releaseGrant(SafLocation.grantUri(uri))
    }

    private fun releaseGrant(uri: Uri) {
        val held = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
        val flags = (if (held.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
            (if (held.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        if (flags != 0) context.contentResolver.releasePersistableUriPermission(uri, flags)
    }

    private fun DiscoveredGame.toRow(now: Long) = DiscoveredGameRow(
        id = id,
        source = source.name,
        title = title,
        packageName = packageName,
        componentClass = componentClass,
        iconUri = artwork.iconUri,
        coverUri = artwork.coverUri,
        heroUri = artwork.heroUri,
        logoUri = artwork.logoUri,
        launchExtras = launchExtras,
        installed = true,
        manual = false,
        installState = installState.name,
        updatedAt = now,
    )

    private fun DiscoveredGame.toEntity(installed: Boolean, manual: Boolean) = GameEntity(
        id = id,
        source = source.name,
        title = title,
        packageName = packageName,
        componentClass = componentClass,
        iconUri = artwork.iconUri,
        coverUri = artwork.coverUri,
        heroUri = artwork.heroUri,
        logoUri = artwork.logoUri,
        launchExtras = launchExtras,
        installed = installed,
        manual = manual,
        installState = installState.name,
        updatedAt = clock(),
    )

    companion object {
        private const val ES_DE_LABEL = "ES-DE"
        private const val MAX_GAMELIST_BYTES = 32 * 1024 * 1024

        /** A Moonlight game is offline when its host is in [offline] (a pin of the host's app too). */
        internal fun GameEntry.withHostState(offline: Set<String>): GameEntry =
            if (offline.isEmpty() || source != GameSource.MOONLIGHT) this
            else copy(hostOffline = launchExtras[Integrations.MOONLIGHT_EXTRA_UUID]?.let { uuid -> offline.any { it.equals(uuid, ignoreCase = true) } } == true)

        /** [art] is the ingested metadata artwork; its local derivatives replace what the source discovered. */
        fun toEntry(row: GameWithStats, art: MetadataArtRow? = null): GameEntry {
            val game = row.game
            return GameEntry(
                id = game.id,
                title = game.customTitle?.takeIf { it.isNotBlank() } ?: game.title,
                packageName = game.packageName,
                component = game.componentClass?.let { ComponentName(game.packageName, it) },
                source = GameSource.valueOf(game.source),
                lastPlayedAtMillis = row.lastPlayedAt,
                totalPlayMillis = row.totalPlayMillis,
                artwork = GameArtwork(
                    iconUri = art?.squareUri ?: game.iconUri,
                    coverUri = art?.coverUri ?: game.coverUri,
                    heroUri = art?.heroUri ?: game.heroUri,
                    logoUri = art?.logoUri ?: game.logoUri,
                ),
                launchExtras = game.launchExtras,
                isFavourite = game.favourite,
                isHidden = game.hidden,
                installState = InstallState.valueOf(game.installState),
                isManual = game.manual,
                addedAtMillis = game.addedAt ?: 0L,
                isRemoved = game.removed,
            )
        }
    }
}
