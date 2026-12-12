package dev.odinportal.lumen.home

import android.app.Application
import android.os.Build
import android.os.SystemClock
import android.util.Log
import dev.odinportal.lumen.core.capability.AndroidCapabilityProbe
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.launch.AndroidGameLauncher
import dev.odinportal.lumen.core.library.AndroidLibraryRepository
import dev.odinportal.lumen.core.metadata.AndroidKeystoreCipher
import dev.odinportal.lumen.core.metadata.DataStoreSealedStorage
import dev.odinportal.lumen.core.metadata.SteamMetadataRepository
import dev.odinportal.lumen.core.recovery.CrashGuard
import dev.odinportal.lumen.core.steam.FileOwnedGamesCache
import dev.odinportal.lumen.core.steam.SteamAccountManager
import dev.odinportal.lumen.core.steam.SteamClient
import dev.odinportal.lumen.core.steam.SteamTokenStore
import dev.odinportal.lumen.core.steam.UrlConnectionSteamHttp
import java.io.File
import dev.odinportal.lumen.core.music.GameSongStore
import dev.odinportal.lumen.core.session.RoomSessionTracker
import dev.odinportal.lumen.home.media.AndroidCaptureStore
import dev.odinportal.lumen.home.launch.AndroidDeviceControls
import dev.odinportal.lumen.home.launch.AndroidPauseAudio
import dev.odinportal.lumen.home.launch.GamePause
import dev.odinportal.lumen.home.launch.AndroidDiscordPresencePlatform
import dev.odinportal.lumen.home.launch.DiscordPresenceController
import dev.odinportal.lumen.home.launch.SecureDiscordTokenStore
import dev.odinportal.lumen.home.launch.PrefsFrozenPackages
import dev.odinportal.lumen.home.shell.SharedPrefsProfileStore
import dev.odinportal.lumen.home.update.AndroidUpdateInstaller
import dev.odinportal.lumen.home.update.GitHubReleaseSource
import dev.odinportal.lumen.home.update.UpdateCheck
import dev.odinportal.lumen.core.metadata.UrlConnectionHttp
import dev.odinportal.lumen.core.store.StoreCatalog
import dev.odinportal.lumen.core.news.NewsCatalog
import dev.odinportal.lumen.core.news.NewsGame
import dev.odinportal.lumen.core.store.StoreOwned
import dev.odinportal.lumen.core.store.storeKey
import dev.odinportal.lumen.home.screens.steamAppIdOf
import dev.odinportal.lumen.home.media.YouTubeSongPlayer
import dev.odinportal.lumen.home.media.YouTubeSongSource
import dev.odinportal.lumen.core.settings.DataStoreUiSettingsRepository
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.TrailerCacheSize
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.launch.OverlayGameCloser
import dev.odinportal.lumen.home.launch.OverlayLaunchCover
import coil3.SingletonImageLoader
import dev.odinportal.lumen.home.media.ExoTrailerPlayer
import dev.odinportal.lumen.home.media.RoutingTrailerPlayer
import dev.odinportal.lumen.home.media.TrailerCache
import dev.odinportal.lumen.home.media.TrailerPlayerFactory
import dev.odinportal.lumen.home.media.YouTubeTrailerPlayer
import dev.odinportal.lumen.home.shell.IdleController
import dev.odinportal.lumen.home.sound.SoundPoolPlayer
import dev.odinportal.lumen.home.shell.ShellDependencies
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedGateways
import dev.odinportal.lumen.privileged.PrivilegedState
import dev.odinportal.lumen.core.library.PackageChangeMonitor
import dev.odinportal.lumen.core.session.UsageAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import org.json.JSONException
import java.io.IOException
import dev.odinportal.lumen.core.steam.SteamAccountState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Manual DI (ADR-0007): one graph per process, lazy singletons. Creating the graph opens nothing;
 * the database, Shizuku binding and DataStore are created on first use.
 */
class AppGraph(private val app: Application) {
    val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val mainScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var discordArtworkJob: Job? = null

