package dev.odinportal.lumen.home.shell

import android.util.Log
import dev.odinportal.lumen.home.screens.DownloadSettingsKeys
import dev.odinportal.lumen.home.screens.PC_OFFLINE
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.core.capability.CapabilityProbe
import dev.odinportal.lumen.core.launch.GameLauncher
import dev.odinportal.lumen.core.launch.LaunchResult
import dev.odinportal.lumen.core.library.GameIds
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.GameCopies
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.session.EndedSession
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.library.LibraryRepository
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.IngestPolicy
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.metadata.MetadataRepository
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.TrailerCacheSize
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.settings.UiSettingsRepository
import dev.odinportal.lumen.core.steam.SteamAccount
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputSink
import dev.odinportal.lumen.home.media.CaptureLibrary
import dev.odinportal.lumen.home.media.CaptureStore
import dev.odinportal.lumen.home.media.NoCaptures
import dev.odinportal.lumen.home.media.TrailerController
import dev.odinportal.lumen.home.media.TrailerSlot
import dev.odinportal.lumen.home.media.TrailerState
import androidx.compose.runtime.snapshotFlow
import dev.odinportal.lumen.home.media.SongSource
import dev.odinportal.lumen.home.media.SongPlayer
import dev.odinportal.lumen.home.media.NoSongs
import dev.odinportal.lumen.home.media.AmbientInputs
import dev.odinportal.lumen.home.media.AmbientMusic
import dev.odinportal.lumen.home.media.AmbientPlayer
import dev.odinportal.lumen.home.media.GameMusic
import dev.odinportal.lumen.home.media.NoAmbientPlayer
import dev.odinportal.lumen.home.media.TrailerFormat
import dev.odinportal.lumen.home.media.TrailerPlayerFactory
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.sound.SoundPlayer
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.sound.UiSounds
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.privileged.PackageRunState
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.odinportal.lumen.home.theme.SeleneWallpapers
import dev.odinportal.lumen.home.update.UpdateStatus
import dev.odinportal.lumen.core.library.SafLocation
import androidx.core.net.toUri
import dev.odinportal.lumen.home.screens.treeFolderLabel
import dev.odinportal.lumen.home.update.updateNotice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs

class ShellDependencies(
    val library: LibraryRepository,
    val libraryActions: LibraryActions,
    val metadata: MetadataRepository,
    val artworkKeys: ArtworkKeys,
    /** The optional Steam account; signed out, Lumen works exactly as without it. */
    val steam: SteamAccount,
    val mediaStorage: MediaStorage,
    val folderPicker: FolderPicker,
    /** One picture from the system picker (Settings > Look > Choose a picture). */
    val picturePicker: PicturePicker = NoPicturePicker,
    val launcher: GameLauncher,
    val uiSettingsRepository: UiSettingsRepository,
    val uiSettings: StateFlow<UiSettings>,
    val capabilityProbe: CapabilityProbe,
    val privileged: PrivilegedGateway,
    val preferences: ShellPreferences,
    val homeAlias: HomeAliasControl,
    val systemActions: SystemActions,
    val sourceApps: SourceApps,
    val sounds: SoundPlayer,
    val trailerPlayers: TrailerPlayerFactory,
    val idle: IdleController,
    /** Main-thread scope that outlives a single screen (notices, settings writes, refreshes). */
    val scope: CoroutineScope,
    val versionName: String,
    /** Monotonic milliseconds, for the move-tick throttle. */
    val clock: () -> Long,
    val trailerPolicy: TrailerPolicy = TrailerPolicy(),
    val launchCover: LaunchCoverPort = NoLaunchCover,
    val processes: GameProcesses = NoGameProcesses,
    /** The play sessions of the games Lumen starts: one per launch, however often the player comes back to Lumen. */
    val sessionTracker: dev.odinportal.lumen.core.session.SessionTracker = NoSessionTracker,
    val closer: GameCloserPort = NoGameCloser,
    val gamePause: GamePausePort = NoGamePause,
    /** What Lumen's accessibility service saw of how the game left the front (a self-exit, or the player leaving). */
    val frontSignals: GameFrontSignals = NoFrontSignals,
    /** Selene's Activity figures from the play sessions, each counted for the game the given function names (none: left out). */
    val activity: suspend (gameIdFor: (String) -> String?) -> dev.odinportal.lumen.core.session.PlayActivity = { dev.odinportal.lumen.core.session.PlayActivity.EMPTY },
    val songs: SongSource = NoSongs,
    val songPlayers: () -> SongPlayer = { error("No song player in this build") },
    /** The background music's player (Selene OST, D-4). */
    val ambientPlayers: () -> AmbientPlayer = { NoAmbientPlayer },
    val captureStore: CaptureStore = NoCaptures,
    /** Every play session, the open ones until the given time (which game a capture shows). */
    val sessions: suspend (Long) -> List<dev.odinportal.lumen.core.session.PlaySession> = { emptyList() },
    /** The play history a settings backup carries and a restore merges in. */
    val playHistory: dev.odinportal.lumen.core.session.PlayHistoryStore = dev.odinportal.lumen.core.session.NoPlayHistory,
    /** Selene's Store: free games, sales and new releases from the stores (keyless feeds); null in tests. */
    val store: dev.odinportal.lumen.core.store.StoreCatalog? = null,
    val deviceControls: DeviceControls = NoDeviceControls,
    /** Selene's News: the headlines from the followed feeds; null in tests. */
    val news: dev.odinportal.lumen.core.news.NewsCatalog? = null,
    /** GameNative's compatibility verdicts (its public list), shown with a GameNative game's stats. */
    val gameNativeCompat: dev.odinportal.lumen.core.library.GameNativeCompatibility = dev.odinportal.lumen.core.library.NoGameNativeCompatibility,
    /** When each achievement was first seen unlocked (Steam doesn't say when): the game lists' and the hub's "latest". */
    val achievementsSeen: dev.odinportal.lumen.home.screens.AchievementSeenStore =
        dev.odinportal.lumen.home.screens.AchievementSeenStore(java.io.File(System.getProperty("java.io.tmpdir"), "lumen-achievements-seen-${System.nanoTime()}.json")),
    val backupFiles: BackupFiles = NoBackupFiles,
    val profileStore: ProfileStore = MemoryProfileStore(),
    /** The signed-in player's own collections. */
    val collectionStore: CollectionStore = MemoryCollectionStore(),
    /** The player's own platforms ("PS4", "Switch ports"): tabs of their own on the home, a game in one at most. */
    val platformStore: CollectionStore = MemoryCollectionStore(),
    val romm: RomMPort = NoRomM,
    /** Selene's update check against the public repository's releases; null in tests. */
    val updates: dev.odinportal.lumen.home.update.UpdateCheck? = null,
    val updateInstaller: dev.odinportal.lumen.home.update.UpdateInstaller? = null,
    val ownWallpapers: OwnWallpapers = NoOwnWallpapers,
    val avatars: AvatarPictures = NoAvatarPictures,
    val gameDownloads: GameDownloads = NoGameDownloads,
    /** Which GameNative games are installed, worked out without Frontend Sync (downloads, launches, its screens). */
    val gameNativeDetection: GameNativeDetection = NoGameNativeDetection,
    /** The parent's PIN for kids' profiles, as its salted hash. */
    val parentalPin: PinStore = MemoryPinStore(),
    /** The optional RetroAchievements account: ROMs' achievements. */
    val retro: dev.odinportal.lumen.core.retro.RetroAchievements = dev.odinportal.lumen.core.retro.NoRetroAchievements,
    /** Settings > Report a problem's build, device and log details. */
    val problemReport: dev.odinportal.lumen.home.report.ProblemReportSource = dev.odinportal.lumen.home.report.NoProblemReportSource,
    /** PC streaming (Sunshine, Apollo): the host's games imported and launched through Moonlight. */
    val pcHosts: dev.odinportal.lumen.core.pchost.PcHosts = dev.odinportal.lumen.core.pchost.NoPcHosts,
    /** A second screen is there (the AYN Thor's lower panel, or one plugged in): Settings offers Second screen. */
    val secondDisplay: StateFlow<Boolean> = MutableStateFlow(false),
    /** Optional Discord login and game-activity sharing; absent in tests and non-Android shells. */
    val discordPresence: dev.odinportal.lumen.home.launch.DiscordPresenceController? = null,
)

/** The Steam sign-in reminder's line: "Sign in by 3 Jun". */
internal fun steamSignInByNotice(atMillis: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
    val date = java.time.Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate()
    return "Sign in by " + java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH).format(date)
}

/** A hint shown in the hint bar: a glyph for [action] and its label. */
/** [hold]: what holding the button does, small under the label (Selene's "Hold: Search"). */
data class Hint(val action: InputAction, val label: String, val hold: String? = null)

data class HintSet(val left: List<Hint>, val right: List<Hint>)

/** What a notice says by its mark: a problem (!), something done (a tick) or news (i). */
enum class NoticeKind { ALERT, DONE, INFO }

/** [art]: a game's tile picture, [packageName]: an app, shown in place of the kind's mark when the notice is about one. */
data class Notice(
    val id: Long,
    val title: String,
    val body: String,
    val kind: NoticeKind = NoticeKind.ALERT,
    val art: String? = null,
    val packageName: String? = null,
    /** Notices sharing a key replace each other instead of queueing. */
    val key: String? = null,
    /** Where the View button takes the player while the notice is up (PS5's "press PS to open"), or nothing. */
    val open: Destination? = null,
    val durationMillis: Long? = null,
) {
    /** The same notice again (any id): it is not shown twice in a row. */
    fun sameAs(other: Notice): Boolean = copy(id = 0) == other.copy(id = 0)
}

/** Selene's progress card (ProgressToast) for the media download: what is being fetched, how far, then "Downloaded". */
data class DownloadCard(
    val title: String,
    val line: String,
    val count: String,
    val done: Int,
    val total: Int,
    val finished: Boolean,
    /** The player paused the media download (Settings > Downloads). */
    val paused: Boolean = false,
) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/** A media pass's place as "12 of 40": the game being fetched (or next), [done] of [total] being finished. */
fun mediaCount(done: Int, total: Int): String = "${(done + 1).coerceAtMost(total)} of $total"

fun interface ScreenInputHandler {
    /** Returns true when the action was handled by the screen. */
    fun handle(action: InputAction, isRepeat: Boolean): Boolean
}

/**
 * A game Lumen started and kept frozen in the background while another plays in front (multi-slot Quick Resume). The
 * switcher resumes it: its task is still alive, so unfreezing it and bringing it to front is instant, no reload.
 * [taskId] (when a privileged look had one) moves its task to front without a fresh LAUNCH_GAME intent.
 */
data class SuspendedSlot(
    val gameId: String,
    val packageName: String,
    val title: String,
    val source: GameSource,
    val taskId: Int?,
    val suspendedAt: Long,
)

@Stable
class ShellController(val deps: ShellDependencies, startWithOnboarding: Boolean) : InputSink {
    val navigator = ShellNavigator(Destination.Home)

    private val handlers = HashMap<Long, ScreenInputHandler>()
    val hints = mutableStateMapOf<Long, HintSet>()

    /** The Settings row last focused; Settings opens on it again (Selene's `lastKey`), for as long as Lumen runs. */
    var lastSettingsKey: String? = null

    /** The one notice on screen; the rest wait in [noticeQueue] and follow it, one at a time (as on the PS5). */
    var notice by mutableStateOf<Notice?>(null)
        private set
    private var noticeJob: Job? = null
    private var nextNoticeId = 0L
    private val noticeQueue = ArrayDeque<Notice>()

    /** The notices waiting their turn, oldest first. */
    internal val queuedNotices: List<Notice> get() = noticeQueue.toList()

    private var refreshJob: Job? = null

    /** The open Selene dialog; while one is open it takes every input. */
    var dialog by mutableStateOf<ShellDialog?>(null)
        private set

    var downloadCard by mutableStateOf<DownloadCard?>(null)
        private set

    /** The media download's state (once per game, not per file) for Settings > Downloads' status row. */
    var mediaIngest by mutableStateOf<IngestState>(IngestState.Idle)
        private set

    /** A game GameNative is downloading (its notification's progress), and its finishing line for a moment after. */
    var providerDownloadCard by mutableStateOf<DownloadCard?>(null)
        private set
    private var providerCardHide: Job? = null

    /** Selene's session card after a game: up for [SESSION_CARD_MILLIS], the download card steps aside meanwhile. */
    var sessionCard by mutableStateOf<SessionCard?>(null)
        private set
    private var sessionCardJob: Job? = null
    private var nextSessionCardId = 0L
    private var downloadCardShownAt = 0L
    private var downloadCardHide: Job? = null

    /** Bytes the downloaded media uses on disk; null until measured. */
    var mediaBytes by mutableStateOf<Long?>(null)
        private set

    val sounds = UiSounds(
        player = deps.sounds,
        enabled = { deps.preferences.interfaceSounds.value },
        volumePercent = { deps.preferences.soundVolume.value },
        clock = deps.clock,
    )

    /** The selected game's song (Selene's UniPlaySong behaviour). */
    val music = GameMusic(deps.scope, deps.songs, deps.songPlayers)

    /** Selene's background music (UniPlaySong's default track) whenever no game song or trailer sound plays (D-4). */
    val ambient = AmbientMusic(deps.scope, deps.ambientPlayers)

    /** From Play until Lumen leaves the front: the background music fades out under the loading screen. */
    private var holdMusicForLaunch by mutableStateOf(false)
    /** Every Steam game's achievements together (Selene's Achievements card and hub). */
    val achievementsHub = dev.odinportal.lumen.home.screens.AchievementsHubData(deps.scope, deps.steam, deps.achievementsSeen, games = {
        deps.library.games.value
            .mapNotNull { game ->
                dev.odinportal.lumen.home.screens.achievementAppIdOf(game.id, deps.metadata.all.value[game.id])
                    ?.let { Triple(game.id, it, game.title) to (game.lastPlayedAtMillis ?: 0L) }
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.second }
    })

    /** The player's own collections (the home's filters after the built-in ones). */
    val collections = GameCollections(deps.collectionStore)

    /**
     * The player's own platforms (user, 2026-12-07, from a player who keeps recomps as shortcuts): each a tab on the home
     * after the sources, named as the player likes, holding the games put in it from their options; a game is in one at
     * most, and a platform left with no game goes.
     */
    val platforms = GameCollections(deps.platformStore)

    init {
        deps.scope.launch {
            platforms.all.collect { list ->
                dev.odinportal.lumen.home.screens.CustomPlatformNames.byGame = list.flatMap { p -> p.gameIds.map { it to p } }.toMap()
            }
        }
    }

    /**
     * Puts [gameId] in platform [platformId] (null: in none), out of any other; the one it left goes when no game is left
     * in it. A platform made empty in Settings > Platforms stays until it's deleted there.
     */
    fun setPlatform(gameId: String, platformId: String?) {
        val left = platforms.all.value.filter { it.id != platformId && it.holds(gameId) }.map { it.id }.toSet()
        platforms.all.value.forEach { platform -> platforms.setMember(platform.id, gameId, platform.id == platformId) }
        platforms.all.value.filter { it.id in left && it.gameIds.isEmpty() }.forEach { platforms.delete(it.id) }
    }

    /** Selene's profiles: who's playing on this device. */
    val profiles = ProfileManager(deps, collections = { collections.all.value }) { profile ->
        val wallpaper = shuffledWallpaper(profile.id, profile.wallpaper) ?: profile.wallpaper
        deps.uiSettingsRepository.update { it.copy(themeId = profile.themeId, wallpaper = wallpaper, homeBackground = profile.homeBackground) }
        deps.preferences.setHomeMode(profile.homeMode)
        deps.library.games.value.forEach { game ->
            val wanted = game.id in profile.favourites
            if (game.isFavourite != wanted) deps.libraryActions.setFavourite(game.id, wanted)
        }
        collections.replaceAll(profile.collections)
    }
    val captures = CaptureLibrary(deps.scope, deps.captureStore, deps.sessions, titles = { deps.library.games.value.associate { it.id to it.title } })

    val trailers = TrailerController(deps.scope, deps.trailerPlayers, deps.trailerPolicy) { request ->
        if (request.source.format == TrailerFormat.YOUTUBE) deps.metadata.markTrailerUnplayable(request.gameId, request.source.uri)
    }

    /** A move action is being handled: the focus change it causes plays the move tick. */
    private var moveInFlight = false
    private var launchedSinceResume = false

    /** Called when input only woke the screen from dim or the idle screen; the input is swallowed. */
    var onWake: () -> Unit = {}

    /** The system keyboard came up or went away; it may have taken a held key's release, so held directions are dropped. */
    var onKeyboardToggled: () -> Unit = {}

    /** Called when a game launch started, before Lumen leaves the foreground. */
    var onGameStarted: () -> Unit = {}

