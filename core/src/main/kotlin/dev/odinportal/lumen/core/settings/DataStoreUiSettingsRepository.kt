package dev.odinportal.lumen.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.odinportal.lumen.core.library.EmulatorChoices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Non-visual app state that lives next to [UiSettings] in the same preferences file. */
data class AppPreferences(
    val gameNativeTreeUri: String? = null,
    val droidDeckTreeUri: String? = null,
    /** Tree URI of the folder with the user's own wallpapers (Selene's "Your wallpapers"), or null when none is chosen. */
    val wallpapersTreeUri: String? = null,
    /** Tree URI of the ROMs folder (a folder per system, ES-DE's layout), or null when none is chosen. */
    val romsTreeUri: String? = null,
    /** More folders read for ROMs beside [romsTreeUri] (tree URIs, sorted). */
    val extraRomsTreeUris: List<String> = emptyList(),
    /** Tree URI of Lumen's library folder (its gamenative, droiddeck and roms folders), or null before it's set up. */
    val libraryTreeUri: String? = null,
    val onboardingDone: Boolean = false,
    /** Folder grants Android still held were matched to the folders once ([dev.odinportal.lumen.core.library.LibraryFolders.adopt]). */
    val heldGrantsAdopted: Boolean = false,
) {
    /** Every folder read for ROMs: the ROMs folder first, then the others. */
    val romsTreeUris: List<String> get() = (listOfNotNull(romsTreeUri) + extraRomsTreeUris).distinct()
}

