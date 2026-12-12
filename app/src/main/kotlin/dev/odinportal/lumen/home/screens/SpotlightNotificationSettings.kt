package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.settings.ArtBookPanelArt
import dev.odinportal.lumen.core.settings.ArtBookSettings
import dev.odinportal.lumen.core.settings.ArtBookSpeed
import dev.odinportal.lumen.core.settings.GameLibrarySettings
import dev.odinportal.lumen.core.settings.IdleScreenAfter
import dev.odinportal.lumen.core.settings.LibraryBackground
import dev.odinportal.lumen.core.settings.LibrarySettings
import dev.odinportal.lumen.core.settings.LibraryTileNames
import dev.odinportal.lumen.core.settings.LibraryTileSize
import dev.odinportal.lumen.home.shell.HOME_START_LAST_USED
import dev.odinportal.lumen.core.settings.NoticeTime
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.TrailerDelay
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.ui.SettingsItem

/** Settings > Spotlight's rows (Selene's Spotlight group: `SeleneCore.cs` Features, Group "Spotlight"). */
object SpotlightSettingsKeys {
    const val BACKGROUND_SHADE = "spotlight_background_shade"
    const val IDLE_SCREEN = "spotlight_idle_screen"
    const val CARD_PICTURES = "spotlight_card_pictures"
    const val EXPANDED_ARTWORK = "spotlight_expanded_artwork"
    const val TRAILER_DELAY = "spotlight_trailer_delay"
    const val ACHIEVEMENTS = "spotlight_achievements"
    const val STATS = "spotlight_stats"
    const val SCREENSHOTS = "spotlight_screenshots"

    /** A card's switch (Selene's `cardactivity`, `cardcaptures`...). */
    fun card(card: SpotlightCard): String = "spotlight_card_" + card.key

    /** Every card switch's key, in the row's order. */
    val CARDS: List<String> get() = SpotlightCard.entries.map(::card)
}

/** Settings > Home Screen > Shelf's rows (the Shelf layout, Selene's Collection view; its keys predate the rename). */
object LibrarySettingsKeys {
    const val TRAILERS = "library_trailers"
    const val GENRES = "library_genres"
    const val ACHIEVEMENTS = "library_achievements"
    const val STATS = "shelf_stats"
    const val LOGOS = "shelf_logos"
}

/** Settings > Home Screen > Library's rows (the PS5-style grid). */
object GridSettingsKeys {
    const val TILE_SIZE = "grid_tile_size"
    const val NAMES = "grid_names"
    const val BACKGROUND = "grid_background"
    const val DIM = "grid_dim_not_installed"
}

/** Settings > Home Screen > Art Book's rows. */
object ArtBookSettingsKeys {
    const val PANEL_ART = "artbook_panel_art"
    const val LOGOS = "artbook_logos"
    const val SPEED = "artbook_speed"
    const val SOURCES = "artbook_sources"
    const val SYSTEMS = "artbook_systems"
}

/** Settings > Notifications' rows (Selene's Notifications group and its "Notification sound"). */
object NotificationSettingsKeys {
    const val SESSION_CARD = "notify_session_card"
    const val PROGRESS_CARDS = "notify_progress_cards"
    const val UPDATE_CHECKS = "notify_update_checks"
    const val SOUND = "notify_sound"
    const val TIME = "notify_time"
}

/** Whether Settings lets this card lead Spotlight's row. */
fun SpotlightCard.shownBy(settings: SpotlightSettings): Boolean = when (this) {
    SpotlightCard.CAPTURES -> settings.capturesCard
    SpotlightCard.ACTIVITY -> settings.activityCard
    SpotlightCard.SURPRISE -> settings.surpriseCard
    SpotlightCard.NEWS -> settings.newsCard
    SpotlightCard.STORE -> settings.storeCard
}

/** [settings] with [card]'s switch set to [on]. */
fun SpotlightSettings.withCard(card: SpotlightCard, on: Boolean): SpotlightSettings = when (card) {
    SpotlightCard.CAPTURES -> copy(capturesCard = on)
    SpotlightCard.ACTIVITY -> copy(activityCard = on)
    SpotlightCard.SURPRISE -> copy(surpriseCard = on)
    SpotlightCard.NEWS -> copy(newsCard = on)
    SpotlightCard.STORE -> copy(storeCard = on)
}

