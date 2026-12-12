package dev.odinportal.lumen.home.screens

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import dev.odinportal.lumen.home.ui.rememberTextEntry
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.metadata.IngestPolicy
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.shell.mediaCount
import dev.odinportal.lumen.core.settings.ButtonGuide
import dev.odinportal.lumen.core.settings.TextSize
import dev.odinportal.lumen.core.settings.TrailerCacheSize
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.settings.UiSize
import dev.odinportal.lumen.core.steam.SteamAccountManager
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.steam.SteamPlayerErrors
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.home.display.RefreshPolicy
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.BatterySaver
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import dev.odinportal.lumen.home.shell.SpotlightOrder
import dev.odinportal.lumen.home.shell.CollectionOrder
import dev.odinportal.lumen.home.shell.formatBytes
import dev.odinportal.lumen.home.shell.label
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.SelenePalettes
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsPaneGroup
import dev.odinportal.lumen.home.ui.SettingsPanes
import dev.odinportal.lumen.home.ui.isFocusable
import dev.odinportal.lumen.home.ui.ChoicePickerState

private fun UiSize.label(): String = when (this) {
    UiSize.COMPACT -> "Compact"
    UiSize.DEFAULT -> "Default"
    UiSize.LARGE -> "Large"
}

private fun TextSize.label(): String = "${(multiplier * 100).toInt()}%"

private fun HomeMode.label(): String = label

private fun RefreshPolicy.label(): String = when (this) {
    RefreshPolicy.DYNAMIC -> "Dynamic"
    RefreshPolicy.ALWAYS_HIGH -> "Always 120 Hz"
    RefreshPolicy.ALWAYS_LOW -> "Always 60 Hz"
}

object SettingsKeys {
    const val GAME_SOURCES = "game_sources"
    const val CLOCK_24_HOUR = "clock_24_hour"
    const val TOP_BAR_CLOCK = "top_bar_clock"
    const val TOP_BAR_BATTERY = "top_bar_battery"
    const val SOURCE_LOGOS = "source_logos"
    const val STICK_LIGHT_FADE = "stick_light_fade"
    const val STICK_LIGHT_DELAY = "stick_light_delay"
    const val PARALLAX = "parallax"
    const val PARALLAX_STRENGTH = "parallax_strength"
    const val HINTS_AUTO_HIDE = "button_guide"
    const val HIGH_CONTRAST = "high_contrast"
    const val HIDDEN_GAMES = "hidden_games"
    const val INTERFACE_SOUNDS = "interface_sounds"
    const val SOUND_VOLUME = "sound_volume"
    const val TRAILER_SOUND = "trailer_sound"
    const val BACKGROUND_MUSIC = "background_music"
    const val STEAMGRIDDB_KEY = "steamgriddb_key"
    const val STEAMGRIDDB_REMOVE = "steamgriddb_remove"
    const val ART_SERVER = "art_server"
    const val SYSTEM_STATUS = "system_status"
    const val STEAM_ACCOUNT = "steam_account"
    const val STEAM_FAMILY = "steam_family"
    const val STEAM_SIGN_OUT = "steam_sign_out"
    const val STEAM_PROFILE_ACCOUNT = "steam_profile_account"
    const val STEAM_WEB_API_KEY = "steam_web_api_key"
    const val STEAM_WEB_API_KEY_REMOVE = "steam_web_api_key_remove"
    const val RA_ACCOUNT = "retroachievements_account"
    const val RA_SIGN_OUT = "retroachievements_sign_out"
    const val DISCORD_ACCOUNT = "discord_account"
    const val DISCORD_PRESENCE = "discord_presence"
    const val DISCORD_SIGN_OUT = "discord_sign_out"
    const val RESET = "reset_settings"
    const val START_UP_SOUND = "start_up_sound"
    const val WHO_AT_START = "who_at_start"
    const val HOME_START_TAB = "home_start_tab"
    const val HOME_START_FILTER = "home_start_filter"
    const val START_UP_ANIMATION = "start_up_animation"
    const val COLLECTION_ORDER = "collection_order"
    const val COLLECTIONS = "collections"
    const val PLATFORMS = "platforms"
    const val STORE_START_TAB = "store_start_tab"
    const val IMPORT_ES_DE = "import_es_de"
    const val REPORT_PROBLEM = "report_problem"
    const val STEAM_AUTO_SYNC = "steam_auto_sync"
    const val STORE_HIDE_OWNED = "store_hide_owned"
    const val HIDE_NOT_INSTALLED = "hide_not_installed"
    const val SECOND_SCREEN = "second_screen"
    const val TAB_ORDER = "tab_order"
    const val CUSTOM_EMULATORS = "custom_emulators"
    const val STORE_ART_BACKGROUND = "store_art_background"
    const val PROFILES = "profiles"
    const val PROFILE_EDIT = "profile_edit"
    fun emulator(systemId: String) = "emulator:$systemId"
}

/** A system's emulator row's first option: the first installed one plays it. */
internal const val EMULATOR_AUTOMATIC = "Automatic"

/**
 * Settings > Games > Emulators: a choice for each system with more than one emulator installed ([installed], packages
 * by system id, best first): Automatic, then each installed one. [select] gets the system and the package (null: Automatic).
 */
internal fun emulatorItems(
    installed: Map<String, List<String>>,
    systemChoices: Map<String, String>,
    select: (String, String?) -> Unit,
): List<SettingsItem.Choice> = Emulation.systems.filterNot { it.id == "ps3" }.mapNotNull { system ->
    val packages = installed[system.id].orEmpty()
    if (packages.size < 2) return@mapNotNull null
    SettingsItem.Choice(
        key = SettingsKeys.emulator(system.id),
        label = system.name,
        options = listOf(EMULATOR_AUTOMATIC) + packages.map { Emulation.emulatorLabel(it, packages) },
        // a choice that's no longer installed shows (and plays) as Automatic
        selected = packages.indexOf(systemChoices[system.id]) + 1,
        onSelect = { i -> select(system.id, packages.getOrNull(i - 1)) },
    )
}

private const val SOUND_VOLUME_STEP = 10
private const val MUSIC_VOLUME_STEP = 25

/** A volume slider's stops, 0 to 100 % [step] apart: "Off", then the percentages. */
internal fun volumeOptions(step: Int): List<String> = (0..100 step step).map { if (it == 0) "Off" else "$it%" }

/** The stop nearest [percent]. */
internal fun volumeIndex(percent: Int, step: Int): Int = ((percent.coerceIn(0, 100) + step / 2) / step)

const val STEAM_ABOUT = "Shows your Steam games, and your Steam Family's installed ones, in the GameNative tab."

/** The Steam account row's explanation: what the sign-in gives, or the state and last error of the owned-games list. */
fun steamAccountAbout(state: SteamAccountState): String? = when (state) {
    SteamAccountState.Loading -> null
    is SteamAccountState.SignedOut -> state.reason ?: STEAM_ABOUT
    is SteamAccountState.SignedIn -> when {
        state.signInAgain -> SteamPlayerErrors.SIGN_IN_AGAIN
        state.syncing -> "Loading your games…"
        state.syncError != null -> "${state.syncError} A tries again."
        state.signInByMillis != null -> SteamPlayerErrors.signInBy(state.signInByMillis!!)
        state.gameCount == null -> null
        else -> "${state.gameCount} games. A reloads them."
    }
}

/**
 * The signed-in profile's name when it can sign in to its own Steam account (#22): several profiles, not a kids' one, and
 * on the shared account now. Null hides the row.
 */
internal fun steamProfileName(book: dev.odinportal.lumen.home.shell.ProfileBook, kids: Boolean, steam: SteamAccountState.SignedIn?): String? =
    book.active?.name?.takeIf { book.profiles.size > 1 && !kids && steam != null && !steam.ownProfile }

const val STEAM_PROFILE_SIGN_OUT_ABOUT = "This profile goes back to the account the others use."

/** What the Steam Family row says: why its games couldn't be fetched, else where they show (only once installed). */
internal fun steamFamilyAbout(state: SteamAccountState.SignedIn): String = state.familyError ?: STEAM_FAMILY_ABOUT

/** The Steam Family row shows with a sign-in once the family shares games or they couldn't be fetched. */
internal fun showsSteamFamily(state: SteamAccountState.SignedIn?): Boolean =
    state != null && (state.familyGames != null || state.familyError != null)

const val STEAM_FAMILY_ABOUT = "Shared games show once they're installed in GameNative or DroidDeck."

/**
 * Readable name of a folder's URI: `…/tree/primary%3AGameNative%2FSync` becomes `GameNative/Sync`, and a folder inside a
 * tree (`…/tree/primary%3ALumen/document/primary%3ALumen%2Fgamenative`) `Lumen/gamenative`.
 */
fun treeFolderLabel(treeUri: String): String {
    val segments = Uri.parse(treeUri).pathSegments
    val treeIndex = segments.indexOf("tree")
    val documentIndex = segments.indexOf("document")
    val documentId = (if (documentIndex >= 0) segments.getOrNull(documentIndex + 1) else null)
        ?: if (treeIndex >= 0) segments.getOrNull(treeIndex + 1) else null
    if (documentId.isNullOrBlank()) return treeUri
    val volume = documentId.substringBefore(':', missingDelimiterValue = "")
    val path = documentId.substringAfter(':').trim('/')
    return when {
        path.isNotEmpty() -> path
        volume == "primary" -> "Internal storage"
        volume.isNotEmpty() -> volume
        else -> documentId
    }
}

object DownloadSettingsKeys {
    const val STATUS = "media_status"
    const val MEDIA = "media_downloads"
    const val PAUSE = "media_pause"
    const val GAME_ART = "media_game_art"
    const val TRAILERS = "media_trailers"
    const val INSTALLED_ONLY = "media_installed_only"
    const val TRAILER_CACHE = "media_trailer_cache"
    const val CLEAR = "media_clear"
}

/**
 * Settings > Downloads: while downloads are on, how far the background pass is (Downloading / Paused · 12 of 40, or Up
 * to date); Selene's "Download game media" row (the consent prompt when off, "Stop downloads?" when on); Pause / Resume
 * (the queue holds, consent and switches stay); a switch per kind of media, the trailer cache's size, and clearing what
 * was downloaded. Empty until the choices are read.
 */