    /** Lumen is resumed (its songs may play); false while a game or another app is in front. */
    private var lumenInFront by mutableStateOf(true)

    /** Battery saver on now: trailers, songs and ambient motion rest, 60 Hz, downloads wait for the charger. */
    var batterySaving by mutableStateOf(false)
        private set

    /** The background the look picker is trying out (Selene's live background preview), or null. */
    var backdropPreview by mutableStateOf<dev.odinportal.lumen.home.screens.ShellBackdropPreview?>(null)

    /** Whether Home has a game's art up (Selene's backdrop shows behind everything else, and its video rests meanwhile). */
    var homeArtShown by mutableStateOf(false)
    private var batteryPercent: Int? = null
    private var batteryCharging = false

    init {
        if (startWithOnboarding) navigator.navigate(Destination.Onboarding)
        deps.discordPresence?.let { discord ->
            deps.scope.launch {
                discord.notices.collect { notice ->
                    if (lumenInFront && !asleep) showNotice(
                        notice.title, notice.body, NoticeKind.INFO, art = notice.avatarUrl,
                        durationMillis = if (notice.isMessage) dev.odinportal.lumen.home.launch.DISCORD_MESSAGE_NOTICE_MILLIS else null,
                    )
                }
            }
        }
        deps.gamePause.onResumeRequested = ::resumeRunningGame
        // the in-game quick panel's Close game: the same Close game, once a restored session is known
        deps.gamePause.onCloseRequested = { deps.scope.launch { restore.join(); closeRunningGame() } }
        // the in-game quick panel's Switch to: the games kept suspended, and bringing one back
        deps.gamePause.openGames = {
            suspendedGames.map { slot ->
                val view = deps.library.game(slot.gameId)?.let { GameView(it, deps.metadata.all.value[it.id]) }
                SwitchTarget(slot.gameId, slot.title, view?.let { it.heroArt ?: it.tileArt })
            }
        }
        deps.gamePause.runningGameId = { runningGameId }
        deps.gamePause.runningArt = {
            runningGameId?.let { id -> deps.library.game(id)?.let { GameView(it, deps.metadata.all.value[it.id]) } }?.let { it.heroArt ?: it.tileArt }
        }
        deps.gamePause.onSwitchRequested = { id -> deps.scope.launch { restore.join(); switchFromPanel(id) } }
        deps.frontSignals.onGameWindowChanged = ::onGameWindowChanged
        // back in the game some other way than Lumen (recents, a notification): Lumen's next return may be its quitting
        deps.frontSignals.onGameShown = { if (!lumenInFront && runningGameId != null) awayInGame = true }
        // the Steam sign-in runs out in two weeks: said once, gently; the account row keeps saying it
        deps.scope.launch {
            kotlinx.coroutines.yield()
            val soon = deps.steam.state.first { (it as? dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn)?.signInByMillis != null }
            val at = (soon as dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn).signInByMillis ?: return@launch
            showNotice("Steam", steamSignInByNotice(at), NoticeKind.INFO)
        }
        // #22: the signed-in profile's own Steam account, if it has one; a removed profile's sign-in goes with it
        deps.scope.launch {
            var known: Set<String>? = null
            snapshotFlow { profiles.book }.collect { book ->
                deps.steam.useProfile(book.activeId)
                val ids = book.profiles.map { it.id }.toSet()
                known?.minus(ids)?.forEach { deps.steam.forgetProfile(it) }
                known = ids
            }
        }
        deps.scope.launch {
            val current = deps.uiSettingsRepository.settings.first().wallpaper
            shuffledWallpaper(profiles.active?.id, current)?.let { next ->
                deps.uiSettingsRepository.update { if (it.wallpaper == current) it.copy(wallpaper = next) else it }
            }
        }
        // one of the user's own wallpapers that can't be read any more (another folder picked, the file gone, a backup
        // from another install): back to the theme's own, as Selene does for a missing file
        deps.scope.launch {
            combine(deps.uiSettingsRepository.settings.map { it.wallpaper }.distinctUntilChanged(), deps.ownWallpapers.folder) { wallpaper, _ -> wallpaper }
                .collect { wallpaper ->
                    if (wallpaper != null && SeleneWallpapers.isOwn(wallpaper) && !deps.ownWallpapers.readable(wallpaper)) {
                        deps.uiSettingsRepository.update { if (it.wallpaper == wallpaper) it.copy(wallpaper = null) else it }
                    }
                }
        }
        trailers.setPreviewSound(deps.preferences.trailerSound.value)
        deps.scope.launch { deps.preferences.trailerSound.collect { trailers.setPreviewSound(it) } }
        // Settings > Spotlight's Trailer delay and Idle screen
        deps.scope.launch { deps.uiSettings.map { it.spotlight.trailerDelay }.distinctUntilChanged().collect(trailers::setAutoplayDelay) }
        deps.scope.launch { deps.uiSettings.map { it.spotlight.idleScreen }.distinctUntilChanged().collect(deps.idle::setIdleScreenAfter) }
        deps.scope.launch { deps.uiSettings.map { it.buttonGuide }.distinctUntilChanged().collect(deps.idle::setButtonGuide) }
        deps.scope.launch {
            // an app pinned to Home isn't a game: its own icon, no game art looked up for its name
            val ids = combine(deps.library.games, deps.preferences.pinnedApps) { games, pinned -> games.map { it.id }.filterNot { it in pinned } }.distinctUntilChanged()
            val allowed = deps.mediaStorage.downloads.map { it?.allowed == true }.distinctUntilChanged()
            combine(ids, allowed) { gameIds, downloadsAllowed -> if (downloadsAllowed) gameIds else emptyList() }
                .collect { gameIds -> if (gameIds.isNotEmpty()) deps.metadata.requestIngest(gameIds) }
        }
        deps.scope.launch {
            deps.metadata.ingestState.collect { state ->
                showDownloadProgress(state)
                // asleep, downloads starting up again (after the screen went off between batches) keep the device awake too
                if (!lumenInFront && asleep && state is IngestState.Running && !keptAwake) applyMetadataPause()
            }
        }
        deps.scope.launch {
            var previous = emptyList<ProviderDownload>()
            deps.gameDownloads.active.collect { now ->
                showProviderDownloads(previous, now)
                previous = now
            }
        }
        deps.scope.launch { deps.preferences.batterySaver.collect { onBattery(batteryPercent, batteryCharging) } }
        deps.scope.launch {
            combine(deps.preferences.gameSongs, deps.preferences.songsWithoutTrailers, deps.preferences.musicVolume) { songs, alone, volume ->
                Triple(songs, alone, volume)
            }.collect { (songs, alone, volume) -> music.setPreferences(songs, alone, volume) }
        }
        deps.scope.launch {
            snapshotFlow {
                val playing = trailers.state as? TrailerState.Playing
                val card = playing != null && playing.showingFrames && playing.request.slot != TrailerSlot.VIEWER
                // a card trailer on its way (its delay, or loading): the song starts silent now, to begin with its picture
                val request = (trailers.state as? TrailerState.Waiting)?.request ?: playing?.request
                val coming = request != null && request.slot != TrailerSlot.VIEWER
                // a trailer with sound gets no song from the moment it is on its way (the song would take its audio focus)
                Triple(card, request != null && trailers.withSound, coming)
            }.collect { (card, sound, coming) -> music.setTrailer(card, sound, coming) }
        }
        // the trailer's picture waits for the game's song to start, so the two begin together (user, 2026-12-07)
        deps.scope.launch { snapshotFlow { music.songStarting }.collect { trailers.holdFrames(it) } }
        deps.scope.launch {
            combine(deps.preferences.backgroundMusic, deps.preferences.musicVolume) { on, volume -> on to volume }
                .collect { (on, volume) -> ambient.update { it.copy(enabled = on, volume = volume) } }
        }
        deps.scope.launch { deps.gamePause.paused.collect { paused -> ambient.update { it.copy(gamePaused = paused) } } }
        deps.scope.launch { deps.idle.state.collect { idle -> ambient.update { it.copy(idle = idle.screenDimmed || idle.idleScreen) } } }
        // Shizuku connected (started after the first frame, or just allowed in setup): the loading screen can go on now
        deps.scope.launch {
            deps.privileged.state.map { it is PrivilegedState.Connected }.distinctUntilChanged().collect { connected ->
                if (connected && firstFrameDrawn) {
                    serviceChance++
                    keepServiceOn()
                }
            }
        }
        deps.scope.launch {
            snapshotFlow {
                // any trailer heard (a card, the viewer, a Store page): Selene's music pauses under a trailer's sound, from
                // its first sound on (its picture may still wait), so it never takes the trailer's audio focus
                val heard = trailers.state is TrailerState.Playing && trailers.soundOn
                AmbientInputs(
                    inFront = lumenInFront, launching = holdMusicForLaunch, gameSong = music.songPlaying, trailerSound = heard,
                    batterySaving = batterySaving,
                )
            }.collect { now ->
                ambient.update {
                    it.copy(
                        inFront = now.inFront, launching = now.launching, gameSong = now.gameSong, trailerSound = now.trailerSound,
                        batterySaving = now.batterySaving,
                    )
                }
            }
        }
        deps.scope.launch {
            combine(
                snapshotFlow { !batterySaving && lumenInFront && navigator.current.destination.let { it == Destination.Home || it is Destination.Details } },
                deps.idle.state,
            ) { browsing, idle ->
                browsing && !idle.screenDimmed && !idle.idleScreen
            }.collect(music::setActive)
        }
    }


    private fun showDownloadProgress(state: IngestState) {
        mediaIngest = state
        when (state) {
            is IngestState.Running -> {
                downloadCardHide?.cancel()
                val shown = downloadCard
                if (shown == null || shown.finished) downloadCardShownAt = deps.clock()
                if (shown == null) playCardSound(UiSound.OPEN_PANEL)
                val count = mediaCount(state.done, state.total)
                downloadCard = DownloadCard(
                    title = DOWNLOAD_CARD_TITLE,
                    line = listOfNotNull(state.currentTitle, count).joinToString(" · "),
                    count = count,
                    done = state.done,
                    total = state.total,
                    finished = false,
                )
            }
            IngestState.Idle -> {
                val shown = downloadCard ?: return
                if (shown.finished) return
                // stopped (or resumed with nothing left) while paused: nothing was just downloaded
                if (shown.paused) {
                    downloadCard = null
                    return
                }
                downloadCard = shown.copy(line = "Downloaded", done = shown.total, finished = true)
                val wait = maxOf(DOWNLOAD_CARD_AFTER_DONE_MILLIS, DOWNLOAD_CARD_MIN_SHOWN_MILLIS - (deps.clock() - downloadCardShownAt))
                downloadCardHide = deps.scope.launch {
                    delay(wait)
                    downloadCard = null
                }
            }
            is IngestState.Paused -> {
                downloadCardHide?.cancel()
                // paused by the player mid-pass: the card stays and says so (a game, the screen or offline: it goes)
                downloadCard = if (state.reason == IngestPolicy.PAUSE_USER && state.total > 0 && state.done < state.total) {
                    val count = mediaCount(state.done, state.total)
                    DownloadCard(DOWNLOAD_CARD_TITLE, "Paused · $count", count, state.done, state.total, finished = false, paused = true)
                } else {
                    null
                }
            }
        }
    }

    /** A tap on a progress card: the media one opens Settings > Downloads (GameNative's has nothing to open). */
    fun tapDownloadCard(card: DownloadCard) {
        if (card.title == DOWNLOAD_CARD_TITLE) openDownloadSettings()
    }

    /** Settings opened on Downloads, on Pause / Resume (or the first row when downloads are off). */
    fun openDownloadSettings() {
        if (navigator.current.destination == Destination.Settings) return
        navigate(Destination.Settings)
        val entry = navigator.current
        if (entry.destination != Destination.Settings) return
        val allowed = deps.mediaStorage.downloads.value?.allowed == true
        entry.focusKey = if (allowed) DownloadSettingsKeys.PAUSE else DownloadSettingsKeys.MEDIA
    }

    /** GameNative's download progress as a card like Game media's; a finished one says it's ready and the library rescans. */
    private fun showProviderDownloads(previous: List<ProviderDownload>, now: List<ProviderDownload>) {
        val current = now.firstOrNull()
        if (current != null) {
            providerCardHide?.cancel()
            if (providerDownloadCard == null) playCardSound(UiSound.OPEN_PANEL)
            providerDownloadCard = DownloadCard(
                title = "GameNative",
                line = "Downloading ${current.title} · ${current.percent}%",
                count = "${current.percent}%",
                done = current.percent,
                total = 100,
                finished = false,
            )
            return
        }
        val last = previous.firstOrNull() ?: return
        // gone before the end (cancelled, failed, paused, or notification access went away): no "ready" for it
        if (last.percent < DOWNLOAD_DONE_PERCENT) {
            providerDownloadCard = null
            return
        }
        val finished = last
        playCardSound(UiSound.SUCCESS)
        providerDownloadCard = DownloadCard("GameNative", "${finished.title} is ready to play", "100%", 100, 100, finished = true)
        refreshLibrary()
        providerCardHide = deps.scope.launch {
            delay(notifications.time.of(PROVIDER_CARD_AFTER_DONE_MILLIS))
            providerDownloadCard = null
        }
    }

    fun openDialog(dialog: ShellDialog) {
        if (this.dialog != null) return
        dialog.opened(deps.clock())
        this.dialog = dialog
        sounds.play(UiSound.ALERT)
    }

    private fun handleDialog(open: ShellDialog, action: InputAction) {
        when (open.handle(action, deps.clock())) {
            DialogOutcome.NONE -> Unit
            DialogOutcome.MOVED -> sounds.play(UiSound.MOVE)
            DialogOutcome.TOGGLED -> sounds.play(UiSound.KEY)
            DialogOutcome.YES, DialogOutcome.NO -> closeDialog(open)
        }
    }

    /** Taps on the dialog (touch): the same outcomes as the buttons. */
    fun tapDialogSwitch(index: Int) {
        val open = dialog ?: return
        if (open.tapSwitch(index) == DialogOutcome.TOGGLED) sounds.play(UiSound.KEY)
    }

    fun tapDialogAnswer(yes: Boolean) {
        val open = dialog ?: return
        if (open.answer(yes) != DialogOutcome.NONE) closeDialog(open)
    }

    private fun closeDialog(open: ShellDialog) {
        if (dialog === open) dialog = null
    }

    /**
     * Selene's "Download game media?" (GamesSetup.Question): what is downloaded with rough sizes, a switch for art and
     * one for trailers, Download or Not now. [unasked] when it comes up on its own on the first home with games.
     */
    fun askMediaDownloads(unasked: Boolean) {
        val current = deps.mediaStorage.downloads.value ?: return
        if (current.allowed) return
        openDialog(
            ShellDialog(
                icon = LumenIcon.INSTALL,
                title = "Download game media?",
                body = "Art, details and trailers from Steam, IGDB, RAWG and SteamGridDB.",
                yesLabel = "Download",
                noLabel = "Not now",
                warning = false,
                widthSu = ShellDialog.WIDE_WIDTH,
                scrimAlpha = if (unasked) ShellDialog.DEEP_SCRIM else ShellDialog.SCRIM,
                switches = listOf(
                    DialogSwitch("Game art", GAME_ART_ABOUT, current.gameArt),
                    DialogSwitch("Trailers", trailersAbout(current.trailerCache), current.trailers),
                ),
                startOnYes = true,
                unasked = unasked,
                onYes = { choices ->
                    sounds.play(UiSound.SUCCESS)
                    updateDownloads { it.copy(consent = MediaConsent.ALLOWED, gameArt = choices[0], trailers = choices[1], paused = false) }
                },
                onNo = {
                    sounds.play(UiSound.BACK)
                    if (current.consent == MediaConsent.UNASKED) updateDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
                },
            ),
        )
    }

