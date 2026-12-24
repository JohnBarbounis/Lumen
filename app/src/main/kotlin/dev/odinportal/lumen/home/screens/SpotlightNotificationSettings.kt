package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.settings.IdleScreenAfter
import dev.odinportal.lumen.home.shell.HOME_START_LAST_USED
import dev.odinportal.lumen.core.settings.NoticeTime
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.ui.SettingsItem

/** Settings > Spotlight's rows (Selene's Spotlight group: `SeleneCore.cs` Features, Group "Spotlight"). */
object SpotlightSettingsKeys {
    const val BACKGROUND_SHADE = "spotlight_background_shade"
    const val IDLE_SCREEN = "spotlight_idle_screen"
    const val CARD_PICTURES = "spotlight_card_pictures"
    const val EXPANDED_ARTWORK = "spotlight_expanded_artwork"
    const val ROW_POSITION = "spotlight_row_position"
    const val ACHIEVEMENTS = "spotlight_achievements"
    const val STATS = "spotlight_stats"

    /** A card's switch (Selene's `cardactivity`, `cardcaptures`...). */
    fun card(card: SpotlightCard): String = "spotlight_card_" + card.key

    /** Every card switch's key, in the row's order. */
    val CARDS: List<String> get() = SpotlightCard.entries.map(::card)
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
 * this device), and artwork expansion. [change] writes a new [SpotlightSettings].
 */
internal fun spotlightItems(
    settings: SpotlightSettings,
    cardAvailable: (SpotlightCard) -> Boolean,
    change: ((SpotlightSettings) -> SpotlightSettings) -> Unit,
): List<SettingsItem> = buildList {
    add(
        SettingsItem.Choice(
            key = SpotlightSettingsKeys.ROW_POSITION,
            label = "Game row position",
            options = listOf("Top", "Bottom"),
            selected = if (settings.bottomRow) 1 else 0,
            onSelect = { i -> change { it.copy(bottomRow = i == 1) } },
        ),
    )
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

/** The Spotlight, Notifications and start-up sound rows that differ from how Lumen ships. */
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
    if (s.bottomRow != d.bottomRow) add(SpotlightSettingsKeys.ROW_POSITION)
    if (s.achievements != d.achievements) add(SpotlightSettingsKeys.ACHIEVEMENTS)
    if (s.stats != d.stats) add(SpotlightSettingsKeys.STATS)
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