@Composable
private fun downloadItems(controller: ShellController, downloads: MediaDownloads?, usedBytes: Long?): List<SettingsItem> {
    val current = downloads ?: return emptyList()
    val colors = Lumen.colors
    val status = mediaDownloadStatus(controller.mediaIngest, current)
    return listOfNotNull(
        status?.let {
            SettingsItem.Action(
                key = DownloadSettingsKeys.STATUS,
                label = "Status",
                onActivate = null,
                trailingText = it,
                trailingColor = colors.ink70,
                progress = mediaDownloadProgress(controller.mediaIngest, current),
            )
        },
        SettingsItem.Action(
            key = DownloadSettingsKeys.MEDIA,
            label = "Download game media",
            onActivate = { if (current.allowed) controller.askStopMediaDownloads() else controller.askMediaDownloads(unasked = false) },
            trailingText = if (current.allowed) "On" else "Off",
            trailingColor = if (current.allowed) colors.success else colors.ink60,
        ),
        SettingsItem.Action(
            key = DownloadSettingsKeys.PAUSE,
            label = if (current.paused) "Resume downloads" else "Pause downloads",
            onActivate = { controller.updateDownloads { it.copy(paused = !current.paused) } },
            chevron = false,
        ).takeIf { current.allowed },
        SettingsItem.Toggle(
            key = DownloadSettingsKeys.GAME_ART,
            label = "Game art",
            about = "Covers, backgrounds, logos and screenshots: a few MB per game.",
            checked = current.gameArt,
            onToggle = { on -> controller.updateDownloads { it.copy(gameArt = on) } },
        ),
        SettingsItem.Toggle(
            key = DownloadSettingsKeys.TRAILERS,
            label = "Trailers",
            checked = current.trailers,
            onToggle = { on -> controller.updateDownloads { it.copy(trailers = on) } },
        ),
        SettingsItem.Toggle(
            key = DownloadSettingsKeys.INSTALLED_ONLY,
            label = "Installed games only",
            about = "Art and trailers download only for games you have installed.",
            checked = current.installedOnly,
            onToggle = { on -> controller.updateDownloads { it.copy(installedOnly = on) } },
        ),
        SettingsItem.Choice(
            key = DownloadSettingsKeys.TRAILER_CACHE,
            label = "Trailer cache",
            about = "Keeps watched trailers so they start faster.",
            options = TrailerCacheSize.entries.map { it.label() },
            selected = current.trailerCache.ordinal,
            onSelect = { i -> controller.updateDownloads { it.copy(trailerCache = TrailerCacheSize.entries[i]) } },
        ),
        SettingsItem.Action(
            key = DownloadSettingsKeys.CLEAR,
            label = "Clear downloaded media",
            about = "Game details stay.",
            onActivate = { controller.askClearMedia(usedBytes) },
            trailingText = usedBytes?.let(::formatBytes) ?: "…",
            trailingColor = colors.ink70,
            chevron = false,
        ),
    )
}

/**
 * Settings > Downloads' status: how far the background pass is ("Downloading · 12 of 40", "Paused · 12 of 40"),
 * "Offline" while it waits for the network, else "Up to date". Null while downloads are off.
 */
internal fun mediaDownloadStatus(state: IngestState, downloads: MediaDownloads): String? {
    if (!downloads.allowed) return null
    return when {
        downloads.paused -> listOfNotNull("Paused", (state as? IngestState.Paused)?.takeIf { it.total > 0 }?.let { mediaCount(it.done, it.total) })
            .joinToString(" · ")
        state is IngestState.Running -> "Downloading · ${mediaCount(state.done, state.total)}"
        state is IngestState.Paused && state.reason == IngestPolicy.PAUSE_OFFLINE -> "Offline"
        else -> "Up to date"
    }
}

/** How far the background pass is while it runs or is held (0 to 1), for the Status row's bar; null when there is no pass. */
internal fun mediaDownloadProgress(state: IngestState, downloads: MediaDownloads): Float? {
    if (!downloads.allowed) return null
    val (done, total) = when (state) {
        is IngestState.Running -> state.done to state.total
        is IngestState.Paused -> if (downloads.paused) state.done to state.total else return null
        IngestState.Idle -> return null
    }
    return if (total > 0) done.toFloat() / total else null
}

/** Runs [action] every time the activity resumes (e.g. after returning from Android settings). */
@Composable
fun OnResume(action: () -> Unit) {
    val current = rememberUpdatedState(action)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) current.value()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
