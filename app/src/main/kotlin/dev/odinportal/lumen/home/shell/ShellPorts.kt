package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.LibraryFolderSetup
import dev.odinportal.lumen.core.library.RefreshReport
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.session.SessionTracker
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.privileged.PackageRunState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The home layouts, in the picker's order (Settings > Home Screen > Layout, the menu's Layout, View/Select steps through
 * them). [storageId] is what preferences, profiles and backups keep: Shelf was "Library" before the grid took that name,
 * so its id stays "LIBRARY" and existing choices carry over unchanged. A new layout needs an entry here (a new, unique
 * [storageId]), its content in HomeScreen's `when (m)`, its game focus key in `HomeKeys.game` and its keys' handling in
 * HomeScreen's input.
 */
enum class HomeMode(val label: String, val storageId: String) {
    SPOTLIGHT("Spotlight", "SPOTLIGHT"),

    /** PS5-style Game Library: filter tabs, a count and sort line, a grid of square tiles. */
    LIBRARY("Library", "GAME_LIBRARY"),

    /** Selene's Collection view: the game's art, logo and figures over one row of covers. */
    SHELF("Shelf", "LIBRARY"),

    /** Art Book Next's system view: a carousel of slanted panels, one per source, console and collection (ArtBookMode.kt). */
    ART_BOOK("Art Book", "ART_BOOK"),
    ;

    /** The next layout (View/Select and the menu's Layout step through them). */
    fun next(): HomeMode = entries[(ordinal + 1) % entries.size]

    /** What builds before the layout picker read [storageId] from the old key: Spotlight for any layout they don't know. */
    val legacyId: String get() = if (this == SHELF) SHELF.storageId else SPOTLIGHT.storageId

    companion object {
        /** A stored id (also the old enum names: "LIBRARY" was today's Shelf); null when unknown. */
        fun fromStorage(id: String?): HomeMode? = entries.firstOrNull { it.storageId == id }
    }
}

/** App-local preferences that core's UiSettings does not cover. */
/** What each [ShellPreferences] value is until the user changes it (Settings' Changed group and Reset compare with these). */
object ShellPreferenceDefaults {
    const val SWAP_CONFIRM_BACK = false
    val HOME_MODE = HomeMode.SPOTLIGHT
    const val INTERFACE_SOUNDS = true
    const val SOUND_VOLUME = 100
    const val TRAILER_SOUND = false
    const val STORE_TRAILERS = true
    const val STORE_START_TAB = 0
    const val GAME_SONGS = true
    const val SONGS_WITHOUT_TRAILERS = false
    const val MUSIC_VOLUME = 50
    const val BACKGROUND_MUSIC = true
    val SPOTLIGHT_ORDER = SpotlightOrder.LAST_PLAYED
    val COLLECTION_ORDER = CollectionOrder.NAME
    val BATTERY_SAVER = BatterySaver.WHEN_LOW
    val REFRESH_POLICY = RefreshPolicy.DYNAMIC
    /** The home starts on All, as it always has. */
    const val HOME_START_TAB = "ALL"
    const val HOME_START_FILTER = "ALL"
    const val START_UP_ANIMATION = true
    const val LOADING_SCREEN = true
}

/** [ShellPreferences.homeStartTab]'s value for the source tab the home was last on. */
const val HOME_START_LAST_USED = "LAST_USED"

interface ShellPreferences {
    val swapConfirmBack: StateFlow<Boolean>
    val onboardingDone: StateFlow<Boolean>
    val homeMode: StateFlow<HomeMode>

    /** The layout View/Select switches to from Spotlight: the last other layout chosen (Shelf until one is). */
    val otherHomeMode: HomeMode
    val interfaceSounds: StateFlow<Boolean>

    /** Interface sound volume, 0-100 (Selene's `soundvolume`). */
    val soundVolume: StateFlow<Int>
    val trailerSound: StateFlow<Boolean>

    /** Selene's "Store trailers": a game's trailer plays on its Store page. */
    val storeTrailers: StateFlow<Boolean>

    /** Selene's "Store opens on": the store tab ([dev.odinportal.lumen.home.screens.STORE_TABS]) the Store starts on. */
    val storeStartTab: StateFlow<Int>

    /** Selene's "Songs for each game": a game's song plays with its trailer card (or on its own, below). */
    val gameSongs: StateFlow<Boolean>

    /** Selene's "Game music without trailers": the song starts once you rest on a game, trailer or not. */
    val songsWithoutTrailers: StateFlow<Boolean>