    /** Selene's "Stop downloads?" (SettingsScreen.ConfirmStopDownloads). */
    fun askStopMediaDownloads() {
        openDialog(
            ShellDialog(
                icon = LumenIcon.DOWNLOADING,
                title = "Stop downloads?",
                body = "Downloaded files stay.",
                yesLabel = "Stop",
                noLabel = "Keep running",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                onYes = {
                    sounds.play(UiSound.CONFIRM)
                    updateDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
                },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** "Clear downloaded media?" in Selene's warning look; [bytes] is the size shown in Settings. */
    fun askClearMedia(bytes: Long?) {
        val amount = bytes?.let { "${formatBytes(it)} of " }.orEmpty()
        openDialog(
            ShellDialog(
                icon = LumenIcon.DELETE,
                title = "Clear downloaded media?",
                body = "Removes ${amount}art and cached trailers.",
                yesLabel = "Clear",
                noLabel = "Keep",
                warning = true,
                widthSu = ShellDialog.WIDTH,
                onYes = { clearMedia() },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    private fun clearMedia() {
        deps.scope.launch {
            try {
                deps.mediaStorage.clear()
                sounds.play(UiSound.SUCCESS)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't clear media", "")
            }
            refreshMediaBytes()
        }
    }

    fun refreshMediaBytes() {
        deps.scope.launch {
            mediaBytes = try {
                deps.mediaStorage.usedBytes()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't measure media", "")
                null
            }
        }
    }

    fun updateDownloads(transform: (MediaDownloads) -> MediaDownloads) {
        deps.scope.launch {
            try {
                deps.mediaStorage.update(transform)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't save settings", "")
            }
        }
    }

    fun registerHandler(entry: BackStackEntry, handler: ScreenInputHandler) {
        handlers[entry.id] = handler
    }

    fun unregisterHandler(entry: BackStackEntry, handler: ScreenInputHandler) {
        if (handlers[entry.id] === handler) handlers.remove(entry.id)
    }

    fun setHints(entry: BackStackEntry, hintSet: HintSet) {
        if (hints[entry.id] != hintSet) hints[entry.id] = hintSet
    }

    fun clearHints(entry: BackStackEntry) {
        hints.remove(entry.id)
    }

    override fun onAction(action: InputAction, isRepeat: Boolean) {
        val wasAsleep = deps.idle.onInput()
        if (wasAsleep) {
            onWake()
            return
        }
        dialog?.let { open ->
            handleDialog(open, action)
            return
        }
        pinPad?.let { pad ->
            handlePin(pad, pad.handle(action, deps.processes.now()))
            return
        }
        // a notice that opens something takes the View button while it is up (user, 2026-12-07: like the PS5's)
        val opens = notice?.open
        if (action == InputAction.OPTIONS && opens != null) {
            if (!isRepeat) {
                dismissNotice()
                sounds.play(UiSound.CONFIRM)
                navigate(opens)
            }
            return
        }
        val entry = navigator.current
        moveInFlight = action.isMove
        val handled = try {
            handlers[entry.id]?.handle(action, isRepeat) ?: false
        } finally {
            moveInFlight = false
        }
        if (handled) return
        when (action) {
            InputAction.BACK -> if (!isRepeat) back()
            InputAction.STICK_PRESS -> if (!isRepeat && trailers.toggleSound()) sounds.play(UiSound.MOVE)
            else -> Unit
        }
    }

    /** The right stick's vertical push past its dead zone (-1 up to 1 down), 0 at rest. Screens scroll with it. */
    var rightStickY by mutableFloatStateOf(0f)
        private set

    fun onRightStick(x: Float, y: Float) {
        val push = if (abs(y) < RIGHT_STICK_DEAD_ZONE || abs(y) < abs(x)) 0f else y
        if (push != 0f && deps.idle.onInput()) {
            onWake()
            rightStickY = 0f
            return
        }
        rightStickY = push
    }

    /** Focus moved to another element of the current screen. Ticks only when a move press caused it. */
    fun onFocusMoved() {
        if (moveInFlight) sounds.play(UiSound.MOVE)
    }

    fun back(): Boolean {
        val moved = navigator.back()
        if (moved) sounds.play(UiSound.BACK)
        return moved
    }

    fun navigate(destination: Destination) {
        if (navigator.current.destination == destination) return
        // a kids' profile doesn't reach the Store, News, setup screens or games it isn't allowed
        if (!KidsRules.allows(destination, profiles.activeKids)) return
        sounds.play(
            when (destination) {
                // the game page and its options open with the panel sound; everything else with Confirm, the sound of
                // opening a game in Achievements (user 2026-12-07: "use in the achievements more")
                is Destination.Details, is Destination.GameOptions, is Destination.AppOptions -> UiSound.OPEN_PANEL
                else -> UiSound.CONFIRM
            },
        )
        navigator.navigate(destination)
    }

    /** The game whose loading screen Lumen shows in its own window (when the loading-screen service is off). */
    /**
     * The game Lumen started that is still open in the background (Selene's Now playing): A resumes it, X closes it.
     * Known only with usage access; without it Lumen doesn't claim a game is still running.
     */
    var runningGameId by mutableStateOf<String?>(null)
        private set

    /** The game the home has selected, shown on a second screen ([dev.odinportal.lumen.home.display.SecondScreen]). */
    var homeGame by mutableStateOf<GameView?>(null)
    private var runningPackage: String? = null
    private var runningSince = 0L

    /** The running game plays inside its runner's app (GameNative): see [GameExit.privileged]. */
    private var runningHosted = false

    /** A privileged look saw the running game's own processes (for a hosted game: it got past its runner's library). */
    private var seenPlaying = false

    /** What the last privileged look saw of the running game (null: none could look). */
    private var lastRunState: PackageRunState? = null

    /**
     * Games Lumen started and kept frozen in the background while another plays in front (multi-slot Quick Resume): the
     * switcher lists them, A on one brings it back. Newest last. Only games that can truly be suspended go here
     * ([dev.odinportal.lumen.home.launch.SuspendCapability]); at most [MAX_SUSPENDED].
     */
    var suspendedGames by mutableStateOf<List<SuspendedSlot>>(emptyList())
        private set

    /** Since when privileged looks have seen the hosted game's runner open with none of the game's processes. */
    private var hostedIdleSince: Long? = null

    /** Lumen left the front for the running game (a launch or Resume) and hasn't been back since. */
    private var awayInGame = false

    /**
     * When Lumen last came back by itself while the loading screen still hid the running game's launch: an end confirmed
     * soon after ([BEFORE_SHOWN_CONFIRM_MILLIS]) is a launch that closed before the game started, however long it took.
     */
    private var backBeforeShownAt: Long? = null

    /** An intent brought Lumen forward while it was away (Home with Lumen as the home app, its icon, the Guide fade). */
    private var broughtBack = false

    /**
     * The game Lumen last took for ended only because Lumen came to the front by itself (no privileged look could
     * confirm it): A starts it with the resume intent, which brings its task back as it was if it was still open.
     */
    private var inferredEnd: String? = null

    /** The looks at the running game while Lumen is in front (privileged; every few seconds). */
    private var runningWatch: Job? = null

    /** A look after a window change of a hosted game is waiting. */
    private var windowLook: Job? = null

    /** Sessions that ended while Lumen was away: their card shows once Lumen is in front. */
    private var endedWhileAway: List<EndedSession> = emptyList()

    /**
     * Lumen was killed (or its screen rebuilt) while a game it started ran: the game's session is still open, and if
     * Android says the game is still open it is Now playing again. Lumen's first resume waits for this.
     */
    private val restore: Job = deps.scope.launch { restoreRunningGame() }


    /** [percent] and [charging] from the battery; the saver setting decides whether Lumen saves now. */
    fun onBattery(percent: Int?, charging: Boolean) {
        batteryPercent = percent
        batteryCharging = charging
        batterySaving = deps.preferences.batterySaver.value.active(percent, charging)
        applyMetadataPause()
    }


    /** Lumen left the screen because the screen went off (the device is asleep), not for a game or another app. */
    private var asleep = false
    private var keptAwake = false

    /**
     * Downloads wait while a game runs, and on battery saver away from the charger. Asleep they carry on (user,
     * 2026-12-07), with the device kept awake for them while they run.
     */
    private fun applyMetadataPause() {
        val battery = batterySaving && !batteryCharging
        when {
            !lumenInFront && !asleep -> deps.metadata.setPaused(true, "A game is running")
            battery -> deps.metadata.setPaused(true, "Battery saver")
            else -> deps.metadata.setPaused(false)
        }
        val keepAwake = !lumenInFront && asleep && !battery && deps.metadata.ingestState.value is IngestState.Running
        if (keepAwake != keptAwake) {
            keptAwake = keepAwake
            deps.systemActions.keepDownloadingAsleep(keepAwake)
        }
    }

    /** Selene's closing screen while Close game ends the game. */
    var closingGame by mutableStateOf<GameView?>(null)
        private set

    /**
     * Whether [game] can start from more than one source now (a copy installed, a PC that is on): then Play asks where. Not
     * from a source's own tab: the player chose that source already.
     */
    private fun hasSeveralPlaces(game: GameEntry): Boolean {
        val tab = dev.odinportal.lumen.home.screens.SourceTab.entries.firstOrNull { it.name == deps.preferences.lastHomeTab.value }
        if (tab?.source != null && tab.source == game.source) return false
        return GameCopies.copiesOf(game, deps.library.games.value)
            .count { it.installState != InstallState.NOT_INSTALLED && !it.hostOffline && profiles.activeKids?.allows(it.id) != false } > 1
    }

    var launchingGame by mutableStateOf<GameView?>(null)
        private set

    /** False while the loading screen covers a launch: it plays the GameReady chime when the game shows. */
    private var chimeWhenStopped = true

    /**
     * Selene's Play: the loading screen fades in, the game starts behind it, and it stays over the game until the game
     * is there ([LaunchCoverPort]). An owned Steam game GameNative hasn't installed opens the install prompt instead.
     */
    fun launch(game: GameEntry, askSource: Boolean = true) {
        if (askSource) {
            // Play with chose a PC runner for this game: its shortcut there starts without asking (issue 18)
            runnerCopy(game)?.let { copy ->
                launch(copy, askSource = false)
                return
            }
        }
        if (game.id == runningGameId) {
            // back to a game already running: a limit only stops new launches
            resume(game)
            return
        }
        if (askSource && suspendedGames.none { it.gameId == game.id } && hasSeveralPlaces(game)) {
            // the game is in more than one source: the player picks where it starts (issue 4)
            navigate(Destination.GameOptions(game.id, playOn = true))
            return
        }
        val kids = profiles.activeKids
        if (kids != null) {
            if (!kids.allows(game.id)) return
            if (kids.limit != PlayLimit.OFF) {
                deps.scope.launch {
                    if (PlayTime.reached(kids.limit, kidsPlayedToday())) {
                        showNotice("Play time's up", "Daily limit ${kids.limit.label}", NoticeKind.INFO)
                    } else {
                        startLaunch(game)
                    }
                }
                return
            }
        }
        startLaunch(game)
    }

    /** The signed-in kids' profile's play time today (0 for anyone else). */
    suspend fun kidsPlayedToday(): Long {
        val kids = profiles.activeKids ?: return 0L
        val now = deps.processes.now()
        return PlayTime.playedToday(deps.sessions(now), kids.signedIn, now, java.time.ZoneId.systemDefault())
    }

    /** The parent's PIN pad on screen; while it is up it takes every input. */
    var pinPad by mutableStateOf<PinPad?>(null)
        private set
    private val pinTries = PinTries()

    /** Bumped when the PIN is set or removed, so screens reading [hasParentalPin] see it at once. */
    private var pinChanges by mutableIntStateOf(0)

    val hasParentalPin: Boolean get() = pinChanges.let { deps.parentalPin.read() != null }

    /** [then] once the parent's PIN is entered ([title] says what for); at once while no PIN is set. */
    fun withParentalPin(title: String, then: () -> Unit) {
        if (deps.parentalPin.read() == null) {
            then()
            return
        }
        openPinPad(PinPad(title, PinPad.Mode.VERIFY, pinTries, check = { ParentalPin.verify(it, deps.parentalPin.read()) }, onVerified = then))
    }

    /** A new parent's PIN, entered twice; kept hashed. [then] runs once it is set. */
    fun chooseParentalPin(then: () -> Unit = {}) {
        openPinPad(
            PinPad("Parental PIN", PinPad.Mode.CREATE, pinTries, onCreated = { pin ->
                deps.parentalPin.write(ParentalPin.hash(pin))
                pinChanges++
                showNotice("PIN set", "", NoticeKind.DONE)
                then()
            }),
        )
    }

    /**
     * Removes the parent's PIN once it is entered again. Only offered while no profile is a kids' profile: a kids'
     * profile is never left without the PIN that keeps it.
     */
    fun removeParentalPin() {
        if (deps.parentalPin.read() == null || profiles.book.profiles.any { it.kids != null }) return
        withParentalPin("Remove PIN") {
            if (profiles.book.profiles.any { it.kids != null }) return@withParentalPin
            deps.parentalPin.write(null)
            pinChanges++
            showNotice("PIN removed", "", NoticeKind.DONE)
        }
    }

    private fun openPinPad(pad: PinPad) {
        if (pinPad != null || dialog != null) return
        pinPad = pad
        sounds.play(UiSound.OPEN_PANEL)
    }

    private fun handlePin(pad: PinPad, outcome: PinOutcome) {
        when (outcome) {
            PinOutcome.NONE -> Unit
            PinOutcome.MOVED -> sounds.play(UiSound.MOVE)
            PinOutcome.TYPED -> sounds.play(UiSound.KEY)
            PinOutcome.WRONG -> sounds.play(UiSound.ALERT)
            PinOutcome.DONE, PinOutcome.CANCELLED -> {
                sounds.play(if (outcome == PinOutcome.DONE) UiSound.SUCCESS else UiSound.BACK)
                if (pinPad === pad) pinPad = null
                pad.finish()
            }
        }
    }

    /** A tap on the PIN pad's key [index] (touch). */
    fun tapPinKey(index: Int) {
        val pad = pinPad ?: return
        handlePin(pad, pad.tap(index, deps.processes.now()))
    }

    private fun startLaunch(game: GameEntry) {
        if (game.hostOffline) {
            // Moonlight would only show a connection error: the player hears it from Lumen instead
            val host = game.launchExtras[dev.odinportal.lumen.core.library.Integrations.MOONLIGHT_EXTRA_NAME]?.takeIf { it.isNotBlank() } ?: "the PC"
            showNotice(PC_OFFLINE, "Turn on $host")
            return
        }
        if (game.installState == InstallState.NOT_INSTALLED) {
            // straight to the app that installs it, the title copied for its search (user, 2026-12-05: no prompt first)
            openProviderToInstall(game)
            return
        }
        if (serviceRestore?.isActive == true) return
        if (keepServiceOn(thenLaunch = { launch(game, askSource = false) })) return
        otherGameInHostedRunner(game)?.let { open ->
            askToCloseForRunner(open, game)
            return
        }
        // taken for ended only on Lumen's return: if it was still open, its task comes back as it was (no reload)
        val resumeIntent = game.id == inferredEnd
        inferredEnd = null
        val pausedPackage = runningPackage?.takeIf { deps.gamePause.paused.value }
        val targetSlot = suspendedGames.firstOrNull { it.gameId == game.id }
        // a different game is running but not paused (the player went Home without a double-Home): keep it as a slot on the
        // switch instead of dropping it, so "leave a game, open another, come back" preserves the first (Xbox-style)
        val switchOutgoing = runningGameId
            ?.takeIf { it != game.id && pausedPackage == null }
            ?.let { deps.library.game(it) }
            ?.takeIf { it.packageName != game.packageName }
        if (pausedPackage == null && targetSlot == null && switchOutgoing == null) {
            if (game.source == GameSource.EMULATION && runningPackage != game.packageName) playOverOpenEmulator(game, resumeIntent) else playFromLibrary(game, resumeIntent)
            return
        }
        // another game is paused or running behind Lumen, and/or the one being launched is already suspended in the background
        deps.scope.launch {
            // the paused game is kept suspended as a slot if it can be, otherwise ended (a frozen app can't take a launch)
            if (pausedPackage != null) {
                if (!parkOrEndPaused(pausedPackage, game.packageName)) {
                    showNotice(game.title, "Couldn't start", art = tileArtOf(game))
                    return@launch
                }
            } else if (switchOutgoing != null) {
                suspendOutgoingForSwitch(switchOutgoing, game.packageName)
            }
            // the game being launched is itself a suspended slot: bring its live task back instead of a fresh launch
            if (targetSlot != null) resumeSlotNow(game, targetSlot) else playFromLibrary(game, resumeIntent)
        }
    }

    /**
     * On a straight switch from a running (un-paused) game to another: freeze the outgoing game and keep it as a background
     * slot if it can be ([suspendCapable]); otherwise stop tracking it as before. Call from a coroutine.
     */
    private suspend fun suspendOutgoingForSwitch(outgoing: GameEntry, launchingPackage: String) {
        if (outgoing.packageName == launchingPackage) return
        if (suspendCapable(outgoing)) {
            val detached = deps.gamePause.suspendForSwitch()
            if (detached != null) {
                val taskId = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.taskId(outgoing.packageName) }
                addSuspendedSlot(SuspendedSlot(outgoing.id, outgoing.packageName, outgoing.title, outgoing.source, taskId, deps.processes.now()))
                parkRunningGameState()
                return
            }
        }
        // not suspendable, or the freeze was refused: let it go as a launch over it does today
        deps.gamePause.end()
        if (runningPackage == outgoing.packageName) {
            runningGameId = null
            runningPackage = null
        }
    }

    /**
     * A launch from a library tile. A hosted game (GameNative) keeps its process alive even after its pause is ended (its
     * foreground service and native children outlive an unfreeze), so a fresh LAUNCH_GAME intent collides with the live
     * game and hangs it on "Launching game...". If its task is still there, its task is moved instead (an instant return,
     * no reload); only a genuinely gone game is launched fresh. Everything else plays as before.
     */
    private fun playFromLibrary(game: GameEntry, resumeIntent: Boolean) {
        if (!GameExit.isHosted(game.source, game.packageName)) {
            play(game, resume = resumeIntent)
            return
        }
        deps.scope.launch {
            val taskId = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.taskId(game.packageName) }
            if (taskId != null) {
                // the task holds whichever game was started in it last: moving it for another game brought that one back
                // (Hades running, Play on Persona 5 resumed Hades; user, 2026-12-10)
                val holder = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { gameHoldingRunner(game.packageName) }
                if (holder != null && holder.id != game.id) {
                    askToCloseForRunner(holder, game) { closeGame(holder, holder.packageName) { play(game, resume = false) } }
                    return@launch
                }
                if (startGame(game, resume = true, taskId = taskId)) return@launch
            }
            play(game, resume = resumeIntent)
        }
    }

    /**
     * The game open in hosted runner [packageName]'s task: for GameNative the one its open container names (read as root),
     * else the one Lumen has running in it, or else (Lumen restarted and lost track) the last one played in it. Null when
     * none is known.
     */
    private suspend fun gameHoldingRunner(packageName: String): GameEntry? {
        if (packageName == Integrations.GAMENATIVE_PACKAGE) {
            deps.processes.gameNativeContainer()?.let { container ->
                deps.library.games.value.firstOrNull { it.packageName == packageName && gameNativeContainerOf(it) == container }?.let { return it }
            }
        }
        runningGameId?.let { deps.library.game(it) }?.takeIf { it.packageName == packageName }?.let { return it }
        return deps.library.games.value
            .filter { it.packageName == packageName && it.lastPlayedAtMillis != null }
            .maxByOrNull { it.lastPlayedAtMillis ?: 0L }
    }

    /** GameNative's name for [game]'s container (`STEAM_1145360`). */
    private fun gameNativeContainerOf(game: GameEntry): String? {
        val source = game.launchExtras[Integrations.GAMENATIVE_EXTRA_GAME_SOURCE] ?: return null
        val appId = game.launchExtras[Integrations.GAMENATIVE_EXTRA_APP_ID] ?: return null
        return "${source.uppercase()}_$appId"
    }

    /** The loading-screen service being turned on (D-4); a launch waits for it. */
    private var serviceRestore: Job? = null

    /** Lumen has drawn its first frame (the privileged backend is started then): until then nothing is tried. */
    private var firstFrameDrawn = false

    /**
     * Each chance Lumen gets to turn the service on itself: a resume, the first frame, Shizuku connecting. [keepServiceOn]
     * tries once per chance, so a backend that can't write it isn't asked in a loop.
     */
    private var serviceChance = 0
    private var serviceTriedAt = -1

    /** Whether this start already asked the player to allow Lumen in Shizuku. */
    private var shizukuAskedThisRun = false

    private val serviceChecksFlow = MutableStateFlow(0)

    /** Bumped whenever Lumen has turned the service on itself: the setup check and Settings read it again. */
    val loadingScreenChecks: StateFlow<Int> = serviceChecksFlow

    /** Lumen's first frame is drawn and the privileged backend started: the loading-screen service may be turned on. */
    fun onFirstFrame() {
        if (firstFrameDrawn) return
        firstFrameDrawn = true
        serviceChance++
        keepServiceOn()
    }

    /**
     * D-4: Lumen keeps its accessibility service (the loading screen, double-Home, the Guide button, Close game) on by
     * itself through Shizuku whenever it finds it off: after a reinstall, a force-stop, or the player turning it off in
     * Android's settings. Not when the player turned the loading screen off in Lumen's Settings. Once per chance (see
     * [serviceChance]). Only when no backend could and the service was on before is the player asked, once per start
     * (D-3's question). True while it is handled: [thenLaunch] (a launch waiting on it) runs once it is settled.
     */
    private fun keepServiceOn(thenLaunch: (() -> Unit)? = null): Boolean {
        val cover = deps.launchCover
        if (dialog != null || serviceRestore?.isActive == true) return false
        if (!deps.preferences.loadingScreen.value || cover.isTurnedOn()) return false
        val tryItself = cover.mayTurnOnItself() && serviceTriedAt != serviceChance
        val mayAsk = cover.serviceLost()
        if (!tryItself && !mayAsk) return false
        if (tryItself) serviceTriedAt = serviceChance
        if (mayAsk) cover.serviceLostAsked()
        serviceRestore = deps.scope.launch {
            val result = if (tryItself) cover.turnOn() else ServiceTurnOn.NO_BACKEND
            serviceRestore = null
            if (result == ServiceTurnOn.ON) serviceChecksFlow.value++
            // Shizuku is there but Lumen isn't allowed: asked once per start even when Lumen never saw the service on
            // (a reinstall forgets that), or it would stay off without a word
            val askShizuku = result == ServiceTurnOn.NEEDS_SHIZUKU_PERMISSION && !shizukuAskedThisRun
            when {
                // on now, nothing to ask, or something else asked meanwhile: the launch isn't held up by a question
                result == ServiceTurnOn.ON || (!mayAsk && !askShizuku) || dialog != null -> thenLaunch?.invoke()
                else -> {
                    if (askShizuku) shizukuAskedThisRun = true
                    askToTurnServiceBackOn(needsShizuku = result == ServiceTurnOn.NEEDS_SHIZUKU_PERMISSION, onNotNow = thenLaunch ?: {})
                }
            }
        }
        return true
    }

    /**
     * The setup check's and Settings' Turn on: the player wants the loading screen. Lumen turns the service on itself when
     * it can, asks Shizuku for permission when that is what's missing, and otherwise opens Android's accessibility settings.
     */
    fun turnOnLoadingScreen() {
        deps.preferences.setLoadingScreen(true)
        val cover = deps.launchCover
        if (cover.isTurnedOn()) return
        if (!cover.mayTurnOnItself()) {
            openSystemScreen(cover::openWatchSettings)
            return
        }
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            when (cover.turnOn()) {
                ServiceTurnOn.ON -> serviceChecksFlow.value++
                ServiceTurnOn.NEEDS_SHIZUKU_PERMISSION -> turnOnOnceShizukuAllows()
                ServiceTurnOn.NO_BACKEND -> if (!cover.openWatchSettings()) {
                    showNotice("Android settings", "Not available")
                }
            }
        }
    }

    /** Shizuku asks the player to allow Lumen; once it does, Lumen turns the service on itself (looked at for a while). */
    private fun turnOnOnceShizukuAllows() {
        val cover = deps.launchCover
        cover.askShizukuPermission()
        deps.scope.launch {
            repeat(SHIZUKU_ALLOW_LOOKS) {
                delay(SHIZUKU_ALLOW_LOOK_MILLIS)
                if (!deps.preferences.loadingScreen.value) return@launch
                if (cover.isTurnedOn() || cover.turnOn() == ServiceTurnOn.ON) {
                    serviceChecksFlow.value++
                    return@launch
                }
            }
        }
    }

    /** D-3's question, when Lumen couldn't turn the service back on itself; with Shizuku there, it asks for its permission. */
    private fun askToTurnServiceBackOn(needsShizuku: Boolean, onNotNow: () -> Unit) {
        openDialog(
            ShellDialog(
                icon = LumenIcon.ACCESSIBILITY,
                title = "Lumen loading screen is off",
                body = if (needsShizuku) "Allow Lumen in Shizuku and it turns on by itself. Double Home needs it too." else "Double Home needs it too.",
                yesLabel = if (needsShizuku) "Allow" else "Turn on",
                noLabel = "Not now",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                scrimAlpha = ShellDialog.DEEP_SCRIM,
                startOnYes = true,
                unasked = true,
                onYes = {
                    if (needsShizuku) {
                        sounds.play(UiSound.CONFIRM)
                        turnOnOnceShizukuAllows()
                        onNotNow()
                    } else {
                        openSystemScreen(deps.launchCover::openWatchSettings)
                    }
                },
                onNo = {
                    sounds.play(UiSound.BACK)
                    onNotNow()
                },
            ),
        )
    }

    /** Starts [game] behind the loading screen; [resume] uses the intent that brings back the game's task if it has one. */
    private fun play(game: GameEntry, resume: Boolean) {
        sounds.play(UiSound.GAME_STARTING)
        holdMusicForLaunch = true
        trailers.setResumed(false)
        val view = GameView(game, deps.metadata.all.value[game.id])
        // the service on but not bound yet (Lumen just started): the cover waits a moment for it
        if (deps.preferences.loadingScreen.value && !deps.launchCover.canCoverGames() && deps.launchCover.isTurnedOn()) {
            if (waitingForCover) return
            waitingForCover = true
            deps.scope.launch {
                val covers = try {
                    deps.launchCover.awaitCover()
                } finally {
                    waitingForCover = false
                }
                launchBehindCover(game, view, resume, covers)
            }
            return
        }
        launchBehindCover(game, view, resume, deps.launchCover.canCoverGames())
    }

    /** A launch waiting for the loading-screen service ([LaunchCoverPort.awaitCover]); a second Play meanwhile does nothing. */
    private var waitingForCover = false

    private fun launchBehindCover(game: GameEntry, view: GameView, resume: Boolean, covers: Boolean) {
        // the player turned the loading screen off in Settings: no cover even with the service on
        if (deps.preferences.loadingScreen.value && covers) {
            deps.launchCover.show(view, launch = { startGame(game, resume).also { started -> chimeWhenStopped = !started } }) {
                sounds.play(UiSound.GAME_READY)
                deps.gameNativeDetection.launched(game)
                // the game is on screen: a look now tells a hosted game's processes from its runner's library later
                deps.scope.launch { if (runningGameId == game.id) privilegedLook(game.packageName) }
            }
            return
        }
        chimeWhenStopped = true
        launchingGame = view
        if (!startGame(game, resume)) launchingGame = null
    }

    /**
     * Selene's ReturnToGame: the running game comes back to the front, no loading screen. A game paused by double-Home is
     * unfrozen first; one that stays frozen isn't brought back (it couldn't draw or take input). A game found gone since
     * Lumen last looked is played again instead.
     */
    private fun resume(game: GameEntry) {
        val pkg = runningPackage ?: game.packageName
        deps.scope.launch {
            val seen = privilegedLook(pkg)
            if (runningGameId != game.id) return@launch
            if (seen == false || (seen == null && deps.processes.isRunning(pkg, runningSince) == false)) {
                playAgain(game)
                return@launch
            }
            bringBack(game)
        }
    }

    private fun bringBack(game: GameEntry) {
        sounds.play(UiSound.CONFIRM)
        trailers.setResumed(false)
        chimeWhenStopped = false
        val hosted = GameExit.isHosted(game.source, runningPackage ?: game.packageName)
        if (!deps.gamePause.paused.value && !hosted) {
            dissolveBack(game, taskId = null)
            return
        }
        deps.scope.launch {
            if (deps.gamePause.paused.value) {
                when (deps.gamePause.resume()) {
                    PauseResume.STILL_FROZEN -> {
                        trailers.setResumed(lumenInFront)
                        showNotice(game.title, "Couldn't resume", art = tileArtOf(game))
                        return@launch
                    }
                    PauseResume.GONE -> {
                        playAgain(game)
                        return@launch
                    }
                    PauseResume.RESUMED -> Unit
                }
            }
            if (runningGameId != game.id) return@launch
            // GameNative restarts its launch ("Launching game...") on a new LAUNCH_GAME intent: its task is moved instead
            val taskId = if (hosted) withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.taskId(runningPackage ?: game.packageName) } else null
            if (runningGameId == game.id) dissolveBack(game, taskId)
        }
    }

    /** The game back to the front through the soft dissolve leaving it has (user, 2026-12-10: "the same animation"). */
    private fun dissolveBack(game: GameEntry, taskId: Int?) {
        deps.gamePause.dissolveIntoGame(runningPackage ?: game.packageName) { quiet ->
            if (runningGameId == game.id && !startGame(game, resume = true, taskId = taskId, quiet = quiet)) endRunningGame()
        }
    }

    /**
     * Resume found the game gone (crashed, force-stopped, killed while paused): its session ends and it starts again behind
     * the loading screen. The resume intent is used, so a wrong guess only brings the game's task back, never reloads it.
     */
    private fun playAgain(game: GameEntry) {
        val id = runningGameId
        runningGameId = null
        runningPackage = null
        deps.scope.launch {
            deps.gamePause.end()
            // ended before the launch opens the next session
            if (id != null) deps.sessionTracker.onGameEnded(id, deps.processes.now())
            play(game, resume = true)
        }
    }

    /** Return to the tracked game, whether it is running or paused behind Lumen. */
    private fun resumeRunningGame() {
        val game = runningGameId?.let { deps.library.game(it) }
        if (game != null) resume(game) else deps.scope.launch { deps.gamePause.resume() }
    }

    // --- Multi-slot Quick Resume (keep more than one game open at once) ---

    /** Whether [game] can be kept suspended in the background now: its source rule, and what the last look saw of it. */
    private fun suspendCapable(game: GameEntry): Boolean {
        val runState = lastRunState.takeIf { game.id == runningGameId }
        return dev.odinportal.lumen.home.launch.SuspendCapability.canSuspend(
            game.source,
            runState,
            nativeChildFreeze = deps.gamePause.freezesNativeChildren,
        )
    }

    /** Clears the active running-game state without ending its session or unfreezing it: it has become a background slot. */
    private fun parkRunningGameState() {
        backBeforeShownAt = null
        runningGameId = null
        runningPackage = null
        awayInGame = false
        windowLook?.cancel()
        // deliberately not gamePause.end(): the game stays frozen as a slot, now owned by suspendedGames
    }

    /** Adds [slot] (newest last); any beyond the cap are the oldest, released (unfrozen, not force-closed). */
    private fun addSuspendedSlot(slot: SuspendedSlot) {
        val kept = suspendedGames.filterNot { it.gameId == slot.gameId } + slot
        val overflow = kept.size - MAX_SUSPENDED
        if (overflow > 0) {
            suspendedGames = kept.drop(overflow)
            kept.take(overflow).forEach { evicted ->
                deps.scope.launch { deps.gamePause.releaseSlot(evicted.packageName) }
            }
        } else {
            suspendedGames = kept
        }
    }

    /**
     * The paused outgoing game is kept suspended as a background slot if it can be ([suspendCapable]); otherwise it ends
     * as a launch over it does today. Returns false only when a non-suspendable game couldn't be ended and it is the one
     * being launched (the caller then shows "Couldn't start"). Call from a coroutine.
     */
    private suspend fun parkOrEndPaused(pausedPackage: String, launchingPackage: String): Boolean {
        val outgoing = runningGameId?.let { deps.library.game(it) }
        // not when the new game is the same app: a frozen package can't take a launch, so that one is ended (unfrozen) first
        if (outgoing != null && outgoing.packageName == pausedPackage && pausedPackage != launchingPackage && suspendCapable(outgoing)) {
            // not frozen yet (Lumen came forward a moment ago): frozen now, as it is behind Lumen
            val detached = deps.gamePause.detach() ?: deps.gamePause.suspendForSwitch()
            if (detached != null) {
                val taskId = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.taskId(pausedPackage) }
                addSuspendedSlot(SuspendedSlot(outgoing.id, pausedPackage, outgoing.title, outgoing.source, taskId, deps.processes.now()))
                parkRunningGameState()
                return true
            }
        }
        val ended = deps.gamePause.end()
        if (!ended && pausedPackage == launchingPackage) return false
        if (runningPackage == pausedPackage) {
            runningGameId = null
            runningPackage = null
        }
        return true
    }

    /** Brings a suspended slot's still-alive frozen task back to the front: unfreeze, then move its task up (no reload). */
    private suspend fun resumeSlotNow(game: GameEntry, slot: SuspendedSlot) {
        suspendedGames = suspendedGames.filterNot { it.gameId == slot.gameId }
        deps.gamePause.releaseSlot(slot.packageName)
        runningGameId = null
        runningPackage = null
        if (!startGame(game, resume = true, taskId = slot.taskId)) endRunningGame()
    }

    /**
     * The in-game quick panel's Switch to: the panel has already taken the player to Lumen (as its Home does), so the game
     * left behind is frozen only once it is behind Lumen; then the normal launch parks it and brings [gameId] back.
     */
    private suspend fun switchFromPanel(gameId: String) {
        val slot = suspendedGames.firstOrNull { it.gameId == gameId } ?: return
        withTimeoutOrNull(PANEL_SWITCH_FRONT_WAIT_MILLIS) { snapshotFlow { lumenInFront }.first { it } }
        switchToSuspended(slot)
    }

    /** The switcher's A on a suspended game: route through the normal launch, which parks the paused game and resumes this one. */
    fun switchToSuspended(slot: SuspendedSlot) {
        val game = deps.library.game(slot.gameId)
        if (game == null) {
            suspendedGames = suspendedGames.filterNot { it.gameId == slot.gameId }
            deps.scope.launch { deps.gamePause.releaseSlot(slot.packageName) }
            return
        }
        launch(game, askSource = false)
    }

    /** Stops keeping a suspended game frozen (the switcher's X / Close): unfreezes it, drops the slot, ends its session. */
    fun closeSuspended(slot: SuspendedSlot, then: (() -> Unit)? = null) {
        suspendedGames = suspendedGames.filterNot { it.gameId == slot.gameId }
        deps.scope.launch {
            deps.gamePause.releaseSlot(slot.packageName)
            val entry = deps.library.game(slot.gameId)
            if (entry != null) closeGame(entry, slot.packageName, then)
            deps.sessionTracker.onGameEnded(slot.gameId, deps.processes.now())
        }
    }

    /** Selene's Close game: the closing screen over the home while the game's process is ended. */
    fun closeRunningGame(then: (() -> Unit)? = null) {
        val id = runningGameId ?: return
        val entry = deps.library.game(id)
        val pkg = runningPackage
        if (entry == null || pkg == null) return
        sounds.play(UiSound.CONFIRM)
        trailers.setResumed(false)
        // a frozen game can't be closed: it is unfrozen (and no longer watched) first
        deps.scope.launch {
            // already gone (it quit while Lumen was in front): nothing to close
            if (privilegedLook(pkg) == false) {
                if (runningGameId == id) endRunningGame()
                trailers.setResumed(lumenInFront)
                return@launch
            }
            deps.gamePause.end()
            closeGame(entry, pkg, then)
        }
    }

    private fun closeGame(entry: GameEntry, pkg: String, then: (() -> Unit)? = null) {
        val view = GameView(entry, deps.metadata.all.value[entry.id])
        val closed = { ok: Boolean ->
            if (ok) {
                if (runningGameId == entry.id) endRunningGame()
                then?.invoke()
            } else {
                showNotice(entry.title, "Close it from Recents", art = view.tileArt)
            }
            trailers.setResumed(lumenInFront)
        }
        if (deps.closer.canClose()) {
            deps.closer.close(view, pkg, closed)
            return
        }
        closingGame = view
        deps.scope.launch {
            delay(CLOSING_MIN_MILLIS)
            deps.processes.close(pkg)
            delay(CLOSING_SETTLE_MILLIS)
            val stillOpen = deps.processes.isRunning(pkg, runningSince) == true
            closingGame = null
            closed(!stillOpen)
        }
    }

    /** A game the home should show and focus (search picked it); the home clears it once shown. */
    var gameToShow by mutableStateOf<String?>(null)
        private set

    /** Back to the home with [gameId] selected (Selene's search: A shows the game where the search was opened). */
    fun showGameOnHome(gameId: String) {
        gameToShow = gameId
        navigator.popToRoot()
    }

    fun gameShown() {
        gameToShow = null
    }

    /** A game to move along Spotlight's row once the home shows it (Selene's Game options > Move). */
    var gameToMove by mutableStateOf<String?>(null)
        private set

    /**
     * Whether games can be moved on Spotlight: only in its last-played order, where the player's own order applies (Selene:
     * not while a tab has its own sort). Game options offers Move only then.
     */
    fun canMoveGamesOnHome(): Boolean = deps.preferences.spotlightOrder.value == SpotlightOrder.LAST_PLAYED

    /**
     * Back to Spotlight with [gameId] picked up for a move (Selene's "Move" / "Change its place on Spotlight."): All, with
     * no filter, so the order made is the one every view keeps. Left / Right move it, A drops it, B leaves it where it was.
     */
    fun moveGameOnHome(gameId: String) {
        if (!canMoveGamesOnHome()) return
        gameToMove = gameId
        if (deps.preferences.homeMode.value != HomeMode.SPOTLIGHT) setHomeMode(HomeMode.SPOTLIGHT)
        navigator.popToRoot()
    }

    fun gameMoveTaken() {
        gameToMove = null
    }

    /** Home presses (Lumen as HOME); the home closes its menu on each. */
    var homePresses by mutableIntStateOf(0)
        private set

    /**
     * The Home button: back to the home with nothing left over it. An open question is answered as B would (left up, A
     * on the home would answer it), and the home's menu closes.
     */
    fun goHome() {
        dialog?.let { open ->
            open.answer(false)
            closeDialog(open)
        }
        homePresses++
        navigator.popToRoot()
    }

    /** Whether [game] is the one still running in the background. */
    /** The game is open: in front/paused ([runningGameId]) or kept suspended in the background ([suspendedGames]). */
    fun isRunning(game: GameEntry): Boolean = game.id == runningGameId || suspendedGames.any { it.gameId == game.id }

    /** Close game on [game]'s tile: a suspended background game is closed as a slot, otherwise the running game. */
    fun closeGame(game: GameEntry, then: (() -> Unit)? = null) {
        val slot = suspendedGames.firstOrNull { it.gameId == game.id }
        if (slot != null && game.id != runningGameId) closeSuspended(slot, then) else closeRunningGame(then)
    }

    /**
     * Another game open in the same hosted runner as [game] (GameNative runs one game at a time): the game in front or a
     * suspended one. Starting [game] would either bring that other game back (its live task) or hang the runner on a second
     * launch, so the player is asked to close it first.
     */
    private fun otherGameInHostedRunner(game: GameEntry): GameEntry? {
        if (!GameExit.isHosted(game.source, game.packageName)) return null
        val open = listOfNotNull(runningGameId) + suspendedGames.map { it.gameId }
        return open.asSequence()
            .filter { it != game.id }
            .mapNotNull { deps.library.game(it) }
            .firstOrNull { it.packageName == game.packageName }
    }

    /**
     * An emulator still open from before Lumen lost track of it (Lumen restarted, say) ignores a fresh launch, so Play did
     * nothing until the player closed it from Recents (user, 2026-12-10). The last game played in it comes back as it was
     * left; another game asks to close the open one first. Without a privileged look it plays as before.
     */
    private fun playOverOpenEmulator(game: GameEntry, resumeIntent: Boolean) {
        deps.scope.launch {
            val open = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.runState(game.packageName) }
            if (open == null || !open.hasTask || !open.hasAppProcess) return@launch playFromLibrary(game, resumeIntent)
            val last = deps.library.games.value
                .filter { it.packageName == game.packageName && it.lastPlayedAtMillis != null }
                .maxByOrNull { it.lastPlayedAtMillis ?: 0L }
            if (last == null || last.id == game.id) {
                playFromLibrary(game, resumeIntent = true)
                return@launch
            }
            openDialog(
                ShellDialog(
                    icon = LumenIcon.CLOSE,
                    title = "Close ${last.title}?",
                    body = "It may still be open in the same emulator. Unsaved progress is lost.",
                    yesLabel = "Close and play",
                    noLabel = "Cancel",
                    warning = true,
                    widthSu = ShellDialog.WIDTH,
                    onYes = { closeGame(last, last.packageName) { playFromLibrary(game, resumeIntent) } },
                    onNo = { sounds.play(UiSound.BACK) },
                ),
            )
        }
    }

