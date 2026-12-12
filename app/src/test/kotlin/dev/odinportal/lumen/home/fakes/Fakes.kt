package dev.odinportal.lumen.home.fakes

import dev.odinportal.lumen.core.capability.CapabilityProbe
import dev.odinportal.lumen.core.capability.CapabilityReport
import dev.odinportal.lumen.core.launch.GameLauncher
import dev.odinportal.lumen.core.launch.LaunchResult
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.LibraryRepository
import dev.odinportal.lumen.core.library.RefreshReport
import dev.odinportal.lumen.core.metadata.ArtServer
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.metadata.MetadataRepository
import dev.odinportal.lumen.core.metadata.SteamGridDb
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.settings.UiSettingsRepository
import dev.odinportal.lumen.core.steam.SteamAccount
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.steam.SteamQrState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.odinportal.lumen.home.media.TrailerPlayer
import dev.odinportal.lumen.home.media.TrailerPlayerFactory
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.media.TrailerSource
import dev.odinportal.lumen.home.shell.ArtworkKeys
import dev.odinportal.lumen.home.shell.FolderPicker
import dev.odinportal.lumen.home.shell.HomeAliasControl
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.IdleController
import dev.odinportal.lumen.home.shell.LibraryActions
import dev.odinportal.lumen.home.shell.MediaStorage
import dev.odinportal.lumen.home.shell.ShellDependencies
import dev.odinportal.lumen.home.shell.ShellPreferences
import dev.odinportal.lumen.home.shell.SourceApps
import dev.odinportal.lumen.home.shell.SystemActions
import dev.odinportal.lumen.home.sound.SoundPlayer
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.privileged.DeviceSnapshot
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

fun fakeGame(index: Int, source: GameSource = GameSource.ANDROID_NATIVE) = GameEntry(
    id = "g$index",
    title = "Game $index",
    packageName = "",
    component = null,
    source = source,
    lastPlayedAtMillis = null,
    totalPlayMillis = 0L,
)