    /** Music volume, 0-100 (Selene's `musicvolume`). */
    val musicVolume: StateFlow<Int>

    /** Selene OST behind the home when no game's song or trailer sound plays (D-4; Selene's "Ambient music"). */
    val backgroundMusic: StateFlow<Boolean>

    /** Spotlight's order (Selene's "Sort each tab"): last played, name or most played; favourites first in each. */
    val spotlightOrder: StateFlow<SpotlightOrder>

    /** The Collection view's order (Selene's "Sort this tab"): name A-Z, last played, most played or recently added. */
    val collectionOrder: StateFlow<CollectionOrder>

    /** When Lumen saves battery: when low (20 % or less, unplugged), always, or never. */
    val batterySaver: StateFlow<BatterySaver>
    val refreshPolicy: StateFlow<RefreshPolicy>

    /** Spotlight's cards in the order the player moved them to (Selene's `selene-card-order.txt`), by card key; empty: as shipped. */
    val cardOrder: StateFlow<List<String>>

    /** Games the player moved on Spotlight, leading its row in this order (Selene's `selene-game-order.txt`), by game id. */
    val gamePins: StateFlow<List<String>>

    /** Settings > Start-up > Opens on: a source tab's name, or [HOME_START_LAST_USED] for the one the home was last on. */
    val homeStartTab: StateFlow<String>

    /** The source tab the home was last on, by name (what Opens on's Last used starts on). */
    val lastHomeTab: StateFlow<String>

    /** Settings > Start-up > Starting filter: the built-in filter the home's row starts with, by name. */
    val homeStartFilter: StateFlow<String>

    /** Settings > Start-up > Start-up animation: Spotlight's fly-in the first time it shows after Lumen starts. */
    val startUpAnimation: StateFlow<Boolean>

    /**
     * Settings > Loading screen over games: Lumen covers launches and keeps its loading-screen service on (turning it on
     * itself through Shizuku). Off: no cover, and Lumen never turns the service on.
     */
    val loadingScreen: StateFlow<Boolean>
    fun setLoadingScreen(enabled: Boolean)
    fun setHomeStartTab(tab: String)
    fun setLastHomeTab(tab: String)
    fun setHomeStartFilter(filter: String)
    fun setStartUpAnimation(enabled: Boolean)
    fun setSwapConfirmBack(enabled: Boolean)
    fun setOnboardingDone()
    fun setHomeMode(mode: HomeMode)
    fun setInterfaceSounds(enabled: Boolean)
    fun setSoundVolume(percent: Int)
    fun setTrailerSound(enabled: Boolean)
    fun setStoreTrailers(enabled: Boolean)
    fun setStoreStartTab(tab: Int)
    fun setGameSongs(enabled: Boolean)
    fun setSongsWithoutTrailers(enabled: Boolean)
    fun setMusicVolume(percent: Int)
    fun setBackgroundMusic(enabled: Boolean)
    fun setSpotlightOrder(order: SpotlightOrder)
    fun setCollectionOrder(order: CollectionOrder)
    fun setBatterySaver(saver: BatterySaver)
    fun setRefreshPolicy(policy: RefreshPolicy)
    fun setCardOrder(keys: List<String>)
    fun setGamePins(ids: List<String>)

    /** Games the player left off the home (still in the library, Search and collections), by game id. */
    val offHomeGames: StateFlow<List<String>>
    fun setOffHomeGames(ids: List<String>)

    /** Apps pinned to Home from Apps (not games): in All only, by game id. */
    val pinnedApps: StateFlow<List<String>>
    fun setPinnedApps(ids: List<String>)

    /** The home's tabs in the order the player set (tab names, [HomeTab.name]); empty: as Lumen shows them. */
    val tabOrder: StateFlow<List<String>>
    fun setTabOrder(names: List<String>)
}

/** The disabled-by-default HOME activity-alias. */
interface HomeAliasControl {
    fun isEnabled(): Boolean
    fun setEnabled(enabled: Boolean)

    /** Lumen is listed and Android's Home goes to it (it holds the HOME role), not only listed among the home apps. */
    fun isHome(): Boolean = isEnabled()
}

/** Android system screens Lumen links to. Each returns false when the screen could not be opened. */
/** Selene's loading screen kept over the game until it shows (needs Lumen's loading-screen accessibility service). */
interface LaunchCoverPort {
    /** The service is running, so the cover can stay over the game. */
    fun canCoverGames(): Boolean

