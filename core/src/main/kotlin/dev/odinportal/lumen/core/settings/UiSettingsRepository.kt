package dev.odinportal.lumen.core.settings

import kotlinx.coroutines.flow.Flow

enum class UiSize(val scale: Float) { COMPACT(1.0f), DEFAULT(1.25f), LARGE(1.5f) }

enum class TextSize(val multiplier: Float) { P100(1.0f), P115(1.15f), P130(1.3f), P150(1.5f) }

data class UiSettings(
    val uiSize: UiSize = UiSize.DEFAULT,
    val textSize: TextSize = TextSize.P115,
    val reducedMotion: Boolean = false,
    val oledBlack: Boolean = false,
    /** Stronger text, opaque shades behind text over art and a thicker focus ring, through the theme's tokens. */
    val highContrast: Boolean = false,
    /** The battery's percentage inside its icon in the top bar (user, 2026-12-05). */
    val batteryPercent: Boolean = true,
    /** The top bar's clock and battery, each shown or not (Reddit, 2026-12: "optionally hide/show different UI items"). */
    val topBarClock: Boolean = true,
    val topBarBattery: Boolean = true,
    /** The top bar's source logos (All, GameNative, …): always, only while their name shows, or never (Reddit, 2026-12). */
    val sourceLogos: SourceLogos = SourceLogos.ALWAYS,
    /** The sticks' lights fade out at screen off and back in on wake (AYN, root) (user, 2026-12-09). */
    val stickLightFade: Boolean = true,
    /** How long the sticks' lights stay dark after a wake, in ms (0: as soon as the device allows, about 0.6 s; user, 2026-12-09: 1 s was too long). */
    val stickLightWakeDelayMs: Int = 0,
    /** The top bar's clock: 24-hour (true), 12-hour (false), or as Android's own setting has it (null) (user, 2026-12-05). */
    val clock24Hour: Boolean? = null,
    /** The bottom button guide: always shown, gone a moment after the last input, or never shown (user, 2026-12-07). */
    val buttonGuide: ButtonGuide = ButtonGuide.AUTO_HIDE,
    /** What Spotlight and Collection show behind the games (Selene's "Show"): the focused game's art, or the background only. */
    val homeBackground: HomeBackground = HomeBackground.GAME_ART,
    /** Selene's "Start-up sound" (`startsound`): the chime as Lumen starts. */
    val startUpSound: Boolean = true,
    val spotlight: SpotlightSettings = SpotlightSettings(),
    val library: LibrarySettings = LibrarySettings(),
    val gameLibrary: GameLibrarySettings = GameLibrarySettings(),
    val artBook: ArtBookSettings = ArtBookSettings(),
    val notifications: NotificationSettings = NotificationSettings(),
    /** A signed-in Steam account's owned games are fetched again by themselves when the list is old. */
    val steamAutoSync: Boolean = true,
    /** The Store leaves out games already in the library. */
    val storeHideOwned: Boolean = false,
    /** The home leaves out games that aren't installed (an owned Steam game that isn't on the device). */
    val hideNotInstalled: Boolean = false,
    /** Games get a platform tab of their own (each console's ROMs, PC, Android) without being put in one by hand. */
    val autoPlatforms: Boolean = false,
    /**
     * A second screen (the AYN Thor's lower panel) shows the focused or running game's art. On by default only on the Thor:
     * a device plugged into a TV can see the TV as a second screen, and games must go to the TV there.
     */
    val secondScreen: Boolean = DeviceModel.isThor,

    /** The performance overlay over games (root): 0 off, 1 frame rate only, up to 4 every figure. */
    val perfOverlay: Int = 0,
    /** The Store shows the focused game's art behind it. */
    val storeArtBackground: Boolean = false,
    /** Shares the title of the active game with Discord Rich Presence. */
    val discordRichPresence: Boolean = false,
)

/** Selene's Idle screen (`idle`): game art after this long without input, or never. */
/** When the bottom button guide shows. */
enum class ButtonGuide { ALWAYS, AUTO_HIDE, OFF }

/** When the top bar shows its source logos: always, only with the source's name (bar focused, or just after a switch), or never. */
enum class SourceLogos { ALWAYS, WITH_NAME, HIDDEN }

enum class IdleScreenAfter(val millis: Long?) { NEVER(null), MIN_5(5 * 60_000L), MIN_10(10 * 60_000L), MIN_20(20 * 60_000L) }