    private fun askToCloseForRunner(
        open: GameEntry,
        game: GameEntry,
        closeAndPlay: () -> Unit = { closeGame(open) { launch(game, askSource = false) } },
    ) {
        openDialog(
            ShellDialog(
                icon = LumenIcon.CLOSE,
                title = "Close ${open.title}?",
                body = "GameNative runs one game at a time. Unsaved progress in ${open.title} is lost.",
                yesLabel = "Close and play",
                noLabel = "Cancel",
                warning = true,
                widthSu = ShellDialog.WIDTH,
                onYes = { closeAndPlay() },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** [resume] brings the running game's task forward as it was left instead of starting it (no reload, no cover). */
    private fun startGame(game: GameEntry, resume: Boolean = false, taskId: Int? = null, quiet: Boolean = false): Boolean =
        when (
            val result = when {
                resume && quiet -> deps.launcher.resume(game, taskId, quiet = true)
                resume && taskId != null -> deps.launcher.resumeTask(game, taskId)
                resume -> deps.launcher.resume(game)
                else -> deps.launcher.launch(game)
            }
        ) {
            LaunchResult.Started -> {
                if (runningGameId != game.id) {
                    runningSince = deps.processes.now()
                    runningPackage = game.packageName
                    runningHosted = GameExit.isHosted(game.source, game.packageName)
                    seenPlaying = false
                    lastRunState = null
                    hostedIdleSince = null
                }
                runningGameId = game.id
                awayInGame = true
                broughtBack = false
                backBeforeShownAt = null
                deps.gamePause.watch(game.packageName, game.source, game.title, game.id)
                launchedSinceResume = true
                onGameStarted()
                trailers.setResumed(false)
                deps.metadata.setPaused(true, "A game is running")
                true
            }
            is LaunchResult.Failed -> {
                trailers.setResumed(true)
                holdMusicForLaunch = false
                showLaunchFailure(game, result)
                false
            }
        }

    /** "Couldn't start": with a way out when there is one (Play with, or the missing app's store page), else a notice. */
    private fun showLaunchFailure(game: GameEntry, result: LaunchResult.Failed) {
        val recovery = LaunchRecovery.of(
            game,
            result.romUnreadable,
            installedEmulators = { system, file -> deps.libraryActions.installedEmulators(system, file) },
            hasApp = deps.systemActions::hasApp,
        )
        if (recovery == null || dialog != null) {
            showNotice(game.title, "Couldn't start", art = tileArtOf(game))
            return
        }
        openDialog(
            ShellDialog(
                icon = if (recovery == LaunchRecovery.PlayWith) LumenIcon.EMULATION else LumenIcon.INSTALL,
                title = "Couldn't start ${game.title}",
                body = result.reason,
                yesLabel = when (recovery) {
                    LaunchRecovery.PlayWith -> "Play with…"
                    is LaunchRecovery.GetApp -> "Get ${recovery.name}"
                },
                noLabel = "Close",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                startOnYes = true,
                unasked = true,
                onYes = {
                    when (recovery) {
                        LaunchRecovery.PlayWith -> navigate(Destination.GameOptions(game.id, playWith = true))
                        is LaunchRecovery.GetApp -> if (!deps.systemActions.openUrl(recovery.storeUrl)) {
                            showNotice("Store", "Not available")
                        }
                    }
                },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** The game Lumen started is over (closed, or found gone): not Now playing, unfrozen, its session ended. */
    private fun endRunningGame() {
        val gone = forgetRunningGame(quickExitNotice = false) ?: return
        deps.scope.launch {
            val ended = deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())
            showSessionEnded(listOfNotNull(ended))
        }
    }

    /**
     * A game Lumen stopped showing as Now playing; [quickExit] when it ended before it really started (launched at
     * [launchedAt]).
     */
    private class GoneGame(val id: String, val quickExit: Boolean, val launchedAt: Long = 0L)

    private fun forgetRunningGame(quickExitNotice: Boolean): GoneGame? {
        val id = runningGameId ?: return null
        val now = deps.processes.now()
        val beforeShown = backBeforeShownAt?.let { now - it in 0..BEFORE_SHOWN_CONFIRM_MILLIS } == true
        val quick = quickExitNotice && GameExit.endedBeforeStart(now - runningSince, beforeShown)
        backBeforeShownAt = null
        runningGameId = null
        runningPackage = null
        awayInGame = false
        // a PC game: the host closes its app too, so the PC isn't left streaming
        deps.library.game(id)?.takeIf { it.source == GameSource.MOONLIGHT }?.let { game ->
            val app = game.launchExtras[dev.odinportal.lumen.core.library.Integrations.MOONLIGHT_EXTRA_APP_NAME]?.takeIf { it.isNotBlank() } ?: game.title
            deps.pcHosts.closeApp(app)
        }
        windowLook?.cancel()
        deps.scope.launch { deps.gamePause.end() }
        return GoneGame(id, quick, runningSince)
    }

    /**
     * Back in Lumen: the game launched last is still Now playing only if it is still open ([GameExit.stillOpen]): what a
     * privileged backend sees, else whether it closed itself ([selfExit]), else what Android says
     * ([GameProcesses.isRunning]). A game paused by double-Home is known to be open unless something says it closed.
     * Returns the game it found gone, now forgotten.
     */
    private suspend fun lookAtRunningGame(selfExit: Boolean = false): GoneGame? {
        val id = runningGameId ?: return null
        val pkg = runningPackage ?: return null
        val seen = privilegedLook(pkg)
        if (runningGameId != id) return null
        val evidence = if (seen == null) deps.processes.isRunning(pkg, runningSince) else null
        if (GameExit.stillOpen(seen, selfExit, evidence, deps.gamePause.paused.value)) return null
        // only Lumen's return said so: A brings its task back rather than starting it afresh
        if (seen == null && evidence != false && selfExit) inferredEnd = id
        val state = lastRunState?.takeIf { seen != null }
        Log.i(TAG, "$pkg ended: privileged=$seen state=$state selfExit=$selfExit evidence=$evidence after ${deps.processes.now() - runningSince} ms")
        // "Couldn't start" only when the app itself was seen to go, not when Lumen just can't tell or the runner stays
        return forgetRunningGame(quickExitNotice = GameExit.failedToStart(state, evidence))
    }

    /**
     * What a privileged backend sees of the running game ([GameExit.privileged]); null when none can look in time. A
     * look that sees the game's own processes remembers it (a hosted game is then past its runner's library).
     */
    private suspend fun privilegedLook(pkg: String): Boolean? {
        val state = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.runState(pkg) } ?: return null
        if (pkg != runningPackage) return null
        lastRunState = state
        val open = GameExit.privileged(state, runningHosted, seenPlaying)
        if (open && (!runningHosted || state.hasChildProcess)) seenPlaying = true
        // GameNative's processes can all be gone for a moment between its steps (setup, then the game): back on its
        // library counts once it has lasted
        if (runningHosted && !open && state.hasTask) {
            val now = deps.processes.now()
            val since = hostedIdleSince ?: now.also { hostedIdleSince = it }
            return if (now - since >= HOSTED_IDLE_CONFIRM_MILLIS) false else null
        }
        hostedIdleSince = null
        return open
    }

    /** A privileged look only: the game is forgotten when a backend sees it ended, never on a guess. */
    private suspend fun lookAgain(): GoneGame? {
        val id = runningGameId ?: return null
        val pkg = runningPackage ?: return null
        val seen = privilegedLook(pkg)
        if (runningGameId != id || seen != false) return null
        Log.i(TAG, "$pkg ended: privileged look $lastRunState after ${deps.processes.now() - runningSince} ms")
        return forgetRunningGame(quickExitNotice = GameExit.failedToStart(lastRunState, null))
    }

    /** Lumen's earlier run left an open session: see [restore]. */
    private suspend fun restoreRunningGame() {
        val open = deps.sessionTracker.openSession() ?: return
        if (runningGameId != null) return
        val source = GameSource.entries.firstOrNull { it.name == open.source } ?: return
        if (deps.processes.isRunning(open.packageName, open.startedAt) != true) return
        runningGameId = open.gameId
        runningPackage = open.packageName
        runningSince = open.startedAt
        runningHosted = GameExit.isHosted(source, open.packageName)
        seenPlaying = false
        lastRunState = null
        hostedIdleSince = null
        deps.gamePause.watch(open.packageName, source, deps.library.game(open.gameId)?.title, open.gameId)
    }

    /**
     * Another app brought Lumen forward with an intent (Home with Lumen as the home app, Lumen's icon, the Guide fade):
     * Lumen's next return is the player's doing, not the game closing.
     */
    fun onLumenIntent() {
        if (!lumenInFront) broughtBack = true
    }

    /**
     * A window of the running game changed while it is in front. For a hosted game (GameNative) that may be its library
     * coming back after the game ended: looked at once things settle, at most once per [WINDOW_LOOK_MILLIS].
     */
    private fun onGameWindowChanged() {
        if (!runningHosted || !seenPlaying || runningGameId == null || windowLook?.isActive == true) return
        windowLook = deps.scope.launch {
            delay(WINDOW_LOOK_MILLIS)
            var gone = lookAgain()
            if (gone == null && hostedIdleSince != null) {
                // the runner looked back on its library: once more when that would count
                delay(HOSTED_IDLE_CONFIRM_MILLIS)
                gone = lookAgain()
            }
            if (gone == null) return@launch
            reportEnded(listOfNotNull(deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())), gone)
        }
    }

    /**
     * While Lumen is in front with a game marked running: looked at again a moment after Lumen came back (with Android's
     * evidence: its last event can come late), then every [RUNNING_LOOK_EVERY_MILLIS] by the privileged backend alone.
     * Stops when Lumen leaves the front or no game is running.
     */
    private fun watchRunningGame() {
        runningWatch?.cancel()
        if (runningGameId == null || !lumenInFront) return
        runningWatch = deps.scope.launch {
            var first = true
            while (lumenInFront) {
                val id = runningGameId ?: return@launch
                delay(if (first) RUNNING_RECHECK_MILLIS else RUNNING_LOOK_EVERY_MILLIS)
                if (runningGameId != id || !lumenInFront) continue
                val gone = if (first) lookAtRunningGame() else lookAgain()
                first = false
                if (gone != null) reportEnded(listOfNotNull(deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())), gone)
            }
        }
    }

    /**
     * Lumen is in front again: trailers may play and metadata ingest resumes. The game launched last stops counting play
     * time, and its session ends if Android says it is gone (looked at again a moment later: its last event can come late).
     */
    fun onLumenResumed() {
        lumenInFront = true
        asleep = false
        holdMusicForLaunch = false
        launchedSinceResume = false
        launchingGame = null
        // asked before the cover goes: still up means the player saw nothing of the game
        val coverUp = deps.launchCover.covering()
        deps.launchCover.dismissNow()
        trailers.setResumed(true)
        applyMetadataPause()
        serviceChance++
        if (firstFrameDrawn) keepServiceOn()
        scanGameNativeWhenDue()
        val resumedAt = deps.processes.now()
        // decided now: the flags describe this return only
        val selfExit = runningGameId != null &&
            GameExit.selfExit(deps.gamePause.paused.value, awayInGame, broughtBack, deps.frontSignals.departure())
        backBeforeShownAt = if (selfExit && coverUp) resumedAt else null
        awayInGame = false
        broughtBack = false
        deps.scope.launch {
            restore.join()
            val gone = lookAtRunningGame(selfExit)
            val ended = endedWhileAway + deps.sessionTracker.onLumenResumed(resumedAt, runningGameId)
            endedWhileAway = emptyList()
            reportEnded(ended, gone)
            watchRunningGame()
        }
    }

    /**
     * A game that ended before it really started gets one plain notice instead of the session card, and the try isn't
     * counted as play.
     */
    private fun reportEnded(ended: List<EndedSession>, gone: GoneGame?) {
        if (!lumenInFront) {
            // ended while the player is elsewhere (GameNative's library): the card waits for Lumen
            endedWhileAway = endedWhileAway + ended
            return
        }
        val failed = gone?.takeIf { it.quickExit }?.let { deps.library.game(it.id) }
        if (failed != null && gone != null) {
            showNotice(failed.title, GameExit.closedEarlyHint(failed.source, failed.packageName), art = tileArtOf(failed))
            deps.scope.launch { deps.sessionTracker.onLaunchFailed(failed.id, gone.launchedAt - LAUNCH_CLOCK_SLACK_MILLIS) }
            return
        }
        showSessionEnded(ended)
    }

    /** Lumen lost the foreground: the trailer stops (the player is freed once Lumen is hidden) and media downloads wait. */
    fun onLumenPaused() {
        lumenInFront = false
        asleep = !deps.systemActions.screenOn()
        runningWatch?.cancel()
        trailers.setResumed(false)
        // media downloads wait while Lumen is away (a game, another app) and look again on its return; asleep they go on
        applyMetadataPause()
    }

    /**
     * Lumen is no longer visible. After a launch without the loading screen that means the game is in front (Selene's
     * GameReady); with the loading screen the chime waits until the game itself is on screen. The trailer and song
     * players are freed.
     */
    fun onLumenStopped() {
        if (launchedSinceResume) {
            launchedSinceResume = false
            if (chimeWhenStopped) sounds.play(UiSound.GAME_READY)
        }
        releaseMediaPlayers()
    }

    /** The system's memory pressure: from TRIM_MEMORY_UI_HIDDEN up, the trailer and song players are freed. */
    fun onTrimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) releaseMediaPlayers()
    }