internal fun TrailerDelay.label(): String = when (this) {
    TrailerDelay.S1 -> "1 second"
    TrailerDelay.S2_5 -> "2.5 seconds"
    TrailerDelay.S5 -> "5 seconds"
    TrailerDelay.NEVER -> "Never"
}

internal fun IdleScreenAfter.label(): String = when (this) {
    IdleScreenAfter.NEVER -> "Never"
    IdleScreenAfter.MIN_5 -> "5 minutes"
    IdleScreenAfter.MIN_10 -> "10 minutes"
    IdleScreenAfter.MIN_20 -> "20 minutes"
}

internal fun NoticeTime.label(): String = when (this) {
    NoticeTime.SHORT -> "Short"
    NoticeTime.NORMAL -> "Normal"
    NoticeTime.LONG -> "Long"
}

internal const val SHADE_STEP = 25

/**
 * Settings > Spotlight: its shade and idle screen, the cards that lead it (those [cardAvailable] on
 * this device), artwork expansion and the trailer delay. [change] writes a new [SpotlightSettings].
 */
internal fun spotlightItems(
    settings: SpotlightSettings,
    cardAvailable: (SpotlightCard) -> Boolean,
    change: ((SpotlightSettings) -> SpotlightSettings) -> Unit,
): List<SettingsItem> = buildList {
    add(
        SettingsItem.Choice(
            key = SpotlightSettingsKeys.BACKGROUND_SHADE,
            label = "Background shade",
            about = "How much the art darkens behind text.",
            options = volumeOptions(SHADE_STEP),
            selected = volumeIndex(settings.backgroundShade, SHADE_STEP),
            onSelect = { i -> change { it.copy(backgroundShade = i * SHADE_STEP) } },
            slider = true,
        ),
    )
    add(
        SettingsItem.Toggle(
            key = SpotlightSettingsKeys.ACHIEVEMENTS,
            label = "Achievements",
            checked = settings.achievements,
            onToggle = { on -> change { it.copy(achievements = on) } },
        ),
    )
    add(
        SettingsItem.Toggle(
            key = SpotlightSettingsKeys.STATS,
            label = "Game stats",
            about = "Playtime, last played and platform.",
            checked = settings.stats,
            onToggle = { on -> change { it.copy(stats = on) } },
        ),
    )
    add(
        SettingsItem.Toggle(
            key = SpotlightSettingsKeys.SCREENSHOTS,
            label = "Screenshots",
            checked = settings.screenshots,
            onToggle = { on -> change { it.copy(screenshots = on) } },
        ),
    )
    // no Idle screen row: the screensaver is off (user, 2026-12-05; the device's screen goes off after a minute)
    SpotlightCard.entries.filter(cardAvailable).forEach { card ->
        add(
            SettingsItem.Toggle(
                key = SpotlightSettingsKeys.card(card),
                label = card.title + " card",
                checked = card.shownBy(settings),
                onToggle = { on -> change { it.withCard(card, on) } },
            ),
        )
    }
    add(
        SettingsItem.Toggle(
            key = SpotlightSettingsKeys.CARD_PICTURES,
            label = "Pictures under cards",
            checked = settings.cardPictures,
            onToggle = { on -> change { it.copy(cardPictures = on) } },
        ),
    )
    add(
        SettingsItem.Toggle(
            key = SpotlightSettingsKeys.EXPANDED_ARTWORK,
            label = "Expand game artwork",
            checked = settings.expandedArtwork,
            onToggle = { on -> change { it.copy(expandedArtwork = on) } },
        ),
    )
    add(
        SettingsItem.Choice(
            key = SpotlightSettingsKeys.TRAILER_DELAY,
            label = "Trailer delay",
            about = "Controls automatic trailers in Shelf and Art Book.",
            options = TrailerDelay.entries.map { it.label() },
            selected = settings.trailerDelay.ordinal,
            onSelect = { i -> change { it.copy(trailerDelay = TrailerDelay.entries[i]) } },
        ),
    )
}

/** Opens on's first choice, before each source tab. */
internal const val START_TAB_LAST_USED = "Last used"

/**
 * Settings > Start-up's own rows: the source tab and filter the home opens on, and Spotlight's fly-in. [tab] is a source
 * tab's name or [HOME_START_LAST_USED]; [filter] a built-in filter's name.
 */