    /** The user has turned the service on in Android's accessibility settings. */
    fun isTurnedOn(): Boolean

    /**
     * [canCoverGames], waiting a moment for a service that is on but not bound yet (Lumen's process just started, and
     * Android binds the service a moment after): without the wait the game opened with no cover over it.
     */
    suspend fun awaitCover(): Boolean = canCoverGames()

    /**
     * Fades the cover in for [game], then calls [launch] behind it; a false return (it didn't start) drops the cover.
     * [onShowing] runs when the game itself is on screen and the cover fades into it (Selene's GameReady chime).
     */
    fun show(game: GameView, launch: () -> Boolean, onShowing: () -> Unit)

    /** Lumen is in front again: the cover goes at once. */
    fun dismissNow()

    /**
     * The cover is still up over a launch and hasn't faded into anything yet (no game seen on screen, no runner dialog, no
     * B): the player has seen nothing of the game.
     */
    fun covering(): Boolean = false

    fun openWatchSettings(): Boolean

    /**
     * The service was on before and Android has turned it off (it does when Lumen is force-stopped), and the player hasn't
     * been asked about it since Lumen started (D-3: ask once, then the Settings row shows it).
     */
    fun serviceLost(): Boolean = false

    /** The player was asked to turn the service back on: not again until Lumen starts again. */
    fun serviceLostAsked() = Unit

    /** A privileged backend may be able to turn the service on ([turnOn] is worth trying). */
    fun mayTurnOnItself(): Boolean = false

    /**
     * Puts the service on through the privileged backend (Shizuku), with no question, writing only Lumen's own component.
     * [ServiceTurnOn.ON] once it is on; otherwise why not.
     */
    suspend fun turnOn(): ServiceTurnOn = ServiceTurnOn.NO_BACKEND

    /** Asks Shizuku to allow Lumen (the backend that writes the service's setting). */
    fun askShizukuPermission() = Unit
}

/** What [LaunchCoverPort.turnOn] found. */
enum class ServiceTurnOn {
    ON,

    /** Shizuku is there but hasn't allowed Lumen yet: once it does, Lumen turns the service on itself. */
    NEEDS_SHIZUKU_PERMISSION,

    /** No backend could write it: only Android's accessibility settings can. */
    NO_BACKEND,
}

object NoLaunchCover : LaunchCoverPort {
    override fun canCoverGames(): Boolean = false
    override fun show(game: GameView, launch: () -> Boolean, onShowing: () -> Unit) {
        launch()
    }
    override fun dismissNow() = Unit
    override fun isTurnedOn(): Boolean = false
    override fun openWatchSettings(): Boolean = false
}

/** Games left running in the background (Selene's Now playing / Resume / Close game). */
interface GameProcesses {
    /** Wall-clock time, for [isRunning]'s window. */
    fun now(): Long

    /**
     * Whether [packageName], launched at [launchedAtMillis], is still open. False only on evidence that it is gone (it was
     * force-stopped, or its process died on screen); null when Lumen can't tell (no usage access).
     */
    fun isRunning(packageName: String, launchedAtMillis: Long): Boolean?

    /** Ends [packageName]'s background process (Lumen is in front, so the game is in the background). */
    fun close(packageName: String): Boolean

    /**
     * What a privileged backend sees of [packageName] now: its task and processes (read-only, ADR-0019 amendment). Null
     * when no backend can look (no Shizuku, not granted, a failed read). See [GameExit.privileged].
     */
    suspend fun runState(packageName: String): PackageRunState? = null

    /** The id of [packageName]'s open task, read by a privileged backend; null when none or no backend can read it. */
    suspend fun taskId(packageName: String): Int? = null

    /** The container of the game GameNative has open (`STEAM_1145360`), read as root; null when it can't be read. */
    suspend fun gameNativeContainer(): String? = null
}

/** How the game Lumen started left the front, as Lumen's accessibility service saw it since the game was last in front. */
data class GameDeparture(
    /** The service sent a single Home to the system for the player (the double-press window passed). */
    val homeSent: Boolean,
    /** The first app seen in front after the game: Lumen, another app, or null when none was seen yet. */
    val leftTo: LeftTo?,
)

enum class LeftTo { LUMEN, OTHER }

/** What Lumen's accessibility service sees around the game Lumen started (see `GamePause` and `GameScreenService`). */
interface GameFrontSignals {
    /** How the game left the front; null when the service isn't on, so nothing was seen. */
    fun departure(): GameDeparture?

