package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.SettingsItem

/**
 * Settings' groups (after Selene's `SettingsScreen.Listed` and its icons): the groups that hold Lumen settings, Home
 * first, then Recently Changed and Search.
 */
enum class SettingsGroup(val label: String, val icon: LumenIcon) {
    // Home first, then what changes the look and the games, accounts, alerts and sound, then the system; Search and
    // Recently Changed, which gather the rest, at the foot (user, 2026-12-07: "first one should be home")
    START_UP("Home Screen", LumenIcon.HOME),
    // each home layout's own settings, out of Home Screen, which they made long (user, 2026-12-10)
    LAYOUTS("Layouts", LumenIcon.APPS),
    LOOK("Theme and Display", LumenIcon.THEME),
    GAMES("Games and Emulators", LumenIcon.EMULATION),
    STORE("Store", LumenIcon.STORE),
    ACCOUNTS("Users and Accounts", LumenIcon.ACCOUNT),
    NOTIFICATIONS("Notifications", LumenIcon.NOTIFICATIONS),
    SOUND("Sound", LumenIcon.SOUND),
    ACCESSIBILITY("Accessibility", LumenIcon.ACCESSIBILITY),
    DOWNLOADS("Art and Downloads", LumenIcon.DOWNLOADING),
    ADVANCED("System", LumenIcon.SETTINGS),
    CHANGED("Recently Changed", LumenIcon.HISTORY),
    SEARCH("Search", LumenIcon.SEARCH),
    ;

    /** A group of settings rows (not Search or Changed, which gather them). */
    val holdsSettings: Boolean get() = this != SEARCH && this != CHANGED

    /** The group row's focus key (and test tag). */
    val key: String get() = GROUP_KEY_PREFIX + name.lowercase()

    companion object {
        const val GROUP_KEY_PREFIX = "settings_group:"

        fun fromKey(key: String?): SettingsGroup? =
            if (key == null || !key.startsWith(GROUP_KEY_PREFIX)) null else entries.firstOrNull { it.key == key }
    }
}

/** A run of rows in a group under [title] (no heading when null), in Selene's order (`SettingsScreen.Sections`). */
class SettingsSection(val title: String?, val keys: List<String>)