internal fun startUpItems(
    tab: String,
    filter: String,
    animation: Boolean,
    setTab: (String) -> Unit,
    setFilter: (String) -> Unit,
    setAnimation: (Boolean) -> Unit,
): List<SettingsItem> = listOf(
    SettingsItem.Choice(
        key = SettingsKeys.HOME_START_TAB,
        label = "Opens on",
        options = listOf(START_TAB_LAST_USED) + SourceTab.entries.map { it.label },
        selected = if (tab == HOME_START_LAST_USED) 0 else SourceTab.entries.indexOfFirst { it.name == tab }.coerceAtLeast(0) + 1,
        onSelect = { i -> setTab(if (i == 0) HOME_START_LAST_USED else SourceTab.entries[i - 1].name) },
    ),
    SettingsItem.Choice(
        key = SettingsKeys.HOME_START_FILTER,
        label = "Starting filter",
        options = HomeFilter.entries.map { it.label },
        selected = (HomeFilter.entries.firstOrNull { it.name == filter } ?: HomeFilter.ALL).ordinal,
        onSelect = { i -> setFilter(HomeFilter.entries[i].name) },
    ),
    SettingsItem.Toggle(
        key = SettingsKeys.START_UP_ANIMATION,
        label = "Start-up animation",
        checked = animation,
        onToggle = setAnimation,
    ),
)

internal fun LibraryTileSize.label(): String = when (this) {
    LibraryTileSize.SMALL -> "Small"
    LibraryTileSize.MEDIUM -> "Medium"
    LibraryTileSize.LARGE -> "Large"
}

internal fun LibraryTileNames.label(): String = when (this) {
    LibraryTileNames.FOCUSED -> "Selected game"
    LibraryTileNames.ALWAYS -> "Every game"
    LibraryTileNames.OFF -> "Off"
}

internal fun LibraryBackground.label(): String = when (this) {
    LibraryBackground.WALLPAPER -> "Wallpaper"
    LibraryBackground.GAME_ART -> "Game art"
}

internal fun ArtBookPanelArt.label(): String = when (this) {
    ArtBookPanelArt.THEME -> "Theme art"
    ArtBookPanelArt.GAMES -> "Game art"
}

internal fun ArtBookSpeed.label(): String = when (this) {
    ArtBookSpeed.SLOW -> "Slow"
    ArtBookSpeed.NORMAL -> "Normal"
    ArtBookSpeed.FAST -> "Fast"
}

/** Settings > Home Screen > Library: the grid's tiles, names, background and faded games. */
internal fun gridItems(
    settings: GameLibrarySettings,
    change: ((GameLibrarySettings) -> GameLibrarySettings) -> Unit,
): List<SettingsItem> = listOf(
    SettingsItem.Choice(
        key = GridSettingsKeys.TILE_SIZE,
        label = "Tile size",
        options = LibraryTileSize.entries.map { it.label() },
        selected = settings.tileSize.ordinal,
        onSelect = { i -> change { it.copy(tileSize = LibraryTileSize.entries[i]) } },
    ),
    SettingsItem.Choice(
        key = GridSettingsKeys.NAMES,
        label = "Game names",
        options = LibraryTileNames.entries.map { it.label() },
        selected = settings.names.ordinal,
        onSelect = { i -> change { it.copy(names = LibraryTileNames.entries[i]) } },
    ),
    SettingsItem.Choice(
        key = GridSettingsKeys.BACKGROUND,
        label = "Background",
        options = LibraryBackground.entries.map { it.label() },
        selected = settings.background.ordinal,
        onSelect = { i -> change { it.copy(background = LibraryBackground.entries[i]) } },
    ),
    SettingsItem.Toggle(
        key = GridSettingsKeys.DIM,
        label = "Fade games not installed",
        checked = settings.dimNotInstalled,
        onToggle = { on -> change { it.copy(dimNotInstalled = on) } },
    ),
)