    /** Set by the shell: a window of the game changed while it is in front (GameNative back on its library). */
    var onGameWindowChanged: () -> Unit

    /** Set by the shell: the game's window came to the front, however it got there (Resume, recents, a notification). */
    var onGameShown: () -> Unit
}

object NoFrontSignals : GameFrontSignals {
    override fun departure(): GameDeparture? = null
    override var onGameWindowChanged: () -> Unit = {}
    override var onGameShown: () -> Unit = {}
}

/** What Resume found when it unfroze the paused game. */
enum class PauseResume {
    /** Unfrozen (or it never was frozen): the game can come to the front. */
    RESUMED,

    /** It stays frozen (no privileged backend right now): it can't draw or take input yet. */
    STILL_FROZEN,

    /** It has no process left (killed while paused): there is nothing to go back to. */
    GONE,
}

/** Selene's Guide pause for the game Lumen started: double-Home freezes it behind Lumen (see `GamePause`). */
interface GamePausePort {
    /** The game is paused behind Lumen. */
    val paused: StateFlow<Boolean>

    /** Set by the shell: return to the tracked game. */
    var onResumeRequested: () -> Unit

    /** Set by the shell: Close game confirmed in the in-game quick panel (ADR-0020). */
    var onCloseRequested: () -> Unit

    /** A game Lumen started is in front: double-Home may pause it. [title] heads the in-game quick panel. */
    fun watch(packageName: String, source: GameSource, title: String? = null, gameId: String? = null)

    /** Unfreezes the game. */
    suspend fun resume(): PauseResume

    /**
     * Back to the game [packageName] through the same soft dissolve as leaving it: a picture of Lumen covers the switch,
     * then fades once the game is in front. [start] brings the game; quiet (true) when the picture is up, so the switch
     * runs with no window animation. Without the picture [start] runs at once, not quiet.
     */
    fun dissolveIntoGame(packageName: String, start: (quiet: Boolean) -> Unit) = start(false)

    /** The game is being closed or has ended: unfrozen and no longer watched. False when it stays frozen for now. */
    suspend fun end(): Boolean

    /**
     * Moves the paused game out of the active slot WITHOUT unfreezing it, so the shell can keep it suspended in the
     * background (multi-slot Quick Resume) and own unfreezing it later ([releaseSlot]). Null unless there is a paused
     * game this run has actually frozen.
     */
    suspend fun detach(): DetachedGame? = null

    /** Unfreezes a background slot's package (one handed out by [detach]) and crosses it off the crash-recovery set. */
    suspend fun releaseSlot(packageName: String) = Unit

    /**
     * Freezes the watched game right now (it is already in the background, with Lumen in front) and hands it off to be kept
     * as a background slot, WITHOUT it having been paused first. For switching straight from one game to another: a single
     * Home takes the player to Lumen without pausing (the device's own double-press-to-home collapses to one Home event, so
     * Lumen never sees a double-Home), yet launching a different game should still keep the one left behind. Returns null if
     * there is no watched game, it can't be frozen, or the freeze was refused — the caller then ends it as before.
     */
    suspend fun suspendForSwitch(): DetachedGame? = null

    /** Set by the shell: the other games kept open in the background, for the in-game quick panel's Switch to. */
    var openGames: () -> List<SwitchTarget>
        get() = { emptyList() }
        set(_) {}

    /** Set by the shell: the running game's id, for its performance profile. */
    var runningGameId: () -> String?
        get() = { null }
        set(_) {}

    /** Set by the shell: the running game's wide art, for the in-game quick panel's header. */
    var runningArt: () -> String?
        get() = { null }
        set(_) {}

    /** Set by the shell: Switch to [gameId] picked in the in-game quick panel (Lumen is already coming forward). */
    var onSwitchRequested: (String) -> Unit
        get() = {}
        set(_) {}

    /**
     * Whether the active privileged backend freezes a game's native child processes too (the PServer root cgroup freezer):
     * then GameNative games can be truly suspended and kept as a background slot (multi-slot Quick Resume).
     */
    val freezesNativeChildren: Boolean get() = false
}

/** Another open game the in-game quick panel can switch to. */
data class SwitchTarget(val gameId: String, val title: String, val art: String? = null)

/** A paused game handed off from the active slot to the shell to keep suspended in the background. */
data class DetachedGame(val packageName: String, val title: String?)