    val crashGuard: CrashGuard by lazy { CrashGuard(app) }
    val database: LumenDatabase by lazy { LumenDatabase.create(app) }
    val libraryRepository: AndroidLibraryRepository by lazy {
        AndroidLibraryRepository(
            app, database, backgroundScope,
            ownedSteamGames = { steamAccount.ownedGames() },
            gameNativeInstalls = { gameNativeInstalls.evidence() },
            familySteamGames = { steamAccount.familyGamesNow() },
            serverGames = { local -> romm.discover(local) },
        ).also { repo ->
            repo.pcHostSync = { pcHosts.syncLocked() }
            // a game's verdict changed (a download finished, its page was seen): the GameNative tab shows it
            backgroundScope.launch { gameNativeInstalls.changes.drop(1).collect { repo.refreshGameNative() } }
        }
    }

    /** The player's RomM server (Game sources), its games in the Emulators tab. */
    val romm: dev.odinportal.lumen.core.romm.RomMLibrary by lazy {
        dev.odinportal.lumen.core.romm.RomMLibrary(app, dev.odinportal.lumen.core.romm.RomMStore(AndroidKeystoreCipher(), DataStoreSealedStorage(app)))
    }

    /** Which owned Steam games GameNative has installed, as Lumen worked out itself (device state: no backup). */
    val gameNativeInstalls: dev.odinportal.lumen.core.library.GameNativeInstallStore by lazy {
        dev.odinportal.lumen.core.library.GameNativeInstallStore(java.io.File(app.noBackupFilesDir, "gamenative_installs.txt"))
    }

    val gameNativeDetector: dev.odinportal.lumen.home.launch.GameNativeDetector by lazy {
        dev.odinportal.lumen.home.launch.GameNativeDetector(
            app,
            gameNativeInstalls,
            games = { libraryRepository.games.value + libraryRepository.hiddenGames.value },
            scope = backgroundScope,
            familyGames = { steamAccount.familyGamesNow().map { dev.odinportal.lumen.home.launch.GnCandidate(it.appId, it.name) } },
        )
    }