internal val Context.lumenPreferences: DataStore<Preferences> by preferencesDataStore(
    name = "lumen_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreUiSettingsRepository(private val context: Context) : UiSettingsRepository {
    private val store: DataStore<Preferences> get() = context.applicationContext.lumenPreferences

    override val settings: Flow<UiSettings> = store.data.map { it.toUiSettings() }.distinctUntilChanged()

    val appPreferences: Flow<AppPreferences> = store.data.map { it.toAppPreferences() }.distinctUntilChanged()

    val mediaDownloads: Flow<MediaDownloads> = store.data.map { it.toMediaDownloads() }.distinctUntilChanged()

    /** Which emulator plays each system and game the player chose one for. */
    val emulatorChoices: Flow<EmulatorChoices> = store.data.map { it.toEmulatorChoices() }.distinctUntilChanged()

    suspend fun currentEmulatorChoices(): EmulatorChoices = emulatorChoices.first()

    suspend fun updateEmulatorChoices(transform: (EmulatorChoices) -> EmulatorChoices) {
        store.edit { prefs ->
            val next = transform(prefs.toEmulatorChoices())
            prefs[Keys.EMULATOR_SYSTEMS] = EmulatorChoices.encode(next.systems)
            prefs[Keys.EMULATOR_GAMES] = EmulatorChoices.encode(next.games)
            prefs[Keys.EMULATOR_CUSTOM] = EmulatorChoices.encodeCustom(next.custom)
            prefs[Keys.PC_RUNNER_GAMES] = EmulatorChoices.encode(next.runners)
        }
    }

    override suspend fun update(transform: (UiSettings) -> UiSettings) {
        store.edit { prefs -> prefs.write(transform(prefs.toUiSettings())) }
    }

    suspend fun currentAppPreferences(): AppPreferences = appPreferences.first()

    suspend fun setGameNativeTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.GAMENATIVE_TREE_URI) else prefs[Keys.GAMENATIVE_TREE_URI] = uri
        }
    }


    suspend fun setDroidDeckTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.DROIDDECK_TREE_URI) else prefs[Keys.DROIDDECK_TREE_URI] = uri
        }
    }

    suspend fun setRomsTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.ROMS_TREE_URI) else prefs[Keys.ROMS_TREE_URI] = uri
        }
    }

    suspend fun updateExtraRomsTreeUris(transform: (List<String>) -> List<String>) {
        store.edit { prefs ->
            val next = transform(prefs[Keys.EXTRA_ROMS_TREE_URIS].orEmpty().sorted()).toSet()
            if (next.isEmpty()) prefs.remove(Keys.EXTRA_ROMS_TREE_URIS) else prefs[Keys.EXTRA_ROMS_TREE_URIS] = next
        }
    }

    suspend fun setLibraryTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.LIBRARY_TREE_URI) else prefs[Keys.LIBRARY_TREE_URI] = uri
        }
    }

    suspend fun setWallpapersTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.WALLPAPERS_TREE_URI) else prefs[Keys.WALLPAPERS_TREE_URI] = uri
        }
    }

    suspend fun setHeldGrantsAdopted(done: Boolean) {
        store.edit { prefs -> prefs[Keys.HELD_GRANTS_ADOPTED] = done }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        store.edit { prefs -> prefs[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun updateMediaDownloads(transform: (MediaDownloads) -> MediaDownloads) {
        store.edit { prefs ->
            val next = transform(prefs.toMediaDownloads())
            prefs[Keys.MEDIA_CONSENT] = next.consent.name
            prefs[Keys.MEDIA_GAME_ART] = next.gameArt
            prefs[Keys.MEDIA_TRAILERS] = next.trailers
            prefs[Keys.TRAILER_CACHE] = next.trailerCache.name
            prefs[Keys.MEDIA_PAUSED] = next.paused
            prefs[Keys.MEDIA_INSTALLED_ONLY] = next.installedOnly
        }
    }

    private fun Preferences.toUiSettings(): UiSettings {
        val defaults = UiSettings()
        return UiSettings(
            uiSize = enumOrDefault(this[Keys.UI_SIZE], defaults.uiSize),
            textSize = enumOrDefault(this[Keys.TEXT_SIZE], defaults.textSize),
            reducedMotion = this[Keys.REDUCED_MOTION] ?: defaults.reducedMotion,
            oledBlack = this[Keys.OLED_BLACK] ?: defaults.oledBlack,
            highContrast = this[Keys.HIGH_CONTRAST] ?: defaults.highContrast,
            batteryPercent = this[Keys.BATTERY_PERCENT] ?: defaults.batteryPercent,
            topBarClock = this[Keys.TOP_BAR_CLOCK] ?: defaults.topBarClock,
            topBarBattery = this[Keys.TOP_BAR_BATTERY] ?: defaults.topBarBattery,
            stickLightFade = this[Keys.STICK_LIGHT_FADE] ?: defaults.stickLightFade,
            stickLightWakeDelayMs = this[Keys.STICK_LIGHT_DELAY] ?: defaults.stickLightWakeDelayMs,
            sourceLogos = this[Keys.SOURCE_LOGOS]?.let { runCatching { SourceLogos.valueOf(it) }.getOrNull() } ?: defaults.sourceLogos,
            parallax = this[Keys.PARALLAX] ?: defaults.parallax,
            parallaxStrength = enumOrDefault(this[Keys.PARALLAX_STRENGTH], defaults.parallaxStrength),
            clock24Hour = this[Keys.CLOCK_24_HOUR],
            // the 2026-12-07 test build stored an on/off switch: off kept the guide shown
            buttonGuide = this[Keys.BUTTON_GUIDE]?.let { runCatching { ButtonGuide.valueOf(it) }.getOrNull() }
                ?: if (this[Keys.HINTS_AUTO_HIDE] == false) ButtonGuide.ALWAYS else ButtonGuide.AUTO_HIDE,
            themeId = this[Keys.THEME] ?: defaults.themeId,
            wallpaper = this[Keys.WALLPAPER]?.takeIf { it.isNotEmpty() },
            homeBackground = enumOrDefault(this[Keys.HOME_BACKGROUND], defaults.homeBackground),
            shuffleWallpapers = this[Keys.SHUFFLE_WALLPAPERS] ?: defaults.shuffleWallpapers,
            startUpSound = this[Keys.START_UP_SOUND] ?: defaults.startUpSound,
            playTrailers = this[Keys.PLAY_TRAILERS] ?: defaults.playTrailers,
            spotlight = toSpotlightSettings(),
            library = toLibrarySettings(),
            gameLibrary = toGameLibrarySettings(),
            artBook = toArtBookSettings(),
            notifications = toNotificationSettings(),
            steamAutoSync = this[Keys.STEAM_AUTO_SYNC] ?: defaults.steamAutoSync,
            storeHideOwned = this[Keys.STORE_HIDE_OWNED] ?: defaults.storeHideOwned,
            hideNotInstalled = this[Keys.HIDE_NOT_INSTALLED] ?: defaults.hideNotInstalled,
            autoPlatforms = this[Keys.AUTO_PLATFORMS] ?: defaults.autoPlatforms,
            secondScreen = this[Keys.SECOND_SCREEN] ?: defaults.secondScreen,
            perfOverlay = (this[Keys.PERF_OVERLAY] ?: defaults.perfOverlay).coerceIn(0, 4),
            storeArtBackground = this[Keys.STORE_ART_BACKGROUND] ?: defaults.storeArtBackground,
            discordRichPresence = this[Keys.DISCORD_RICH_PRESENCE] ?: defaults.discordRichPresence,
        )
    }

    private fun Preferences.toSpotlightSettings(): SpotlightSettings {
        val d = SpotlightSettings()
        return SpotlightSettings(
            capturesCard = this[Keys.CARD_CAPTURES] ?: d.capturesCard,
            activityCard = this[Keys.CARD_ACTIVITY] ?: d.activityCard,
            surpriseCard = this[Keys.CARD_SURPRISE] ?: d.surpriseCard,
            newsCard = this[Keys.CARD_NEWS] ?: d.newsCard,
            storeCard = this[Keys.CARD_STORE] ?: d.storeCard,
            cardPictures = this[Keys.CARD_PICTURES] ?: d.cardPictures,
            expandedArtwork = this[Keys.SPOTLIGHT_EXPANDED_ARTWORK] ?: d.expandedArtwork,
            trailerDelay = enumOrDefault(this[Keys.TRAILER_DELAY], d.trailerDelay),
            idleScreen = enumOrDefault(this[Keys.IDLE_SCREEN], d.idleScreen),
            backgroundShade = (this[Keys.BACKGROUND_SHADE] ?: d.backgroundShade).coerceIn(0, 100),
            achievements = this[Keys.SPOTLIGHT_ACHIEVEMENTS] ?: d.achievements,
            stats = this[Keys.SPOTLIGHT_STATS] ?: d.stats,
            screenshots = this[Keys.SPOTLIGHT_SCREENSHOTS] ?: d.screenshots,
        )
    }

    private fun Preferences.toLibrarySettings(): LibrarySettings {
        val d = LibrarySettings()
        return LibrarySettings(
            trailers = this[Keys.LIBRARY_TRAILERS] ?: d.trailers,
            genres = this[Keys.LIBRARY_GENRES] ?: d.genres,
            achievements = this[Keys.LIBRARY_ACHIEVEMENTS] ?: d.achievements,
            stats = this[Keys.SHELF_STATS] ?: d.stats,
            logos = this[Keys.SHELF_LOGOS] ?: d.logos,
        )
    }

    private fun Preferences.toGameLibrarySettings(): GameLibrarySettings {
        val d = GameLibrarySettings()
        return GameLibrarySettings(
            tileSize = enumOrDefault(this[Keys.GRID_TILE_SIZE], d.tileSize),
            names = enumOrDefault(this[Keys.GRID_NAMES], d.names),
            background = enumOrDefault(this[Keys.GRID_BACKGROUND], d.background),
            dimNotInstalled = this[Keys.GRID_DIM] ?: d.dimNotInstalled,
        )
    }

    private fun Preferences.toArtBookSettings(): ArtBookSettings {
        val d = ArtBookSettings()
        return ArtBookSettings(
            panelArt = enumOrDefault(this[Keys.ARTBOOK_PANEL_ART], d.panelArt),
            logos = this[Keys.ARTBOOK_LOGOS] ?: d.logos,
            speed = enumOrDefault(this[Keys.ARTBOOK_SPEED], d.speed),
            sources = this[Keys.ARTBOOK_SOURCES] ?: d.sources,
            systems = this[Keys.ARTBOOK_SYSTEMS] ?: d.systems,
        )
    }

    private fun Preferences.toNotificationSettings(): NotificationSettings {
        val d = NotificationSettings()
        return NotificationSettings(
            sessionCard = this[Keys.SESSION_CARD] ?: d.sessionCard,
            progressCards = this[Keys.PROGRESS_CARDS] ?: d.progressCards,
            sound = this[Keys.NOTIFICATION_SOUND] ?: d.sound,
            time = enumOrDefault(this[Keys.NOTIFICATION_TIME], d.time),
            updateChecks = this[Keys.UPDATE_CHECKS] ?: d.updateChecks,
        )
    }

    private fun Preferences.toAppPreferences() = AppPreferences(
        gameNativeTreeUri = this[Keys.GAMENATIVE_TREE_URI],
        droidDeckTreeUri = this[Keys.DROIDDECK_TREE_URI],
        wallpapersTreeUri = this[Keys.WALLPAPERS_TREE_URI],
        romsTreeUri = this[Keys.ROMS_TREE_URI],
        extraRomsTreeUris = this[Keys.EXTRA_ROMS_TREE_URIS].orEmpty().sorted(),
        libraryTreeUri = this[Keys.LIBRARY_TREE_URI],
        onboardingDone = this[Keys.ONBOARDING_DONE] ?: false,
        heldGrantsAdopted = this[Keys.HELD_GRANTS_ADOPTED] ?: false,
    )

    private fun Preferences.toEmulatorChoices() = EmulatorChoices(
        systems = EmulatorChoices.decode(this[Keys.EMULATOR_SYSTEMS]),
        games = EmulatorChoices.decode(this[Keys.EMULATOR_GAMES]),
        custom = EmulatorChoices.decodeCustom(this[Keys.EMULATOR_CUSTOM]),
        runners = EmulatorChoices.decode(this[Keys.PC_RUNNER_GAMES]),
    )

    private fun Preferences.toMediaDownloads(): MediaDownloads {
        val defaults = MediaDownloads()
        return MediaDownloads(
            consent = enumOrDefault(this[Keys.MEDIA_CONSENT], defaults.consent),
            gameArt = this[Keys.MEDIA_GAME_ART] ?: defaults.gameArt,
            trailers = this[Keys.MEDIA_TRAILERS] ?: defaults.trailers,
            trailerCache = enumOrDefault(this[Keys.TRAILER_CACHE], defaults.trailerCache),
            paused = this[Keys.MEDIA_PAUSED] ?: defaults.paused,
            installedOnly = this[Keys.MEDIA_INSTALLED_ONLY] ?: defaults.installedOnly,
        )
    }

    private fun MutablePreferences.write(settings: UiSettings) {
        this[Keys.UI_SIZE] = settings.uiSize.name
        this[Keys.TEXT_SIZE] = settings.textSize.name
        this[Keys.REDUCED_MOTION] = settings.reducedMotion
        this[Keys.OLED_BLACK] = settings.oledBlack
        this[Keys.HIGH_CONTRAST] = settings.highContrast
        this[Keys.BATTERY_PERCENT] = settings.batteryPercent
        this[Keys.TOP_BAR_CLOCK] = settings.topBarClock
        this[Keys.TOP_BAR_BATTERY] = settings.topBarBattery
        this[Keys.SOURCE_LOGOS] = settings.sourceLogos.name
        this[Keys.STICK_LIGHT_FADE] = settings.stickLightFade
        this[Keys.STICK_LIGHT_DELAY] = settings.stickLightWakeDelayMs
        this[Keys.PARALLAX] = settings.parallax
        this[Keys.PARALLAX_STRENGTH] = settings.parallaxStrength.name
        settings.clock24Hour.let { if (it == null) remove(Keys.CLOCK_24_HOUR) else this[Keys.CLOCK_24_HOUR] = it }
        this[Keys.BUTTON_GUIDE] = settings.buttonGuide.name
        remove(Keys.HINTS_AUTO_HIDE)
        this[Keys.THEME] = settings.themeId
        this[Keys.WALLPAPER] = settings.wallpaper.orEmpty()
        this[Keys.HOME_BACKGROUND] = settings.homeBackground.name
        this[Keys.SHUFFLE_WALLPAPERS] = settings.shuffleWallpapers
        this[Keys.START_UP_SOUND] = settings.startUpSound
        this[Keys.PLAY_TRAILERS] = settings.playTrailers
        val spotlight = settings.spotlight
        this[Keys.CARD_CAPTURES] = spotlight.capturesCard
        this[Keys.CARD_ACTIVITY] = spotlight.activityCard
        this[Keys.CARD_SURPRISE] = spotlight.surpriseCard
        this[Keys.CARD_NEWS] = spotlight.newsCard
        this[Keys.CARD_STORE] = spotlight.storeCard
        this[Keys.CARD_PICTURES] = spotlight.cardPictures
        this[Keys.SPOTLIGHT_EXPANDED_ARTWORK] = spotlight.expandedArtwork
        this[Keys.TRAILER_DELAY] = spotlight.trailerDelay.name
        this[Keys.IDLE_SCREEN] = spotlight.idleScreen.name
        this[Keys.BACKGROUND_SHADE] = spotlight.backgroundShade.coerceIn(0, 100)
        this[Keys.LIBRARY_TRAILERS] = settings.library.trailers
        this[Keys.LIBRARY_GENRES] = settings.library.genres
        this[Keys.LIBRARY_ACHIEVEMENTS] = settings.library.achievements
        this[Keys.SPOTLIGHT_ACHIEVEMENTS] = spotlight.achievements
        this[Keys.SPOTLIGHT_STATS] = spotlight.stats
        this[Keys.SPOTLIGHT_SCREENSHOTS] = spotlight.screenshots
        this[Keys.SHELF_STATS] = settings.library.stats
        this[Keys.SHELF_LOGOS] = settings.library.logos
        val grid = settings.gameLibrary
        this[Keys.GRID_TILE_SIZE] = grid.tileSize.name
        this[Keys.GRID_NAMES] = grid.names.name
        this[Keys.GRID_BACKGROUND] = grid.background.name
        this[Keys.GRID_DIM] = grid.dimNotInstalled
        val artBook = settings.artBook
        this[Keys.ARTBOOK_PANEL_ART] = artBook.panelArt.name
        this[Keys.ARTBOOK_LOGOS] = artBook.logos
        this[Keys.ARTBOOK_SPEED] = artBook.speed.name
        this[Keys.ARTBOOK_SOURCES] = artBook.sources
        this[Keys.ARTBOOK_SYSTEMS] = artBook.systems
        this[Keys.STEAM_AUTO_SYNC] = settings.steamAutoSync
        this[Keys.STORE_HIDE_OWNED] = settings.storeHideOwned
        this[Keys.HIDE_NOT_INSTALLED] = settings.hideNotInstalled
        this[Keys.AUTO_PLATFORMS] = settings.autoPlatforms
        this[Keys.SECOND_SCREEN] = settings.secondScreen
        this[Keys.PERF_OVERLAY] = settings.perfOverlay
        this[Keys.STORE_ART_BACKGROUND] = settings.storeArtBackground
        this[Keys.DISCORD_RICH_PRESENCE] = settings.discordRichPresence
        val notifications = settings.notifications
        this[Keys.SESSION_CARD] = notifications.sessionCard
        this[Keys.PROGRESS_CARDS] = notifications.progressCards
        this[Keys.NOTIFICATION_SOUND] = notifications.sound
        this[Keys.NOTIFICATION_TIME] = notifications.time.name
        this[Keys.UPDATE_CHECKS] = notifications.updateChecks
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private object Keys {
        val UI_SIZE = stringPreferencesKey("ui_size")
        val THEME = stringPreferencesKey("theme")
        val WALLPAPER = stringPreferencesKey("wallpaper")
        val HOME_BACKGROUND = stringPreferencesKey("home_background")
        val SHUFFLE_WALLPAPERS = booleanPreferencesKey("shuffle_wallpapers")
        val WALLPAPERS_TREE_URI = stringPreferencesKey("wallpapers_tree_uri")
        val ROMS_TREE_URI = stringPreferencesKey("roms_tree_uri")
        val EXTRA_ROMS_TREE_URIS = stringSetPreferencesKey("extra_roms_tree_uris")
        val LIBRARY_TREE_URI = stringPreferencesKey("library_tree_uri")
        val HELD_GRANTS_ADOPTED = booleanPreferencesKey("held_grants_adopted")
        val TEXT_SIZE = stringPreferencesKey("text_size")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val OLED_BLACK = booleanPreferencesKey("oled_black")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val BATTERY_PERCENT = booleanPreferencesKey("battery_percent")
        val TOP_BAR_CLOCK = booleanPreferencesKey("top_bar_clock")
        val TOP_BAR_BATTERY = booleanPreferencesKey("top_bar_battery")
        val SOURCE_LOGOS = stringPreferencesKey("source_logos")
        val STICK_LIGHT_FADE = booleanPreferencesKey("stick_light_fade")
        val STICK_LIGHT_DELAY = intPreferencesKey("stick_light_delay_ms")
        val PARALLAX = booleanPreferencesKey("parallax")
        val PARALLAX_STRENGTH = stringPreferencesKey("parallax_strength")
        val CLOCK_24_HOUR = booleanPreferencesKey("clock_24_hour")
        val HINTS_AUTO_HIDE = booleanPreferencesKey("hints_auto_hide")
        val BUTTON_GUIDE = stringPreferencesKey("button_guide")
        val GAMENATIVE_TREE_URI = stringPreferencesKey("gamenative_tree_uri")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DROIDDECK_TREE_URI = stringPreferencesKey("droiddeck_tree_uri")
        // a new key for 1.0 (user, 2026-12-06): downloads are on by default, and an answer to the old pre-release
        // question ("Not now") is not carried over; a choice made from 1.0 on is kept
        val MEDIA_CONSENT = stringPreferencesKey("media_consent_1_0")
        val MEDIA_GAME_ART = booleanPreferencesKey("media_game_art")
        val MEDIA_TRAILERS = booleanPreferencesKey("media_trailers")
        val TRAILER_CACHE = stringPreferencesKey("trailer_cache")
        val MEDIA_PAUSED = booleanPreferencesKey("media_paused")
        val MEDIA_INSTALLED_ONLY = booleanPreferencesKey("media_installed_only")
        val START_UP_SOUND = booleanPreferencesKey("start_up_sound")
        val PLAY_TRAILERS = booleanPreferencesKey("play_trailers")
        val CARD_CAPTURES = booleanPreferencesKey("spotlight_card_captures")
        val CARD_ACTIVITY = booleanPreferencesKey("spotlight_card_activity")
        val CARD_SURPRISE = booleanPreferencesKey("spotlight_card_surprise")
        val CARD_NEWS = booleanPreferencesKey("spotlight_card_news")
        val CARD_STORE = booleanPreferencesKey("spotlight_card_store")
        val CARD_PICTURES = booleanPreferencesKey("spotlight_card_pictures")
        val SPOTLIGHT_EXPANDED_ARTWORK = booleanPreferencesKey("spotlight_expanded_artwork")
        val TRAILER_DELAY = stringPreferencesKey("spotlight_trailer_delay")
        val IDLE_SCREEN = stringPreferencesKey("spotlight_idle_screen")
        val BACKGROUND_SHADE = intPreferencesKey("spotlight_background_shade")
        val LIBRARY_TRAILERS = booleanPreferencesKey("library_trailers")
        val LIBRARY_GENRES = booleanPreferencesKey("library_genres")
        val LIBRARY_ACHIEVEMENTS = booleanPreferencesKey("library_achievements")
        val SPOTLIGHT_ACHIEVEMENTS = booleanPreferencesKey("spotlight_achievements")
        val SPOTLIGHT_STATS = booleanPreferencesKey("spotlight_stats")
        val SPOTLIGHT_SCREENSHOTS = booleanPreferencesKey("spotlight_screenshots")
        val SHELF_STATS = booleanPreferencesKey("shelf_stats")
        val SHELF_LOGOS = booleanPreferencesKey("shelf_logos")
        val GRID_TILE_SIZE = stringPreferencesKey("grid_tile_size")
        val GRID_NAMES = stringPreferencesKey("grid_names")
        // "_v2": Game art became the default (user 2026-12-07); the old key held Wallpaper for everyone, written with every save
        val GRID_BACKGROUND = stringPreferencesKey("grid_background_v2")
        val GRID_DIM = booleanPreferencesKey("grid_dim_not_installed")
        val ARTBOOK_PANEL_ART = stringPreferencesKey("artbook_panel_art")
        val ARTBOOK_LOGOS = booleanPreferencesKey("artbook_logos")
        val ARTBOOK_SPEED = stringPreferencesKey("artbook_speed")
        val ARTBOOK_SOURCES = booleanPreferencesKey("artbook_sources")
        val ARTBOOK_SYSTEMS = booleanPreferencesKey("artbook_systems")
        val STEAM_AUTO_SYNC = booleanPreferencesKey("steam_auto_sync")
        val STORE_HIDE_OWNED = booleanPreferencesKey("store_hide_owned")
        val HIDE_NOT_INSTALLED = booleanPreferencesKey("hide_not_installed")
        val AUTO_PLATFORMS = booleanPreferencesKey("auto_platforms")
        val SECOND_SCREEN = booleanPreferencesKey("second_screen")
        val PERF_OVERLAY = intPreferencesKey("perf_overlay")
        // "_v2": off became the default, the theme's wallpaper behind the Store (user 2026-12-07); the old key held on for everyone
        val STORE_ART_BACKGROUND = booleanPreferencesKey("store_art_background_v2")
        val DISCORD_RICH_PRESENCE = booleanPreferencesKey("discord_rich_presence")
        val SESSION_CARD = booleanPreferencesKey("notify_session_card")
        val PROGRESS_CARDS = booleanPreferencesKey("notify_progress_cards")
        val NOTIFICATION_SOUND = booleanPreferencesKey("notify_sound")
        val NOTIFICATION_TIME = stringPreferencesKey("notify_time")
        val UPDATE_CHECKS = booleanPreferencesKey("notify_update_checks")
        val EMULATOR_SYSTEMS = stringSetPreferencesKey("emulator_systems")
        val EMULATOR_GAMES = stringSetPreferencesKey("emulator_games")
        val EMULATOR_CUSTOM = stringSetPreferencesKey("emulator_custom")
        val PC_RUNNER_GAMES = stringSetPreferencesKey("pc_runner_games")
    }
}