object NoGamePause : GamePausePort {
    override val paused: StateFlow<Boolean> = MutableStateFlow(false)
    override var onResumeRequested: () -> Unit = {}
    override var onCloseRequested: () -> Unit = {}
    override fun watch(packageName: String, source: GameSource, title: String?, gameId: String?) = Unit
    override suspend fun resume(): PauseResume = PauseResume.RESUMED
    override suspend fun end(): Boolean = true
}

/** No play sessions recorded (tests and previews). */
object NoSessionTracker : SessionTracker {
    override suspend fun onGameLaunched(game: GameEntry, atMillis: Long) = Unit
}

/** Selene's Close game for a game Lumen can't end itself (stock Android): see `OverlayGameCloser`. */
interface GameCloserPort {
    fun canClose(): Boolean

    /** Shows the closing screen and ends [packageName]; [onDone] gets whether it worked. */
    fun close(game: GameView, packageName: String, onDone: (Boolean) -> Unit)
}

object NoGameCloser : GameCloserPort {
    override fun canClose(): Boolean = false
    override fun close(game: GameView, packageName: String, onDone: (Boolean) -> Unit) = onDone(false)
}

object NoGameProcesses : GameProcesses {
    override fun now(): Long = 0L
    override fun isRunning(packageName: String, launchedAtMillis: Long): Boolean? = null
    override fun close(packageName: String): Boolean = false
}

/** The device's own controls Selene's menu reaches: the media volume and the power keys. */
interface DeviceControls {
    /** The media volume, 0 to 100. */
    fun volumePercent(): Int
    fun setVolumePercent(percent: Int)

    /** Whether the media volume is muted (Selene's Sound card: A or X mutes). */
    fun isMuted(): Boolean = false
    fun setMuted(muted: Boolean) = Unit

    /** Sleep: Android's lock screen with the screen off. Needs Lumen's accessibility service. */
    fun canSleep(): Boolean = false
    fun sleep(): Boolean = false

    /**
     * Android's own power menu (Restart, Power off): an app can't restart or shut the device down by itself, so this is
     * how Lumen's Restart and Shut down get there. Needs Lumen's accessibility service.
     */
    fun canOpenPowerMenu(): Boolean = false
    fun openPowerMenu(): Boolean = false
}

object NoDeviceControls : DeviceControls {
    override fun volumePercent(): Int = 0
    override fun setVolumePercent(percent: Int) = Unit
}

interface SystemActions {
    /** Whether Lumen may read app usage (playtime of games started outside Lumen). */
    fun hasUsageAccess(): Boolean
    fun openUsageAccessSettings(): Boolean
    fun openHomeSettings(): Boolean
    fun openApp(packageName: String): Boolean
    fun openAppInfo(packageName: String): Boolean

    /** Whether [packageName] is installed with a screen to open. */
    fun hasApp(packageName: String): Boolean

    /** Opens a web page: in the app that handles it (Steam's store page in Steam), else the browser. */
    fun openUrl(url: String): Boolean

    /** Whether [url] opens in an app that isn't a browser (Steam's store page in Steam). Reads the package manager. */
    fun opensInApp(url: String): Boolean = false

    /** Opens a web page in the browser even when an app handles it (the Store's X Web page). */
    fun openInBrowser(url: String): Boolean = openUrl(url)

    /** Puts [text] on the clipboard; Android shows its own copied confirmation. */
    fun copyToClipboard(label: String, text: String)

    /** Every app with a launcher screen except Lumen, by name. Reads the package manager: call it off the main thread. */
    fun installedApps(): List<InstalledApp>

    /** Whether [packageName] is installed and the user may uninstall it (not part of the system image). */
    fun canUninstall(packageName: String): Boolean

    /** Android's own uninstall confirmation for [packageName]. False when it couldn't be opened. */
    fun uninstallApp(packageName: String): Boolean

    /** Whether the screen is on; off means Lumen left the screen because the device went to sleep. */
    fun screenOn(): Boolean = true

    /** Keeps the game media downloads going while the device sleeps, or lets go. */
    fun keepDownloadingAsleep(on: Boolean) = Unit
}

/** [category]: Android's ApplicationInfo.category for the app (-1: none given). */
data class InstalledApp(
    val label: String,
    val packageName: String,
    val category: Int = -1,
    val isGame: Boolean = category == android.content.pm.ApplicationInfo.CATEGORY_GAME,
)

