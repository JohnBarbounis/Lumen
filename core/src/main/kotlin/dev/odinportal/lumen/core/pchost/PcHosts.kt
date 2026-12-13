package dev.odinportal.lumen.core.pchost

import dev.odinportal.lumen.core.library.DiscoveredGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** A Sunshine or Apollo host found on the network (mDNS `_nvstream._tcp`). */
data class FoundHost(val name: String, val address: HostAddress)

data class PcHostSummary(val name: String, val address: String, val uuid: String, val autoAddSteam: Boolean)

data class PcHostState(
    /** False until the stored host was read. */
    val loaded: Boolean = false,
    val host: PcHostSummary? = null,
    /** Null: not checked yet. */
    val reachable: Boolean? = null,
    /** Games imported in the last sync (utility apps left out). */
    val games: Int? = null,
    val syncing: Boolean = false,
    val error: String? = null,
    val certificateChanged: Boolean = false,
)

/** PC streaming (Sunshine, Apollo): the host's games in the library, launched through Moonlight. */
interface PcHosts {
    val state: StateFlow<PcHostState>
    val found: StateFlow<List<FoundHost>>

    fun startDiscovery()
    fun stopDiscovery()

    /** Checks the host and its login, trusts its certificate and imports its games. Null on success, else why not. */
    suspend fun connect(address: HostAddress, username: String, password: String): String?
    fun setAutoAddSteam(on: Boolean)
    fun syncNow()
    fun forget()

    /** Lumen in front or not: the host is checked on resume and every minute while it is, never otherwise. */
    fun onVisible(visible: Boolean)

    /**
     * A game streamed from the host ended in Lumen: the host's app [appName] is closed, so the PC leaves the stream
     * (user, 2026-12-07: the PC stayed connected). Only when that app is the one running; a detached game (Steam, an
     * emulator's launcher) keeps running on the PC, so nothing unsaved is lost.
     */
    fun closeApp(appName: String) = Unit
}

object NoPcHosts : PcHosts {
    override val state: StateFlow<PcHostState> = MutableStateFlow(PcHostState(loaded = true))
    override val found: StateFlow<List<FoundHost>> = MutableStateFlow(emptyList())
    override fun startDiscovery() = Unit
    override fun stopDiscovery() = Unit
    override suspend fun connect(address: HostAddress, username: String, password: String): String? = "Not available"
    override fun setAutoAddSteam(on: Boolean) = Unit
    override fun syncNow() = Unit
    override fun forget() = Unit
    override fun onVisible(visible: Boolean) = Unit
}

/** Where the host's games go: the library ([dev.odinportal.lumen.core.library.AndroidLibraryRepository]). */
interface HostLibrary {
    val moonlightInstalled: Boolean

    /** Runs [block] while no library refresh runs. */
    suspend fun <T> locked(block: suspend () -> T): T

    /**
     * The host's apps now: new ones are added ([hideIfNew] ones hidden), gone ones leave the library and keep their
     * history. Pins and hand-added apps are never touched.
     */
    suspend fun applyHostApps(hostUuid: String, games: List<DiscoveredGame>, hideIfNew: Set<String>, hideNow: Set<String> = emptySet())

    /** The host was forgotten: its imported games leave the library (history kept). */
    suspend fun forgetHost(hostUuid: String)

    fun setOfflineHosts(hostUuids: Set<String>)
}

/** Stored host, an interface so tests keep it in memory. */
interface PcHostConfigStore {
    suspend fun load(): PcHostConfig?
    suspend fun save(config: PcHostConfig)
    suspend fun clear()
}

/** Finds hosts on the network. */
interface HostDiscovery {
    val hosts: StateFlow<List<FoundHost>>
    fun start()
    fun stop()
}