/** Where every Lumen setting lives: its group, and the section within it. A row not listed here goes under Advanced > More. */
val SETTINGS_LAYOUT: Map<SettingsGroup, List<SettingsSection>> = linkedMapOf(
    SettingsGroup.ACCESSIBILITY to listOf(
        SettingsSection("Display", listOf("text_size", SettingsKeys.HIGH_CONTRAST, "reduced_motion")),
        SettingsSection("Controller", listOf("swap_ab")),
    ),
    SettingsGroup.ACCOUNTS to listOf(
        SettingsSection("Steam", listOf(SettingsKeys.STEAM_ACCOUNT, SettingsKeys.STEAM_PROFILE_ACCOUNT, SettingsKeys.STEAM_FAMILY, SettingsKeys.STEAM_WEB_API_KEY, SettingsKeys.STEAM_WEB_API_KEY_REMOVE, SettingsKeys.STEAM_AUTO_SYNC, SettingsKeys.STEAM_SIGN_OUT)),
        SettingsSection("RetroAchievements", listOf(SettingsKeys.RA_ACCOUNT, SettingsKeys.RA_SIGN_OUT)),
        SettingsSection("Discord", listOf(SettingsKeys.DISCORD_ACCOUNT, SettingsKeys.DISCORD_PRESENCE, SettingsKeys.DISCORD_SIGN_OUT)),
        SettingsSection("Profiles", listOf(SettingsKeys.PROFILES, SettingsKeys.PROFILE_EDIT, SettingsKeys.WHO_AT_START)),
    ),
    SettingsGroup.START_UP to listOf(
        SettingsSection(
            "Home",
            listOf("use_as_home", "home_view", SettingsKeys.HOME_START_TAB, SettingsKeys.HOME_START_FILTER, SettingsKeys.TAB_ORDER, SettingsKeys.COLLECTION_ORDER),
        ),
        // what the home shows and what the top bar holds live here, where they're looked for (user, 2026-12-10: "I expect a
        // setting in Home Screen but it's not there")
        SettingsSection(
            "Games shown",
            listOf(SettingsKeys.HIDE_NOT_INSTALLED, SettingsKeys.HIDDEN_GAMES, SettingsKeys.PLATFORMS, SettingsKeys.COLLECTIONS, "play_trailers"),
        ),
        SettingsSection(
            "Top bar",
            listOf(SettingsKeys.TOP_BAR_CLOCK, SettingsKeys.CLOCK_24_HOUR, SettingsKeys.TOP_BAR_BATTERY, "battery_percent", SettingsKeys.SOURCE_LOGOS),
        ),
        SettingsSection("Start-up", listOf(SettingsKeys.START_UP_ANIMATION, SettingsKeys.START_UP_SOUND)),
    ),
    SettingsGroup.LAYOUTS to listOf(
        // a section per layout (user, 2026-12-07)
        SettingsSection(
            "Spotlight",
            listOf(
                "spotlight_order", SpotlightSettingsKeys.BACKGROUND_SHADE, SpotlightSettingsKeys.ACHIEVEMENTS,
                SpotlightSettingsKeys.STATS, SpotlightSettingsKeys.SCREENSHOTS, SpotlightSettingsKeys.EXPANDED_ARTWORK, SpotlightSettingsKeys.TRAILER_DELAY,
                SpotlightSettingsKeys.IDLE_SCREEN,
            ),
        ),
        SettingsSection("Spotlight cards", SpotlightSettingsKeys.CARDS + SpotlightSettingsKeys.CARD_PICTURES),
        SettingsSection("Library", listOf(GridSettingsKeys.TILE_SIZE, GridSettingsKeys.NAMES, GridSettingsKeys.BACKGROUND, GridSettingsKeys.DIM)),
        SettingsSection(
            "Shelf",
            listOf(LibrarySettingsKeys.LOGOS, LibrarySettingsKeys.STATS, LibrarySettingsKeys.GENRES, LibrarySettingsKeys.ACHIEVEMENTS, LibrarySettingsKeys.TRAILERS),
        ),
        SettingsSection(
            "Art Book",
            listOf(ArtBookSettingsKeys.PANEL_ART, ArtBookSettingsKeys.LOGOS, ArtBookSettingsKeys.SPEED, ArtBookSettingsKeys.SOURCES, ArtBookSettingsKeys.SYSTEMS),
        ),
    ),
    SettingsGroup.GAMES to listOf(
        SettingsSection("Game sources", listOf(SettingsKeys.GAME_SOURCES, SettingsKeys.IMPORT_ES_DE)),
        // only systems with more than one emulator installed have a row
        SettingsSection(
            "Emulators",
            listOf(SettingsKeys.CUSTOM_EMULATORS) + Emulation.systems.filterNot { it.id == "ps3" }.map { SettingsKeys.emulator(it.id) },
        ),
        SettingsSection("Launching", listOf("launch_cover")),
    ),
    SettingsGroup.STORE to listOf(
        SettingsSection(null, listOf(SettingsKeys.STORE_START_TAB, "store_trailers", SettingsKeys.STORE_HIDE_OWNED, SettingsKeys.STORE_ART_BACKGROUND, "store_currency")),
    ),
    SettingsGroup.NOTIFICATIONS to listOf(
        SettingsSection(
            null,
            listOf(
                NotificationSettingsKeys.SESSION_CARD, NotificationSettingsKeys.PROGRESS_CARDS, "gamenative_downloads",
                NotificationSettingsKeys.UPDATE_CHECKS, NotificationSettingsKeys.SOUND, NotificationSettingsKeys.TIME,
            ),
        ),
    ),
    SettingsGroup.SOUND to listOf(
        SettingsSection("Music", listOf("music_volume", SettingsKeys.BACKGROUND_MUSIC, SettingsKeys.TRAILER_SOUND, "songs_without_trailers")),
        SettingsSection(
            "Sound effects",
            listOf(SettingsKeys.INTERFACE_SOUNDS, SettingsKeys.SOUND_VOLUME),
        ),
    ),
    SettingsGroup.LOOK to listOf(
        SettingsSection("Theme and wallpaper", listOf("theme", "wallpaper_picture", "wallpapers_folder", "wallpapers_clear", "shuffle_wallpapers", "oled_black")),
        SettingsSection("Display", listOf("ui_size", "refresh_rate", SettingsKeys.SECOND_SCREEN, SettingsKeys.PARALLAX, SettingsKeys.PARALLAX_STRENGTH)),
        SettingsSection("Controls", listOf(SettingsKeys.HINTS_AUTO_HIDE)),
    ),
    SettingsGroup.DOWNLOADS to listOf(
        SettingsSection("Art", listOf(SettingsKeys.STEAMGRIDDB_KEY, SettingsKeys.STEAMGRIDDB_REMOVE, SettingsKeys.ART_SERVER)),
        SettingsSection(
            "Downloads",
            listOf(
                DownloadSettingsKeys.STATUS, DownloadSettingsKeys.MEDIA, DownloadSettingsKeys.PAUSE,
                DownloadSettingsKeys.GAME_ART, DownloadSettingsKeys.TRAILERS, DownloadSettingsKeys.INSTALLED_ONLY,
                DownloadSettingsKeys.TRAILER_CACHE, DownloadSettingsKeys.CLEAR,
            ),
        ),
    ),
    SettingsGroup.ADVANCED to listOf(
        SettingsSection("System software", listOf("check_updates", "about")),
        SettingsSection("Setup", listOf("setup_check", "usage_access", SettingsKeys.SYSTEM_STATUS)),
        SettingsSection("Power saving", listOf("battery_saver")),
        SettingsSection("Stick lights", listOf(SettingsKeys.STICK_LIGHT_FADE, SettingsKeys.STICK_LIGHT_DELAY)),
        SettingsSection("Backup and restore", listOf("back_up", "restore")),
        SettingsSection("Help", listOf(SettingsKeys.REPORT_PROBLEM)),
        SettingsSection("Reset", listOf(SettingsKeys.RESET)),
    ),
)