/** The user's optional SteamGridDB API key. Core stores it encrypted; it is never logged or shown back. */
interface ArtworkKeys {
    /** Whether a key is stored; null until the stored state has been read. */
    val steamGridDbKey: StateFlow<CredentialState?>

    /** Stores [key], or removes the stored key with null. A malformed key throws [IllegalArgumentException]. */
    suspend fun setSteamGridDbKey(key: String?)

    /** The artwork server (SteamGridDB proxy, D-6) the user set, normalized; null when none or not read yet. */
    val artServer: StateFlow<String?>

    /** The build's artwork server, used while the user has set none; null when the build has none. */
    val artServerDefault: String?

    /** Stores [url], or removes it with null. An address that isn't https throws [IllegalArgumentException]. */
    suspend fun setArtServer(url: String?)
}

/** The user's game media download choices and the storage the media takes (Settings > Downloads). */
interface MediaStorage {
    /** Null until the stored choices have been read. */
    val downloads: StateFlow<MediaDownloads?>
    suspend fun update(transform: (MediaDownloads) -> MediaDownloads)

    /** Bytes used by downloaded art, the image cache and the trailer cache. */
    suspend fun usedBytes(): Long

    /** Deletes downloaded art and empties both caches; details stay. */
    suspend fun clear()
}

/** The provider apps behind each library source. */
interface SourceApps {
    /** Sources whose provider app is installed. Android itself always counts as installed. */
    fun installedSources(): Set<GameSource>

    /** Package of the provider app for [source], or null for Android's own games. */
    fun packageName(source: GameSource): String?
}

/** Library state and writes beyond core's read-only LibraryRepository interface. */
interface LibraryActions {
    val hiddenGames: StateFlow<List<GameEntry>>
    val appOnlyIds: StateFlow<Set<String>>

    /** Games taken out of the library (Game options > Remove from library), to put back. */
    val removedGames: StateFlow<List<GameEntry>>
    val lastRefresh: StateFlow<RefreshReport?>

    /**
     * Where GameNative's Frontend Sync files are, or null when none is chosen. Like the other folders, a granted tree URI
     * or a folder inside one ([dev.odinportal.lumen.core.library.SafLocation]).
     */
    val gameNativeFolder: StateFlow<String?>

    /** Where DroidDeck's frontend files are, or null when none is chosen. */
    val droidDeckFolder: StateFlow<String?>

    /** The ROMs folder, or null when none is chosen. */
    val romsFolder: StateFlow<String?>

    /** The other folders read for ROMs beside the ROMs folder. */
    val extraRomsFolders: StateFlow<List<String>>

    /** Lumen's library folder ([dev.odinportal.lumen.core.library.LibraryFolders]), or null before it's set up. */
    val libraryFolder: StateFlow<String?>
    suspend fun setFavourite(id: String, favourite: Boolean)
    suspend fun setHidden(id: String, hidden: Boolean)

    /** Any app as a game (an emulator, a recomp, a port): its library id, or null when it can't be opened. */
    suspend fun addAppAsGame(packageName: String): String? = null

    /** Hides a non-game app without adding it to the games library. */
    suspend fun hideApp(packageName: String): String? = null

    /** Takes an app pinned to Home ([addAppAsGame] made its row) back out: its row goes, or is removed as before. */
    suspend fun unpinApp(id: String) {}

    /** The player's own name for a game, shown everywhere instead of the found one; blank or null: the found name again. */
    suspend fun setCustomTitle(id: String, title: String?)

    /**
     * Takes a game out of the library ([removed] true) or puts it back. The game stays installed, and its favourite, name
     * and play history are kept; a rescan doesn't bring it back.
     */
    suspend fun setRemoved(id: String, removed: Boolean)
    suspend fun setGameNativeSyncFolder(treeUri: String)
    suspend fun clearGameNativeSyncFolder()
    suspend fun setDroidDeckFolder(treeUri: String)
    suspend fun clearDroidDeckFolder()
    suspend fun setRomsFolder(treeUri: String)
    suspend fun clearRomsFolder()
    suspend fun addRomsFolder(treeUri: String)
    suspend fun removeRomsFolder(treeUri: String)

    /** Keeps access to the picked library folder and gives every source without a folder its folder in it. */
    suspend fun setLibraryFolder(treeUri: String): LibraryFolderSetup

    /** The same with the library folder already granted, no picker; null when there is none or access was lost. */
    suspend fun useLibraryFolder(): LibraryFolderSetup?
    suspend fun clearLibraryFolder()