    /** Lumen is out of sight: ExoPlayer, the trailer WebView and the song WebView go; the next trailer or song makes new ones. */
    private fun releaseMediaPlayers() {
        trailers.releasePlayer()
        // out of sight at once: the browsing flow that turns the music off arrives a moment later, and in between the
        // release would start the song again in a new player
        if (!lumenInFront) music.setActive(false)
        music.release()
    }

    /** Selene's start-up chime, unless Settings > Sound & music turned it off (read from the stored settings: at start they may still be loading). */
    fun playBoot() {
        deps.scope.launch { if (deps.uiSettingsRepository.settings.first().startUpSound) sounds.play(UiSound.BOOT) }
    }

    /** Settings > Notifications as they are now. */
    private val notifications: NotificationSettings get() = deps.uiSettings.value.notifications

    /** A notice's or the session card's sound (Selene's `NotifySound`), unless Settings > Notifications turned it off. */
    private fun playNoticeSound(sound: UiSound) {
        if (notifications.sound) sounds.play(sound)
    }

    /** A progress card's sound: not while the cards are off, since none shows. */
    private fun playCardSound(sound: UiSound) {
        if (notifications.progressCards) playNoticeSound(sound)
    }

    fun finishOnboarding() {
        deps.preferences.setOnboardingDone()
        sounds.play(UiSound.LOGIN_SELECT)
        navigator.back()
    }