private val LISTED_KEYS: Set<String> = SETTINGS_LAYOUT.values.flatMap { sections -> sections.flatMap { it.keys } }.toSet()

/** The group a setting row lives in (Advanced for a row not listed). */
fun settingsGroupOf(key: String): SettingsGroup =
    SETTINGS_LAYOUT.entries.firstOrNull { (_, sections) -> sections.any { key in it.keys } }?.key ?: SettingsGroup.ADVANCED

/** The section a setting row lives in, if its group has sections. */
fun settingsSectionOf(key: String): String? =
    SETTINGS_LAYOUT.values.firstNotNullOfOrNull { sections -> sections.firstOrNull { key in it.keys } }?.title ?: if (key in LISTED_KEYS) null else MORE

private const val MORE = "More"

/**
 * [group]'s rows from [items] (every setting, no headings): each section's heading over the rows it has. Changed holds the
 * rows in [changed], under the name of the group each is in; Search has no rows.
 */
fun settingsRowsFor(group: SettingsGroup, items: List<SettingsItem>, changed: Set<String> = emptySet()): List<SettingsItem> {
    if (group == SettingsGroup.SEARCH) return emptyList()
    if (group == SettingsGroup.CHANGED) {
        if (changed.isEmpty()) return emptyList()
        return SettingsGroup.entries.flatMap { home ->
            val rows = if (home == SettingsGroup.CHANGED) emptyList() else settingsRowsFor(home, items).filter { it !is SettingsItem.Header && it.key in changed }
            if (rows.isEmpty()) emptyList() else listOf(SettingsItem.Header(home.label)) + rows
        }
    }
    val byKey = items.associateBy { it.key }
    val rows = SETTINGS_LAYOUT[group].orEmpty().flatMap { section ->
        val present = section.keys.mapNotNull(byKey::get)
        if (present.isEmpty()) emptyList() else listOfNotNull(section.title?.let { SettingsItem.Header(it) }) + present
    }
    if (group != SettingsGroup.ADVANCED) return rows
    val unlisted = items.filter { it.key !in LISTED_KEYS && it !is SettingsItem.Header }
    return if (unlisted.isEmpty()) rows else rows + SettingsItem.Header(MORE) + unlisted
}