class FakeLibraryRepository(initial: List<GameEntry>) : LibraryRepository, LibraryActions {
    private var all = initial
    private val visible = MutableStateFlow(initial.filterNot {
        it.isHidden || it.isRemoved || it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true"
    })
    private val hidden = MutableStateFlow(initial.filter { it.isHidden && !it.isRemoved })
    private val removed = MutableStateFlow(initial.filter { it.isRemoved })
    private val appOnly = MutableStateFlow(initial.filter { !it.isRemoved && it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true" }.mapTo(HashSet()) { it.id }.toSet())
    override val games: StateFlow<List<GameEntry>> = visible
    override val hiddenGames: StateFlow<List<GameEntry>> = hidden
    override val appOnlyIds: StateFlow<Set<String>> = appOnly
    override val removedGames: StateFlow<List<GameEntry>> = removed
    val report = MutableStateFlow<RefreshReport?>(null)
    override val lastRefresh: StateFlow<RefreshReport?> = report
    val folder = MutableStateFlow<String?>(null)
    override val gameNativeFolder: StateFlow<String?> = folder
    val droidDeck = MutableStateFlow<String?>(null)
    override val droidDeckFolder: StateFlow<String?> = droidDeck
    val roms = MutableStateFlow<String?>(null)
    override val romsFolder: StateFlow<String?> = roms
    val extraRoms = MutableStateFlow<List<String>>(emptyList())
    override val extraRomsFolders: StateFlow<List<String>> = extraRoms
    var refreshCount = 0
        private set

    override suspend fun refresh() {
        refreshCount++
    }

    override suspend fun setFavourite(id: String, favourite: Boolean) = update(id) { it.copy(isFavourite = favourite) }

    override suspend fun setHidden(id: String, hidden: Boolean) = update(id) { it.copy(isHidden = hidden) }

    /** The names games had before the first rename, so a blank name gives the found one back. */
    private val foundTitles = mutableMapOf<String, String>()

    override suspend fun setCustomTitle(id: String, title: String?) = update(id) { game ->
        val found = foundTitles.getOrPut(id) { game.title }
        game.copy(title = title?.trim()?.ifEmpty { null } ?: found)
    }

    override suspend fun setRemoved(id: String, removed: Boolean) = update(id) { it.copy(isRemoved = removed) }

    override suspend fun setGameNativeSyncFolder(treeUri: String) {
        folder.value = treeUri
    }

    override suspend fun clearGameNativeSyncFolder() {
        folder.value = null
    }

    override suspend fun setDroidDeckFolder(treeUri: String) {
        droidDeck.value = treeUri
    }

    override suspend fun clearDroidDeckFolder() {
        droidDeck.value = null
    }

    override suspend fun setRomsFolder(treeUri: String) {
        roms.value = treeUri
    }

    override suspend fun clearRomsFolder() {
        roms.value = null
    }

    override suspend fun addRomsFolder(treeUri: String) {
        extraRoms.value = (extraRoms.value + treeUri).distinct().sorted()
    }

    override suspend fun removeRomsFolder(treeUri: String) {
        extraRoms.value = extraRoms.value - treeUri
    }

    val library = MutableStateFlow<String?>(null)
    override val libraryFolder: StateFlow<String?> = library

    /** What the next library folder setup gives (the folder URIs it sets are `<library>/document/<name>`). */
    var librarySetup = dev.odinportal.lumen.core.library.LibraryFolderSetup(gameNative = true, droidDeck = true, roms = true)
    var suggestedLibrary: String? = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FLumen"
    var suggestedRoms: String? = null

    override suspend fun setLibraryFolder(treeUri: String): dev.odinportal.lumen.core.library.LibraryFolderSetup {
        library.value = treeUri
        return assignLibrary(treeUri)
    }

    override suspend fun useLibraryFolder(): dev.odinportal.lumen.core.library.LibraryFolderSetup? =
        library.value?.let(::assignLibrary)

    private fun assignLibrary(root: String): dev.odinportal.lumen.core.library.LibraryFolderSetup {
        val setup = dev.odinportal.lumen.core.library.LibraryFolderSetup(
            gameNative = librarySetup.gameNative && folder.value == null,
            droidDeck = librarySetup.droidDeck && droidDeck.value == null,
            roms = librarySetup.roms && roms.value == null,
        )
        if (setup.gameNative) folder.value = "$root/document/gamenative"
        if (setup.droidDeck) droidDeck.value = "$root/document/droiddeck"
        if (setup.roms) roms.value = "$root/document/roms"
        return setup
    }

    override suspend fun clearLibraryFolder() {
        library.value = null
    }

    override suspend fun suggestedLibraryFolder(): String? = suggestedLibrary

    override suspend fun suggestedRomsFolder(): String? = suggestedRoms

    /** Folders Lumen lost access to (every other folder is readable). */
    val lostAccess = mutableSetOf<String>()

    override fun hasAccess(location: String): Boolean = location !in lostAccess

    val emulators = MutableStateFlow(dev.odinportal.lumen.core.library.EmulatorChoices())
    override val emulatorChoices: StateFlow<dev.odinportal.lumen.core.library.EmulatorChoices> = emulators

    /** Installed emulator packages by system id. */
    val installedEmulatorsBySystem = mutableMapOf<String, List<String>>()

    override fun installedEmulators(systemId: String, fileName: String?): List<String> = installedEmulatorsBySystem[systemId].orEmpty()

    override suspend fun setSystemEmulator(systemId: String, packageName: String?) {
        emulators.value = emulators.value.withSystem(systemId, packageName)
        refresh()
    }

    override suspend fun setGameEmulator(gameId: String, packageName: String?) {
        emulators.value = emulators.value.withGame(gameId, packageName)
        refresh()
    }

    override suspend fun setEmulatorChoices(choices: dev.odinportal.lumen.core.library.EmulatorChoices) {
        emulators.value = choices
        refresh()
    }

    /** What the next ES-DE import gives, and the folders it was asked to read. */
    var esDeResult = dev.odinportal.lumen.core.library.EsDeImportResult(0, 0, 0, 0)
    val esDeImports = mutableListOf<String>()
    var suggestedEsDe: String? = null

    override suspend fun importEsDe(treeUri: String): dev.odinportal.lumen.core.library.EsDeImportResult {
        esDeImports += treeUri
        return esDeResult
    }

    override suspend fun suggestedEsDeFolder(): String? = suggestedEsDe

    fun all(): List<GameEntry> = all

    fun replaceAll(games: List<GameEntry>) {
        all = games
        publish()
    }

    /** Apps that can be added from Apps (as Android's own launcher finds them); any other can't be opened. */
    val openableApps = mutableSetOf<String>()

    override suspend fun addAppAsGame(packageName: String): String? {
        if (packageName !in openableApps) return null
        val id = dev.odinportal.lumen.core.library.GameIds.android(packageName)
        val row = all.firstOrNull { it.id == id }?.let {
            it.copy(isRemoved = false, isHidden = false, launchExtras = it.launchExtras - dev.odinportal.lumen.core.library.APP_ONLY_EXTRA)
        }
            ?: GameEntry(id, packageName, packageName, null, GameSource.ANDROID_NATIVE, null, 0L, isManual = true)
        all = all.filterNot { it.id == id } + row
        publish()
        return id
    }

    override suspend fun hideApp(packageName: String): String? {
        if (packageName !in openableApps) return null
        val id = dev.odinportal.lumen.core.library.GameIds.android(packageName)
        val row = (all.firstOrNull { it.id == id }
            ?: GameEntry(id, packageName, packageName, null, GameSource.ANDROID_NATIVE, null, 0L, isManual = true))
            .let { it.copy(isRemoved = false, isHidden = true, launchExtras = it.launchExtras + (dev.odinportal.lumen.core.library.APP_ONLY_EXTRA to "true")) }
        all = all.filterNot { it.id == id } + row
        publish()
        return id
    }

    override suspend fun unpinApp(id: String) {
        val row = all.firstOrNull { it.id == id } ?: return
        all = if (row.isManual) all - row else all.map { if (it.id == id) it.copy(isRemoved = true) else it }
        publish()
    }

    private fun publish() {
        visible.value = all.filterNot { it.isHidden || it.isRemoved || it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true" }
        hidden.value = all.filter { it.isHidden && !it.isRemoved }
        removed.value = all.filter { it.isRemoved }
        appOnly.value = all.filter { !it.isRemoved && it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true" }.mapTo(HashSet()) { it.id }
    }

    /** As Room's two queries: the hidden list catches up this much later than the visible one (0: together). */
    var hiddenLagMillis = 0L

    private suspend fun update(id: String, transform: (GameEntry) -> GameEntry) {
        require(all.any { it.id == id }) { "Unknown game id $id" }
        all = all.map { if (it.id == id) transform(it) else it }
        visible.value = all.filterNot { it.isHidden || it.isRemoved || it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true" }
        if (hiddenLagMillis > 0) kotlinx.coroutines.delay(hiddenLagMillis)
        hidden.value = all.filter { it.isHidden && !it.isRemoved }
        removed.value = all.filter { it.isRemoved }
        appOnly.value = all.filter { !it.isRemoved && it.launchExtras[dev.odinportal.lumen.core.library.APP_ONLY_EXTRA] == "true" }.mapTo(HashSet()) { it.id }
    }
}

class FakeFolderPicker(var available: Boolean = true, var result: String? = null) : FolderPicker {
    var opened = 0
        private set

    /** Where each opened picker started. */
    val initialUris = mutableListOf<String?>()

    override fun pickFolder(initialUri: String?, onPicked: (String) -> Unit): Boolean {
        if (!available) return false
        opened++
        initialUris += initialUri
        result?.let(onPicked)
        return true
    }
}

class FakeGameLauncher(var result: LaunchResult = LaunchResult.Started) : GameLauncher {
    val launched = mutableListOf<GameEntry>()

    override fun launch(game: GameEntry): LaunchResult {
        launched += game
        return result
    }

    val resumed = mutableListOf<GameEntry>()

    override fun resume(game: GameEntry): LaunchResult {
        resumed += game
        return result
    }

    /** Games brought back by moving their task, with the task id. */
    val resumedTasks = mutableListOf<Pair<GameEntry, Int>>()

    override fun resumeTask(game: GameEntry, taskId: Int): LaunchResult {
        resumedTasks += game to taskId
        return result
    }

    /** Games brought back with no window animation (under the dissolve's picture of Lumen). */
    val quietResumes = mutableListOf<GameEntry>()

    override fun resume(game: GameEntry, taskId: Int?, quiet: Boolean): LaunchResult {
        if (quiet) quietResumes += game
        return if (taskId != null) resumeTask(game, taskId) else resume(game)
    }
}

class FakeUiSettingsRepository : UiSettingsRepository {
    val state = MutableStateFlow(UiSettings(reducedMotion = true))
    override val settings: Flow<UiSettings> = state
    override suspend fun update(transform: (UiSettings) -> UiSettings) {
        state.value = transform(state.value)
    }
}

class FakeCapabilityProbe : CapabilityProbe {
    override suspend fun probe(): CapabilityReport = CapabilityReport(deviceLabel = "Test device", items = emptyList())
}

class FakePrivilegedGateway : PrivilegedGateway {
    val mutableState = MutableStateFlow<PrivilegedState>(PrivilegedState.NotInstalled)
    override val state: StateFlow<PrivilegedState> = mutableState
    override fun start() = Unit
    override fun requestPermission() = Unit
    override suspend fun readSnapshot(): DeviceSnapshot? = null
    override fun stop() = Unit
}

class FakeShellPreferences(swap: Boolean = false, onboardingDone: Boolean = true) : ShellPreferences {
    private val swapState = MutableStateFlow(swap)
    private val onboardingState = MutableStateFlow(onboardingDone)
    val mode = MutableStateFlow(HomeMode.SHELF)
    val sounds = MutableStateFlow(true)
    val volume = MutableStateFlow(100)
    val trailerAudio = MutableStateFlow(false)
    val songs = MutableStateFlow(false)
    val songsAlone = MutableStateFlow(false)
    val music = MutableStateFlow(50)
    val ambient = MutableStateFlow(true)
    val order = MutableStateFlow(dev.odinportal.lumen.home.shell.SpotlightOrder.LAST_PLAYED)
    val saver = MutableStateFlow(dev.odinportal.lumen.home.shell.BatterySaver.OFF)
    val collection = MutableStateFlow(dev.odinportal.lumen.home.shell.CollectionOrder.NAME)
    override val collectionOrder: StateFlow<dev.odinportal.lumen.home.shell.CollectionOrder> = collection
    override fun setCollectionOrder(order: dev.odinportal.lumen.home.shell.CollectionOrder) {
        collection.value = order
    }
    val refresh = MutableStateFlow(RefreshPolicy.DYNAMIC)
    override val swapConfirmBack: StateFlow<Boolean> = swapState
    override val onboardingDone: StateFlow<Boolean> = onboardingState
    override val homeMode: StateFlow<HomeMode> = mode
    override val interfaceSounds: StateFlow<Boolean> = sounds
    override val soundVolume: StateFlow<Int> = volume
    override val trailerSound: StateFlow<Boolean> = trailerAudio
    val storeVideos = MutableStateFlow(true)
    override val storeTrailers: StateFlow<Boolean> = storeVideos
    val storeTab = MutableStateFlow(0)
    override val storeStartTab: StateFlow<Int> = storeTab
    override val gameSongs: StateFlow<Boolean> = songs
    override val songsWithoutTrailers: StateFlow<Boolean> = songsAlone
    override val musicVolume: StateFlow<Int> = music
    override val backgroundMusic: StateFlow<Boolean> = ambient
    override val spotlightOrder: StateFlow<dev.odinportal.lumen.home.shell.SpotlightOrder> = order
    override val batterySaver: StateFlow<dev.odinportal.lumen.home.shell.BatterySaver> = saver
    override val refreshPolicy: StateFlow<RefreshPolicy> = refresh
    val cards = MutableStateFlow<List<String>>(emptyList())
    val pins = MutableStateFlow<List<String>>(emptyList())
    override val cardOrder: StateFlow<List<String>> = cards
    override val gamePins: StateFlow<List<String>> = pins
    val offHome = MutableStateFlow<List<String>>(emptyList())
    override val offHomeGames: StateFlow<List<String>> = offHome
    val tabs = MutableStateFlow<List<String>>(emptyList())
    override val tabOrder: StateFlow<List<String>> = tabs
    override fun setTabOrder(names: List<String>) {
        tabs.value = names.toList()
    }
    override fun setOffHomeGames(ids: List<String>) {
        offHome.value = ids.toList()
    }
    val pinned = MutableStateFlow<List<String>>(emptyList())
    override val pinnedApps: StateFlow<List<String>> = pinned
    override fun setPinnedApps(ids: List<String>) {
        pinned.value = ids.toList()
    }
    override fun setCardOrder(keys: List<String>) {
        cards.value = keys.toList()
    }
    override fun setGamePins(ids: List<String>) {
        pins.value = ids.toList()
    }
    override fun setSwapConfirmBack(enabled: Boolean) {
        swapState.value = enabled
    }
    override fun setOnboardingDone() {
        onboardingState.value = true
    }
    override var otherHomeMode: HomeMode = HomeMode.SHELF
    override fun setHomeMode(mode: HomeMode) {
        this.mode.value = mode
        if (mode != HomeMode.SPOTLIGHT) otherHomeMode = mode
    }
    override fun setInterfaceSounds(enabled: Boolean) {
        sounds.value = enabled
    }
    override fun setSoundVolume(percent: Int) {
        volume.value = percent.coerceIn(0, 100)
    }
    override fun setTrailerSound(enabled: Boolean) {
        trailerAudio.value = enabled
    }
    override fun setStoreTrailers(enabled: Boolean) {
        storeVideos.value = enabled
    }
    override fun setStoreStartTab(tab: Int) {
        storeTab.value = tab
    }
    override fun setGameSongs(enabled: Boolean) {
        songs.value = enabled
    }
    override fun setSongsWithoutTrailers(enabled: Boolean) {
        songsAlone.value = enabled
    }
    override fun setMusicVolume(percent: Int) {
        music.value = percent.coerceIn(0, 100)
    }
    override fun setBackgroundMusic(enabled: Boolean) {
        ambient.value = enabled
    }
    override fun setSpotlightOrder(order: dev.odinportal.lumen.home.shell.SpotlightOrder) {
        this.order.value = order
    }
    override fun setBatterySaver(saver: dev.odinportal.lumen.home.shell.BatterySaver) {
        this.saver.value = saver
    }
    override fun setRefreshPolicy(policy: RefreshPolicy) {
        refresh.value = policy
    }
    val startTab = MutableStateFlow(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.HOME_START_TAB)
    val lastTab = MutableStateFlow(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.HOME_START_TAB)
    val startFilter = MutableStateFlow(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.HOME_START_FILTER)
    val intro = MutableStateFlow(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.START_UP_ANIMATION)
    override val homeStartTab: StateFlow<String> = startTab
    override val lastHomeTab: StateFlow<String> = lastTab
    override val homeStartFilter: StateFlow<String> = startFilter
    override val startUpAnimation: StateFlow<Boolean> = intro
    val cover = MutableStateFlow(true)
    override val loadingScreen: StateFlow<Boolean> = cover
    override fun setLoadingScreen(enabled: Boolean) {
        cover.value = enabled
    }
    override fun setHomeStartTab(tab: String) {
        startTab.value = tab
    }
    override fun setLastHomeTab(tab: String) {
        lastTab.value = tab
    }
    override fun setHomeStartFilter(filter: String) {
        startFilter.value = filter
    }
    override fun setStartUpAnimation(enabled: Boolean) {
        intro.value = enabled
    }
}

class FakeMetadataRepository(initial: Map<String, GameMetadata> = emptyMap()) : MetadataRepository {
    val state = MutableStateFlow(initial)
    val ingestRequests = mutableListOf<Collection<String>>()
    val pausedChanges = mutableListOf<Boolean>()
    val unplayableTrailers = mutableListOf<Pair<String, String>>()
    override val all: StateFlow<Map<String, GameMetadata>> = state
    val ingest = MutableStateFlow<IngestState>(IngestState.Idle)
    override val ingestState: StateFlow<IngestState> = ingest
    override fun metadata(gameId: String): Flow<GameMetadata?> = state.map { it[gameId] }
    override fun requestIngest(gameIds: Collection<String>, force: Boolean) {
        ingestRequests += gameIds
    }
    override fun setPaused(paused: Boolean, reason: String) {
        pausedChanges += paused
    }
    val pending = MutableStateFlow<Set<String>>(emptySet())
    override val artPending: StateFlow<Set<String>> = pending
    override fun markTrailerUnplayable(gameId: String, youtubeId: String) {
        unplayableTrailers += gameId to youtubeId
    }

    var artChoices: List<dev.odinportal.lumen.core.metadata.ArtChoice> = emptyList()
    val usedArt = mutableListOf<Triple<String, dev.odinportal.lumen.core.metadata.ArtKind, dev.odinportal.lumen.core.metadata.ArtChoice>>()
    override suspend fun providerArtChoices(gameId: String, kind: dev.odinportal.lumen.core.metadata.ArtKind) = artChoices
    override suspend fun useProviderArt(
        gameId: String,
        kind: dev.odinportal.lumen.core.metadata.ArtKind,
        choice: dev.odinportal.lumen.core.metadata.ArtChoice,
    ): Boolean {
        usedArt += Triple(gameId, kind, choice)
        return true
    }
}

class FakeArtworkKeys(initial: CredentialState = CredentialState.ABSENT) : ArtworkKeys {
    val state = MutableStateFlow<CredentialState?>(initial)
    var stored: String? = null
    override val steamGridDbKey: StateFlow<CredentialState?> = state
    override suspend fun setSteamGridDbKey(key: String?) {
        require(key == null || SteamGridDb.isValidKey(key)) { "A SteamGridDB API key is 32 hexadecimal characters" }
        stored = key
        state.value = if (key == null) CredentialState.ABSENT else CredentialState.PRESENT
    }

    val server = MutableStateFlow<String?>(null)
    override val artServer: StateFlow<String?> = server
    override var artServerDefault: String? = null

    override suspend fun setArtServer(url: String?) {
        server.value = if (url.isNullOrBlank()) null else requireNotNull(ArtServer.normalize(url)) { "Use an https:// address." }
    }
}

class FakeMediaStorage(initial: MediaDownloads? = MediaDownloads(consent = MediaConsent.ALLOWED)) : MediaStorage {
    val state = MutableStateFlow(initial)
    var bytes = 0L
    var cleared = 0
        private set
    override val downloads: StateFlow<MediaDownloads?> = state
    override suspend fun update(transform: (MediaDownloads) -> MediaDownloads) {
        state.value = transform(state.value ?: MediaDownloads())
    }
    override suspend fun usedBytes(): Long = bytes
    override suspend fun clear() {
        cleared++
        bytes = 0L
    }
}

class FakeSourceApps(var installed: Set<GameSource> = setOf(GameSource.ANDROID_NATIVE)) : SourceApps {
    override fun installedSources(): Set<GameSource> = installed + GameSource.ANDROID_NATIVE
    override fun packageName(source: GameSource): String? =
        if (source == GameSource.ANDROID_NATIVE) null else "test.${source.name.lowercase()}"
}

class FakeSoundPlayer : SoundPlayer {
    val played = mutableListOf<UiSound>()
    override fun play(sound: UiSound, volume: Float) {
        played += sound
    }
    override fun release() = Unit
}

/**
 * Android's audio focus as Lumen's players meet it: an audible player takes it, and the one that held it loses it for
 * good and pauses (ExoPlayer and WebView video both do on a permanent loss).
 */
class FakeAudioFocus {
    fun interface Holder {
        fun onLoss()
    }

    var holder: Holder? = null
        private set

    fun request(who: Holder) {
        if (holder === who) return
        holder?.onLoss()
        holder = who
    }

    fun abandon(who: Holder) {
        if (holder === who) holder = null
    }
}

/**
 * Records every call; the test drives first frames and endings through [listener]. With [audioFocus] it takes the focus
 * while it plays unmuted and pauses when another player takes it, as the real players do.
 */
class FakeTrailerPlayer(private val autoFirstFrame: Boolean = false, private val audioFocus: FakeAudioFocus? = null) : TrailerPlayer {
    override var listener: TrailerPlayer.Listener? = null
    val played = mutableListOf<TrailerSource>()
    var stops = 0
        private set
    var released = false
        private set
    var muted: Boolean? = null
        private set
    var looping: Boolean? = null
        private set
    val isPlaying: Boolean get() = playing

    /** Times another player's audio focus paused it. */
    var focusLosses = 0
        private set

    private var playing = false

    val focusHolder = FakeAudioFocus.Holder {
        if (playing) {
            playing = false
            focusLosses++
        }
    }

    override fun play(source: TrailerSource, muted: Boolean, loop: Boolean) {
        check(!released) { "play() after release()" }
        played += source
        this.muted = muted
        looping = loop
        playing = true
        if (!muted) audioFocus?.request(focusHolder)
        if (autoFirstFrame) listener?.onFirstFrame()
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        if (muted) audioFocus?.abandon(focusHolder) else if (playing) audioFocus?.request(focusHolder)
    }

    override fun stop() {
        stops++
        playing = false
        audioFocus?.abandon(focusHolder)
    }

    override fun release() {
        released = true
        playing = false
        audioFocus?.abandon(focusHolder)
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        Box(modifier.background(Color.DarkGray))
    }
}

/** With [autoFirstFrame] every player reports its first frame as soon as it plays (screenshots). */
class FakeTrailerPlayers(private val autoFirstFrame: Boolean = false, private val audioFocus: FakeAudioFocus? = null) : TrailerPlayerFactory {
    val created = mutableListOf<FakeTrailerPlayer>()
    override fun create(): TrailerPlayer = FakeTrailerPlayer(autoFirstFrame, audioFocus).also { created += it }
}

class FakeHomeAlias : HomeAliasControl {
    private var aliasEnabled = false
    override fun isEnabled(): Boolean = aliasEnabled
    override fun setEnabled(enabled: Boolean) {
        aliasEnabled = enabled
    }
}

class FakeDeviceControls(var power: Boolean = true) : dev.odinportal.lumen.home.shell.DeviceControls {
    var volume = 45
    var mutedNow = false
    val powerCalls = mutableListOf<String>()
    override fun volumePercent(): Int = volume
    override fun setVolumePercent(percent: Int) {
        volume = percent
    }
    override fun isMuted(): Boolean = mutedNow
    override fun setMuted(muted: Boolean) {
        mutedNow = muted
    }
    override fun canSleep(): Boolean = power
    override fun sleep(): Boolean = power.also { powerCalls += "sleep" }
    override fun canOpenPowerMenu(): Boolean = power
    override fun openPowerMenu(): Boolean = power.also { powerCalls += "power menu" }
}

class FakeSystemActions : SystemActions {
    var screenIsOn = true
    val keptAwake = mutableListOf<Boolean>()
    override fun screenOn(): Boolean = screenIsOn
    override fun keepDownloadingAsleep(on: Boolean) {
        keptAwake += on
    }
    var usageAccessOpened = 0
    var homeSettingsOpened = 0
    var usageAccessGranted = false
    override fun hasUsageAccess(): Boolean = usageAccessGranted
    override fun openUsageAccessSettings(): Boolean {
        usageAccessOpened++
        return true
    }
    override fun openHomeSettings(): Boolean {
        homeSettingsOpened++
        return true
    }
    val appInfoOpened = mutableListOf<String>()
    override fun openAppInfo(packageName: String): Boolean {
        appInfoOpened += packageName
        return true
    }
    var packages: Set<String> = emptySet()
    override fun hasApp(packageName: String): Boolean = packageName in packages
    var apps: List<dev.odinportal.lumen.home.shell.InstalledApp> = emptyList()
    override fun installedApps(): List<dev.odinportal.lumen.home.shell.InstalledApp> = apps
    val openedApps = mutableListOf<String>()
    override fun openApp(packageName: String): Boolean {
        openedApps += packageName
        return true
    }
    val openedUrls = mutableListOf<String>()
    override fun openUrl(url: String): Boolean {
        openedUrls += url
        return true
    }
    /** Pages that open in a store's own app rather than the browser. */
    var appLinks: Set<String> = emptySet()
    override fun opensInApp(url: String): Boolean = url in appLinks
    val openedInBrowser = mutableListOf<String>()
    override fun openInBrowser(url: String): Boolean {
        openedInBrowser += url
        return true
    }
    var uninstallable: Set<String> = emptySet()
    override fun canUninstall(packageName: String): Boolean = packageName in uninstallable
    val uninstalled = mutableListOf<String>()
    override fun uninstallApp(packageName: String): Boolean {
        uninstalled += packageName
        return true
    }
    val clipboard = mutableListOf<String>()
    override fun copyToClipboard(label: String, text: String) {
        clipboard += text
    }
}

class FakeSteamAccount(initial: SteamAccountState = SteamAccountState.SignedOut()) : SteamAccount {
    var achievementsFor: suspend (Int) -> dev.odinportal.lumen.core.steam.GameAchievements = {
        dev.odinportal.lumen.core.steam.GameAchievements(emptyList(), playerKnown = false, playerError = null)
    }
    override suspend fun achievements(appId: Int) = achievementsFor(appId)
    override val state = MutableStateFlow(initial)
    override val qrState = MutableStateFlow<SteamQrState>(SteamQrState.Idle)
    var qrStarts = 0
        private set
    var qrCancels = 0
        private set
    val syncs = mutableListOf<Boolean>()
    var signOuts = 0
        private set

    override fun startQrSignIn() {
        qrStarts++
        qrState.value = SteamQrState.ShowingQr("https://s.team/q/1/1234567890")
    }

    var profileQrStarts = 0
    val profilesUsed = mutableListOf<String?>()
    val profilesForgotten = mutableListOf<String>()

    override fun startQrSignIn(forProfile: Boolean) {
        if (forProfile) profileQrStarts++
        startQrSignIn()
    }

    override fun useProfile(id: String?) {
        profilesUsed += id
    }

    override suspend fun forgetProfile(id: String) {
        profilesForgotten += id
    }

    override fun cancelQrSignIn() {
        qrCancels++
        qrState.value = SteamQrState.Idle
    }

    override fun syncOwnedGames(force: Boolean) {
        syncs += force
    }

    override suspend fun signOut() {
        signOuts++
        state.value = SteamAccountState.SignedOut()
        webApiKey.value = dev.odinportal.lumen.core.metadata.CredentialState.ABSENT
        storedWebApiKey = null
    }

    override val webApiKey = MutableStateFlow<dev.odinportal.lumen.core.metadata.CredentialState?>(dev.odinportal.lumen.core.metadata.CredentialState.ABSENT)
    var storedWebApiKey: String? = null
        private set

    override suspend fun setWebApiKey(key: String?) {
        require(key.isNullOrBlank() || dev.odinportal.lumen.core.metadata.SteamWebApiKeys.isValid(key)) { "A Steam Web API key is 32 hexadecimal characters" }
        storedWebApiKey = key?.trim()?.takeIf { it.isNotEmpty() }
        webApiKey.value = if (storedWebApiKey != null) dev.odinportal.lumen.core.metadata.CredentialState.PRESENT else dev.odinportal.lumen.core.metadata.CredentialState.ABSENT
    }
}

class FakeShell(
    games: List<GameEntry>,
    scope: CoroutineScope,
    val idle: IdleController = IdleController(scope, clock = { 0L }),
    val capabilityProbe: CapabilityProbe = FakeCapabilityProbe(),
    val metadata: FakeMetadataRepository = FakeMetadataRepository(),
    val artworkKeys: FakeArtworkKeys = FakeArtworkKeys(),
    val mediaStorage: FakeMediaStorage = FakeMediaStorage(),
    val sourceApps: FakeSourceApps = FakeSourceApps(),
    trailerPolicy: TrailerPolicy = TrailerPolicy(),
    val trailerPlayers: FakeTrailerPlayers = FakeTrailerPlayers(),
    val steam: FakeSteamAccount = FakeSteamAccount(),
    val deviceControls: FakeDeviceControls = FakeDeviceControls(),
    captureStore: dev.odinportal.lumen.home.media.CaptureStore = dev.odinportal.lumen.home.media.NoCaptures,
    avatars: dev.odinportal.lumen.home.shell.AvatarPictures = dev.odinportal.lumen.home.shell.NoAvatarPictures,
    val processes: FakeGameProcesses = FakeGameProcesses(),
    val gamePause: FakeGamePause = FakeGamePause(),
    val sessionTracker: FakeSessionTracker = FakeSessionTracker(),
    val frontSignals: FakeFrontSignals = FakeFrontSignals(),
    val launchCover: dev.odinportal.lumen.home.shell.LaunchCoverPort = dev.odinportal.lumen.home.shell.NoLaunchCover,
    val news: dev.odinportal.lumen.core.news.NewsCatalog? = null,
    val store: dev.odinportal.lumen.core.store.StoreCatalog? = null,
    activity: dev.odinportal.lumen.core.session.PlayActivity = dev.odinportal.lumen.core.session.PlayActivity.EMPTY,
    ambientPlayers: () -> dev.odinportal.lumen.home.media.AmbientPlayer = { dev.odinportal.lumen.home.media.NoAmbientPlayer },
    songs: dev.odinportal.lumen.home.media.SongSource = dev.odinportal.lumen.home.media.NoSongs,
    songPlayers: () -> dev.odinportal.lumen.home.media.SongPlayer = { error("No song player in this test") },
    val profileStore: dev.odinportal.lumen.home.shell.ProfileStore = dev.odinportal.lumen.home.shell.MemoryProfileStore(),
    val parentalPin: dev.odinportal.lumen.home.shell.PinStore = dev.odinportal.lumen.home.shell.MemoryPinStore(),
    /** Every play session as the session tracker gives it (the open ones until the time asked). */
    sessions: suspend (Long) -> List<dev.odinportal.lumen.core.session.PlaySession> = { emptyList() },
    val retro: dev.odinportal.lumen.core.retro.RetroAchievements = dev.odinportal.lumen.core.retro.NoRetroAchievements,
    val gameNativeCompat: FakeGameNativeCompat = FakeGameNativeCompat(),
    val pcHosts: dev.odinportal.lumen.core.pchost.PcHosts = dev.odinportal.lumen.core.pchost.NoPcHosts,
    val gameNativeDetection: dev.odinportal.lumen.home.shell.GameNativeDetection = dev.odinportal.lumen.home.shell.NoGameNativeDetection,
    val discordPresence: dev.odinportal.lumen.home.launch.DiscordPresenceController? = null,
) {
    val systemActions = FakeSystemActions()
    val library = FakeLibraryRepository(games)
    val folderPicker = FakeFolderPicker()
    val launcher = FakeGameLauncher()
    val settings = FakeUiSettingsRepository()
    val preferences = FakeShellPreferences()
    val privileged = FakePrivilegedGateway()
    val sounds = FakeSoundPlayer()
    var now = 0L
    val deps = ShellDependencies(
        library = library,
        libraryActions = library,
        metadata = metadata,
        artworkKeys = artworkKeys,
        steam = steam,
        mediaStorage = mediaStorage,
        folderPicker = folderPicker,
        launcher = launcher,
        uiSettingsRepository = settings,
        uiSettings = settings.state,
        capabilityProbe = capabilityProbe,
        privileged = privileged,
        preferences = preferences,
        homeAlias = FakeHomeAlias(),
        systemActions = systemActions,
        sourceApps = sourceApps,
        sounds = sounds,
        trailerPlayers = trailerPlayers,
        idle = idle,
        scope = scope,
        versionName = "test",
        clock = { now },
        trailerPolicy = trailerPolicy,
        deviceControls = deviceControls,
        captureStore = captureStore,
        avatars = avatars,
        processes = processes,
        gamePause = gamePause,
        sessionTracker = sessionTracker,
        frontSignals = frontSignals,
        launchCover = launchCover,
        news = news,
        store = store,
        activity = { activity },
        ambientPlayers = ambientPlayers,
        songs = songs,
        songPlayers = songPlayers,
        profileStore = profileStore,
        parentalPin = parentalPin,
        sessions = sessions,
        retro = retro,
        gameNativeCompat = gameNativeCompat,
        pcHosts = pcHosts,
        gameNativeDetection = gameNativeDetection,
        discordPresence = discordPresence,
    )
}

/** GameNative's compatibility list as given; counts the reads asked for. */
class FakeGameNativeCompat(verdicts: Map<String, dev.odinportal.lumen.core.library.GameNativeVerdict> = emptyMap()) :
    dev.odinportal.lumen.core.library.GameNativeCompatibility {
    override val verdicts = kotlinx.coroutines.flow.MutableStateFlow(verdicts)
    var refreshes = 0
    override fun refresh() {
        refreshes++
    }
}

/** What Android says about each game's process: true, false (gone) or null (can't tell). */
class FakeGameProcesses(var clock: Long = 1_000_000L) : dev.odinportal.lumen.home.shell.GameProcesses {
    val running = mutableMapOf<String, Boolean?>()
    override fun now(): Long = clock
    override fun isRunning(packageName: String, launchedAtMillis: Long): Boolean? = running[packageName]
    override fun close(packageName: String): Boolean = true

    /** What a privileged backend sees of each package; absent: no backend can look. */
    val runStates = mutableMapOf<String, dev.odinportal.lumen.privileged.PackageRunState?>()
    val runStateReads = mutableListOf<String>()

    override suspend fun runState(packageName: String): dev.odinportal.lumen.privileged.PackageRunState? {
        runStateReads += packageName
        return runStates[packageName]
    }

    /** Each package's open task as a privileged backend reads it; absent: none (or no backend). */
    val taskIds = mutableMapOf<String, Int>()

    override suspend fun taskId(packageName: String): Int? = taskIds[packageName]

    var gameNativeContainer: String? = null

    override suspend fun gameNativeContainer(): String? = gameNativeContainer
}

/** What the accessibility service saw of how the game left the front; null: the service is off. */
class FakeFrontSignals : dev.odinportal.lumen.home.shell.GameFrontSignals {
    var seen: dev.odinportal.lumen.home.shell.GameDeparture? = null
    override fun departure(): dev.odinportal.lumen.home.shell.GameDeparture? = seen
    override var onGameWindowChanged: () -> Unit = {}
    override var onGameShown: () -> Unit = {}
}

class FakeGamePause : dev.odinportal.lumen.home.shell.GamePausePort {
    val mutablePaused = MutableStateFlow(false)
    override val paused: StateFlow<Boolean> = mutablePaused
    override var onResumeRequested: () -> Unit = {}
    override var onCloseRequested: () -> Unit = {}
    override var openGames: () -> List<dev.odinportal.lumen.home.shell.SwitchTarget> = { emptyList() }
    override var onSwitchRequested: (String) -> Unit = {}
    var resumeResult = dev.odinportal.lumen.home.shell.PauseResume.RESUMED
    var endResult = true
    override var freezesNativeChildren = false
    val calls = mutableListOf<String>()

    /** The package the game being watched runs as (what a detach hands off). */
    var currentPackage: String? = null

    /** False to make a detach fail (the game wasn't actually frozen), so the shell ends it instead of keeping it. */
    var canDetach = true

    override fun watch(packageName: String, source: GameSource, title: String?, gameId: String?) {
        calls += "watch $packageName"
        currentPackage = packageName
    }

    /** True: the dissolve's picture of Lumen goes up, and the game comes back quietly under it. */
    var dissolves = false

    override fun dissolveIntoGame(packageName: String, start: (quiet: Boolean) -> Unit) {
        calls += "dissolve $packageName"
        start(dissolves)
    }

    /** Simulate double-Home: the watched game is paused and frozen behind Lumen. */
    fun pauseFrozen() {
        mutablePaused.value = true
    }

    override suspend fun resume(): dev.odinportal.lumen.home.shell.PauseResume {
        calls += "resume"
        if (resumeResult != dev.odinportal.lumen.home.shell.PauseResume.STILL_FROZEN) mutablePaused.value = false
        return resumeResult
    }

    override suspend fun end(): Boolean {
        calls += "end"
        if (endResult) mutablePaused.value = false
        return endResult
    }

    override suspend fun detach(): dev.odinportal.lumen.home.shell.DetachedGame? {
        calls += "detach"
        val pkg = currentPackage
        if (!mutablePaused.value || !canDetach || pkg == null) return null
        mutablePaused.value = false
        return dev.odinportal.lumen.home.shell.DetachedGame(pkg, null)
    }

    /** False to make a switch-suspend fail (the freeze was refused), so the shell ends the outgoing game instead. */
    var canSuspendForSwitch = true

    override suspend fun suspendForSwitch(): dev.odinportal.lumen.home.shell.DetachedGame? {
        calls += "suspendForSwitch"
        val pkg = currentPackage
        if (!canSuspendForSwitch || pkg == null) return null
        mutablePaused.value = false
        return dev.odinportal.lumen.home.shell.DetachedGame(pkg, null)
    }

    override suspend fun releaseSlot(packageName: String) {
        calls += "releaseSlot $packageName"
    }
}

class FakeSessionTracker : dev.odinportal.lumen.core.session.SessionTracker {
    val calls = mutableListOf<String>()
    var open: dev.odinportal.lumen.core.session.OpenSession? = null
    var endedOnResume: List<dev.odinportal.lumen.core.session.EndedSession> = emptyList()
    var playedWhenEnded = 0L

    override suspend fun onGameLaunched(game: GameEntry, atMillis: Long) {
        calls += "launched ${game.id}"
    }

    override suspend fun onLumenResumed(atMillis: Long, runningGameId: String?): List<dev.odinportal.lumen.core.session.EndedSession> {
        calls += "lumenResumed running=$runningGameId"
        return endedOnResume
    }

    override suspend fun onGameEnded(gameId: String, atMillis: Long): dev.odinportal.lumen.core.session.EndedSession {
        calls += "ended $gameId"
        return dev.odinportal.lumen.core.session.EndedSession(gameId, playedWhenEnded)
    }

    override suspend fun onLaunchFailed(gameId: String, launchedAtMillis: Long) {
        calls += "launchFailed $gameId since $launchedAtMillis"
    }

    override suspend fun openSession(): dev.odinportal.lumen.core.session.OpenSession? = open
}

/** A RetroAchievements account in memory: [results] by library id, [signIns] what Save sent. */
class FakeRetroAchievements(
    initial: dev.odinportal.lumen.core.retro.RaAccountState = dev.odinportal.lumen.core.retro.RaAccountState.SignedOut(),
) : dev.odinportal.lumen.core.retro.RetroAchievements {
    val mutableState = MutableStateFlow(initial)
    override val state: StateFlow<dev.odinportal.lumen.core.retro.RaAccountState> = mutableState
    val results = mutableMapOf<String, dev.odinportal.lumen.core.retro.RaResult>()
    val signIns = mutableListOf<Pair<String, String>>()
    var signInError: String? = null
    var signInThrows: Throwable? = null
    var restored: String? = null

    override suspend fun signIn(username: String, key: String) {
        signIns += username to key
        signInThrows?.let { throw it }
        signInError?.let { throw dev.odinportal.lumen.core.retro.RaException(it) }
        mutableState.value = dev.odinportal.lumen.core.retro.RaAccountState.SignedIn(username)
    }

    override suspend fun signOut() {
        mutableState.value = dev.odinportal.lumen.core.retro.RaAccountState.SignedOut()
    }

    override suspend fun restoreUsername(username: String) {
        restored = username
    }

    override fun backupUsername(): String? = when (val s = mutableState.value) {
        is dev.odinportal.lumen.core.retro.RaAccountState.SignedIn -> s.username
        is dev.odinportal.lumen.core.retro.RaAccountState.SignedOut -> s.username
        else -> null
    }

    override fun cached(libraryId: String): dev.odinportal.lumen.core.retro.RaResult? = null

    override suspend fun progress(rom: dev.odinportal.lumen.core.retro.RomRef, force: Boolean): dev.odinportal.lumen.core.retro.RaResult? =
        if (mutableState.value is dev.odinportal.lumen.core.retro.RaAccountState.SignedIn) results[rom.libraryId] else null
}

/** PC streaming without a network: state and found PCs set by the test, calls counted. */
class FakePcHosts : dev.odinportal.lumen.core.pchost.PcHosts {
    val stateFlow = kotlinx.coroutines.flow.MutableStateFlow(dev.odinportal.lumen.core.pchost.PcHostState(loaded = true))
    val foundFlow = kotlinx.coroutines.flow.MutableStateFlow<List<dev.odinportal.lumen.core.pchost.FoundHost>>(emptyList())
    override val state = stateFlow
    override val found = foundFlow
    var discovering = false
    var answer: String? = null
    val connected = mutableListOf<Triple<dev.odinportal.lumen.core.pchost.HostAddress, String, String>>()
    val steamSwitches = mutableListOf<Boolean>()
    var syncs = 0
    var forgets = 0
    override fun startDiscovery() {
        discovering = true
    }
    override fun stopDiscovery() {
        discovering = false
    }
    override suspend fun connect(address: dev.odinportal.lumen.core.pchost.HostAddress, username: String, password: String): String? {
        connected += Triple(address, username, password)
        return answer
    }
    override fun setAutoAddSteam(on: Boolean) {
        steamSwitches += on
    }
    override fun syncNow() {
        syncs++
    }
    override fun forget() {
        forgets++
    }
    override fun onVisible(visible: Boolean) = Unit
}