    fun setHomeMode(mode: HomeMode) {
        if (deps.preferences.homeMode.value == mode) return
        sounds.play(UiSound.OPEN_PANEL)
        deps.preferences.setHomeMode(mode)
    }

    /** A game was played and Lumen is back: Selene's "Session ended" card for the longest session just closed. */
    fun showSessionEnded(ended: List<EndedSession>) {
        if (!notifications.sessionCard) return
        val longest = ended.maxByOrNull { it.playedMillis } ?: return
        sessionCardJob?.cancel()
        sessionCardJob = deps.scope.launch {
            // Lumen may have been started again just now: the card waits briefly for the library to load.
            val known = withTimeoutOrNull(LIBRARY_WAIT_MILLIS) {
                deps.library.games.first { games -> games.any { it.id == longest.gameId } }
            }
            if (known == null) return@launch
            playNoticeSound(UiSound.NOTIFY)
            sessionCard = SessionCard(nextSessionCardId++, longest.gameId, longest.playedMillis)
            delay(notifications.time.of(SESSION_CARD_MILLIS))
            sessionCard = null
        }
    }

    /** What Settings > Back up saves: the settings as they are, the favourites and the hidden games. */
    fun currentBackup(): SettingsBackup {
        val prefs = deps.preferences
        return SettingsBackup(
            swapConfirmBack = prefs.swapConfirmBack.value,
            homeMode = prefs.homeMode.value,
            interfaceSounds = prefs.interfaceSounds.value,
            soundVolume = prefs.soundVolume.value,
            trailerSound = prefs.trailerSound.value,
            storeTrailers = prefs.storeTrailers.value,
            storeStartTab = prefs.storeStartTab.value,
            gameSongs = prefs.gameSongs.value,
            songsWithoutTrailers = prefs.songsWithoutTrailers.value,
            musicVolume = prefs.musicVolume.value,
            backgroundMusic = prefs.backgroundMusic.value,
            spotlightOrder = prefs.spotlightOrder.value,
            collectionOrder = prefs.collectionOrder.value,
            batterySaver = prefs.batterySaver.value,
            refreshPolicy = prefs.refreshPolicy.value,
            homeStartTab = prefs.homeStartTab.value,
            homeStartFilter = prefs.homeStartFilter.value,
            startUpAnimation = prefs.startUpAnimation.value,
            loadingScreen = prefs.loadingScreen.value,
            ui = deps.uiSettings.value,
            downloads = deps.mediaStorage.downloads.value,
            favourites = deps.library.games.value.filter { it.isFavourite }.map { it.id }.toSet(),
            hidden = deps.libraryActions.hiddenGames.value.map { it.id }.toSet(),
            emulators = deps.libraryActions.emulatorChoices.value,
            collections = collections.all.value,
            parentalPin = deps.parentalPin.read(),
            retroAchievementsUser = deps.retro.backupUsername(),
        )
    }

    /** Settings > Back up settings: a file where the user picks. */
    fun backUpSettings() {
        val name = "Lumen-backup-${java.time.LocalDate.now()}.json"
        deps.scope.launch {
            val history = runCatching { deps.playHistory.backUp() }.getOrDefault(emptyList())
            val opened = deps.backupFiles.save(name, currentBackup().copy(playHistory = history).toJson()) { written ->
                if (written) showNotice("Settings backed up", "", NoticeKind.DONE) else showNotice("Nothing saved", "")
            }
            if (!opened) showNotice("No file picker", "")
        }
    }

    /** Settings > Restore settings: a backup file's settings, favourites and hidden games, applied now. */
    fun restoreSettings() {
        val opened = deps.backupFiles.open { text ->
            if (text == null) return@open
            val backup = try {
                SettingsBackup.fromJson(text, currentBackup())
            } catch (e: org.json.JSONException) {
                showNotice("Not a Lumen backup", "")
                return@open
            } catch (e: IllegalArgumentException) {
                showNotice("Not a Lumen backup", "")
                return@open
            }
            applyBackup(backup)
        }
        if (!opened) showNotice("No file picker", "")
    }

    fun applyBackup(backup: SettingsBackup) {
        val prefs = deps.preferences
        prefs.setSwapConfirmBack(backup.swapConfirmBack)
        prefs.setHomeMode(backup.homeMode)
        prefs.setInterfaceSounds(backup.interfaceSounds)
        prefs.setSoundVolume(backup.soundVolume)
        prefs.setTrailerSound(backup.trailerSound)
        prefs.setStoreTrailers(backup.storeTrailers)
        prefs.setStoreStartTab(backup.storeStartTab)
        prefs.setGameSongs(backup.gameSongs)
        prefs.setSongsWithoutTrailers(backup.songsWithoutTrailers)
        prefs.setMusicVolume(backup.musicVolume)
        prefs.setBackgroundMusic(backup.backgroundMusic)
        prefs.setSpotlightOrder(backup.spotlightOrder)
        prefs.setCollectionOrder(backup.collectionOrder)
        prefs.setBatterySaver(backup.batterySaver)
        prefs.setRefreshPolicy(backup.refreshPolicy)
        prefs.setHomeStartTab(backup.homeStartTab)
        prefs.setHomeStartFilter(backup.homeStartFilter)
        prefs.setStartUpAnimation(backup.startUpAnimation)
        prefs.setLoadingScreen(backup.loadingScreen)
        collections.replaceAll(backup.collections)
        // the backup's PIN (its hash) only where none is set: a restore never replaces the PIN in use
        if (deps.parentalPin.read() == null && ParentalPin.isHash(backup.parentalPin)) {
            deps.parentalPin.write(backup.parentalPin)
            pinChanges++
        }
        deps.scope.launch {
            deps.uiSettingsRepository.update { backup.ui }
            backup.downloads?.let { saved -> deps.mediaStorage.update { saved } }
            val games = deps.library.games.value
            games.forEach { game ->
                val wanted = game.id in backup.favourites
                if (game.isFavourite != wanted) deps.libraryActions.setFavourite(game.id, wanted)
            }
            val hiddenNow = deps.libraryActions.hiddenGames.value.map { it.id }.toSet()
            val known = games.map { it.id }.toSet() + hiddenNow
            (backup.hidden - hiddenNow).filter { it in known }.forEach { deps.libraryActions.setHidden(it, true) }
            (hiddenNow - backup.hidden).forEach { deps.libraryActions.setHidden(it, false) }
            if (backup.emulators != deps.libraryActions.emulatorChoices.value) deps.libraryActions.setEmulatorChoices(backup.emulators)
            backup.retroAchievementsUser?.let { deps.retro.restoreUsername(it) }
            if (backup.playHistory.isNotEmpty()) runCatching { deps.playHistory.restore(backup.playHistory) }
            showNotice("Settings restored", "", NoticeKind.DONE)
        }
    }