fun SettingsScreen(controller: ShellController, entry: BackStackEntry) {
    // a kids' profile gets only the way out
    if (controller.profiles.activeKids != null) {
        KidsLockedSettings(controller, entry)
        return
    }
    val deps = controller.deps
    val settings by deps.uiSettings.collectAsStateWithLifecycle()
    val discordController = deps.discordPresence
    val discordState = discordController?.state?.collectAsStateWithLifecycle()?.value
        ?: dev.odinportal.lumen.home.launch.DiscordAccountState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val swap by deps.preferences.swapConfirmBack.collectAsStateWithLifecycle()
    val folder by deps.libraryActions.gameNativeFolder.collectAsStateWithLifecycle()
    val hiddenGames by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val removedGames by deps.libraryActions.removedGames.collectAsStateWithLifecycle()
    val droidDeckFolder by deps.libraryActions.droidDeckFolder.collectAsStateWithLifecycle()
    val libraryFolder by deps.libraryActions.libraryFolder.collectAsStateWithLifecycle()
    val interfaceSounds by deps.preferences.interfaceSounds.collectAsStateWithLifecycle()
    val soundVolume by deps.preferences.soundVolume.collectAsStateWithLifecycle()
    val trailerSound by deps.preferences.trailerSound.collectAsStateWithLifecycle()
    val storeTrailers by deps.preferences.storeTrailers.collectAsStateWithLifecycle()
    val storeStartTab by deps.preferences.storeStartTab.collectAsStateWithLifecycle()
    val gameSongs by deps.preferences.gameSongs.collectAsStateWithLifecycle()
    val songsWithoutTrailers by deps.preferences.songsWithoutTrailers.collectAsStateWithLifecycle()
    val musicVolume by deps.preferences.musicVolume.collectAsStateWithLifecycle()
    val backgroundMusic by deps.preferences.backgroundMusic.collectAsStateWithLifecycle()
    val spotlightOrder by deps.preferences.spotlightOrder.collectAsStateWithLifecycle()
    val collectionOrder by deps.preferences.collectionOrder.collectAsStateWithLifecycle()
    val tabOrder by deps.preferences.tabOrder.collectAsStateWithLifecycle()
    val collections by controller.collections.all.collectAsStateWithLifecycle()
    val platforms by controller.platforms.all.collectAsStateWithLifecycle()
    val batterySaver by deps.preferences.batterySaver.collectAsStateWithLifecycle()
    val refreshPolicy by deps.preferences.refreshPolicy.collectAsStateWithLifecycle()
    val homeMode by deps.preferences.homeMode.collectAsStateWithLifecycle()
    val homeStartTab by deps.preferences.homeStartTab.collectAsStateWithLifecycle()
    val homeStartFilter by deps.preferences.homeStartFilter.collectAsStateWithLifecycle()
    val startUpAnimation by deps.preferences.startUpAnimation.collectAsStateWithLifecycle()
    val loadingScreen by deps.preferences.loadingScreen.collectAsStateWithLifecycle()
    val steamGridDbKey by deps.artworkKeys.steamGridDbKey.collectAsStateWithLifecycle()
    val artServer by deps.artworkKeys.artServer.collectAsStateWithLifecycle()
    val shizukuState by deps.privileged.state.collectAsStateWithLifecycle()
    val steamAccount by deps.steam.state.collectAsStateWithLifecycle()
    val steamWebApiKey by deps.steam.webApiKey.collectAsStateWithLifecycle()
    val raAccount by deps.retro.state.collectAsStateWithLifecycle()
    var homeAliasEnabled by remember { mutableStateOf(deps.homeAlias.isHome()) }
    var launchCoverOn by remember { mutableStateOf(deps.launchCover.isTurnedOn()) }
    var downloadAlertsOn by remember { mutableStateOf(deps.gameDownloads.hasAccess()) }
    OnResume {
        downloadAlertsOn = deps.gameDownloads.hasAccess()
        homeAliasEnabled = deps.homeAlias.isHome()
        launchCoverOn = deps.launchCover.isTurnedOn()
    }
    // Lumen turned the service on itself (Shizuku) while the screen is up
    val serviceChecks by controller.loadingScreenChecks.collectAsStateWithLifecycle()
    LaunchedEffect(serviceChecks) { launchCoverOn = deps.launchCover.isTurnedOn() }
    val downloads by deps.mediaStorage.downloads.collectAsStateWithLifecycle()
    OnResume { controller.refreshMediaBytes() }
    val focus = rememberScreenFocus(entry)

    val romsFolder by deps.libraryActions.romsFolder.collectAsStateWithLifecycle()
    val extraRomsFolders by deps.libraryActions.extraRomsFolders.collectAsStateWithLifecycle()
    val libraryGames by deps.library.games.collectAsStateWithLifecycle()
    var installedSources by remember { mutableStateOf(deps.sourceApps.installedSources()) }
    var sourceChecks by remember { mutableIntStateOf(0) }
    OnResume {
        installedSources = deps.sourceApps.installedSources()
        sourceChecks++
    }
    val storedFolders = StoredFolders(libraryFolder, folder, droidDeckFolder, romsFolder, extraRomsFolders)
    val lastRefresh by deps.libraryActions.lastRefresh.collectAsStateWithLifecycle()
    val signedInToSteam = steamAccount is SteamAccountState.SignedIn
    val sourcesStatus = remember(installedSources, storedFolders, libraryGames, hiddenGames, sourceChecks, signedInToSteam, lastRefresh) {
        gameSourcesStatus(
            installedSources, storedFolders, deps.libraryActions::hasAccess, libraryGames + hiddenGames, romsFound = null,
            steamSignedIn = signedInToSteam, droidDeckProblem = droidDeckFolderProblem(lastRefresh),
        )
    }
    val emulatorChoices by deps.libraryActions.emulatorChoices.collectAsStateWithLifecycle()
    val installedEmulators = remember(sourceChecks) { Emulation.systems.associate { it.id to deps.libraryActions.installedEmulators(it.id) } }
    val wallpapersFolder by deps.ownWallpapers.folder.collectAsStateWithLifecycle()
    val secondDisplay by deps.secondDisplay.collectAsStateWithLifecycle()
    val wallpapersLabel = wallpapersFolder?.let(::treeFolderLabel)
    val steamSignedIn = steamAccount as? SteamAccountState.SignedIn
    val openSteamSignIn = { controller.navigate(Destination.SteamSignIn) }
    val changed = changedSettings(
        settings, downloads, swap, interfaceSounds, soundVolume, trailerSound, storeTrailers.takeIf { deps.store != null },
        gameSongs, songsWithoutTrailers, musicVolume, spotlightOrder, batterySaver, refreshPolicy, homeMode,
        askAtStart = controller.profiles.book.askAtStart,
        backgroundMusic = backgroundMusic,
        systemEmulators = emulatorChoices.systems,
        collectionOrder = collectionOrder,
        storeStartTab = storeStartTab.takeIf { deps.store != null },
        homeStartTab = homeStartTab,
        homeStartFilter = homeStartFilter,
        startUpAnimation = startUpAnimation,
        loadingScreen = loadingScreen,
    )
    val items = listOfNotNull(
        SettingsItem.Choice(
            key = "ui_size",
            label = "UI size",
            options = UiSize.entries.map { it.label() },
            selected = settings.uiSize.ordinal,
            onSelect = { i -> controller.updateSettings { it.copy(uiSize = UiSize.entries[i]) } },
        ),
        SettingsItem.Choice(
            key = "text_size",
            label = "Text size",
            options = TextSize.entries.map { it.label() },
            selected = settings.textSize.ordinal,
            onSelect = { i -> controller.updateSettings { it.copy(textSize = TextSize.entries[i]) } },
            slider = true,
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.HIGH_CONTRAST,
            label = "High contrast",
            checked = settings.highContrast,
            onToggle = { on -> controller.updateSettings { it.copy(highContrast = on) } },
        ),
        SettingsItem.Action(
            key = "theme",
            label = "Theme",
            onActivate = { controller.navigate(Destination.ThemePicker()) },
            trailingText = SelenePalettes.byId(settings.themeId).name,
        ),
        SettingsItem.Action(
            key = "wallpaper_picture",
            label = "Choose a picture",
            about = "Your own picture as the background.",
            onActivate = controller::chooseWallpaperPicture,
        ),
        SettingsItem.Action(
            key = "wallpapers_folder",
            label = "Wallpapers folder",
            onActivate = controller::pickWallpapersFolder,
            trailingText = wallpapersLabel ?: "Not set",
            trailingColor = if (wallpapersLabel == null) Lumen.colors.ink60 else Lumen.colors.ink85,
        ),
        wallpapersLabel?.let { label ->
            SettingsItem.Action(
                key = "wallpapers_clear",
                label = "Clear",
                onActivate = controller::clearWallpapersFolder,
                chevron = false,
            )
        },
        SettingsItem.Toggle(
            key = "shuffle_wallpapers",
            label = "Shuffle my wallpapers",
            about = "Starts with a different one of your own wallpapers each time.",
            checked = settings.shuffleWallpapers,
            onToggle = { on -> controller.updateSettings { it.copy(shuffleWallpapers = on) } },
        ),
        SettingsItem.Toggle(
            key = "reduced_motion",
            label = "Reduce motion",
            about = "Also on when Android's Remove animations is on.",
            checked = settings.reducedMotion,
            onToggle = { on -> controller.updateSettings { it.copy(reducedMotion = on) } },
        ),
        SettingsItem.Toggle(
            key = "oled_black",
            label = "OLED black",
            about = "Pure black behind the menus instead of the wallpaper.",
            checked = settings.oledBlack,
            onToggle = { on -> controller.updateSettings { it.copy(oledBlack = on) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.TOP_BAR_CLOCK,
            label = "Clock",
            checked = settings.topBarClock,
            onToggle = { on -> controller.updateSettings { it.copy(topBarClock = on) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.TOP_BAR_BATTERY,
            label = "Battery",
            checked = settings.topBarBattery,
            onToggle = { on -> controller.updateSettings { it.copy(topBarBattery = on) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.STICK_LIGHT_FADE,
            label = "Fade stick lights",
            about = "Out when the screen turns off, in when it wakes. Needs root.",
            checked = settings.stickLightFade,
            onToggle = { on -> controller.updateSettings { it.copy(stickLightFade = on) } },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.STICK_LIGHT_DELAY,
            label = "Lights after wake",
            options = STICK_LIGHT_DELAYS.map { stickLightDelayLabel(it) },
            selected = STICK_LIGHT_DELAYS.indexOf(settings.stickLightWakeDelayMs).coerceAtLeast(0),
            onSelect = { i -> controller.updateSettings { it.copy(stickLightWakeDelayMs = STICK_LIGHT_DELAYS[i]) } },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.SOURCE_LOGOS,
            label = "Source logos",
            options = listOf("Always", "With the name", "Hidden"),
            selected = settings.sourceLogos.ordinal,
            onSelect = { i -> controller.updateSettings { it.copy(sourceLogos = dev.odinportal.lumen.core.settings.SourceLogos.entries[i]) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.CLOCK_24_HOUR,
            label = "24-hour clock",
            about = if (settings.clock24Hour == null) "As Android's setting." else null,
            checked = settings.clock24Hour ?: android.text.format.DateFormat.is24HourFormat(context),
            onToggle = { on -> controller.updateSettings { it.copy(clock24Hour = on) } },
        ),
        SettingsItem.Toggle(
            key = "battery_percent",
            label = "Battery percentage",
            checked = settings.batteryPercent,
            onToggle = { on -> controller.updateSettings { it.copy(batteryPercent = on) } },
        ),
        SettingsItem.Toggle(
            key = "play_trailers",
            label = "Play trailers",
            about = "Autoplay a game's trailer while it's focused, in every layout. Off keeps the art still.",
            checked = settings.playTrailers,
            onToggle = { on -> controller.updateSettings { it.copy(playTrailers = on) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.PARALLAX,
            label = "Parallax",
            about = "The background art shifts a little as you tilt the device.",
            checked = settings.parallax,
            onToggle = { on -> controller.updateSettings { it.copy(parallax = on) } },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.PARALLAX_STRENGTH,
            label = "Parallax strength",
            options = dev.odinportal.lumen.core.settings.ParallaxStrength.entries.map { it.name.lowercase().replaceFirstChar(Char::uppercase) },
            selected = settings.parallaxStrength.ordinal,
            onSelect = { i -> controller.updateSettings { it.copy(parallaxStrength = dev.odinportal.lumen.core.settings.ParallaxStrength.entries[i]) } },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.HINTS_AUTO_HIDE,
            label = "Button guide",
            options = listOf("Always on", "Hide after 2.5 seconds", "Off"),
            selected = ButtonGuide.entries.indexOf(settings.buttonGuide),
            onSelect = { i -> controller.updateSettings { it.copy(buttonGuide = ButtonGuide.entries[i]) } },
        ),
        SettingsItem.Choice(
            key = "battery_saver",
            label = "Battery saver",
            about = "Pauses trailers, songs, effects and downloads, and keeps 60 Hz. When low: ${BatterySaver.LOW_PERCENT}% or less, unplugged.",
            options = BatterySaver.entries.map { it.label },
            selected = batterySaver.ordinal,
            onSelect = { i -> deps.preferences.setBatterySaver(BatterySaver.entries[i]) },
        ),
        SettingsItem.Choice(
            key = "refresh_rate",
            label = "Refresh rate",
            about = "Dynamic drops to 60 Hz while Lumen is still; games aren't affected.",
            options = RefreshPolicy.entries.map { it.label() },
            selected = refreshPolicy.ordinal,
            onSelect = { i -> deps.preferences.setRefreshPolicy(RefreshPolicy.entries[i]) },
        ),
        // only on a handheld with a second screen (the AYN Thor) or with one plugged in
        SettingsItem.Toggle(
            key = SettingsKeys.SECOND_SCREEN,
            label = "Second screen",
            about = "Shows the selected game's art on the other screen.",
            checked = settings.secondScreen,
            onToggle = { on -> controller.updateSettings { it.copy(secondScreen = on) } },
        ).takeIf { secondDisplay },
        SettingsItem.Toggle(
            key = SettingsKeys.INTERFACE_SOUNDS,
            label = "Interface sounds",
            checked = interfaceSounds,
            onToggle = { on -> deps.preferences.setInterfaceSounds(on) },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.SOUND_VOLUME,
            label = "Sound volume",
            options = volumeOptions(SOUND_VOLUME_STEP),
            selected = volumeIndex(soundVolume, SOUND_VOLUME_STEP),
            onSelect = { i -> deps.preferences.setSoundVolume(i * SOUND_VOLUME_STEP) },
            slider = true,
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.START_UP_SOUND,
            label = "Start-up sound",
            checked = settings.startUpSound,
            onToggle = { on -> controller.updateSettings { it.copy(startUpSound = on) } },
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.BACKGROUND_MUSIC,
            label = "Background music",
            checked = backgroundMusic,
            onToggle = { on -> deps.preferences.setBackgroundMusic(on) },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.TRAILER_SOUND,
            label = "Trailer audio",
            about = "Game music is streamed from YouTube, never saved.",
            options = TrailerAudio.entries.map { it.label },
            selected = TrailerAudio.of(trailerSound, gameSongs).ordinal,
            onSelect = { i ->
                val audio = TrailerAudio.entries[i]
                deps.preferences.setTrailerSound(audio.trailerSound)
                deps.preferences.setGameSongs(audio.gameSongs)
            },
        ),
        SettingsItem.Toggle(
            key = "songs_without_trailers",
            label = "Game music without trailers",
            checked = songsWithoutTrailers,
            onToggle = { on -> deps.preferences.setSongsWithoutTrailers(on) },
        ),
        SettingsItem.Choice(
            key = "music_volume",
            label = "Music volume",
            options = volumeOptions(MUSIC_VOLUME_STEP),
            selected = volumeIndex(musicVolume, MUSIC_VOLUME_STEP),
            onSelect = { i -> deps.preferences.setMusicVolume(i * MUSIC_VOLUME_STEP) },
            slider = true,
        ),
        SettingsItem.Toggle(
            key = "swap_ab",
            label = "Swap A and B",
            about = "Leave off if Android already swaps them.",
            checked = swap,
            onToggle = { on -> deps.preferences.setSwapConfirmBack(on) },
        ),
        SettingsItem.Toggle(
            key = "launch_cover",
            label = "Loading screen over games",
            about = "Also B to cancel a launch, and Close game. Turns on by itself with Shizuku, otherwise in Accessibility.",
            checked = loadingScreen && launchCoverOn,
            onToggle = { on -> if (on) controller.turnOnLoadingScreen() else deps.preferences.setLoadingScreen(false) },
        ),
        SettingsItem.Choice(
            key = "home_view",
            label = "Layout",
            options = HomeMode.entries.map { it.label() },
            selected = homeMode.ordinal,
            onSelect = { i -> controller.setHomeMode(HomeMode.entries[i]) },
        ),
        SettingsItem.Choice(
            key = "spotlight_order",
            label = "Spotlight order",
            about = "Favourites stay first.",
            options = SpotlightOrder.entries.map { it.label },
            selected = spotlightOrder.ordinal,
            onSelect = { i -> deps.preferences.setSpotlightOrder(SpotlightOrder.entries[i]) },
        ),
        SettingsItem.Choice(
            key = SettingsKeys.COLLECTION_ORDER,
            label = "Sort by",
            about = "Library, Shelf and Art Book.",
            options = CollectionOrder.entries.map { it.label },
            selected = collectionOrder.ordinal,
            onSelect = { i -> deps.preferences.setCollectionOrder(CollectionOrder.entries[i]) },
        ),
        SettingsItem.Action(
            key = SettingsKeys.TAB_ORDER,
            label = "Tab order",
            onActivate = { controller.navigate(Destination.TabOrder) },
            trailingText = if (tabOrder.isEmpty()) null else "Custom",
            trailingColor = Lumen.colors.ink70,
        ),
        *startUpItems(
            homeStartTab, homeStartFilter, startUpAnimation,
            setTab = deps.preferences::setHomeStartTab,
            setFilter = deps.preferences::setHomeStartFilter,
            setAnimation = deps.preferences::setStartUpAnimation,
        ).toTypedArray(),
        *libraryItems(settings.library) { transform -> controller.updateSettings { it.copy(library = transform(it.library)) } }.toTypedArray(),
        *gridItems(settings.gameLibrary) { transform -> controller.updateSettings { it.copy(gameLibrary = transform(it.gameLibrary)) } }.toTypedArray(),
        *artBookItems(settings.artBook) { transform -> controller.updateSettings { it.copy(artBook = transform(it.artBook)) } }.toTypedArray(),
        *spotlightItems(
            settings.spotlight,
            cardAvailable = { card ->
                when (card) {
                    SpotlightCard.STORE -> deps.store != null
                    SpotlightCard.NEWS -> deps.news != null
                    else -> true
                }
            },
            change = { transform -> controller.updateSettings { it.copy(spotlight = transform(it.spotlight)) } },
        ).toTypedArray(),
        *notificationItems(
            settings.notifications,
            updates = deps.updates != null,
            change = { transform -> controller.updateSettings { it.copy(notifications = transform(it.notifications)) } },
        ).toTypedArray(),
        SettingsItem.Toggle(
            key = "use_as_home",
            label = "Use Lumen as home",
            about = "Off: Home opens the system launcher.",
            checked = homeAliasEnabled,
            onToggle = { on ->
                deps.homeAlias.setEnabled(on)
                homeAliasEnabled = deps.homeAlias.isHome()
                if (on) controller.openSystemScreen(deps.systemActions::openHomeSettings)
            },
        ),
        // Selene's "Who's playing?" (`login`): only where more than one person has a profile
        if (controller.profiles.book.profiles.size > 1) {
            SettingsItem.Toggle(
                key = SettingsKeys.WHO_AT_START,
                label = "Who's playing?",
                about = "Each time Lumen starts. Off: the last player signs in.",
                checked = controller.profiles.book.askAtStart,
                onToggle = { on -> controller.profiles.setAskAtStart(on) },
            )
        } else {
            null
        },
        if (deps.store != null) {
            SettingsItem.Toggle(
                key = "store_trailers",
                label = "Store trailers",
                checked = storeTrailers,
                onToggle = { on -> deps.preferences.setStoreTrailers(on) },
            )
        } else {
            null
        },
        if (deps.store != null) {
            SettingsItem.Choice(
                key = SettingsKeys.STORE_START_TAB,
                label = "Store opens on",
                options = STORE_TABS,
                selected = storeStartTab.coerceIn(0, STORE_TABS.lastIndex),
                onSelect = { i -> deps.preferences.setStoreStartTab(i) },
            )
        } else {
            null
        },
        if (deps.store != null) {
            SettingsItem.Toggle(
                key = SettingsKeys.STORE_HIDE_OWNED,
                label = "Hide games you own",
                about = "Leaves out games already in your library.",
                checked = settings.storeHideOwned,
                onToggle = { on -> controller.updateSettings { it.copy(storeHideOwned = on) } },
            )
        } else {
            null
        },
        if (deps.store != null) {
            SettingsItem.Toggle(
                key = SettingsKeys.STORE_ART_BACKGROUND,
                label = "Game art background",
                checked = settings.storeArtBackground,
                onToggle = { on -> controller.updateSettings { it.copy(storeArtBackground = on) } },
            )
        } else {
            null
        },
        if (deps.store != null) {
            SettingsItem.Action(
                key = "store_currency",
                label = "Store currency",
                onActivate = { controller.navigate(Destination.StoreCurrency) },
            )
        } else {
            null
        },
        SettingsItem.Action(
            key = SettingsKeys.STEAM_ACCOUNT,
            label = if (steamSignedIn != null) "Steam account" else "Sign in with Steam",
            about = steamAccountAbout(steamAccount),
            // a sign-in Steam no longer renews (or one running out) opens the QR code again
            onActivate = if (steamSignedIn != null && !steamSignedIn.signInAgain && steamSignedIn.signInByMillis == null) {
                controller::reloadSteamGames
            } else {
                openSteamSignIn
            },
            trailingText = when {
                steamSignedIn?.signInAgain == true -> "Sign in again"
                steamSignedIn != null -> steamSignedIn.displayName
                steamAccount is SteamAccountState.SignedOut -> "Not signed in"
                else -> null
            },
            trailingColor = when {
                steamSignedIn?.syncError != null || steamSignedIn?.signInAgain == true || steamSignedIn?.signInByMillis != null -> Lumen.colors.warning
                steamSignedIn != null -> Lumen.colors.ink
                else -> Lumen.colors.ink60
            },
            trailingCheck = steamSignedIn != null && steamSignedIn.syncError == null && !steamSignedIn.signInAgain && steamSignedIn.signInByMillis == null,
        ),
        // #22: with several profiles, the signed-in one can use its own account instead of the shared one
        steamProfileName(controller.profiles.book, controller.profiles.activeKids != null, steamSignedIn)?.let { name ->
            SettingsItem.Action(
                key = SettingsKeys.STEAM_PROFILE_ACCOUNT,
                label = "Steam account for $name",
                about = "Sign in to an account only $name uses. The other profiles keep this one.",
                onActivate = { controller.navigate(Destination.SteamProfileSignIn) },
            )
        },
        // GitHub #7: family games come only with the QR sign-in's token, and only once installed; the row says which
        if (steamSignedIn != null && showsSteamFamily(steamSignedIn)) {
            SettingsItem.Action(
                key = SettingsKeys.STEAM_FAMILY,
                label = "Steam Family",
                about = steamFamilyAbout(steamSignedIn),
                onActivate = if (steamSignedIn.familyError == SteamAccountManager.FAMILY_SIGN_IN_AGAIN) openSteamSignIn else controller::reloadSteamGames,
                trailingText = steamSignedIn.familyGames?.let(::gamesLabel) ?: "Not loaded",
                trailingColor = if (steamSignedIn.familyError != null) Lumen.colors.warning else Lumen.colors.ink,
            )
        } else {
            null
        },
        // the key reads the signed-in account's data, so it has a row only with a sign-in
        if (steamSignedIn != null) {
            SettingsItem.Action(
                key = SettingsKeys.STEAM_WEB_API_KEY,
                label = "Steam Web API key",
                about = STEAM_WEB_API_KEY_ABOUT,
                onActivate = { controller.navigate(Destination.SteamWebApiKey) },
                trailingText = when (steamWebApiKey) {
                    CredentialState.PRESENT -> "Set"
                    CredentialState.NEEDS_REENTRY -> "Enter again"
                    CredentialState.ABSENT -> "Not set"
                    null -> null
                },
                trailingColor = when (steamWebApiKey) {
                    CredentialState.PRESENT -> Lumen.colors.success
                    CredentialState.NEEDS_REENTRY -> Lumen.colors.warning
                    else -> Lumen.colors.ink60
                },
            )
        } else {
            null
        },
        if (steamSignedIn != null && steamWebApiKey != null && steamWebApiKey != CredentialState.ABSENT) {
            SettingsItem.Action(
                key = SettingsKeys.STEAM_WEB_API_KEY_REMOVE,
                label = "Remove Web API key",
                onActivate = { controller.setSteamWebApiKey(null) },
                chevron = false,
            )
        } else {
            null
        },
        if (steamSignedIn != null) {
            SettingsItem.Toggle(
                key = SettingsKeys.STEAM_AUTO_SYNC,
                label = "Update games automatically",
                about = "Off: reload them from Steam account.",
                checked = settings.steamAutoSync,
                onToggle = { on -> controller.updateSettings { it.copy(steamAutoSync = on) } },
            )
        } else {
            null
        },
        if (steamSignedIn != null) {
            SettingsItem.Action(
                key = SettingsKeys.STEAM_SIGN_OUT,
                label = "Sign out",
                about = if (steamSignedIn.ownProfile) STEAM_PROFILE_SIGN_OUT_ABOUT else "Steam games you haven't installed leave the library.",
                onActivate = controller::signOutOfSteam,
                chevron = false,
            )
        } else {
            null
        },
        SettingsItem.Action(
            key = SettingsKeys.RA_ACCOUNT,
            label = "RetroAchievements",
            about = (raAccount as? RaAccountState.SignedOut)?.reason ?: RETROACHIEVEMENTS_ABOUT,
            onActivate = { controller.navigate(Destination.RetroAchievementsSignIn) },
            trailingText = when (val ra = raAccount) {
                is RaAccountState.SignedIn -> ra.username
                is RaAccountState.SignedOut -> "Not set"
                RaAccountState.Loading -> null
            },
            trailingColor = if (raAccount is RaAccountState.SignedIn) Lumen.colors.ink else Lumen.colors.ink60,
            trailingCheck = raAccount is RaAccountState.SignedIn,
        ),
        if (raAccount is RaAccountState.SignedIn) {
            SettingsItem.Action(
                key = SettingsKeys.RA_SIGN_OUT,
                label = "Sign out of RetroAchievements",
                onActivate = controller::signOutOfRetroAchievements,
                chevron = false,
            )
        } else {
            null
        },
        if (discordController != null) {
            SettingsItem.Action(
                key = SettingsKeys.DISCORD_ACCOUNT,
                label = if (discordState.status == dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN) {
                    "Discord account"
                } else {
                    when (discordState.status) {
                        dev.odinportal.lumen.home.launch.DiscordLoginStatus.AUTHORIZING -> "Signing in to Discord"
                        dev.odinportal.lumen.home.launch.DiscordLoginStatus.CONNECTING -> "Connecting to Discord"
                        else -> "Sign in to Discord"
                    }
                },
                about = discordState.message ?: when (discordState.status) {
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN -> "Connected to Discord."
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.AUTHORIZING -> "Finish signing in in Discord or your browser."
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.CONNECTING -> "Connecting your Discord account."
                    else -> "Link your Discord account to share game activity."
                },
                onActivate = {
                    if (discordState.status != dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN) {
                        discordController.signIn()
                    }
                },
                trailingText = when (discordState.status) {
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN -> discordState.username ?: "Connected"
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.AUTHORIZING -> "Waiting"
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.CONNECTING -> "Connecting"
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.ERROR -> "Try again"
                    dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_OUT -> "Not connected"
                },
                trailingColor = if (discordState.status == dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN) Lumen.colors.ink else Lumen.colors.ink60,
                trailingCheck = discordState.status == dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN,
                chevron = discordState.status != dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN,
            )
        } else {
            null
        },
        if (discordController != null && discordState.status == dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN) {
            SettingsItem.Toggle(
                key = SettingsKeys.DISCORD_PRESENCE,
                label = "Share game activity",
                about = "Shows the game Lumen launched on your Discord profile. Discord must be installed.",
                checked = settings.discordRichPresence,
                onToggle = { enabled -> controller.updateSettings { it.copy(discordRichPresence = enabled) } },
            )
        } else {
            null
        },
        if (discordController != null && discordState.status == dev.odinportal.lumen.home.launch.DiscordLoginStatus.SIGNED_IN) {
            SettingsItem.Action(
                key = SettingsKeys.DISCORD_SIGN_OUT,
                label = "Sign out of Discord",
                onActivate = discordController::signOut,
                chevron = false,
            )
        } else {
            null
        },
        SettingsItem.Action(
            key = SettingsKeys.PROFILES,
            label = "Profiles",
            onActivate = { controller.navigate(Destination.Who()) },
            trailingText = controller.profiles.book.profiles.size.let { if (it == 1) "1 player" else "$it players" },
            trailingColor = Lumen.colors.ink70,
        ),
        controller.profiles.active?.let { active ->
            SettingsItem.Action(
                key = SettingsKeys.PROFILE_EDIT,
                label = "Your profile",
                onActivate = { controller.navigate(Destination.ProfileEdit(active.id)) },
                trailingText = active.name,
                trailingColor = Lumen.colors.ink85,
            )
        },
        SettingsItem.Action(
            key = SettingsKeys.GAME_SOURCES,
            label = "Game sources",
            onActivate = { controller.navigate(Destination.GameSources) },
            trailingText = sourcesStatus.summary,
            trailingColor = if (sourcesStatus.needsAttention) Lumen.colors.accentInk else Lumen.colors.ink85,
            trailingCheck = !sourcesStatus.needsAttention && sourcesStatus.summary != GameSourcesStatus.SET_UP,
        ),
        SettingsItem.Action(
            key = "gamenative_downloads",
            label = "GameNative download alerts",
            about = "Lumen reads only GameNative's notifications.",
            onActivate = { controller.openSystemScreen(deps.gameDownloads::openAccessSettings) },
            trailingText = if (downloadAlertsOn) "On" else "Off",
            trailingColor = if (downloadAlertsOn) Lumen.colors.ink85 else Lumen.colors.ink60,
        ),
        SettingsItem.Toggle(
            key = SettingsKeys.HIDE_NOT_INSTALLED,
            label = "Hide games not installed",
            about = "Owned Steam games not on this device leave the home. They stay in Search.",
            checked = settings.hideNotInstalled,
            onToggle = { on -> controller.updateSettings { it.copy(hideNotInstalled = on) } },
        ),
        SettingsItem.Action(
            key = SettingsKeys.HIDDEN_GAMES,
            label = "Hidden games and apps",
            onActivate = { controller.navigate(Destination.HiddenGames) },
            // the removed games are put back from the same screen
            trailingText = (hiddenGames.size + removedGames.size).let { if (it == 0) "None" else it.toString() },
            trailingColor = Lumen.colors.ink70,
        ),
        SettingsItem.Action(
            key = SettingsKeys.IMPORT_ES_DE,
            label = "Import from ES-DE",
            about = "Adds its favourites and hidden games to your ROMs.",
            onActivate = controller::importFromEsDe,
        ),
        SettingsItem.Action(
            key = SettingsKeys.CUSTOM_EMULATORS,
            label = "Custom emulators",
            onActivate = { controller.navigate(Destination.CustomEmulators) },
            trailingText = if (emulatorChoices.custom.isEmpty()) "None" else emulatorChoices.custom.size.toString(),
            trailingColor = Lumen.colors.ink70,
        ),
        *emulatorItems(installedEmulators, emulatorChoices.systems, controller::setSystemEmulator).toTypedArray(),
        SettingsItem.Action(
            key = SettingsKeys.COLLECTIONS,
            label = "Collections",
            onActivate = { controller.navigate(Destination.Collections) },
            trailingText = if (collections.isEmpty()) "None" else collections.size.toString(),
            trailingColor = Lumen.colors.ink70,
        ),
        SettingsItem.Action(
            key = SettingsKeys.PLATFORMS,
            label = "Platforms",
            onActivate = { controller.navigate(Destination.Platforms) },
            trailingText = if (platforms.isEmpty()) "None" else platforms.size.toString(),
            trailingColor = Lumen.colors.ink70,
        ),
        SettingsItem.Action(
            key = SettingsKeys.STEAMGRIDDB_KEY,
            label = if (steamGridDbKey == CredentialState.PRESENT) "SteamGridDB key" else "Add SteamGridDB key",
            about = STEAMGRIDDB_ABOUT,
            onActivate = { controller.navigate(Destination.SteamGridDbKey) },
            trailingText = when (steamGridDbKey) {
                CredentialState.PRESENT -> "Set"
                CredentialState.NEEDS_REENTRY -> "Enter again"
                CredentialState.ABSENT -> "Not set"
                null -> null
            },
            trailingColor = when (steamGridDbKey) {
                CredentialState.PRESENT -> Lumen.colors.success
                CredentialState.NEEDS_REENTRY -> Lumen.colors.warning
                else -> Lumen.colors.ink60
            },
        ),
        if (steamGridDbKey == CredentialState.ABSENT || steamGridDbKey == null) {
            null
        } else {
            SettingsItem.Action(
                key = SettingsKeys.STEAMGRIDDB_REMOVE,
                label = "Remove key",
                about = "Art it already found stays.",
                onActivate = { controller.setSteamGridDbKey(null) },
                chevron = false,
            )
        },
        SettingsItem.Action(
            key = SettingsKeys.ART_SERVER,
            label = "Artwork server",
            about = ART_SERVER_ABOUT,
            onActivate = { controller.navigate(Destination.ArtworkServer) },
            trailingText = artServerLabel(artServer, deps.artworkKeys.artServerDefault),
            trailingColor = if (artServer != null || deps.artworkKeys.artServerDefault != null) Lumen.colors.ink85 else Lumen.colors.ink60,
        ),
        *downloadItems(controller, downloads, controller.mediaBytes).toTypedArray(),
        SettingsItem.Action(
            key = SettingsKeys.SYSTEM_STATUS,
            label = "System status",
            about = "Device features and Shizuku.",
            onActivate = { controller.navigate(Destination.Capabilities) },
            trailingText = if (shizukuState is dev.odinportal.lumen.privileged.PrivilegedState.Connected) "Shizuku on" else "Shizuku off",
            trailingColor = if (shizukuState is dev.odinportal.lumen.privileged.PrivilegedState.Connected) Lumen.colors.success else Lumen.colors.ink60,
        ),
        SettingsItem.Action(
            key = "setup_check",
            label = "Setup check",
            onActivate = { controller.navigate(Destination.SetupCheck) },
        ),
        SettingsItem.Action(
            key = "usage_access",
            label = "Usage access",
            about = "Counts playtime for games started outside Lumen.",
            onActivate = { controller.openSystemScreen(deps.systemActions::openUsageAccessSettings) },
        ),
        SettingsItem.Action(
            key = "back_up",
            label = "Back up settings",
            about = "Settings, favourites, hidden games and collections. Sign-ins aren't saved.",
            onActivate = { controller.backUpSettings() },
        ),
        SettingsItem.Action(
            key = "restore",
            label = "Restore settings",
            onActivate = { controller.restoreSettings() },
        ),
        SettingsItem.Action(
            key = "check_updates",
            label = "Check for updates",
            onActivate = { controller.checkForUpdates() },
        ),
        SettingsItem.Action(
            key = SettingsKeys.REPORT_PROBLEM,
            label = "Report a problem",
            onActivate = { controller.reportProblem(changed) },
            chevron = false,
        ),
        SettingsItem.Action(
            key = "about",
            label = "About & credits",
            onActivate = { controller.navigate(Destination.About) },
        ),
        SettingsItem.Action(
            key = SettingsKeys.RESET,
            label = "Reset Lumen settings",
            onActivate = { askResetSettings(controller) },
            chevron = false,
        ),
    )
    // Home Screen first, Recently Changed and Search at the foot (user, 2026-12-07: "first one should be home")
    val visibleGroups = SettingsGroup.entries.filter { group -> group.holdsSettings && settingsRowsFor(group, items).any { it.isFocusable } } +
        listOf(SettingsGroup.CHANGED, SettingsGroup.SEARCH)

    // reopened, Settings goes back to the group and row it was on (Selene's lastGroup / lastKey)
    val reopen = remember { SettingsPlace.decode(controller.lastSettingsKey) }
    val startRow = entry.focusKey?.takeIf { SettingsGroup.fromKey(it) == null } ?: reopen?.row?.takeIf { entry.focusKey == null }
    var groupName by rememberSaveable {
        mutableStateOf(
            (
                SettingsGroup.fromKey(entry.focusKey)
                    ?: reopen?.group?.takeIf { startRow == null || startRow in settingsRowsFor(it, items, changed).map(SettingsItem::key) }
                    ?: startRow?.let(::settingsGroupOf)
                    ?: SettingsGroup.START_UP
                ).name,
        )
    }
    val group = SettingsGroup.valueOf(groupName).takeIf { it in visibleGroups } ?: SettingsGroup.START_UP
    val rows = settingsRowsFor(group, items, changed)
    val rowKeys = rows.filter { it.isFocusable }.map { it.key }
    var inRows by rememberSaveable { mutableStateOf(startRow != null) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = startRow?.let { key -> (rows.indexOfFirst { it.key == key } - 2).coerceAtLeast(0) } ?: 0,
    )
    val scope = rememberCoroutineScope()
    val latestRows by rememberUpdatedState(rows)
    // the row last focused in the chosen group: Right goes back to it (Selene's index, kept until the group changes)
    var lastRow by remember { mutableStateOf(startRow) }
    LaunchedEffect(focus.focusedKey) {
        val key = focus.focusedKey ?: return@LaunchedEffect
        val onGroup = SettingsGroup.fromKey(key)
        inRows = onGroup == null
        if (onGroup == null) lastRow = key
        // (not Search: Settings opens on the groups again)
        controller.lastSettingsKey = if (group == SettingsGroup.SEARCH) null else SettingsPlace(group, key.takeIf { onGroup == null }).encode()
    }

    // the row focus still waiting for its rows: a newer move replaces it, never the other way round
    val rowFocusJob = remember { arrayOfNulls<Job>(1) }

    // the row a held Up / Down is on its way to (not composed yet): the next press counts on from it, not from the focus
    val pendingRow = remember { arrayOfNulls<String>(1) }

    /**
     * Focuses [key] now if it is composed, else once the rows are composed, scrolling to it first when it is off screen.
     * A [moved] row (Up / Down) off screen ticks now and scrolls by the rows it is past the edge, so a held press keeps
     * its pace instead of waiting for the scroll (QA 2026-12-07: held Up skipped rows and lost its sound).
     */
    fun focusRow(key: String, moved: Boolean = false) {
        rowFocusJob[0]?.cancel()
        pendingRow[0] = null
        if (focus.focus(key)) return
        if (moved) {
            val index = latestRows.indexOfFirst { it.key == key }
            if (index < 0) return
            controller.sounds.play(UiSound.MOVE)
            pendingRow[0] = key
            rowFocusJob[0] = scope.launch {
                val visible = listState.layoutInfo.visibleItemsInfo
                val first = visible.firstOrNull()?.index ?: 0
                val last = visible.lastOrNull()?.index ?: 0
                when {
                    index > last -> listState.scrollToItem(listState.firstVisibleItemIndex + (index - last), listState.firstVisibleItemScrollOffset)
                    index < first -> listState.scrollToItem(if (latestRows.getOrNull(index - 1) is SettingsItem.Header) index - 1 else index)
                }
                repeat(3) { attempt ->
                    withFrameNanos { }
                    if (focus.focus(key)) {
                        if (pendingRow[0] == key) pendingRow[0] = null
                        return@launch
                    }
                    // a jump past a screen (Up on the first row going round to the last) can stop short of the row, which
                    // left the focus on a row scrolled out above the list (user, 2026-12-07): go straight to it
                    if (attempt == 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                        listState.scrollToItem(if (latestRows.getOrNull(index - 1) is SettingsItem.Header) index - 1 else index)
                    }
                }
                if (pendingRow[0] == key) pendingRow[0] = null
            }
            return
        }
        rowFocusJob[0] = scope.launch {
            repeat(2) {
                withFrameNanos { }
                if (focus.focus(key)) return@launch
            }
            val index = latestRows.indexOfFirst { it.key == key }
            if (index < 0) return@launch
            // a section's first row comes in under its title, not with the title scrolled away (QA 2026-12-05)
            listState.scrollToItem(if (latestRows.getOrNull(index - 1) is SettingsItem.Header) index - 1 else index)
            withFrameNanos { }
            focus.focus(key)
        }
    }

    var rowsGeneration by remember { mutableIntStateOf(0) }
    // a choice's list, open over its value (Selene's ChoiceList): Up / Down, A picks, B closes without a change
    var picker by remember { mutableStateOf<ChoicePickerState?>(null) }
    val choices = rows.filterIsInstance<SettingsItem.Choice>().associateBy { it.key }

    fun openChoice(item: SettingsItem.Choice) {
        if (item.slider || item.options.isEmpty()) return
        controller.sounds.play(UiSound.CONFIRM)
        // Layout shows a sketch of each layout as it is highlighted (user 2026-12-07)
        val preview: (@Composable (Int) -> Unit)? = if (item.key == "home_view") {
            { i -> HomeMode.entries.getOrNull(i)?.let { dev.odinportal.lumen.home.ui.HomeLayoutPreview(it) } }
        } else {
            null
        }
        picker = ChoicePickerState(item.key, item.options, item.selected, preview)
    }

    fun pick(index: Int) {
        val open = picker ?: return
        picker = null
        controller.sounds.play(UiSound.KEY)
        if (index != open.current) choices[open.key]?.onSelect?.invoke(index)
    }

    fun closePicker() {
        if (picker == null) return
        picker = null
        controller.sounds.play(UiSound.BACK)
    }

    // the focus moved off the choice (a tap elsewhere): its list closes
    LaunchedEffect(focus.focusedKey) {
        if (picker != null && picker?.key != focus.focusedKey) picker = null
    }

    fun selectGroup(next: SettingsGroup) {
        if (next.name == groupName) return
        groupName = next.name
        lastRow = null
        rowsGeneration++
        scope.launch { listState.scrollToItem(0) }
    }

    // Selene's settings search, over the whole screen while it is open
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var settledQuery by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(SEARCH_SETTLE_MILLIS)
        settledQuery = query
    }
    val hits = remember(items, settledQuery) { findSettings(items, settledQuery) }
    var hit by remember { mutableIntStateOf(-1) }
    if (hit >= hits.size) hit = hits.lastIndex
    val searchField = rememberTextEntry(controller.onKeyboardToggled)
    val hitsRequester = remember { FocusRequester() }
    // the system keyboard comes up with the search
    LaunchedEffect(searching) {
        if (!searching) return@LaunchedEffect
        withFrameNanos { }
        searchField.open()
    }
    // a tap on the field takes it back from the matches
    LaunchedEffect(searchField.focused) { if (searchField.focused) hit = -1 }

    fun openSearch() {
        controller.sounds.play(UiSound.CONFIRM)
        query = ""
        settledQuery = ""
        hit = -1
        searching = true
    }

    fun closeSearch() {
        searchField.hideKeyboard()
        searching = false
        focusRow(SettingsGroup.SEARCH.key)
    }

    /** A found setting: its group opens with it focused. */
    fun openHit(index: Int) {
        val found = hits.getOrNull(index) ?: return
        controller.sounds.play(UiSound.CONFIRM)
        searching = false
        selectGroup(settingsGroupOf(found.key))
        focusRow(found.key)
    }

    /** Down or the keyboard's search key: the keyboard goes away and the first match takes the focus. */
    fun enterHits() {
        searchField.hideKeyboard()
        if ((if (settledQuery == query) hits else findSettings(items, query)).isEmpty()) return
        settledQuery = query
        hit = 0
        hitsRequester.requestFocus()
        controller.sounds.play(UiSound.MOVE)
    }

    /**
     * The search's buttons: the field on the system keyboard, Down (or the keyboard's search key) into the matches, Up back
     * to the field, Start opens the first match. B hides the keyboard, then closes.
     */
    fun searchInput(action: InputAction): Boolean {
        val inHits = hit >= 0
        when (action) {
            InputAction.BACK -> if (inHits || !searchField.putKeyboardAway()) closeSearch()
            InputAction.MENU -> openHit(if (inHits) hit else 0)
            InputAction.CONFIRM -> if (inHits) openHit(hit) else searchField.open()
            InputAction.DOWN -> if (!inHits) enterHits()
            InputAction.UP -> if (inHits) {
                hit = -1
                searchField.open()
                controller.sounds.play(UiSound.MOVE)
            }
            InputAction.LEFT, InputAction.RIGHT -> if (inHits) {
                val next = hit + if (action == InputAction.RIGHT) 1 else -1
                if (next in hits.indices) {
                    hit = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            else -> return false
        }
        return true
    }

    fun enterGroup(next: SettingsGroup) {
        if (next == SettingsGroup.SEARCH) {
            openSearch()
            return
        }
        selectGroup(next)
        val keys = settingsRowsFor(next, items, changed).filter { it.isFocusable }.map { it.key }
        val target = lastRow?.takeIf { it in keys } ?: keys.firstOrNull() ?: return
        focusRow(target)
    }

    val latestRowKeys by rememberUpdatedState(rowKeys)
    val latestGroup by rememberUpdatedState(group)

    /** Where the focus goes when the row it was on is gone: its replacement (Clear's folder row), the first row, or the group. */
    fun focusCandidates(previous: String?, rowsFocused: Boolean): List<String> {
        val replacement = when (previous) {
            "wallpapers_clear" -> "wallpapers_folder"
            SettingsKeys.STEAMGRIDDB_REMOVE -> SettingsKeys.STEAMGRIDDB_KEY
            SettingsKeys.STEAM_SIGN_OUT -> SettingsKeys.STEAM_ACCOUNT
            SettingsKeys.STEAM_WEB_API_KEY_REMOVE -> SettingsKeys.STEAM_WEB_API_KEY
            SettingsKeys.RA_SIGN_OUT -> SettingsKeys.RA_ACCOUNT
            else -> previous
        }
        val keys = latestRowKeys
        return listOfNotNull(replacement?.takeIf { it in keys }) + (if (rowsFocused) keys.take(1) else emptyList()) + latestGroup.key
    }

    // Back before the screen on top had covered Settings (it was still sliding in): Settings was never rebuilt, so nothing
    // restores its focus, and when the leaving screen's focused element goes Android hands focus to the first row it finds.
    // The row left takes it back, scrolled to first when it's further down (as the Spotlight home does, 2026-12-10).
    val shown = controller.navigator.current === entry
    val leftRow = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(shown) {
        if (!shown) {
            leftRow[0] = entry.focusKey?.takeIf { SettingsGroup.fromKey(it) == null }
            return@LaunchedEffect
        }
        val key = leftRow[0] ?: return@LaunchedEffect
        leftRow[0] = null
        if (focus.focusedKey == key) return@LaunchedEffect
        if (focus.focus(key)) return@LaunchedEffect
        val index = latestRows.indexOfFirst { it.key == key }
        if (index < 0) return@LaunchedEffect
        listState.scrollToItem(if (latestRows.getOrNull(index - 1) is SettingsItem.Header) index - 1 else index)
        withFrameNanos { }
        focus.focus(key)
    }

    InitialFocus(focus, folder == null, droidDeckFolder == null, steamGridDbKey, steamSignedIn == null, rowKeys) {
        focusCandidates(entry.focusKey?.takeIf { SettingsGroup.fromKey(it) == null } ?: startRow, inRows)
    }

    /**
     * A group row took the focus. From Up/Down or a tap the group is already the chosen one; otherwise Compose moved the focus
     * there itself (the focused row went, as Clear does) and it goes back to the rows.
     */
    fun onGroupFocused(next: SettingsGroup) {
        if (next.name == groupName) return
        val previous = lastRow
        val rowsFocused = inRows
        scope.launch {
            withFrameNanos { }
            if (next.name != groupName && focus.focusedKey == next.key) focus.focusFirst(focusCandidates(previous, rowsFocused))
        }
    }

    ScreenInput(controller, entry) { action, isRepeat ->
        if (searching) return@ScreenInput searchInput(action)
        picker?.let { open ->
            when (action) {
                InputAction.UP, InputAction.DOWN -> if (open.preview == null && open.move(if (action == InputAction.DOWN) 1 else -1)) controller.sounds.play(UiSound.MOVE)
                // a full-screen preview's options sit in a row along the bottom
                InputAction.LEFT, InputAction.RIGHT -> if (open.preview != null && open.move(if (action == InputAction.RIGHT) 1 else -1)) controller.sounds.play(UiSound.MOVE)
                // X: a new screenshot of the highlighted layout, the next time it is on screen (with the game then focused)
                InputAction.INFO -> if (open.key == "home_view") {
                    HomeMode.entries.getOrNull(open.index)?.let { layout ->
                        scope.launch { dev.odinportal.lumen.home.ui.LayoutSnapshots.forget(context, layout) }
                        controller.sounds.play(UiSound.KEY)
                        controller.showNotice(layout.label(), "A new preview is taken next time it's on screen")
                    }
                }
                InputAction.CONFIRM -> pick(open.index)
                InputAction.BACK -> closePicker()
                else -> Unit
            }
            return@ScreenInput true
        }
        // a held move counts on from the row still on its way
        val heading = pendingRow[0]
        if (action in NAVIGATION || action == InputAction.BACK) {
            rowFocusJob[0]?.cancel()
            pendingRow[0] = null
        }
        val key = focus.focusedKey
        val onGroup = SettingsGroup.fromKey(key)
        if (key == null && action in NAVIGATION) {
            return@ScreenInput focus.ensureFocus((if (inRows) rowKeys.take(1) else emptyList()) + group.key)
        }
        when (action) {
            InputAction.UP, InputAction.DOWN -> {
                val step = if (action == InputAction.DOWN) 1 else -1
                if (onGroup != null) {
                    // the categories stop at their ends (user, 2026-12-07: only a category's own rows go round)
                    visibleGroups.getOrNull(visibleGroups.indexOf(onGroup) + step)?.let { next ->
                        selectGroup(next)
                        focus.focus(next.key)
                    }
                } else {
                    val from = heading?.takeIf { it in rowKeys } ?: key
                    val at = rowKeys.indexOf(from) + step
                    // a category's rows go round: Down on the last comes back to the first, Up on the first to the last;
                    // a held press stops at the end, so it never races round past it
                    val target = rowKeys.getOrNull(at) ?: if (!isRepeat && rowKeys.isNotEmpty()) rowKeys[Math.floorMod(at, rowKeys.size)] else null
                    target?.let { focusRow(it, moved = true) }
                }
                true
            }
            InputAction.RIGHT, InputAction.LEFT -> {
                val step = if (action == InputAction.RIGHT) 1 else -1
                val slider = choices[key]?.takeIf { it.slider }
                when {
                    onGroup != null -> if (step > 0) enterGroup(onGroup)
                    // a number moves along its line, and stops at either end
                    slider != null -> slider.stepped(step)?.let { next ->
                        slider.onSelect(next)
                        controller.sounds.play(UiSound.MOVE)
                    }
                    step < 0 -> focus.focus(group.key)
                }
                true
            }
            InputAction.CONFIRM -> when {
                onGroup != null -> {
                    // A into a group sounds like opening it (user 2026-12-07: silent since groups became one screen)
                    if (onGroup != SettingsGroup.SEARCH) controller.sounds.play(UiSound.CONFIRM)
                    enterGroup(onGroup)
                    true
                }
                // A on a number does nothing (Left / Right move it); on a choice it opens the list
                choices[key]?.slider == true -> true
                choices[key] != null -> {
                    openChoice(choices.getValue(key!!))
                    true
                }
                else -> focus.activateFocused()
            }
            // B in the rows goes back to the groups; on the groups it closes Settings
            InputAction.BACK -> if (key != null && onGroup == null) {
                controller.sounds.play(UiSound.BACK)
                focus.focus(group.key)
            } else {
                false
            }
            InputAction.MENU -> {
                controller.navigate(Destination.Home)
                true
            }
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        if (searching) {
            when {
                hit >= 0 -> HintSet(left = listOf(Hint(InputAction.BACK, "Close")), right = listOf(Hint(InputAction.CONFIRM, "Select")))
                searchField.keyboardUp -> HintSet(left = listOf(Hint(InputAction.BACK, "Hide keyboard")), right = listOf(Hint(InputAction.MENU, "Open first")))
                else -> HintSet(
                    left = listOf(Hint(InputAction.BACK, "Close")),
                    right = listOf(Hint(InputAction.MENU, "Open first"), Hint(InputAction.CONFIRM, "Keyboard")),
                )
            }
        } else if (picker?.key == "home_view") {
            HintSet(left = listOf(Hint(InputAction.BACK, "Close")), right = listOf(Hint(InputAction.INFO, "Retake"), Hint(InputAction.CONFIRM, "Select")))
        } else {
            HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Select")))
        },
    )

    if (searching) {
        SettingsSearchView(
            query = query,
            onQueryChange = { typed ->
                query = typed.take(SEARCH_MAX_LENGTH)
                // typing on the system keyboard reaches Lumen only here: it counts as input
                controller.deps.idle.onInput()
            },
            settled = settledQuery,
            hits = hits,
            hit = hit,
            field = searchField,
            hitsRequester = hitsRequester,
            onSearch = ::enterHits,
            onTapHit = ::openHit,
        )
        return
    }
    SettingsPanes(
        title = "Settings",
        groups = visibleGroups.map { SettingsPaneGroup(it.key, it.label, it.icon) },
        chosenKey = group.key,
        inRows = inRows,
        focus = focus,
        onGroupFocused = { key -> SettingsGroup.fromKey(key)?.let(::onGroupFocused) },
        // a tap opens the group, as A does (its rows' page is hidden until the focus goes into them)
        onGroupActivated = { key -> SettingsGroup.fromKey(key)?.let(::enterGroup) },
        rowsTitle = group.label,
        items = rows,
        listState = listState,
        rowsGeneration = rowsGeneration,
        picker = picker,
        onOpenChoice = ::openChoice,
        onPick = ::pick,
        onClosePicker = ::closePicker,
        rightContent = when {
            group == SettingsGroup.SEARCH -> {
                { SearchField("Type a setting's name", Modifier.padding(start = 8.su)) }
            }
            group == SettingsGroup.CHANGED && rows.isEmpty() -> {
                { LText("Nothing changed yet.", Lumen.typography.label, Modifier.padding(start = 8.su, top = 4.su), color = Lumen.colors.ink60) }
            }
            else -> null
        },
    )
}

/** Selene's "Reset Selene settings?" (`SettingsScreen`, the reset row), the safe answer first. */
private fun askResetSettings(controller: ShellController) {
    controller.openDialog(
        ShellDialog(
            icon = LumenIcon.RESTART,
            title = "Reset Lumen settings?",
            body = "Profiles, sign-ins, theme and library stay.",
            yesLabel = "Reset",
            noLabel = "Keep them",
            warning = true,
            widthSu = ShellDialog.WIDTH,
            onYes = {
                resetLumenSettings(controller)
                controller.sounds.play(UiSound.SUCCESS)
            },
            onNo = { controller.sounds.play(UiSound.BACK) },
        ),
    )
}

/**
 * Every switch and choice back to how Lumen ships (what [changedSettings] compares with). Profiles, sign-ins and keys, the
 * library's folders and hidden games, each game's own emulator, the theme and background, the download consent and
 * Android's own settings stay.
 */
internal fun resetLumenSettings(controller: ShellController) {
    val ui = UiSettings()
    controller.updateSettings {
        it.copy(
            uiSize = ui.uiSize,
            textSize = ui.textSize,
            reducedMotion = ui.reducedMotion,
            oledBlack = ui.oledBlack,
            highContrast = ui.highContrast,
            batteryPercent = ui.batteryPercent,
            topBarClock = ui.topBarClock,
            topBarBattery = ui.topBarBattery,
            sourceLogos = ui.sourceLogos,
            stickLightFade = ui.stickLightFade,
            stickLightWakeDelayMs = ui.stickLightWakeDelayMs,
            parallax = ui.parallax,
            parallaxStrength = ui.parallaxStrength,
            clock24Hour = ui.clock24Hour,
            buttonGuide = ui.buttonGuide,
            shuffleWallpapers = ui.shuffleWallpapers,
            startUpSound = ui.startUpSound,
            spotlight = ui.spotlight,
            library = ui.library,
            gameLibrary = ui.gameLibrary,
            artBook = ui.artBook,
            notifications = ui.notifications,
            steamAutoSync = ui.steamAutoSync,
            storeHideOwned = ui.storeHideOwned,
            hideNotInstalled = ui.hideNotInstalled,
            secondScreen = ui.secondScreen,
            storeArtBackground = ui.storeArtBackground,
        )
    }
    val media = MediaDownloads()
    controller.updateDownloads { it.copy(gameArt = media.gameArt, trailers = media.trailers, trailerCache = media.trailerCache, paused = media.paused, installedOnly = media.installedOnly) }
    val defaults = ShellPreferenceDefaults
    with(controller.deps.preferences) {
        setSwapConfirmBack(defaults.SWAP_CONFIRM_BACK)
        setInterfaceSounds(defaults.INTERFACE_SOUNDS)
        setSoundVolume(defaults.SOUND_VOLUME)
        setTrailerSound(defaults.TRAILER_SOUND)
        setStoreTrailers(defaults.STORE_TRAILERS)
        setStoreStartTab(defaults.STORE_START_TAB)
        setGameSongs(defaults.GAME_SONGS)
        setSongsWithoutTrailers(defaults.SONGS_WITHOUT_TRAILERS)
        setMusicVolume(defaults.MUSIC_VOLUME)
        setBackgroundMusic(defaults.BACKGROUND_MUSIC)
        setSpotlightOrder(defaults.SPOTLIGHT_ORDER)
        setCollectionOrder(defaults.COLLECTION_ORDER)
        setTabOrder(emptyList())
        setBatterySaver(defaults.BATTERY_SAVER)
        setRefreshPolicy(defaults.REFRESH_POLICY)
        setHomeMode(defaults.HOME_MODE)
        setHomeStartTab(defaults.HOME_START_TAB)
        setHomeStartFilter(defaults.HOME_START_FILTER)
        setStartUpAnimation(defaults.START_UP_ANIMATION)
        setLoadingScreen(defaults.LOADING_SCREEN)
    }
    if (!controller.profiles.book.askAtStart) controller.profiles.setAskAtStart(true)
    controller.clearSystemEmulators()
}

private const val SEARCH_SETTLE_MILLIS = 120L
private const val SEARCH_MAX_LENGTH = 30

/**
 * The settings that differ from how Lumen ships (Selene's `IsChanged`): switches and choices only. Rows that open something
 * or mirror an Android setting (Use Lumen as home) never count; the loading screen counts when Lumen's own switch for it is off. [storeTrailers] is null
 * without the Store.
 */
internal fun changedSettings(
    settings: UiSettings,
    downloads: MediaDownloads?,
    swap: Boolean,
    interfaceSounds: Boolean,
    soundVolume: Int,
    trailerSound: Boolean,
    storeTrailers: Boolean?,
    gameSongs: Boolean,
    songsWithoutTrailers: Boolean,
    musicVolume: Int,
    spotlightOrder: SpotlightOrder,
    batterySaver: BatterySaver,
    refreshPolicy: RefreshPolicy,
    homeMode: HomeMode,
    askAtStart: Boolean = true,
    backgroundMusic: Boolean = ShellPreferenceDefaults.BACKGROUND_MUSIC,
    systemEmulators: Map<String, String> = emptyMap(),
    collectionOrder: CollectionOrder = ShellPreferenceDefaults.COLLECTION_ORDER,
    storeStartTab: Int? = null,
    homeStartTab: String = ShellPreferenceDefaults.HOME_START_TAB,
    homeStartFilter: String = ShellPreferenceDefaults.HOME_START_FILTER,
    startUpAnimation: Boolean = ShellPreferenceDefaults.START_UP_ANIMATION,
    loadingScreen: Boolean = ShellPreferenceDefaults.LOADING_SCREEN,
): Set<String> = buildSet {
    val ui = UiSettings()
    if (settings.uiSize != ui.uiSize) add("ui_size")
    if (settings.textSize != ui.textSize) add("text_size")
    if (settings.reducedMotion != ui.reducedMotion) add("reduced_motion")
    if (settings.oledBlack != ui.oledBlack) add("oled_black")
    if (settings.highContrast != ui.highContrast) add(SettingsKeys.HIGH_CONTRAST)
    if (settings.batteryPercent != ui.batteryPercent) add("battery_percent")
    if (settings.topBarClock != ui.topBarClock) add(SettingsKeys.TOP_BAR_CLOCK)
    if (settings.topBarBattery != ui.topBarBattery) add(SettingsKeys.TOP_BAR_BATTERY)
    if (settings.sourceLogos != ui.sourceLogos) add(SettingsKeys.SOURCE_LOGOS)
    if (settings.stickLightFade != ui.stickLightFade) add(SettingsKeys.STICK_LIGHT_FADE)
    if (settings.stickLightWakeDelayMs != ui.stickLightWakeDelayMs) add(SettingsKeys.STICK_LIGHT_DELAY)
    if (settings.parallax != ui.parallax) add(SettingsKeys.PARALLAX)
    if (settings.parallaxStrength != ui.parallaxStrength) add(SettingsKeys.PARALLAX_STRENGTH)
    if (settings.clock24Hour != ui.clock24Hour) add(SettingsKeys.CLOCK_24_HOUR)
    if (settings.buttonGuide != ui.buttonGuide) add(SettingsKeys.HINTS_AUTO_HIDE)
    if (settings.shuffleWallpapers != ui.shuffleWallpapers) add("shuffle_wallpapers")
    addAll(changedSpotlightAndNotifications(settings))
    val defaults = ShellPreferenceDefaults
    if (swap != defaults.SWAP_CONFIRM_BACK) add("swap_ab")
    if (interfaceSounds != defaults.INTERFACE_SOUNDS) add(SettingsKeys.INTERFACE_SOUNDS)
    if (soundVolume != defaults.SOUND_VOLUME) add(SettingsKeys.SOUND_VOLUME)
    if (TrailerAudio.of(trailerSound, gameSongs) != TrailerAudio.of(defaults.TRAILER_SOUND, defaults.GAME_SONGS)) add(SettingsKeys.TRAILER_SOUND)
    if (storeTrailers != null && storeTrailers != defaults.STORE_TRAILERS) add("store_trailers")
    if (storeStartTab != null && storeStartTab != defaults.STORE_START_TAB) add(SettingsKeys.STORE_START_TAB)
    if (songsWithoutTrailers != defaults.SONGS_WITHOUT_TRAILERS) add("songs_without_trailers")
    if (musicVolume != defaults.MUSIC_VOLUME) add("music_volume")
    if (backgroundMusic != defaults.BACKGROUND_MUSIC) add(SettingsKeys.BACKGROUND_MUSIC)
    if (spotlightOrder != defaults.SPOTLIGHT_ORDER) add("spotlight_order")
    if (collectionOrder != defaults.COLLECTION_ORDER) add(SettingsKeys.COLLECTION_ORDER)
    if (batterySaver != defaults.BATTERY_SAVER) add("battery_saver")
    if (refreshPolicy != defaults.REFRESH_POLICY) add("refresh_rate")
    if (homeMode != defaults.HOME_MODE) add("home_view")
    if (!askAtStart) add(SettingsKeys.WHO_AT_START)
    if (homeStartTab != defaults.HOME_START_TAB) add(SettingsKeys.HOME_START_TAB)
    if (homeStartFilter != defaults.HOME_START_FILTER) add(SettingsKeys.HOME_START_FILTER)
    if (startUpAnimation != defaults.START_UP_ANIMATION) add(SettingsKeys.START_UP_ANIMATION)
    if (loadingScreen != defaults.LOADING_SCREEN) add("launch_cover")
    systemEmulators.keys.forEach { add(SettingsKeys.emulator(it)) }
    if (downloads != null) {
        val media = MediaDownloads()
        if (downloads.gameArt != media.gameArt) add(DownloadSettingsKeys.GAME_ART)
        if (downloads.trailers != media.trailers) add(DownloadSettingsKeys.TRAILERS)
        if (downloads.installedOnly != media.installedOnly) add(DownloadSettingsKeys.INSTALLED_ONLY)
        if (downloads.trailerCache != media.trailerCache) add(DownloadSettingsKeys.TRAILER_CACHE)
        if (downloads.paused != media.paused) add(DownloadSettingsKeys.PAUSE)
    }
}

private val NAVIGATION = setOf(InputAction.UP, InputAction.DOWN, InputAction.LEFT, InputAction.RIGHT, InputAction.CONFIRM)

/** Where Settings was left (Selene's lastGroup and lastKey), kept in [ShellController.lastSettingsKey] as `GROUP/row`. */
internal data class SettingsPlace(val group: SettingsGroup, val row: String?) {
    fun encode(): String = group.name + "/" + row.orEmpty()

    companion object {
        fun decode(value: String?): SettingsPlace? {
            val name = value?.substringBefore('/', missingDelimiterValue = "") ?: return null
            val group = SettingsGroup.entries.firstOrNull { it.name == name } ?: return null
            return SettingsPlace(group, value.substringAfter('/').ifEmpty { null })
        }
    }
}

/**
 * What plays while a card trailer is up: its game's song with the trailer muted, the trailer's own sound, or neither (Lumen's
 * Background music, its own switch, still plays).
 * Kept as the two stored switches (trailer sound, game songs) so backups and older settings still read.
 */
internal enum class TrailerAudio(val label: String, val trailerSound: Boolean, val gameSongs: Boolean) {
    GAME_MUSIC("Game music", trailerSound = false, gameSongs = true),
    TRAILER_SOUND("Trailer sound", trailerSound = true, gameSongs = true),
    MUTED("Muted", trailerSound = false, gameSongs = false),
    ;

    companion object {
        fun of(trailerSound: Boolean, gameSongs: Boolean): TrailerAudio = when {
            trailerSound -> TRAILER_SOUND
            gameSongs -> GAME_MUSIC
            else -> MUTED
        }
    }
}

/** Settings > System > Stick lights > Lights after wake: how long they stay dark, in ms. */
internal val STICK_LIGHT_DELAYS = listOf(0, 1000, 2000, 3000, 5000)

internal fun stickLightDelayLabel(ms: Int): String = when {
    ms <= 0 -> "At once"
    ms == 1000 -> "1 second"
    ms % 1000 == 0 -> "${ms / 1000} seconds"
    else -> "${ms / 1000.0} seconds"
}