/** Settings > Home Screen > Art Book: its panels' art, logos, speed and which panels it has. */
internal fun artBookItems(
    settings: ArtBookSettings,
    change: ((ArtBookSettings) -> ArtBookSettings) -> Unit,
): List<SettingsItem> = listOf(
    SettingsItem.Choice(
        key = ArtBookSettingsKeys.PANEL_ART,
        label = "Panel art",
        options = ArtBookPanelArt.entries.map { it.label() },
        selected = settings.panelArt.ordinal,
        onSelect = { i -> change { it.copy(panelArt = ArtBookPanelArt.entries[i]) } },
    ),
    SettingsItem.Toggle(
        key = ArtBookSettingsKeys.LOGOS,
        label = "Logos",
        about = "Off: each panel shows its name.",
        checked = settings.logos,
        onToggle = { on -> change { it.copy(logos = on) } },
    ),
    SettingsItem.Choice(
        key = ArtBookSettingsKeys.SPEED,
        label = "Scroll speed",
        options = ArtBookSpeed.entries.map { it.label() },
        selected = settings.speed.ordinal,
        onSelect = { i -> change { it.copy(speed = ArtBookSpeed.entries[i]) } },
    ),
    SettingsItem.Toggle(
        key = ArtBookSettingsKeys.SOURCES,
        label = "Game source panels",
        checked = settings.sources,
        onToggle = { on -> change { it.copy(sources = on) } },
    ),
    SettingsItem.Toggle(
        key = ArtBookSettingsKeys.SYSTEMS,
        label = "Console panels",
        checked = settings.systems,
        onToggle = { on -> change { it.copy(systems = on) } },
    ),
)

/** Settings > Home Screen > Shelf's own rows: what the Shelf layout shows around its covers. */
internal fun libraryItems(
    settings: LibrarySettings,
    change: ((LibrarySettings) -> LibrarySettings) -> Unit,
): List<SettingsItem> = listOf(
    SettingsItem.Toggle(
        key = LibrarySettingsKeys.LOGOS,
        label = "Game logos",
        about = "Off: the game's name.",
        checked = settings.logos,
        onToggle = { on -> change { it.copy(logos = on) } },
    ),
    SettingsItem.Toggle(
        key = LibrarySettingsKeys.STATS,
        label = "Game stats",
        checked = settings.stats,
        onToggle = { on -> change { it.copy(stats = on) } },
    ),
    SettingsItem.Toggle(
        key = LibrarySettingsKeys.TRAILERS,
        label = "Trailers",
        checked = settings.trailers,
        onToggle = { on -> change { it.copy(trailers = on) } },
    ),
    SettingsItem.Toggle(
        key = LibrarySettingsKeys.GENRES,
        label = "Genres",
        checked = settings.genres,
        onToggle = { on -> change { it.copy(genres = on) } },
    ),
    SettingsItem.Toggle(
        key = LibrarySettingsKeys.ACHIEVEMENTS,
        label = "Achievements",
        checked = settings.achievements,
        onToggle = { on -> change { it.copy(achievements = on) } },
    ),
)

/** Settings > Notifications' own rows; Update notifications only where Lumen checks for updates ([updates]). */
internal fun notificationItems(
    settings: NotificationSettings,
    updates: Boolean,
    change: ((NotificationSettings) -> NotificationSettings) -> Unit,
): List<SettingsItem> = listOfNotNull(
    SettingsItem.Toggle(
        key = NotificationSettingsKeys.SESSION_CARD,
        label = "Session card",
        about = "How long you played, after a game closes.",
        checked = settings.sessionCard,
        onToggle = { on -> change { it.copy(sessionCard = on) } },
    ),
    SettingsItem.Toggle(
        key = NotificationSettingsKeys.PROGRESS_CARDS,
        label = "Progress cards",
        about = "Game media and GameNative downloads.",
        checked = settings.progressCards,
        onToggle = { on -> change { it.copy(progressCards = on) } },
    ),
    if (updates) {
        SettingsItem.Toggle(
            key = NotificationSettingsKeys.UPDATE_CHECKS,
            label = "Update notifications",
            about = "Checks for a new Lumen once a day.",
            checked = settings.updateChecks,
            onToggle = { on -> change { it.copy(updateChecks = on) } },
        )
    } else {
        null
    },
    SettingsItem.Toggle(
        key = NotificationSettingsKeys.SOUND,
        label = "Notification sound",
        checked = settings.sound,
        onToggle = { on -> change { it.copy(sound = on) } },
    ),
    SettingsItem.Choice(
        key = NotificationSettingsKeys.TIME,
        label = "Notification time",
        options = NoticeTime.entries.map { it.label() },
        selected = settings.time.ordinal,
        onSelect = { i -> change { it.copy(time = NoticeTime.entries[i]) } },
    ),
)