    /** PC streaming: the Sunshine or Apollo host's games, its login encrypted with the other sign-ins. */
    val pcHosts: dev.odinportal.lumen.core.pchost.PcHostManager by lazy {
        dev.odinportal.lumen.core.pchost.PcHostManager(
            store = dev.odinportal.lumen.core.pchost.PcHostStore(AndroidKeystoreCipher(), DataStoreSealedStorage(app)),
            http = dev.odinportal.lumen.core.pchost.LanHostHttp(),
            library = libraryRepository,
            installedSteamGames = { steamAccount.installedGamesOn(it) },
            scope = backgroundScope,
            discovery = dev.odinportal.lumen.core.pchost.NsdHostDiscovery(app),
        ).also { hosts ->
            // signed in to Steam and its games in: an empty PC gets them without another press (user, 2026-12-06)
            backgroundScope.launch {
                steamAccount.state
                    .map { (it as? SteamAccountState.SignedIn)?.let { s -> s.steamId to (s.gameCount != null) } }
                    .distinctUntilChanged()
                    .collect { if (it?.second == true) hosts.onSteamGamesReady() }
            }
        }
    }
    /** The device's shared Steam account, and a profile's own one when it signed in for itself (#22). */
    val steamAccount: dev.odinportal.lumen.core.steam.ProfileSteamAccounts by lazy {
        val client = SteamClient(UrlConnectionSteamHttp(SteamMetadataRepository.userAgent(app)))
        fun account(storage: dev.odinportal.lumen.core.metadata.SealedStorage, gamesFile: String) = SteamAccountManager(
            client = client,
            tokens = SteamTokenStore(AndroidKeystoreCipher(SteamTokenStore.KEY_ALIAS), storage),
            cache = FileOwnedGamesCache(File(app.noBackupFilesDir, gamesFile)),
            scope = backgroundScope,
            deviceName = "Lumen (${Build.MODEL})",
            onLibraryChanged = { libraryRepository.requestRefresh() },
            keys = dev.odinportal.lumen.core.metadata.CredentialStore(AndroidKeystoreCipher(), storage),
        )
        dev.odinportal.lumen.core.steam.ProfileSteamAccounts(
            shared = account(DataStoreSealedStorage(app), "steam_owned_games.json"),
            scope = backgroundScope,
            initialProfile = SharedPrefsProfileStore(app).read().activeId,
            onAccountChanged = { libraryRepository.requestRefresh() },
        ) { id ->
            account(dev.odinportal.lumen.core.metadata.PrefixedSealedStorage(DataStoreSealedStorage(app), "profile.$id."), "steam_owned_games_$id.json")
        }
    }
    /** RetroAchievements for ROMs: the key encrypted like the SteamGridDB key, ROM hashes and game lists cached on disk. */
    val retroAchievements: dev.odinportal.lumen.core.retro.RetroAchievementsManager by lazy {
        dev.odinportal.lumen.core.retro.RetroAchievementsManager(
            api = dev.odinportal.lumen.core.retro.RetroAchievementsApi(UrlConnectionHttp(SteamMetadataRepository.userAgent(app))),
            credentials = dev.odinportal.lumen.core.metadata.CredentialStore(AndroidKeystoreCipher(), DataStoreSealedStorage(app)),
            files = dev.odinportal.lumen.core.retro.SafRomFiles(app),
            hashes = dev.odinportal.lumen.core.retro.RaHashCache(File(app.noBackupFilesDir, "ra_hashes.json")),
            lists = dev.odinportal.lumen.core.retro.RaGameListCache(File(app.cacheDir, "retroachievements")),
            scope = backgroundScope,
        )
    }
    val sessionTracker: RoomSessionTracker by lazy { RoomSessionTracker(database, UsageAccess.create(app)) }
    /** The display Lumen is on (the Thor has two): where games open and whether the launch cover can show. */
    val lumenDisplay = dev.odinportal.lumen.home.display.LumenDisplay()
    val gameLauncher: AndroidGameLauncher by lazy { AndroidGameLauncher(app, sessionTracker, launchDisplayId = lumenDisplay::gameDisplayId) }
    val uiSettingsRepository: DataStoreUiSettingsRepository by lazy { DataStoreUiSettingsRepository(app) }
    val uiSettings: StateFlow<UiSettings> by lazy {
        uiSettingsRepository.settings.stateIn(mainScope, SharingStarted.Eagerly, UiSettings())
    }
    val discordPresence: DiscordPresenceController by lazy {
        DiscordPresenceController(
            AndroidDiscordPresencePlatform(),
            BuildConfig.DISCORD_APPLICATION_ID,
            mainScope,
            SecureDiscordTokenStore(
                dev.odinportal.lumen.core.metadata.CredentialStore(
                    AndroidKeystoreCipher(),
                    DataStoreSealedStorage(app),
                ),
            ),
        )
    }
    val privilegedGateway: PrivilegedGateway by lazy { PrivilegedGateways.select(app) }
    /** The game's art on a second screen (the AYN Thor's lower panel). */
    val secondScreen: dev.odinportal.lumen.home.display.SecondScreen by lazy {
        dev.odinportal.lumen.home.display.SecondScreen(app, lumenDisplay, uiSettings, mainScope)
    }

    /** Double-Home pause (D-1). Each time the privileged backend connects, games an earlier run left frozen are unfrozen. */
    /** Lumen does the device's accidental-Home protection while its game is in front, so Home held opens Quick settings in one press. */
    val homeGuard: dev.odinportal.lumen.home.launch.HomeButtonGuard by lazy {
        dev.odinportal.lumen.home.launch.HomeButtonGuard(mainScope, privilegedGateway, dev.odinportal.lumen.home.launch.HomeButtonGuard.Prefs(app)).also { guard ->
            // a protection an earlier run left off goes back on, once root is there to do it
            mainScope.launch {
                privilegedGateway.state.first { it is PrivilegedState.Connected }
                guard.restore()
            }
        }
    }