    /**
     * Settings > Report a problem: a short plain-text report (build, device, settings changed, game counts, what's connected,
     * the recent log) on the clipboard, then the offer to open GitHub's issues. Built only now; nothing is sent.
     */
    fun reportProblem(changedSettings: Set<String>) {
        val source = deps.problemReport
        val signedIn = deps.steam.state.value as? dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn
        val state = dev.odinportal.lumen.home.report.ProblemReportState(
            settings = deps.uiSettings.value,
            changedSettings = changedSettings,
            games = deps.library.games.value,
            hiddenGames = deps.libraryActions.hiddenGames.value.size,
            steam = deps.steam.state.value,
            retro = deps.retro.state.value,
            steamGridDbKey = deps.artworkKeys.steamGridDbKey.value,
            steamWebApiKey = deps.steam.webApiKey.value,
            customArtServer = deps.artworkKeys.artServer.value != null,
            downloadAlerts = deps.gameDownloads.hasAccess(),
            shizuku = deps.privileged.state.value,
            loadingScreenService = deps.launchCover.isTurnedOn(),
            usageAccess = deps.systemActions.hasUsageAccess(),
            lumenIsHome = deps.homeAlias.isHome(),
            privateValues = profiles.book.profiles.map { it.name } +
                deps.libraryActions.hiddenGames.value.map { it.title } +
                listOfNotNull(signedIn?.accountName, signedIn?.steamId),
        )
        val report = dev.odinportal.lumen.home.report.ProblemReport.build(source.environment(), state, source.recentLog(), source.lastCrash())
        deps.systemActions.copyToClipboard("Lumen problem report", report)
        openDialog(
            ShellDialog(
                icon = LumenIcon.INFO,
                title = "Report copied",
                body = "Paste it into a new issue at ${dev.odinportal.lumen.home.report.ISSUES_LABEL}.",
                yesLabel = "Open GitHub",
                noLabel = "Close",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                onYes = {
                    if (!deps.systemActions.openUrl(dev.odinportal.lumen.home.report.ISSUES_URL)) {
                        showNotice("No browser installed", "")
                    }
                },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** Settings' and the menu's Check for updates: the Update screen when there's one, else a notice. */
    fun checkForUpdates() {
        val updates = deps.updates ?: return
        if (updates.available.value != null) {
            navigate(Destination.Update)
            return
        }
        // (a check after Android's installer: the version may be the one just installed)
        showNotice("Checking for updates…", "", NoticeKind.INFO, key = UPDATE_CHECK_NOTICE)
        deps.scope.launch {
            val status = updates.checkNow()
            val result = updateNotice(status, deps.versionName)
            when {
                result == null -> {
                    withdrawNotice(UPDATE_CHECK_NOTICE)
                    navigate(Destination.Update)
                }
                status == UpdateStatus.UpToDate -> showNotice(result.title, result.body, NoticeKind.DONE, key = UPDATE_CHECK_NOTICE)
                else -> showNotice(result.title, result.body, if (result.error) NoticeKind.ALERT else NoticeKind.INFO, key = UPDATE_CHECK_NOTICE)
            }
        }
    }

    /** Apps' Y: [packageName] joins the games (any app: an emulator, a recomp), to be put in a platform from its options. */
    fun addAppAsGame(packageName: String, label: String) {
        deps.scope.launch {
            val id = deps.libraryActions.addAppAsGame(packageName)
            if (id == null) {
                showNotice(label, "Can't be opened", packageName = packageName)
            } else {
                // a pinned app made a game is a game from now on
                deps.preferences.pinnedApps.value.let { pinned -> if (id in pinned) deps.preferences.setPinnedApps(pinned - id) }
                sounds.play(UiSound.CONFIRM)
                showNotice(label, "Added to games", NoticeKind.DONE, packageName = packageName)
            }
        }
    }

    /**
     * Apps' Pin to home (a player on Reddit, #19): the app shows in Home's All, as a game's tile, without being a game (no
     * source tab, platform or game count has it). Its row is the one [addAppAsGame] makes, marked pinned first.
     */
    fun pinAppToHome(packageName: String, label: String) {
        val id = GameIds.android(packageName)
        val before = deps.preferences.pinnedApps.value
        if (id !in before) deps.preferences.setPinnedApps(before + id)
        deps.scope.launch {
            if (deps.libraryActions.addAppAsGame(packageName) == null) {
                deps.preferences.setPinnedApps(deps.preferences.pinnedApps.value - id)
                showNotice(label, "Can't be opened", packageName = packageName)
            } else {
                sounds.play(UiSound.CONFIRM)
                showNotice(label, "Pinned to home", NoticeKind.DONE, packageName = packageName)
            }
        }
    }

    /** Apps' (or the pinned tile's Game options') Unpin from home: the app leaves Home; play history is kept. */
    fun unpinAppFromHome(id: String, label: String, packageName: String? = null) {
        deps.scope.launch {
            deps.libraryActions.unpinApp(id)
            deps.preferences.setPinnedApps(deps.preferences.pinnedApps.value - id)
            sounds.play(UiSound.CONFIRM)
            showNotice(label, "Unpinned from home", NoticeKind.DONE, packageName = packageName)
        }
    }

    /**
     * Queues a notice. Only one shows at a time: the next slides in once the one up has gone, so two never overlap. A
     * notice the same as the one up or the last waiting is dropped; at most [NOTICE_QUEUE_MAX] wait (oldest dropped).
     * [key]: a later notice with the same key takes this one's place (a check's result replacing "Checking…").
     */
    fun showNotice(
        title: String,
        body: String,
        kind: NoticeKind = NoticeKind.ALERT,
        art: String? = null,
        packageName: String? = null,
        key: String? = null,
        open: Destination? = null,
        durationMillis: Long? = null,
    ) {
        val next = Notice(nextNoticeId++, title, body, kind, art, packageName, key, open, durationMillis)
        val current = notice
        if (key != null && current?.key == key) {
            // in place: same id, so the card updates without sliding out and in again
            notice = next.copy(id = current.id)
            playNoticeSound(next.sound)
            startNoticeTimer(next)
            return
        }
        if (key != null) {
            val waiting = noticeQueue.indexOfFirst { it.key == key }
            if (waiting >= 0) {
                noticeQueue[waiting] = next
                return
            }
        }
        if (current?.sameAs(next) == true || noticeQueue.lastOrNull()?.sameAs(next) == true) return
        if (current == null && noticeJob?.isActive != true) {
            present(next)
            return
        }
        noticeQueue.addLast(next)
        while (noticeQueue.size > NOTICE_QUEUE_MAX) noticeQueue.removeFirst()
    }

    private fun present(shown: Notice) {
        notice = shown
        playNoticeSound(shown.sound)
        startNoticeTimer(shown)
    }

    /** Keeps [shown] up for its time, then lets it leave and, once it has, shows the next waiting. */
    private fun startNoticeTimer(shown: Notice) {
        noticeJob?.cancel()
        noticeWithdrawn = false
        noticeMinReached = false
        // never under [NOTICE_MIN_MILLIS] on screen, even with Notifications > Short or when its news is withdrawn
        // (user, 2026-12-07: some went too fast to read)
        val total = notifications.time.of(shown.durationMillis ?: if (shown.kind == NoticeKind.ALERT) NOTICE_ALERT_MILLIS else NOTICE_MILLIS)
            .coerceAtLeast(NOTICE_MIN_MILLIS)
        noticeJob = deps.scope.launch {
            delay(NOTICE_MIN_MILLIS)
            noticeMinReached = true
            if (!noticeWithdrawn) delay(total - NOTICE_MIN_MILLIS)
            notice = null
            showNextNoticeAfterGap()
        }
    }

    // set when the notice up is withdrawn before its minimum time: its timer ends it at the minimum instead
    private var noticeWithdrawn = false
    private var noticeMinReached = false

    /** The gap holds even with nothing waiting, so a notice posted just now can't arrive over the one leaving. */
    private suspend fun showNextNoticeAfterGap() {
        delay(NOTICE_GAP_MILLIS)
        noticeQueue.removeFirstOrNull()?.let(::present)
    }

    private val Notice.sound: UiSound get() = if (kind == NoticeKind.ALERT) UiSound.ALERT else UiSound.NOTIFY

    /** Takes the notice with [key] away, whether it is up or waiting. */
    private fun withdrawNotice(key: String) {
        noticeQueue.removeAll { it.key == key }
        if (notice?.key == key) {
            if (noticeJob?.isActive == true && !noticeMinReached) noticeWithdrawn = true else dismissNotice()
        }
    }

    /** [game]'s tile picture for a notice about it (null: none downloaded). */
    internal fun tileArtOf(game: GameEntry): String? = GameView(game, deps.metadata.all.value[game.id]).tileArt

    /** A tap on the notice: it goes at once. */
    fun dismissNotice() {
        noticeJob?.cancel()
        notice = null
        noticeJob = deps.scope.launch { showNextNoticeAfterGap() }
    }

    /** Opens the game's app (GameNative or DroidDeck) to install it, with the title copied for its search. */
    fun installInProvider(game: GameEntry) {
        if (openProviderToInstall(game)) navigator.back()
    }

    /**
     * Opens the app that installs [game] (GameNative for its Steam games). Lumen's service types the title into
     * GameNative's search; without it the title goes on the clipboard to paste.
     */
    private fun openProviderToInstall(game: GameEntry): Boolean {
        sounds.play(UiSound.CONFIRM)
        // a game on the player's RomM server: downloaded into the ROMs folder, then it plays as any ROM there
        if (dev.odinportal.lumen.core.romm.RomMApi.isRomM(game.launchExtras)) {
            downloadFromRomM(game)
            return false
        }
        if (!deps.gameNativeDetection.searchesFor(game)) deps.systemActions.copyToClipboard("Game title", game.title)
        deps.gameNativeDetection.installRequested(game)
        val app = game.source.label()
        val pkg = deps.sourceApps.packageName(game.source)
        if (pkg != null && deps.systemActions.openApp(pkg)) return true
        showNotice(app, "Couldn't open")
        return false
    }

    private var rommDownload: Job? = null

    private fun downloadFromRomM(game: GameEntry) {
        if (rommDownload?.isActive == true) {
            showNotice(deps.romm.state.value.downloading ?: "RomM", "Still downloading")
            return
        }
        showNotice(game.title, "Downloading", NoticeKind.DONE, art = tileArtOf(game))
        rommDownload = deps.scope.launch {
            val failure = deps.romm.download(game)
            if (failure == null) {
                sounds.play(UiSound.SUCCESS)
                showNotice(game.title, "Downloaded", NoticeKind.DONE, art = tileArtOf(game))
                refreshLibrary()
            } else {
                showNotice(game.title, "Couldn't download", art = tileArtOf(game))
            }
        }
    }

    /** PULSE, which owns per-game CPU, GPU and fan profiles on the device. */
    fun openPulse() {
        sounds.play(UiSound.CONFIRM)
        if (!deps.systemActions.openApp(dev.odinportal.lumen.core.library.Integrations.PULSE_PACKAGE)) {
            showNotice("PULSE", "Couldn't open")
        }
    }

    fun signOutOfSteam() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't sign out of Steam") { deps.steam.signOut() }
    }

    fun signOutOfRetroAchievements() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't sign out of RetroAchievements") { deps.retro.signOut() }
    }

    /**
     * Checks the RetroAchievements username and key with RetroAchievements and keeps them; [onResult] gets null when
     * signed in, else a short reason for the sign-in page.
     */
    fun signInToRetroAchievements(username: String, key: String, onResult: (String?) -> Unit) {
        deps.scope.launch {
            val error = try {
                deps.retro.signIn(username, key)
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: IllegalArgumentException) {
                e.message ?: "Check the username and key."
            } catch (e: java.security.GeneralSecurityException) {
                dev.odinportal.lumen.core.diagnostics.LumenLog.e("RetroAchievements", "Couldn't keep the key", error = e)
                "Lumen couldn't keep the key safely on this device."
            } catch (e: java.security.ProviderException) {
                // some firmware's Keystore fails unchecked
                dev.odinportal.lumen.core.diagnostics.LumenLog.e("RetroAchievements", "Couldn't keep the key", error = e)
                "Lumen couldn't keep the key safely on this device."
            } catch (e: java.io.IOException) {
                e.message ?: dev.odinportal.lumen.core.retro.RetroAchievementsApi.UNREACHABLE
            }
            sounds.play(if (error == null) UiSound.SUCCESS else UiSound.ALERT)
            onResult(error)
        }
    }

    fun reloadSteamGames() {
        sounds.play(UiSound.CONFIRM)
        deps.steam.syncOwnedGames(force = true)
    }

    private var gameNativeScanCheck: Job? = null
    private var gameNativeScanning = false

    /**
     * Once Lumen can (GameNative installed, its service on), GameNative's library is read once, a moment after
     * Lumen comes to the front with nothing else going on: never with a game open (Lumen's or one GameNative runs on its
     * own), a dialog up or a launch on the way. It gives up quietly; the other signals still work.
     */
    private fun scanGameNativeWhenDue() {
        if (gameNativeScanCheck?.isActive == true || gameNativeScanning) return
        gameNativeScanCheck = deps.scope.launch {
            delay(GAMENATIVE_SCAN_DELAY_MILLIS)
            if (!quietForGameNativeScan() || !deps.gameNativeDetection.autoScanDue()) return@launch
            if (gameNativeBusy()) return@launch
            if (!quietForGameNativeScan()) return@launch
            // set before: a scan that ends at once calls back before scan() returns
            gameNativeScanning = true
            if (!deps.gameNativeDetection.scan { gameNativeScanning = false }) gameNativeScanning = false
        }
    }

    private fun quietForGameNativeScan(): Boolean =
        lumenInFront && runningGameId == null && dialog == null && launchingGame == null && !deps.launchCover.covering() &&
            !deps.gamePause.paused.value

    /** GameNative runs a game of its own (its Wine processes), as far as a privileged look can tell. */
    private suspend fun gameNativeBusy(): Boolean {
        val pkg = dev.odinportal.lumen.core.library.Integrations.GAMENATIVE_PACKAGE
        val state = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.runState(pkg) } ?: return false
        return state.hasChildProcess
    }

    /** Settings > Game sources > GameNative: reads its library again now. */
    fun rescanGameNative() {
        sounds.play(UiSound.CONFIRM)
        if (gameNativeScanning) return
        if (!deps.gameNativeDetection.canScan()) {
            showNotice("GameNative", "Needs accessibility service")
            return
        }
        deps.scope.launch {
            if (runningGameId != null || gameNativeBusy()) {
                showNotice("GameNative", "Close the game first")
                return@launch
            }
            gameNativeScanning = true
            val started = deps.gameNativeDetection.scan { found ->
                gameNativeScanning = false
                if (found == null) {
                    showNotice("GameNative", "Library didn't open")
                } else {
                    showNotice("GameNative", if (found == 1) "1 game installed" else "$found games installed", NoticeKind.DONE)
                }
            }
            if (!started) {
                gameNativeScanning = false
                showNotice("GameNative", "Didn't open")
            }
        }
    }

    /**
     * Rescans every source and recovers art whose files are gone; a signed-in Steam account also fetches its owned games
     * when the list is old (unless Settings > Users and Accounts > Update games automatically is off).
     */
    fun refreshLibrary() {
        if (deps.uiSettings.value.steamAutoSync) deps.steam.syncOwnedGames(force = false)
        if (refreshJob?.isActive == true) return
        refreshJob = deps.scope.launch {
            try {
                deps.library.refresh()
                deps.metadata.recoverMissingArt()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Library refresh failed", "")
            }
        }
    }

    /** [sound] null: the caller played its own (a switch in Game options plays Selene's Key). */
    fun setFavourite(game: GameEntry, favourite: Boolean, sound: UiSound? = UiSound.CONFIRM) {
        sound?.let(sounds::play)
        runLibraryAction("Couldn't update ${game.title}") { deps.libraryActions.setFavourite(game.id, favourite) }
    }

    /**
     * Game options > Show on home: a game left off the home stays in the library, Search and collections. It goes with its
     * other copies (one tile in All), and comes back with them.
     */
    fun setShownOnHome(game: GameEntry, shown: Boolean) {
        val current = deps.preferences.offHomeGames.value
        val copies = GameCopies.copiesOf(game, deps.library.games.value).mapTo(HashSet()) { it.id }
        deps.preferences.setOffHomeGames(
            when {
                shown -> current.filterNot { it in copies }
                current.any { it in copies } -> current
                else -> current + game.id
            },
        )
    }

    fun setHidden(game: GameEntry, hidden: Boolean, sound: UiSound? = UiSound.CONFIRM) {
        sound?.let(sounds::play)
        runLibraryAction("Couldn't update ${game.title}") { deps.libraryActions.setHidden(game.id, hidden) }
    }

    /** The player's own name for [game] (Game options > Rename); a blank [name] gives the found name back. */
    fun renameGame(game: GameEntry, name: String) {
        runLibraryAction("Couldn't rename ${game.title}") { deps.libraryActions.setCustomTitle(game.id, name) }
    }

    /** Takes [game] out of the library (Game options > Remove from library); Settings > Hidden games and apps puts it back. */
    fun removeFromLibrary(game: GameEntry) {
        runLibraryAction("Couldn't remove ${game.title}") { deps.libraryActions.setRemoved(game.id, true) }
    }

    /** Puts a removed game back in the library (Settings > Hidden games and apps). */
    fun restoreToLibrary(game: GameEntry) {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't restore ${game.title}") { deps.libraryActions.setRemoved(game.id, false) }
    }