/** The Spotlight, Library, Notifications and start-up sound rows that differ from how Lumen ships. */
internal fun changedSpotlightAndNotifications(settings: UiSettings): Set<String> = buildSet {
    val ui = UiSettings()
    if (settings.startUpSound != ui.startUpSound) add(SettingsKeys.START_UP_SOUND)
    val s = settings.spotlight
    val d = ui.spotlight
    if (s.backgroundShade != d.backgroundShade) add(SpotlightSettingsKeys.BACKGROUND_SHADE)
    if (s.idleScreen != d.idleScreen) add(SpotlightSettingsKeys.IDLE_SCREEN)
    SpotlightCard.entries.forEach { card -> if (card.shownBy(s) != card.shownBy(d)) add(SpotlightSettingsKeys.card(card)) }
    if (s.cardPictures != d.cardPictures) add(SpotlightSettingsKeys.CARD_PICTURES)
    if (s.expandedArtwork != d.expandedArtwork) add(SpotlightSettingsKeys.EXPANDED_ARTWORK)
    if (s.trailerDelay != d.trailerDelay) add(SpotlightSettingsKeys.TRAILER_DELAY)
    if (s.achievements != d.achievements) add(SpotlightSettingsKeys.ACHIEVEMENTS)
    if (s.stats != d.stats) add(SpotlightSettingsKeys.STATS)
    if (s.screenshots != d.screenshots) add(SpotlightSettingsKeys.SCREENSHOTS)
    val l = settings.library
    val ld = ui.library
    if (l.trailers != ld.trailers) add(LibrarySettingsKeys.TRAILERS)
    if (l.genres != ld.genres) add(LibrarySettingsKeys.GENRES)
    if (l.achievements != ld.achievements) add(LibrarySettingsKeys.ACHIEVEMENTS)
    if (l.stats != ld.stats) add(LibrarySettingsKeys.STATS)
    if (l.logos != ld.logos) add(LibrarySettingsKeys.LOGOS)
    val g = settings.gameLibrary
    val gd = ui.gameLibrary
    if (g.tileSize != gd.tileSize) add(GridSettingsKeys.TILE_SIZE)
    if (g.names != gd.names) add(GridSettingsKeys.NAMES)
    if (g.background != gd.background) add(GridSettingsKeys.BACKGROUND)
    if (g.dimNotInstalled != gd.dimNotInstalled) add(GridSettingsKeys.DIM)
    val a = settings.artBook
    val ad = ui.artBook
    if (a.panelArt != ad.panelArt) add(ArtBookSettingsKeys.PANEL_ART)
    if (a.logos != ad.logos) add(ArtBookSettingsKeys.LOGOS)
    if (a.speed != ad.speed) add(ArtBookSettingsKeys.SPEED)
    if (a.sources != ad.sources) add(ArtBookSettingsKeys.SOURCES)
    if (a.systems != ad.systems) add(ArtBookSettingsKeys.SYSTEMS)
    if (settings.steamAutoSync != ui.steamAutoSync) add(SettingsKeys.STEAM_AUTO_SYNC)
    if (settings.storeHideOwned != ui.storeHideOwned) add(SettingsKeys.STORE_HIDE_OWNED)
    if (settings.hideNotInstalled != ui.hideNotInstalled) add(SettingsKeys.HIDE_NOT_INSTALLED)
    if (settings.secondScreen != ui.secondScreen) add(SettingsKeys.SECOND_SCREEN)
    if (settings.storeArtBackground != ui.storeArtBackground) add(SettingsKeys.STORE_ART_BACKGROUND)
    if (settings.discordRichPresence != ui.discordRichPresence) add(SettingsKeys.DISCORD_PRESENCE)
    val n = settings.notifications
    val nd = ui.notifications
    if (n.sessionCard != nd.sessionCard) add(NotificationSettingsKeys.SESSION_CARD)
    if (n.progressCards != nd.progressCards) add(NotificationSettingsKeys.PROGRESS_CARDS)
    if (n.updateChecks != nd.updateChecks) add(NotificationSettingsKeys.UPDATE_CHECKS)
    if (n.sound != nd.sound) add(NotificationSettingsKeys.SOUND)
    if (n.time != nd.time) add(NotificationSettingsKeys.TIME)
}