class PcHostManager(
    private val store: PcHostConfigStore,
    private val http: HostHttp,
    private val library: HostLibrary,
    private val scope: CoroutineScope,
    private val discovery: HostDiscovery? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The pause between two adds ([ADD_PAUSE_MS]). */
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) : PcHosts {
    private val mutable = MutableStateFlow(PcHostState())
    override val state: StateFlow<PcHostState> = mutable.asStateFlow()
    override val found: StateFlow<List<FoundHost>> = discovery?.hosts ?: MutableStateFlow(emptyList())

    private val configLock = Mutex()
    private var config: PcHostConfig? = null
    private var loaded = false
    private var lastSyncAt = Long.MIN_VALUE / 2
    @Volatile private var visible = false
    private var pollJob: Job? = null
    private var steamJob: Job? = null

    override fun startDiscovery() {
        discovery?.start()
    }

    override fun stopDiscovery() {
        discovery?.stop()
    }

    private suspend fun current(): PcHostConfig? = configLock.withLock {
        if (!loaded) {
            config = try {
                store.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            loaded = true
            publish()
        }
        config
    }

    private fun publish() {
        val cfg = config
        mutable.update {
            it.copy(
                loaded = true,
                host = cfg?.let { c -> PcHostSummary(c.hostName, c.address.text, c.hostUuid, c.autoAddSteam) },
            )
        }
    }

    private suspend fun saveConfig(cfg: PcHostConfig?) {
        configLock.withLock {
            if (cfg == null) store.clear() else store.save(cfg)
            config = cfg
            loaded = true
            publish()
        }
    }

    // off the caller's (main) thread: the Keystore and DataStore work isn't for it
    override suspend fun connect(address: HostAddress, username: String, password: String): String? = withContext(Dispatchers.Default) {
        connectHere(address, username, password)
    }

    private suspend fun connectHere(address: HostAddress, username: String, password: String): String? {
        val info = ping(address) ?: return "No Sunshine or Apollo PC answered at ${address.text}."
        val pin = CertPin(null)
        val client = HostClient(http, address, username, password, pin)
        val apps = try {
            client.apps()
        } catch (e: PcHostException) {
            return e.message
        }
        val fingerprint = pin.seen ?: return "The PC's certificate couldn't be read."
        val previous = current()
        if (previous != null && previous.hostUuid != info.uniqueId) library.locked { library.forgetHost(previous.hostUuid) }
        val same = previous?.takeIf { it.hostUuid == info.uniqueId }
        val cfg = PcHostConfig(
            address = address,
            hostUuid = info.uniqueId,
            hostName = apps.hostName ?: info.hostName,
            username = username,
            password = password,
            certFingerprint = fingerprint,
            // on for a new PC (user, 2026-12-06): a host with only Desktop and Sleep fills with the player's Steam games
            autoAddSteam = same?.autoAddSteam ?: true,
            addedSteamIds = same?.addedSteamIds.orEmpty(),
            lastSteamAddAtMillis = same?.lastSteamAddAtMillis ?: 0L,
        )
        saveConfig(cfg)
        mutable.update { it.copy(reachable = true, error = null, certificateChanged = false) }
        library.setOfflineHosts(emptySet())
        library.locked { apply(cfg, apps.apps) }
        lastSyncAt = clock()
        if (cfg.autoAddSteam && clock() - cfg.lastSteamAddAtMillis >= STEAM_EVERY_MS) startSteamAdd()
        return null
    }

    override fun setAutoAddSteam(on: Boolean) {
        scope.launch {
            val cfg = current() ?: return@launch
            saveConfig(cfg.copy(autoAddSteam = on))
            if (on) startSteamAdd()
        }
    }

    override fun syncNow() {
        scope.launch { library.locked { syncLocked(force = true) } }
    }

    override fun forget() {
        scope.launch {
            steamJob?.cancel()
            val cfg = current() ?: return@launch
            saveConfig(null)
            library.setOfflineHosts(emptySet())
            library.locked { library.forgetHost(cfg.hostUuid) }
            mutable.value = PcHostState(loaded = true)
        }
    }

    override fun closeApp(appName: String) {
        scope.launch {
            val cfg = current() ?: return@launch
            val client = HostClient(http, cfg.address, cfg.username, cfg.password, CertPin(cfg.certFingerprint))
            try {
                val running = client.runningApp() ?: return@launch
                if (running.equals(appName, ignoreCase = true)) client.closeApp()
            } catch (e: IOException) {
                // the PC asleep or unreachable: nothing to close
            }
        }
    }

    override fun onVisible(visible: Boolean) {
        this.visible = visible
        pollJob?.cancel()
        pollJob = null
        if (!visible) return
        pollJob = scope.launch {
            while (isActive) {
                poll()
                delay(POLL_EVERY_MS)
            }
        }
    }

    /** Checks the host is up; one that just came back is synced. */
    internal suspend fun poll() {
        val cfg = current() ?: return
        val wasReachable = mutable.value.reachable
        val reachable = isUp(cfg)
        if (reachable && wasReachable == false) library.locked { syncLocked(force = true) }
    }

    private suspend fun isUp(cfg: PcHostConfig): Boolean {
        // another machine at the address isn't the PC
        val up = ping(cfg.address)?.uniqueId.equals(cfg.hostUuid, ignoreCase = true)
        mutable.update { it.copy(reachable = up) }
        library.setOfflineHosts(if (up) emptySet() else setOf(cfg.hostUuid))
        return up
    }

    private suspend fun ping(address: HostAddress): ServerInfo? = try {
        PcHostApi.parseServerInfo(http.serverInfo(address))
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /**
     * Library refresh (Lumen's start, coming back to Lumen, Game sources): imports the host's apps, at most every
     * [SYNC_EVERY_MS] unless [force]d, only while Lumen is in front and the host answers. Called with the library lock held.
     */
    suspend fun syncLocked(force: Boolean = false) {
        val cfg = current() ?: return
        if (!force && (!visible || clock() - lastSyncAt < SYNC_EVERY_MS)) return
        if (!isUp(cfg)) return
        mutable.update { it.copy(syncing = true) }
        try {
            val apps = HostClient(http, cfg.address, cfg.username, cfg.password, CertPin(cfg.certFingerprint)).apps()
            apply(cfg, apps.apps)
            lastSyncAt = clock()
            mutable.update { it.copy(error = null, certificateChanged = false) }
            if (cfg.autoAddSteam && clock() - cfg.lastSteamAddAtMillis >= STEAM_EVERY_MS) startSteamAdd()
        } catch (e: PcHostException) {
            mutable.update { it.copy(error = e.message, certificateChanged = e.kind == PcHostException.Kind.CERTIFICATE_CHANGED) }
        } finally {
            mutable.update { it.copy(syncing = false) }
        }
    }

    private suspend fun apply(cfg: PcHostConfig, apps: List<HostApp>) {
        val games = apps.map { PcHostApi.game(cfg.hostUuid, cfg.hostName, it) }.distinctBy { it.id }
        val utility = apps.filter(HostAppRules::isUtility).map { PcHostApi.game(cfg.hostUuid, cfg.hostName, it).id }.toSet()
        // apps imported before their name was a known utility hide once; later the player's choice stands
        val hideNow = apps.filter { HostAppRules.addedSince(cfg.utilityRules, it) }.map { PcHostApi.game(cfg.hostUuid, cfg.hostName, it).id }.toSet()
        if (library.moonlightInstalled) {
            library.applyHostApps(cfg.hostUuid, games, utility, hideNow)
            if (cfg.utilityRules < HostAppRules.VERSION) {
                val latest = current()
                if (latest != null && latest.hostUuid == cfg.hostUuid) saveConfig(latest.copy(utilityRules = HostAppRules.VERSION))
            }
        }
        mutable.update { it.copy(games = games.count { game -> game.id !in utility }) }
    }

    private fun startSteamAdd() {
        if (steamJob?.isActive == true) return
        steamJob = scope.launch {
            val hostId = current()?.hostUuid
            addFolderGames()
            if (hostId != null) {
                configLock.withLock {
                    val cfg = config
                    if (cfg != null && cfg.hostUuid == hostId) {
                        val updated = cfg.copy(lastSteamAddAtMillis = clock())
                        store.save(updated)
                        config = updated
                        publish()
                    }
                }
            }
        }
    }

    /** The run [connect] or [setAutoAddSteam] started, waited for (tests). */
    internal suspend fun awaitSteamAdd() {
        steamJob?.join()
    }

    /**
     * Brings in the PC's games no store knows, on a host that can (Vibepollo; plain Apollo and Sunshine have neither and
     * are left alone): its Playnite library, linked once (Vibepollo's plugin in Playnite, every installed game synced), and
     * the games in its folders ([PcFolderScan]), added as apps one at a time. Lumen's folder apps whose game is gone are
     * removed; one the player deleted on the PC isn't added again.
     */
    internal suspend fun addFolderGames() {
        val cfg = current() ?: return
        val client = HostClient(http, cfg.address, cfg.username, cfg.password, CertPin(cfg.certFingerprint))
        val added = mutableSetOf<String>()
        val removed = mutableSetOf<String>()
        var linked = cfg.playniteLinked
        try {
            if (!linked) linked = linkPlaynite(client)
            if (client.browse("") == null) return
            val apps = client.apps().apps
            val found = PcFolderScan({ path -> client.browse(path) }).scan(apps.filter { it.lumenFolderPath == null }.map { it.name })
            var writes = 0
            for (app in apps.filter { it.lumenFolderPath != null }) {
                val path = app.lumenFolderPath ?: continue
                if (config?.autoAddSteam != true) break
                if (found.any { it.path.equals(path, ignoreCase = true) } || fileThere(client, path)) continue
                if (writes++ > 0) sleep(ADD_PAUSE_MS)
                client.deleteApp(app.uuid ?: continue)
                removed += path
            }
            for (game in FolderToHost.plan(found, apps, cfg.addedFolderPaths)) {
                if (config?.autoAddSteam != true) break
                if (writes++ > 0) sleep(ADD_PAUSE_MS)
                client.addApp(FolderToHost.body(game))
                added += game.path
            }
        } catch (e: PcHostException) {
            // the PC asleep, or the host refusing: tried again with the next daily run
        } finally {
            val latest = current()
            if (latest != null && latest.hostUuid == cfg.hostUuid) {
                saveConfig(latest.copy(addedFolderPaths = latest.addedFolderPaths - removed + added, playniteLinked = linked))
            }
        }
        if (added.isNotEmpty() || removed.isNotEmpty()) library.locked { syncLocked(force = true) }
    }

    /** Sets up Vibepollo's Playnite link once; true when it is (or there is no Playnite to link). */
    private suspend fun linkPlaynite(client: HostClient): Boolean {
        val link = client.playnite() ?: return true
        if (!link.playniteFound) return true
        if (!link.installed || link.updateAvailable) client.installPlaynitePlugin()
        client.changeSettings(
            org.json.JSONObject()
                .put("playnite_auto_sync", true)
                .put("playnite_sync_all_installed", true)
                .put("playnite_autosync_remove_uninstalled", true),
        )
        return true
    }

    /** The file at [path] is still on the PC (its folder lists it). */
    private suspend fun fileThere(client: HostClient, path: String): Boolean {
        val folder = path.substringBeforeLast('\\', "")
        if (folder.isEmpty()) return true
        // the folder gone too: gone when its own folder still lists (the PC answered), kept when nothing could be read
        val listed = client.browse(folder) ?: return client.browse(folder.substringBeforeLast('\\', "")) == null
        return listed.any { it.path.equals(path, ignoreCase = true) }
    }

    companion object {
        const val POLL_EVERY_MS = 60_000L
        const val SYNC_EVERY_MS = 5 * 60_000L
        const val STEAM_EVERY_MS = 24 * 60 * 60_000L

        /** Each add rewrites the host's app file: one every [ADD_PAUSE_MS]. */
        const val ADD_PAUSE_MS = 400L
    }
}