    /**
     * Lumen's library folder in one action ([dev.odinportal.lumen.core.library.LibraryFolders]): with it already granted,
     * sources without a folder get theirs at once; otherwise the picker opens on the suggested folder (`Documents/Lumen`,
     * made ready), so Use this folder and Allow are all it takes.
     */
    fun setUpLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val reused = try {
                deps.libraryActions.useLibraryFolder()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (reused != null) {
                deps.libraryActions.libraryFolder.value?.let(::libraryFolderReady)
                refreshLibrary()
            } else {
                pickLibraryFolderAt(deps.libraryActions.suggestedLibraryFolder())
            }
        }
    }

    /** Settings' Library folder row: always the picker, on the current library folder or the suggested one. */
    fun pickLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val current = deps.libraryActions.libraryFolder.value
            pickLibraryFolderAt(current?.let(::pickerStart) ?: deps.libraryActions.suggestedLibraryFolder())
        }
    }

    private fun pickLibraryFolderAt(initialUri: String?) {
        pickFolder(initialUri, sound = false, successSound = false) { treeUri ->
            deps.libraryActions.setLibraryFolder(treeUri)
            libraryFolderReady(treeUri)
        }
    }

    private fun libraryFolderReady(libraryFolder: String) {
        showNotice(treeFolderLabel(libraryFolder), "Library folder ready", NoticeKind.DONE)
    }

    fun clearLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearLibraryFolder() }
    }

    /** GameNative's Frontend Sync folder by hand; the picker opens on the current one, else the library folder. */
    fun pickGameNativeFolder() {
        pickSourceFolder(deps.libraryActions.gameNativeFolder.value) { treeUri -> deps.libraryActions.setGameNativeSyncFolder(treeUri) }
    }

    fun pickDroidDeckFolder() {
        pickSourceFolder(deps.libraryActions.droidDeckFolder.value) { treeUri -> deps.libraryActions.setDroidDeckFolder(treeUri) }
    }

    /** The emulator for every ROM of the system [systemId]; null: the first installed. The library follows. */
    /** Settings > Games > Custom emulators: [emulator] added to its system. Rescans, so each ROM's emulator follows. */
    fun addCustomEmulator(emulator: dev.odinportal.lumen.core.library.CustomEmulator) {
        runLibraryAction("Couldn't add the emulator") {
            deps.libraryActions.setEmulatorChoices(deps.libraryActions.emulatorChoices.value.withCustom(emulator))
        }
    }

    fun removeCustomEmulator(emulator: dev.odinportal.lumen.core.library.CustomEmulator) {
        runLibraryAction("Couldn't remove the emulator") {
            deps.libraryActions.setEmulatorChoices(deps.libraryActions.emulatorChoices.value.withoutCustom(emulator))
        }
    }

    fun setSystemEmulator(systemId: String, packageName: String?) {
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setSystemEmulator(systemId, packageName) }
    }

    /** Settings > Reset: every system back to its first installed emulator (each game's own choice stays). */
    fun clearSystemEmulators() {
        val choices = deps.libraryActions.emulatorChoices.value
        if (choices.systems.isEmpty()) return
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setEmulatorChoices(choices.copy(systems = emptyMap())) }
    }

    /** The copy of [game] in the runner Play with chose for it (any of its copies' choice); null when none is there. */
    fun runnerCopy(game: GameEntry): GameEntry? {
        val copies = GameCopies.copiesOf(game, deps.library.games.value)
        val runners = deps.libraryActions.emulatorChoices.value.runners
        val chosen = copies.firstNotNullOfOrNull { runners[it.id] } ?: return null
        return copies.firstOrNull { dev.odinportal.lumen.core.library.PcRunners.runnerOf(it) == chosen }
    }

    /** Game options > Play with: [game] plays in the runner [packageName]; null: Play asks where again. */
    fun setGameRunner(game: GameEntry, packageName: String?) {
        val ids = GameCopies.copiesOf(game, deps.library.games.value).map { it.id }
        runLibraryAction("Couldn't change the runner") {
            deps.libraryActions.setEmulatorChoices(ids.fold(deps.libraryActions.emulatorChoices.value) { choices, id -> choices.withRunner(id, null) }.withRunner(game.id, packageName))
        }
    }

    /** [game]'s own emulator (Game options > Play with); null: its system's default. The library follows. */
    fun setGameEmulator(game: GameEntry, packageName: String?) {
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setGameEmulator(game.id, packageName) }
    }

    /** Game options > Play with… > Use for all: [game]'s emulator becomes its system's default, and the game follows it. */
    fun useGameEmulatorForSystem(game: GameEntry, packageName: String) {
        val system = game.launchExtras[dev.odinportal.lumen.core.library.Emulation.EXTRA_SYSTEM] ?: return
        runLibraryAction("Couldn't change the emulator") {
            deps.libraryActions.setEmulatorChoices(deps.libraryActions.emulatorChoices.value.withSystemFromGame(game.id, system, packageName))
        }
    }

    /**
     * Settings > Import from ES-DE: the picker opens on ES-DE's folder; its favourites and hidden games are added to the
     * ROMs Lumen has (matched by system and file name). Nothing is taken away, and play history is never touched.
     */
    fun importFromEsDe() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val initial = runCatching { deps.libraryActions.suggestedEsDeFolder() }.getOrNull()
            pickFolder(initial, refresh = false, sound = false, successSound = false) { treeUri ->
                val result = deps.libraryActions.importEsDe(treeUri)
                val notice = esDeImportNotice(result)
                showNotice(notice.title, notice.body, if (notice.error) NoticeKind.ALERT else NoticeKind.DONE)
            }
        }
    }

    /** The ROMs folder: a folder per system (nes, snes, psx...), ES-DE's layout; the picker opens on an ES-DE folder found. */
    fun pickRomsFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val initial = deps.libraryActions.romsFolder.value?.let(::pickerStart)
                ?: deps.libraryActions.suggestedRomsFolder()
                ?: deps.libraryActions.libraryFolder.value?.let(::pickerStart)
            pickFolder(initial, sound = false) { treeUri -> deps.libraryActions.setRomsFolder(treeUri) }
        }
    }

    /** Another folder read for ROMs beside the ROMs folder (Game sources > ROMs > Add another folder). */
    fun addRomsFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val initial = deps.libraryActions.romsFolder.value?.let(::pickerStart)
            pickFolder(initial, sound = false) { treeUri -> deps.libraryActions.addRomsFolder(treeUri) }
        }
    }

    fun removeRomsFolder(treeUri: String) {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't remove the folder") { deps.libraryActions.removeRomsFolder(treeUri) }
    }

    /**
     * The picker opens on the source's folder, else the library folder, else the one Lumen suggests (`Documents/Lumen`,
     * holding a folder per source app): Reddit, 2026-12-08, players lost between DroidDeck's folder and Lumen's.
     */
    private fun pickSourceFolder(current: String?, store: suspend (String) -> Unit) {
        val stored = (current ?: deps.libraryActions.libraryFolder.value)?.let(::pickerStart)
        if (stored != null) {
            pickFolder(stored, store = store)
            return
        }
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val suggested = runCatching { deps.libraryActions.suggestedLibraryFolder() }.getOrNull()
            pickFolder(suggested, sound = false, store = store)
        }
    }

    /** Where the picker opens to show a stored folder; null for one it can't name. */
    private fun pickerStart(location: String): String? =
        runCatching { SafLocation.pickerStart(location.toUri()).toString() }.getOrNull()

    fun clearRomsFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearRomsFolder() }
    }

    fun clearDroidDeckFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearDroidDeckFolder() }
    }

    fun clearGameNativeFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearGameNativeSyncFolder() }
    }

    /** Game options > Artwork: [kind] of [game] from a picture the player picks on the device. */
    fun chooseGameArt(game: GameEntry, kind: dev.odinportal.lumen.core.metadata.ArtKind) {
        sounds.play(UiSound.CONFIRM)
        val opened = deps.picturePicker.pickPicture { uri ->
            deps.scope.launch {
                if (deps.metadata.setUserArt(game.id, kind, uri)) {
                    showNotice(game.title, "${kind.label} set", NoticeKind.DONE, art = tileArtOf(game))
                } else {
                    showNotice(game.title, "Couldn't use the picture", NoticeKind.INFO, art = tileArtOf(game))
                }
            }
        }
        if (!opened) showNotice("No picture picker", "")
    }

    /** Game options > Artwork > Next ... from SteamGridDB: the next of its pictures for [kind], kept as the player's. */
    fun nextProviderArt(game: GameEntry, kind: dev.odinportal.lumen.core.metadata.ArtKind) {
        showNotice(game.title, "Getting ${kind.label.lowercase()}", NoticeKind.INFO, art = tileArtOf(game))
        deps.scope.launch {
            if (deps.metadata.nextProviderArt(game.id, kind)) {
                showNotice(game.title, "${kind.label} set", NoticeKind.DONE, art = tileArtOf(game))
            } else {
                showNotice(game.title, "No ${kind.label.lowercase()} found", NoticeKind.INFO, art = tileArtOf(game))
            }
        }
    }

    /** Game options > Artwork > Choose ... from SteamGridDB: [choice] kept as the player's [kind], as Next art keeps one. */
    fun useProviderArt(game: GameEntry, kind: dev.odinportal.lumen.core.metadata.ArtKind, choice: dev.odinportal.lumen.core.metadata.ArtChoice) {
        showNotice(game.title, "Getting ${kind.label.lowercase()}", NoticeKind.INFO, art = tileArtOf(game))
        deps.scope.launch {
            if (deps.metadata.useProviderArt(game.id, kind, choice)) {
                showNotice(game.title, "${kind.label} set", NoticeKind.DONE, art = tileArtOf(game))
            } else {
                showNotice(game.title, "Couldn't use the picture", NoticeKind.INFO, art = tileArtOf(game))
            }
        }
    }

    /** Game options > Artwork > Use automatic art. */
    fun useAutomaticArt(game: GameEntry) {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch { deps.metadata.clearUserArt(game.id) }
    }

    /** Selene's "Your wallpapers" folder: its pictures join the background picker. */
    /** Settings > Look > Choose a picture: one picture as the background now, kept among the player's own wallpapers. */
    fun chooseWallpaperPicture() {
        sounds.play(UiSound.CONFIRM)
        val opened = deps.picturePicker.pickPicture { uri ->
            deps.scope.launch {
                val kept = deps.ownWallpapers.addPicture(uri)
                if (kept == null) {
                    showNotice("Couldn't use the picture", "")
                } else {
                    updateSettings { it.copy(wallpaper = kept) }
                    showNotice("Wallpaper set", "", NoticeKind.DONE)
                }
            }
        }
        if (!opened) showNotice("No picture picker", "")
    }

    fun pickWallpapersFolder() {
        pickFolder(refresh = false) { treeUri -> deps.ownWallpapers.setFolder(treeUri) }
    }

    /** No own wallpapers any more; a background that was one of them goes back to the theme's own. */
    fun clearWallpapersFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") {
            deps.ownWallpapers.clearFolder()
        }
    }

    /**
     * Selene's wallpaper shuffle (`Profiles.ShuffleWallpaper`): once per start for each person, another of their own
     * wallpapers when "Shuffle my wallpapers" is on and [current] is one of them; null keeps [current].
     */
    private suspend fun shuffledWallpaper(profileId: String?, current: String?): String? {
        if (current == null || !SeleneWallpapers.isOwn(current)) return null
        if (!deps.uiSettingsRepository.settings.first().shuffleWallpapers) return null
        if (!WallpaperShuffle.shuffled.add(profileId.orEmpty())) return null
        return SeleneWallpapers.shuffled(current, deps.ownWallpapers.pictures())
    }

    private fun pickFolder(
        initialUri: String? = null,
        refresh: Boolean = true,
        sound: Boolean = true,
        successSound: Boolean = true,
        store: suspend (String) -> Unit,
    ) {
        if (sound) sounds.play(UiSound.CONFIRM)
        val opened = deps.folderPicker.pickFolder(initialUri) { treeUri ->
            runLibraryAction("Couldn't use that folder") {
                store(treeUri)
                if (successSound) sounds.play(UiSound.SUCCESS)
                if (refresh) refreshLibrary()
            }
        }
        if (!opened) showNotice("No folder picker", "")
    }

    private fun runLibraryAction(failureTitle: String, action: suspend () -> Unit) {
        deps.scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(failureTitle, "")
            }
        }
    }

    /**
     * Saves the SteamGridDB key, or removes it with null, then reports success to [onResult]. After a save every game
     * still without art is fetched again.
     */
    fun setSteamGridDbKey(key: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.artworkKeys.setSteamGridDbKey(key)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (key == null) "Couldn't remove the key" else "Couldn't save the key", "")
                onResult(false)
                return@launch
            }
            if (key != null) {
                val metadata = deps.metadata.all.value
                val missingArt = deps.library.games.value.filter { metadata[it.id].missesArt() }.map { it.id }
                deps.metadata.requestIngest(missingArt, force = true)
                sounds.play(UiSound.SUCCESS)
            } else {
                sounds.play(UiSound.CONFIRM)
            }
            onResult(true)
        }
    }

    /**
     * Saves the player's own Steam Web API key, or removes it with null, then reports success to [onResult]. The owned
     * games are fetched again with it, and the achievements hub reads every game again when next opened.
     */
    fun setSteamWebApiKey(key: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.steam.setWebApiKey(key)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (key == null) "Couldn't remove the key" else "Couldn't save the key", "")
                onResult(false)
                return@launch
            }
            achievementsHub.forget()
            sounds.play(if (key != null) UiSound.SUCCESS else UiSound.CONFIRM)
            onResult(true)
        }
    }

    /**
     * Saves the artwork server address, or removes it with null, then reports success to [onResult]. After a save every
     * game still without art is fetched again, as after saving a key.
     */
    fun setArtServer(url: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.artworkKeys.setArtServer(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (url == null) "Couldn't turn off art server" else "Couldn't save the address", "")
                onResult(false)
                return@launch
            }
            if (url != null) {
                val metadata = deps.metadata.all.value
                val missingArt = deps.library.games.value.filter { metadata[it.id].missesArt() }.map { it.id }
                deps.metadata.requestIngest(missingArt, force = true)
                sounds.play(UiSound.SUCCESS)
            } else {
                sounds.play(UiSound.CONFIRM)
            }
            onResult(true)
        }
    }

    /** A game the key can add art to: no metadata yet, or no cover, background or logo (SteamGridDB fills those gaps). */
    private fun GameMetadata?.missesArt(): Boolean =
        this == null || coverUri == null || heroUri == null || logoUri == null

    fun updateSettings(transform: (UiSettings) -> UiSettings) {
        deps.scope.launch { deps.uiSettingsRepository.update(transform) }
    }

    fun openSystemScreen(open: () -> Boolean) {
        sounds.play(UiSound.CONFIRM)
        if (!open()) showNotice("Android settings", "Not available")
    }

    fun openApp(packageName: String, label: String) {
        sounds.play(UiSound.CONFIRM)
        if (!deps.systemActions.openApp(packageName)) showNotice(label, "Couldn't open", packageName = packageName)
    }

    fun openAppInfo(packageName: String, label: String) {
        sounds.play(UiSound.CONFIRM)
        if (!deps.systemActions.openAppInfo(packageName)) showNotice(label, "App info not available", packageName = packageName)
    }

    fun hideAppFromApps(packageName: String, label: String) {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            try {
                val id = deps.libraryActions.addAppAsGame(packageName)
                if (id == null) {
                    showNotice(label, "Can't be opened", packageName = packageName)
                    return@launch
                }
                deps.libraryActions.setHidden(id, true)
                deps.preferences.pinnedApps.value.let { pinned ->
                    if (id in pinned) deps.preferences.setPinnedApps(pinned - id)
                }
                showNotice(label, "Hidden", NoticeKind.DONE, packageName = packageName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't hide $label", "")
            }
        }
    }

    companion object {
        /** Games kept suspended in the background at once (Xbox-style Quick Resume); the oldest beyond this is released. */
        const val MAX_SUSPENDED = 2

        /** After asking Shizuku to allow Lumen, Lumen looks this often, this many times, to turn its service on. */
        private const val SHIZUKU_ALLOW_LOOK_MILLIS = 1_500L
        private const val SHIZUKU_ALLOW_LOOKS = 20

        /** Selene holds the session card 8 s. */
        const val SESSION_CARD_MILLIS = 8_000L

        /** Selene's closing screen: up at least this long, then it fades once the game is gone. */
        private const val CLOSING_MIN_MILLIS = 900L
        private const val CLOSING_SETTLE_MILLIS = 650L

        /** The game's last activity event can land a moment after Lumen is back: looked at again after this. */
        private const val RUNNING_RECHECK_MILLIS = 1_500L

        /** While Lumen is in front with a game marked running, a privileged backend looks at it this often. */
        private const val RUNNING_LOOK_EVERY_MILLIS = 5_000L

        /** A privileged look slower than this tells nothing (Shizuku still connecting, a busy system). */
        private const val PRIVILEGED_LOOK_MILLIS = 1_500L

        /** How long Switch to waits for Lumen to come forward before it goes ahead anyway. */
        private const val PANEL_SWITCH_FRONT_WAIT_MILLIS = 3_000L

        /** Lumen settles in front this long before GameNative's list is read for the first time. */
        private const val GAMENATIVE_SCAN_DELAY_MILLIS = 2_500L

        /** A hosted game's window changed: looked at once the runner has settled. */
        private const val WINDOW_LOOK_MILLIS = 1_500L

        /** A hosted game's runner seen without the game's processes this long is back on its library. */
        private const val HOSTED_IDLE_CONFIRM_MILLIS = 3_000L

        private const val TAG = "LumenExit"

        /**
         * Lumen back by itself over a launch the loading screen still hid: an end confirmed within this (GameNative's
         * task can outlive its finish by a moment, and the next look is 1.5 s on) is a launch that closed before it started.
         */
        private const val BEFORE_SHOWN_CONFIRM_MILLIS = 10_000L

        /** The launcher stamps a session a moment before Lumen notes the launch: a failed try's session starts this early. */
        private const val LAUNCH_CLOCK_SLACK_MILLIS = 2_000L
        private const val LIBRARY_WAIT_MILLIS = 5_000L

        /** How long a notice stays (the PS5's are brief); a problem a little longer. Scaled by Settings > Notifications. */
        const val NOTICE_MILLIS = 4_000L

        /** The shortest a notice stays up, whatever the setting or a withdrawal. */
        const val NOTICE_MIN_MILLIS = 3_500L
        const val NOTICE_ALERT_MILLIS = 5_000L

        /** After a notice leaves, before the next comes in: its slide out (260 ms) and a beat. */
        const val NOTICE_GAP_MILLIS = 400L

        /** Notices waiting behind the one up; older ones are dropped past this. */
        const val NOTICE_QUEUE_MAX = 3
        private const val UPDATE_CHECK_NOTICE = "update-check"
        private const val RIGHT_STICK_DEAD_ZONE = 0.2f

        /** Selene's ProgressToast: a card stays up at least 3 s, and 1.1 s once its task is done. */
        const val DOWNLOAD_CARD_MIN_SHOWN_MILLIS = 3_000L
        const val DOWNLOAD_CARD_AFTER_DONE_MILLIS = 1_100L
        const val DOWNLOAD_CARD_TITLE = "Game media"
        private const val PROVIDER_CARD_AFTER_DONE_MILLIS = 6_000L
        // GameNative's last progress before it goes back to "Connected" (it shows whole percents, throttled)
        private const val DOWNLOAD_DONE_PERCENT = 95

        const val GAME_ART_ABOUT = "Covers, backgrounds, logos and screenshots · a few MB per game"

        fun trailersAbout(cache: TrailerCacheSize): String =
            if (cache == TrailerCacheSize.OFF) "Streamed while you browse · nothing kept" else "Streamed while you browse · cached up to ${cache.label()}"
    }
}

fun TrailerCacheSize.label(): String = when (this) {
    TrailerCacheSize.OFF -> "Off"
    TrailerCacheSize.MB_150 -> "150 MB"
    TrailerCacheSize.MB_300 -> "300 MB"
    TrailerCacheSize.GB_1 -> "1 GB"
}

/** Storage in Selene's words: "1.2 GB", "340 MB", "4.5 MB". */
fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        mb >= 1024 -> String.format(Locale.US, "%.1f GB", mb / 1024)
        mb >= 10 -> "${mb.toLong()} MB"
        mb >= 0.1 -> String.format(Locale.US, "%.1f MB", mb)
        else -> "0 MB"
    }
}

/** The session card's game ([gameId]) and how long this session was. */
data class SessionCard(val id: Long, val gameId: String, val playedMillis: Long)

/** The people whose wallpaper was shuffled since Lumen started (the process, not each screen rebuild). */
private object WallpaperShuffle {
    val shuffled: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
}