    /** The sticks' lights fade at screen off and wait, then fade in, on wake (user, 2026-12-09). */
    val stickLightFade: dev.odinportal.lumen.home.launch.StickLightFade by lazy {
        val power = app.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        dev.odinportal.lumen.home.launch.StickLightFade(
            mainScope, privilegedGateway, uiSettings, dev.odinportal.lumen.home.launch.PrefsLightsParked(app),
            dev.odinportal.lumen.home.launch.SysfsLedWriter,
            readLights = dev.odinportal.lumen.home.launch.StickLightFade.androidLights(app),
            wakeLock = { ms -> power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "lumen:stick-lights").acquire(ms) },
        )
    }

    val gamePause: GamePause by lazy {
        GamePause(mainScope, privilegedGateway, PrefsFrozenPackages(app), AndroidPauseAudio(app)).also { pause ->
            pause.onPresenceChanged = ::updateDiscordGamePresence
            mainScope.launch {
                uiSettings.map { it.discordRichPresence }.distinctUntilChanged().collect { enabled ->
                    discordPresence.setEnabled(enabled)
                    if (enabled) updateDiscordGamePresence(pause.game)
                }
            }
            mainScope.launch {
                privilegedGateway.state.collect { if (it is PrivilegedState.Connected) pause.sweep() }
            }
            pause.onGameInFront = { packageName ->
                val at = System.currentTimeMillis()
                backgroundScope.launch {
                    if (packageName != null) sessionTracker.onGameInFront(packageName, at) else sessionTracker.onGameHidden(at)
                }
            }
        }
    }
    val packageChangeMonitor: PackageChangeMonitor by lazy { libraryRepository.createPackageChangeMonitor() }
    val capabilityProbe: AndroidCapabilityProbe by lazy { AndroidCapabilityProbe(app, privilegedGateway) }
    val shellPreferences: SharedPrefsShellPreferences by lazy { SharedPrefsShellPreferences(app) }
    val homeAlias: HomeAliasController by lazy { HomeAliasController(app) }
    val idleController: IdleController by lazy { IdleController(mainScope, SystemClock::uptimeMillis) }
    val folderPicker: ActivityFolderPicker = ActivityFolderPicker()
    val picturePicker: dev.odinportal.lumen.home.ActivityPicturePicker = dev.odinportal.lumen.home.ActivityPicturePicker()
    private val captureStoreLazy = lazy { AndroidCaptureStore(app) }
    val captureStore: AndroidCaptureStore by captureStoreLazy
    val backupFiles: ActivityBackupFiles by lazy { ActivityBackupFiles(app, mainScope) }
    val newsCatalog: NewsCatalog by lazy {
        NewsCatalog(
            scope = mainScope,
            http = UrlConnectionHttp(SteamMetadataRepository.userAgent(app)),
            folder = java.io.File(app.filesDir, "news"),
            games = {
                val meta = metadataRepository.all.value
                libraryRepository.games.value
                    .mapNotNull { game -> steamAppIdOf(game.id)?.let { game to it } }
                    .sortedWith(compareByDescending<Pair<dev.odinportal.lumen.core.library.GameEntry, Int>> { it.first.lastPlayedAtMillis ?: 0L }.thenByDescending { it.first.totalPlayMillis })
                    .distinctBy { it.second }
                    .map { (game, appId) -> NewsGame(appId, game.title, meta[game.id]?.heroUri ?: game.artwork.heroUri) }
            },
        )
    }
    /** GameNative's public compatibility list, on its own client: GitHub's raw host is allowed for this file only. */
    val gameNativeCompat: dev.odinportal.lumen.core.library.GameNativeCompatCatalog by lazy {
        dev.odinportal.lumen.core.library.GameNativeCompatCatalog(
            scope = mainScope,
            http = UrlConnectionHttp(SteamMetadataRepository.userAgent(app), extraHosts = { setOf(dev.odinportal.lumen.core.library.GameNativeCompatList.HOST) }),
            folder = java.io.File(app.filesDir, "gamenative-compat"),
        )
    }
    val storeCatalog: StoreCatalog by lazy {
        StoreCatalog(
            scope = mainScope,
            http = UrlConnectionHttp(SteamMetadataRepository.userAgent(app)),
            folder = java.io.File(app.filesDir, "store"),
            owned = {
                val games = libraryRepository.games.value
                StoreOwned(games.mapNotNull { steamAppIdOf(it.id)?.toString() }.toSet(), games.map { storeKey(it.title) }.toSet())
            },
        )
    }
    val libraryActions: AndroidLibraryActions by lazy {
        AndroidLibraryActions(libraryRepository, uiSettingsRepository, mainScope)
    }
    val avatarPictures: AndroidAvatarPictures by lazy { AndroidAvatarPictures(app, SteamMetadataRepository.userAgent(app)) }
    val ownWallpapers: AndroidOwnWallpapers by lazy { AndroidOwnWallpapers(app, uiSettingsRepository, mainScope) }
    val mediaDownloads: StateFlow<MediaDownloads?> by lazy {
        uiSettingsRepository.mediaDownloads.stateIn(mainScope, SharingStarted.Eagerly, null)
    }
    val metadataRepository: SteamMetadataRepository by lazy {
        SteamMetadataRepository(app, database, libraryRepository, backgroundScope, mediaDownloads, artServerDefault = BuildConfig.ART_SERVER_URL, gameInfoServer = BuildConfig.GAME_INFO_SERVER_URL)
    }
    val artworkKeys: SteamGridDbArtworkKeys by lazy { SteamGridDbArtworkKeys(metadataRepository, backgroundScope, BuildConfig.ART_SERVER_URL) }
    val soundPlayer: SoundPoolPlayer by lazy { SoundPoolPlayer(app) }
    private val trailerCache: TrailerCache by lazy { TrailerCache(app, TrailerCacheSize.MB_300.bytes) }
    val mediaStorage: AndroidMediaStorage by lazy {
        AndroidMediaStorage(mediaDownloads, uiSettingsRepository, metadataRepository, { SingletonImageLoader.get(app) }, trailerCache, backgroundScope)
    }
    private val trailerPlayers = TrailerPlayerFactory {
        RoutingTrailerPlayer(exoPlayer = { ExoTrailerPlayer(app, trailerCache) }, webView = { YouTubeTrailerPlayer(app) })
    }

    val shellDependencies: ShellDependencies by lazy {
        ShellDependencies(
            library = libraryRepository,
            libraryActions = libraryActions,
            metadata = metadataRepository,
            artworkKeys = artworkKeys,
            steam = steamAccount,
            mediaStorage = mediaStorage,
            folderPicker = folderPicker,
            picturePicker = picturePicker,
            launcher = gameLauncher,
            uiSettingsRepository = uiSettingsRepository,
            uiSettings = uiSettings,
            capabilityProbe = capabilityProbe,
            privileged = privilegedGateway,
            preferences = shellPreferences,
            homeAlias = homeAlias,
            systemActions = AndroidSystemActions(app),
            sourceApps = AndroidSourceApps(app),
            sounds = soundPlayer,
            trailerPlayers = trailerPlayers,
            idle = idleController,
            scope = mainScope,
            versionName = BuildConfig.VERSION_NAME,
            clock = SystemClock::uptimeMillis,
            launchCover = OverlayLaunchCover(app, uiSettings, privilegedGateway, gameOnMainDisplay = lumenDisplay::gameOnMainDisplay) { shellPreferences.swapConfirmBack.value },
            processes = AndroidGameProcesses(app, privilegedGateway),
            sessionTracker = sessionTracker,
            activity = { gameIdFor -> sessionTracker.activity(java.time.LocalDate.now(), java.time.ZoneId.systemDefault(), gameIdFor) },
            closer = OverlayGameCloser(app, uiSettings),
            gamePause = gamePause,
            discordPresence = discordPresence,
            frontSignals = gamePause,
            songs = YouTubeSongSource(GameSongStore(java.io.File(app.filesDir, "game_songs.json"))),
            songPlayers = { YouTubeSongPlayer(app) },
            ambientPlayers = { dev.odinportal.lumen.home.media.MediaPlayerAmbientPlayer(app) },
            captureStore = captureStore,
            sessions = { now -> sessionTracker.sessions(now) },
            playHistory = sessionTracker,
            store = storeCatalog,
            deviceControls = AndroidDeviceControls(app),
            news = newsCatalog,
            gameNativeCompat = gameNativeCompat,
            achievementsSeen = dev.odinportal.lumen.home.screens.AchievementSeenStore(java.io.File(app.filesDir, "achievements_seen.json")),
            backupFiles = backupFiles,
            profileStore = SharedPrefsProfileStore(app),
            collectionStore = dev.odinportal.lumen.home.shell.SharedPrefsCollectionStore(app),
            platformStore = dev.odinportal.lumen.home.shell.SharedPrefsCollectionStore(app, "lumen_platforms"),
            romm = object : dev.odinportal.lumen.home.shell.RomMPort {
                override val state = romm.state
                override suspend fun connect(address: String, username: String, secret: String): String? =
                    romm.connect(address, username, secret).also { if (it == null) libraryRepository.refresh() }
                override suspend fun disconnect() {
                    romm.disconnect()
                    libraryRepository.refresh()
                }
                override suspend fun download(game: dev.odinportal.lumen.core.library.GameEntry): String? {
                    val extras = game.launchExtras
                    val id = extras[dev.odinportal.lumen.core.romm.RomMApi.EXTRA_ROM_ID]?.toIntOrNull() ?: return "This game isn't on your RomM server."
                    return romm.download(
                        id,
                        extras[dev.odinportal.lumen.core.romm.RomMApi.EXTRA_FILE].orEmpty(),
                        extras[dev.odinportal.lumen.core.romm.RomMApi.EXTRA_SIZE]?.toLongOrNull() ?: 0L,
                        extras[dev.odinportal.lumen.core.library.Emulation.EXTRA_SYSTEM].orEmpty(),
                        game.title,
                        uiSettingsRepository.currentAppPreferences().romsTreeUri,
                    )
                }
            },
            parentalPin = dev.odinportal.lumen.home.shell.SharedPrefsPinStore(app),
            updates = run {
                // developer switch (debug builds): files/lumen-dev-update-repo naming another repository shows its latest
                // release as an update, to see the Update screen and the download (Android then refuses the foreign app)
                val devRepo = if (BuildConfig.DEBUG) runCatching { java.io.File(app.filesDir, "lumen-dev-update-repo").readText().trim() }.getOrNull() else null
                UpdateCheck(
                    mainScope,
                    GitHubReleaseSource(SteamMetadataRepository.userAgent(app), devRepo ?: GitHubReleaseSource.PUBLIC_REPO),
                    if (devRepo != null) "0.0.0" else BuildConfig.VERSION_NAME,
                    java.io.File(app.filesDir, "update-check.txt"),
                )
            },
            updateInstaller = AndroidUpdateInstaller(app, SteamMetadataRepository.userAgent(app)),
            ownWallpapers = ownWallpapers,
            avatars = avatarPictures,
            gameDownloads = dev.odinportal.lumen.home.launch.ProviderDownloadListener.ports(app),
            gameNativeDetection = gameNativeDetector,
            retro = retroAchievements,
            problemReport = dev.odinportal.lumen.home.report.AndroidProblemReportSource(app, crashGuard),
            pcHosts = pcHosts,
            secondDisplay = secondScreen.available,
        )
    }

    /**
     * The system's memory pressure (LumenApp.onTrimMemory): Lumen's own caches let go of what isn't on screen once Lumen is
     * hidden, so a game in front gets the memory. Coil's image cache handles its own (LumenImages).
     */
    fun onTrimMemory(level: Int) {
        if (captureStoreLazy.isInitialized()) captureStore.onTrimMemory(level)
    }

    private fun updateDiscordGamePresence(game: GamePause.Game?) {
        discordArtworkJob?.cancel()
        discordArtworkJob = null
        discordPresence.updateGame(game?.title)
        val gameId = game?.gameId ?: return
        if (!uiSettings.value.discordRichPresence) return
        discordArtworkJob = backgroundScope.launch {
            val artworkUrl = try {
                metadataRepository.discordArtworkUrl(gameId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w("LumenDiscord", "Game artwork lookup failed", e)
                null
            } catch (e: JSONException) {
                Log.w("LumenDiscord", "Game artwork lookup returned invalid metadata", e)
                null
            }
            if (artworkUrl == null) {
                Log.w("LumenDiscord", "No public artwork URL was available for Rich Presence")
            } else {
                Log.d("LumenDiscord", "Public artwork URL resolved for Rich Presence")
            }
            mainScope.launch {
                if (gamePause.game == game) discordPresence.updateGame(game.title, artworkUrl)
            }
        }
    }
}