/** Selene's Spotlight group (`Features`, Group "Spotlight"): which cards lead the row, its shade and timers. */
data class SpotlightSettings(
    val capturesCard: Boolean = true,
    val activityCard: Boolean = true,
    val surpriseCard: Boolean = true,
    val newsCard: Boolean = true,
    val storeCard: Boolean = true,
    /** Selene's "Pictures under cards": a focused card's pictures (captures, recent games, headlines...) under it. */
    val cardPictures: Boolean = true,
    /** Show the selected game's wide artwork in Spotlight. */
    val expandedArtwork: Boolean = true,
    /** Place the game row below the game details instead of above them. */
    val bottomRow: Boolean = false,
    val idleScreen: IdleScreenAfter = IdleScreenAfter.NEVER,
    /** Selene's "Background shade" (`shade`): how much of the art's shade behind the text is drawn, 0 to 100 %. */
    val backgroundShade: Int = 100,
    /** The focused game's achievements block beside its buttons. */
    val achievements: Boolean = true,
    /** Playtime, last played and platform under the buttons. */
    val stats: Boolean = true,
    /** Retained for compatibility with existing settings backups. */
    val screenshots: Boolean = true,
)

/** Settings > Home Screen > Shelf: what the Shelf layout (Selene's Collection view) shows around its row of covers. */
data class LibrarySettings(
    /** The game's genres under its figures. */
    val genres: Boolean = true,
    /** The game's RetroAchievements progress at the right. */
    val achievements: Boolean = true,
    /** Playtime, last played, platform and release year above the covers. */
    val stats: Boolean = true,
    /** The game's logo above the covers; off, its name. */
    val logos: Boolean = true,
)

/** How big the Library layout's tiles are: [columns] more (or fewer) tiles a row than the screen's usual. */
enum class LibraryTileSize(val columns: Int) { SMALL(1), MEDIUM(0), LARGE(-1) }

/** When the Library layout's tiles show the game's name and status. */
enum class LibraryTileNames { FOCUSED, ALWAYS, OFF }

/** Settings > Home Screen > Library: the PS5-style grid. */
data class GameLibrarySettings(
    val tileSize: LibraryTileSize = LibraryTileSize.MEDIUM,
    val names: LibraryTileNames = LibraryTileNames.FOCUSED,
    /** Games that aren't installed are drawn faded. */
    val dimNotInstalled: Boolean = true,
)

/** How fast Art Book's carousel slides from panel to panel. */
enum class ArtBookSpeed(val slideMillis: Int) { SLOW(750), NORMAL(500), FAST(300) }

/** Settings > Home Screen > Art Book. */
data class ArtBookSettings(
    /** Source glyphs beside their names; off, each panel shows its name. */
    val logos: Boolean = true,
    val speed: ArtBookSpeed = ArtBookSpeed.NORMAL,
    /** A panel per game source (Steam, GameNative...). */
    val sources: Boolean = true,
    /** A panel per console the ROMs are for. */
    val systems: Boolean = true,
)

/** How long notices and the session card stay: a share of their usual time. */
enum class NoticeTime(val factor: Float) {
    SHORT(0.5f),
    NORMAL(1f),
    LONG(2f),
    ;

    /** [millis] (the usual time) at this length. */
    fun of(millis: Long): Long = (millis * factor).toLong()
}

/** Selene's Notifications group (`sessioncard`, `taskcards`, `updatecheck`) and its "Notification sound" (`notifysound`). */
data class NotificationSettings(
    val sessionCard: Boolean = true,
    /** The cards for game media and GameNative downloads. */
    val progressCards: Boolean = true,
    val sound: Boolean = true,
    val time: NoticeTime = NoticeTime.NORMAL,
    /** The daily check for a new Lumen and its notice. */
    val updateChecks: Boolean = true,
)

enum class HomeBackground { GAME_ART, BACKGROUND_ONLY }

/** Whether the user allowed game media downloads (Selene's DownloadConsent): asked once, Not now keeps them off. */
enum class MediaConsent { UNASKED, NOT_NOW, ALLOWED }

/**
 * What Lumen may download for the library. Downloads run while [consent] is [MediaConsent.ALLOWED], which a fresh
 * install starts with (no stored choice); a stored choice (Not now, Stop downloads, or an older install's unanswered
 * question) is kept. [gameArt] covers covers, backgrounds, logos and screenshots. [installedOnly] keeps art to installed
 * games (the rest show their source's own art). [paused] holds the background download queue (consent and the switches stay as they are).
 */
data class MediaDownloads(
    val consent: MediaConsent = MediaConsent.ALLOWED,
    val gameArt: Boolean = true,
    val paused: Boolean = false,
    val installedOnly: Boolean = false,
) {
    val allowed: Boolean get() = consent == MediaConsent.ALLOWED
    val artAllowed: Boolean get() = allowed && gameArt
}

interface UiSettingsRepository {
    val settings: Flow<UiSettings>
    suspend fun update(transform: (UiSettings) -> UiSettings)
}