    /** Where the picker opens for the library folder (a document URI), made ready to be chosen in one press. */
    suspend fun suggestedLibraryFolder(): String?

    /** An ES-DE ROMs folder on storage to open the ROMs picker at, or null. */
    suspend fun suggestedRomsFolder(): String?

    /** Whether Lumen still holds read access to the folder [location] (lost with a reinstall or a revoked grant). */
    fun hasAccess(location: String): Boolean

    /** Which emulator plays each system and game the player chose one for. */
    val emulatorChoices: StateFlow<dev.odinportal.lumen.core.library.EmulatorChoices>

    /** The installed emulators (packages) for the system [systemId], best first. */
    /** The installed emulators for [systemId] that open [fileName] (null: any file), best first. */
    fun installedEmulators(systemId: String, fileName: String? = null): List<String>

    /** A system's default emulator; null: the first installed. Rescans. */
    suspend fun setSystemEmulator(systemId: String, packageName: String?)

    /** A game's own emulator; null: its system's default. Rescans. */
    suspend fun setGameEmulator(gameId: String, packageName: String?)

    /** Every choice at once (a restored backup). Rescans. */
    suspend fun setEmulatorChoices(choices: dev.odinportal.lumen.core.library.EmulatorChoices)

    /** ES-DE's favourites and hidden games for the ROMs in the library, from the picked ES-DE folder. */
    suspend fun importEsDe(treeUri: String): dev.odinportal.lumen.core.library.EsDeImportResult

    /** ES-DE's folder on storage to open the picker at, or null. */
    suspend fun suggestedEsDeFolder(): String?
}

/** The system folder picker (ACTION_OPEN_DOCUMENT_TREE). */
interface FolderPicker {
    /**
     * Opens the picker, showing [initialUri] (a document URI, `EXTRA_INITIAL_URI`) when given; [onPicked] receives the tree
     * URI unless the user cancels. Returns false when no picker could be opened.
     */
    fun pickFolder(initialUri: String? = null, onPicked: (String) -> Unit): Boolean
}

/** A game downloading in a provider app: its name and how far it is (0 to 100). */
data class ProviderDownload(val title: String, val percent: Int)

/** GameNative's downloads, read from its own progress notification (it has no download API). */
interface GameDownloads {
    val active: StateFlow<List<ProviderDownload>>

    /** Whether the user let Lumen read notifications (needed to see GameNative's downloads). */
    fun hasAccess(): Boolean

    /** Android's notification access screen for Lumen; false when there's none. */
    fun openAccessSettings(): Boolean
}

object NoGameDownloads : GameDownloads {
    override val active: StateFlow<List<ProviderDownload>> = kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    override fun hasAccess(): Boolean = false
    override fun openAccessSettings(): Boolean = false
}

/** A picture ready to be framed for an avatar: a copy upright and at most 2048 px, and its size. */
data class FramingPicture(val path: String, val width: Int, val height: Int)

/**
 * Selene's avatars (`Profiles`, `AnimatedAvatar`): the built-in pictures, the Steam account's own (its animated one when
 * it has it), pictures someone added (kept as copies) and the system's image picker. An avatar is `avatars/<file>` for a
 * built-in one, else the path of a kept copy.
 */
interface AvatarPictures {
    /** The built-in avatars as `avatars/<file>`, the GIFs first (where they're seen), then by name. */
    fun builtIn(): List<String>

    /** Pictures someone added, newest first. */
    fun kept(): List<String>

    /** The Steam account's avatar, saved (read from its public profile at most once a day); null without one. */
    suspend fun steam(steamId: String): String?

    /** Opens the system's image picker; [onPicked] gets the picture unless it's cancelled. False when none could open. */
    fun pick(onPicked: (String) -> Unit): Boolean

    /** Whether the picture at [uri] is a GIF (kept whole, so it keeps moving). */
    suspend fun isGif(uri: String): Boolean

    /** Keeps a copy of [source] (a picked GIF, or the Steam avatar) as an added picture; its path. */
    suspend fun keep(source: String): String

    /** The picked still at [uri], upright and scaled down, for framing; null when it can't be read. */
    suspend fun prepareFraming(uri: String): FramingPicture?

    /** Saves the square at [left], [top] of side [size] (in [picture]'s pixels) as a 512 px avatar; its path. */
    suspend fun keepFramed(picture: FramingPicture, left: Int, top: Int, size: Int): String

    /** Deletes an added picture (Selene's X); false when it couldn't. */
    suspend fun remove(path: String): Boolean
}

object NoAvatarPictures : AvatarPictures {
    override fun builtIn(): List<String> = emptyList()
    override fun kept(): List<String> = emptyList()
    override suspend fun steam(steamId: String): String? = null
    override fun pick(onPicked: (String) -> Unit): Boolean = false
    override suspend fun isGif(uri: String): Boolean = false
    override suspend fun keep(source: String): String = error("No avatar storage in this build")
    override suspend fun prepareFraming(uri: String): FramingPicture? = null
    override suspend fun keepFramed(picture: FramingPicture, left: Int, top: Int, size: Int): String = error("No avatar storage in this build")
    override suspend fun remove(path: String): Boolean = false
}

/** Selene's "Your wallpapers": pictures in a folder the user picked, offered after the bundled wallpapers. */
interface OwnWallpapers {
    /** Tree URI of the chosen folder, or null when none is chosen. */
    val folder: StateFlow<String?>

    /** The folder's pictures (and its subfolders'), as `content://` document URIs in name order; empty with no folder. */
    suspend fun pictures(): List<String>

    /** Whether [uri] (one of the user's own wallpapers) can still be read: its folder kept, the file still there. */
    suspend fun readable(uri: String): Boolean
    suspend fun setFolder(treeUri: String)
    suspend fun clearFolder()

    /**
     * Settings > Look > Choose a picture (user, 2026-12-07): one picture from the system picker, kept with its read access
     * and listed first among the player's wallpapers; its `content://` URI, or null when it couldn't be kept.
     */
    suspend fun addPicture(uri: String): String? = null
}

/** The system's document picker for one picture (ACTION_OPEN_DOCUMENT, any image type). */
interface PicturePicker {
    /** Opens it; [onPicked] gets the picture's URI unless the player cancels. False when none could be opened. */
    fun pickPicture(onPicked: (String) -> Unit): Boolean
}

object NoPicturePicker : PicturePicker {
    override fun pickPicture(onPicked: (String) -> Unit): Boolean = false
}

object NoOwnWallpapers : OwnWallpapers {
    override val folder: StateFlow<String?> = kotlinx.coroutines.flow.MutableStateFlow(null)
    override suspend fun pictures(): List<String> = emptyList()
    override suspend fun readable(uri: String): Boolean = false
    override suspend fun setFolder(treeUri: String) = Unit
    override suspend fun clearFolder() = Unit
}

enum class SpotlightOrder(val label: String) { LAST_PLAYED("Last played"), NAME("Name"), MOST_PLAYED("Most played"), RECENTLY_ADDED("Recently added") }

enum class CollectionOrder(val label: String) {
    NAME("Name"),
    LAST_PLAYED("Last played"),
    MOST_PLAYED("Most played"),
    RECENTLY_ADDED("Recently added");

    /** The next order (the menu's Sort steps through them). */
    fun next(): CollectionOrder = entries[(ordinal + 1) % entries.size]
}

enum class BatterySaver(val label: String) {
    WHEN_LOW("When low"),
    ON("On"),
    OFF("Off");

    /** Saving now, for a battery at [percent] that is [charging] or not. */
    fun active(percent: Int?, charging: Boolean): Boolean = when (this) {
        ON -> true
        OFF -> false
        WHEN_LOW -> percent != null && !charging && percent <= LOW_PERCENT
    }

    companion object {
        const val LOW_PERCENT = 20
    }
}

/** A RomM server's games ([dev.odinportal.lumen.core.romm.RomMLibrary]): set up in Game sources, installed into the ROMs folder. */
interface RomMPort {
    val state: kotlinx.coroutines.flow.StateFlow<dev.odinportal.lumen.core.romm.RomMState>

    /** Null when the server took the login, else why not. */
    suspend fun connect(address: String, username: String, secret: String): String?
    suspend fun disconnect()

    /** Downloads a RomM game into the ROMs folder; null when it's there, else why not. */
    suspend fun download(game: dev.odinportal.lumen.core.library.GameEntry): String?
}

object NoRomM : RomMPort {
    override val state = kotlinx.coroutines.flow.MutableStateFlow(dev.odinportal.lumen.core.romm.RomMState(loaded = true))
    override suspend fun connect(address: String, username: String, secret: String): String? = "RomM isn't available."
    override suspend fun disconnect() = Unit
    override suspend fun download(game: dev.odinportal.lumen.core.library.GameEntry): String? = "RomM isn't available."
}
