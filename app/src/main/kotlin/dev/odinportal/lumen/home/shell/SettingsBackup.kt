package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.metadata.RetroAchievementsKeys
import dev.odinportal.lumen.core.session.BackedUpSession
import dev.odinportal.lumen.core.settings.ArtBookSettings
import dev.odinportal.lumen.core.settings.GameLibrarySettings
import dev.odinportal.lumen.core.settings.LibrarySettings
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.display.RefreshPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lumen's settings, favourites, hidden games, collections and play history, for a new device or after a reset. No sign-ins, keys or folder grants
 * (the RetroAchievements username only, never its key):
 * those stay on the device they were made on (Android wouldn't honour a folder grant elsewhere anyway).
 */
data class SettingsBackup(
    val swapConfirmBack: Boolean,
    val homeMode: HomeMode,
    val interfaceSounds: Boolean,
    val soundVolume: Int,
    val trailerSound: Boolean,
    val storeTrailers: Boolean = true,
    val storeStartTab: Int = 0,
    val gameSongs: Boolean,
    val songsWithoutTrailers: Boolean,
    val musicVolume: Int,
    val backgroundMusic: Boolean = true,
    val spotlightOrder: SpotlightOrder,
    val collectionOrder: CollectionOrder = ShellPreferenceDefaults.COLLECTION_ORDER,
    val batterySaver: BatterySaver,
    val refreshPolicy: RefreshPolicy,
    val homeStartTab: String = ShellPreferenceDefaults.HOME_START_TAB,
    val homeStartFilter: String = ShellPreferenceDefaults.HOME_START_FILTER,
    val startUpAnimation: Boolean = ShellPreferenceDefaults.START_UP_ANIMATION,
    val loadingScreen: Boolean = ShellPreferenceDefaults.LOADING_SCREEN,
    val ui: UiSettings,
    val downloads: MediaDownloads?,
    val favourites: Set<String>,
    val hidden: Set<String>,
    /** The emulator chosen for each system and game. */
    val emulators: EmulatorChoices = EmulatorChoices(),
    /** The player's own collections (game ids not on this device are kept, and show once the game does). */
    val collections: List<GameCollection> = emptyList(),
    /**
     * The parent's PIN for kids' profiles as its salted hash (never the PIN), or null with none set. Restoring keeps a PIN
     * already set on the device; the file is the user's own, kept where they choose.
     */
    val parentalPin: String? = null,
    /** The RetroAchievements username, to fill in its sign-in after a restore. Never the Web API key. */
    val retroAchievementsUser: String? = null,
    /** The finished play sessions (game, when, how long). A restore adds the ones the device lacks and never removes any. */
    val playHistory: List<BackedUpSession> = emptyList(),
) {
    fun toJson(): String = JSONObject()
        .put("lumenBackup", VERSION)
        .put("shell", JSONObject()
            .put("swapConfirmBack", swapConfirmBack)
            .put("homeMode", homeMode.storageId)
            .put("interfaceSounds", interfaceSounds)
            .put("soundVolume", soundVolume)
            .put("trailerSound", trailerSound)
            .put("storeTrailers", storeTrailers)
            .put("storeStartTab", storeStartTab)
            .put("gameSongs", gameSongs)
            .put("songsWithoutTrailers", songsWithoutTrailers)
            .put("musicVolume", musicVolume)
            .put("backgroundMusic", backgroundMusic)
            .put("spotlightOrder", spotlightOrder.name)
            .put("collectionOrder", collectionOrder.name)
            .put("batterySaver", batterySaver.name)
            .put("refreshPolicy", refreshPolicy.name)
            .put("homeStartTab", homeStartTab)
            .put("homeStartFilter", homeStartFilter)
            .put("startUpAnimation", startUpAnimation)
            .put("loadingScreen", loadingScreen))
        .put("ui", JSONObject()
            .put("uiSize", ui.uiSize.name)
            .put("textSize", ui.textSize.name)
            .put("reducedMotion", ui.reducedMotion)
            .put("oledBlack", ui.oledBlack)
            .put("highContrast", ui.highContrast)
            .put("batteryPercent", ui.batteryPercent)
            .put("topBarClock", ui.topBarClock)
            .put("topBarBattery", ui.topBarBattery)
            .put("sourceLogos", ui.sourceLogos.name)
            .put("stickLightFade", ui.stickLightFade)
            .put("stickLightWakeDelayMs", ui.stickLightWakeDelayMs)
            .put("parallax", ui.parallax)
            .put("parallaxStrength", ui.parallaxStrength.name)
            .put("clock24Hour", ui.clock24Hour ?: JSONObject.NULL)
            .put("buttonGuide", ui.buttonGuide.name)
            .put("themeId", ui.themeId)
            .put("wallpaper", ui.wallpaper.orEmpty())
            .put("homeBackground", ui.homeBackground.name)
            .put("shuffleWallpapers", ui.shuffleWallpapers)
            .put("startUpSound", ui.startUpSound)
            .put("spotlight", JSONObject()
                .put("capturesCard", ui.spotlight.capturesCard)
                .put("activityCard", ui.spotlight.activityCard)
                .put("surpriseCard", ui.spotlight.surpriseCard)
                .put("newsCard", ui.spotlight.newsCard)
                .put("storeCard", ui.spotlight.storeCard)
                .put("cardPictures", ui.spotlight.cardPictures)
                .put("expandedArtwork", ui.spotlight.expandedArtwork)
                .put("trailerDelay", ui.spotlight.trailerDelay.name)
                .put("idleScreen", ui.spotlight.idleScreen.name)
                .put("backgroundShade", ui.spotlight.backgroundShade)
                .put("achievements", ui.spotlight.achievements)
                .put("stats", ui.spotlight.stats)
                .put("screenshots", ui.spotlight.screenshots))
            .put("library", JSONObject()
                .put("trailers", ui.library.trailers)
                .put("genres", ui.library.genres)
                .put("achievements", ui.library.achievements)
                .put("stats", ui.library.stats)
                .put("logos", ui.library.logos))
            .put("gameLibrary", JSONObject()
                .put("tileSize", ui.gameLibrary.tileSize.name)
                .put("names", ui.gameLibrary.names.name)
                .put("background", ui.gameLibrary.background.name)
                .put("dimNotInstalled", ui.gameLibrary.dimNotInstalled))
            .put("artBook", JSONObject()
                .put("panelArt", ui.artBook.panelArt.name)
                .put("logos", ui.artBook.logos)
                .put("speed", ui.artBook.speed.name)
                .put("sources", ui.artBook.sources)
                .put("systems", ui.artBook.systems))
            .put("ownedGamesSync", ui.steamAutoSync)
            .put("storeHideOwned", ui.storeHideOwned)
            .put("hideNotInstalled", ui.hideNotInstalled)
            .put("autoPlatforms", ui.autoPlatforms)
            .put("secondScreen", ui.secondScreen)
            .put("perfOverlay", ui.perfOverlay)
            .put("storeArtBackground", ui.storeArtBackground)
            .put("discordRichPresence", ui.discordRichPresence)
            .put("notifications", JSONObject()
                .put("sessionCard", ui.notifications.sessionCard)
                .put("progressCards", ui.notifications.progressCards)
                .put("sound", ui.notifications.sound)
                .put("time", ui.notifications.time.name)
                .put("updateChecks", ui.notifications.updateChecks)))
        .apply {
            downloads?.let {
                put("downloads", JSONObject()
                    .put("consent", it.consent.name)
                    .put("gameArt", it.gameArt)
                    .put("trailers", it.trailers)
                    .put("installedOnly", it.installedOnly)
                    .put("trailerCache", it.trailerCache.name)
                    .put("paused", it.paused))
            }
        }
        .put("favourites", JSONArray(favourites.sorted()))
        .put("hidden", JSONArray(hidden.sorted()))
        .put("emulators", JSONObject()
            .put("systems", JSONObject(emulators.systems.toSortedMap() as Map<*, *>))
            .put("games", JSONObject(emulators.games.toSortedMap() as Map<*, *>))
            .put("custom", org.json.JSONArray(emulators.custom.map { it.encode() }))
            .put("runners", JSONObject(emulators.runners.toSortedMap() as Map<*, *>)))
        .put("collections", GameCollection.toJson(collections))
        .put("parental", JSONObject().put("pinSet", parentalPin != null).put("pinHash", parentalPin ?: JSONObject.NULL))
        .put("retroAchievements", JSONObject().put("username", retroAchievementsUser ?: JSONObject.NULL))
        .apply { if (playHistory.isNotEmpty()) put("playHistory", sessionsJson(playHistory)) }
        .toString(2)

    companion object {
        const val VERSION = 1

        /** Reads a backup; values it doesn't have (or doesn't know) keep [current]'s. Throws when it isn't a Lumen backup. */
        fun fromJson(text: String, current: SettingsBackup): SettingsBackup {
            val root = JSONObject(text)
            require(root.has("lumenBackup")) { "This file isn't a Lumen backup" }
            val shell = root.optJSONObject("shell") ?: JSONObject()
            val ui = root.optJSONObject("ui") ?: JSONObject()
            val downloads = root.optJSONObject("downloads")
            val spotlight = ui.optJSONObject("spotlight") ?: JSONObject()
            val notifications = ui.optJSONObject("notifications") ?: JSONObject()
            val library = ui.optJSONObject("library") ?: JSONObject()
            val gameLibrary = ui.optJSONObject("gameLibrary") ?: JSONObject()
            val artBook = ui.optJSONObject("artBook") ?: JSONObject()
            fun bool(o: JSONObject, key: String, fallback: Boolean) = if (o.has(key)) o.optBoolean(key, fallback) else fallback
            fun percent(o: JSONObject, key: String, fallback: Int) = if (o.has(key)) o.optInt(key, fallback).coerceIn(0, 100) else fallback
            fun packages(o: JSONObject?): Map<String, String> = o?.keys()?.asSequence()
                ?.mapNotNull { key -> o.optString(key).takeIf { key.isNotEmpty() && it.isNotEmpty() }?.let { key to it } }
                ?.toMap()
                .orEmpty()
            fun ids(key: String, fallback: Set<String>): Set<String> {
                val array = root.optJSONArray(key) ?: return fallback
                return (0 until array.length()).mapNotNull { array.optString(it).takeIf { id -> id.isNotEmpty() } }.toSet()
            }
            return SettingsBackup(
                swapConfirmBack = bool(shell, "swapConfirmBack", current.swapConfirmBack),
                homeMode = HomeMode.fromStorage(shell.optString("homeMode")) ?: current.homeMode,
                interfaceSounds = bool(shell, "interfaceSounds", current.interfaceSounds),
                soundVolume = percent(shell, "soundVolume", current.soundVolume),
                trailerSound = bool(shell, "trailerSound", current.trailerSound),
                storeTrailers = bool(shell, "storeTrailers", current.storeTrailers),
                storeStartTab = if (shell.has("storeStartTab")) shell.optInt("storeStartTab", current.storeStartTab).coerceAtLeast(0) else current.storeStartTab,
                gameSongs = bool(shell, "gameSongs", current.gameSongs),
                songsWithoutTrailers = bool(shell, "songsWithoutTrailers", current.songsWithoutTrailers),
                musicVolume = percent(shell, "musicVolume", current.musicVolume),
                backgroundMusic = bool(shell, "backgroundMusic", current.backgroundMusic),
                spotlightOrder = enumOr(shell.optString("spotlightOrder"), current.spotlightOrder),
                collectionOrder = enumOr(shell.optString("collectionOrder"), current.collectionOrder),
                batterySaver = enumOr(shell.optString("batterySaver"), current.batterySaver),
                refreshPolicy = enumOr(shell.optString("refreshPolicy"), current.refreshPolicy),
                homeStartTab = shell.optString("homeStartTab").takeIf { it.isNotEmpty() } ?: current.homeStartTab,
                homeStartFilter = shell.optString("homeStartFilter").takeIf { it.isNotEmpty() } ?: current.homeStartFilter,
                startUpAnimation = bool(shell, "startUpAnimation", current.startUpAnimation),
                loadingScreen = bool(shell, "loadingScreen", current.loadingScreen),
                ui = UiSettings(
                    uiSize = enumOr(ui.optString("uiSize"), current.ui.uiSize),
                    textSize = enumOr(ui.optString("textSize"), current.ui.textSize),
                    reducedMotion = bool(ui, "reducedMotion", current.ui.reducedMotion),
                    oledBlack = bool(ui, "oledBlack", current.ui.oledBlack),
                    highContrast = bool(ui, "highContrast", current.ui.highContrast),
                    batteryPercent = bool(ui, "batteryPercent", current.ui.batteryPercent),
                    topBarClock = bool(ui, "topBarClock", current.ui.topBarClock),
                    topBarBattery = bool(ui, "topBarBattery", current.ui.topBarBattery),
                    stickLightFade = bool(ui, "stickLightFade", current.ui.stickLightFade),
                    stickLightWakeDelayMs = if (ui.has("stickLightWakeDelayMs")) ui.optInt("stickLightWakeDelayMs", current.ui.stickLightWakeDelayMs).coerceIn(0, 10_000) else current.ui.stickLightWakeDelayMs,
                    sourceLogos = ui.optString("sourceLogos").let { name -> dev.odinportal.lumen.core.settings.SourceLogos.entries.firstOrNull { it.name == name } } ?: current.ui.sourceLogos,
                    parallax = bool(ui, "parallax", current.ui.parallax),
                    parallaxStrength = ui.optString("parallaxStrength").let { name -> dev.odinportal.lumen.core.settings.ParallaxStrength.entries.firstOrNull { it.name == name } } ?: current.ui.parallaxStrength,
                    clock24Hour = if (ui.has("clock24Hour")) ui.opt("clock24Hour") as? Boolean else current.ui.clock24Hour,
                    buttonGuide = ui.optString("buttonGuide").let { name -> dev.odinportal.lumen.core.settings.ButtonGuide.entries.firstOrNull { it.name == name } }
                        ?: if (ui.has("hintsAutoHide")) (if (ui.optBoolean("hintsAutoHide", true)) dev.odinportal.lumen.core.settings.ButtonGuide.AUTO_HIDE else dev.odinportal.lumen.core.settings.ButtonGuide.ALWAYS) else current.ui.buttonGuide,
                    themeId = ui.optString("themeId").takeIf { it.isNotEmpty() } ?: current.ui.themeId,
                    wallpaper = if (ui.has("wallpaper")) ui.optString("wallpaper").takeIf { it.isNotEmpty() } else current.ui.wallpaper,
                    homeBackground = enumOr(ui.optString("homeBackground"), current.ui.homeBackground),
                    shuffleWallpapers = bool(ui, "shuffleWallpapers", current.ui.shuffleWallpapers),
                    startUpSound = bool(ui, "startUpSound", current.ui.startUpSound),
                    spotlight = current.ui.spotlight.let { s ->
                        SpotlightSettings(
                            capturesCard = bool(spotlight, "capturesCard", s.capturesCard),
                            activityCard = bool(spotlight, "activityCard", s.activityCard),
                            surpriseCard = bool(spotlight, "surpriseCard", s.surpriseCard),
                            newsCard = bool(spotlight, "newsCard", s.newsCard),
                            storeCard = bool(spotlight, "storeCard", s.storeCard),
                            cardPictures = bool(spotlight, "cardPictures", s.cardPictures),
                            expandedArtwork = bool(spotlight, "expandedArtwork", s.expandedArtwork),
                            trailerDelay = enumOr(spotlight.optString("trailerDelay"), s.trailerDelay),
                            idleScreen = enumOr(spotlight.optString("idleScreen"), s.idleScreen),
                            backgroundShade = percent(spotlight, "backgroundShade", s.backgroundShade),
                            achievements = bool(spotlight, "achievements", s.achievements),
                            stats = bool(spotlight, "stats", s.stats),
                            screenshots = bool(spotlight, "screenshots", s.screenshots),
                        )
                    },
                    library = current.ui.library.let { l ->
                        LibrarySettings(
                            trailers = bool(library, "trailers", l.trailers),
                            genres = bool(library, "genres", l.genres),
                            achievements = bool(library, "achievements", l.achievements),
                            stats = bool(library, "stats", l.stats),
                            logos = bool(library, "logos", l.logos),
                        )
                    },
                    gameLibrary = current.ui.gameLibrary.let { g ->
                        GameLibrarySettings(
                            tileSize = enumOr(gameLibrary.optString("tileSize"), g.tileSize),
                            names = enumOr(gameLibrary.optString("names"), g.names),
                            background = enumOr(gameLibrary.optString("background"), g.background),
                            dimNotInstalled = bool(gameLibrary, "dimNotInstalled", g.dimNotInstalled),
                        )
                    },
                    artBook = current.ui.artBook.let { a ->
                        ArtBookSettings(
                            panelArt = enumOr(artBook.optString("panelArt"), a.panelArt),
                            logos = bool(artBook, "logos", a.logos),
                            speed = enumOr(artBook.optString("speed"), a.speed),
                            sources = bool(artBook, "sources", a.sources),
                            systems = bool(artBook, "systems", a.systems),
                        )
                    },
                    // (not "steam...": a backup never names an account)
                    steamAutoSync = bool(ui, "ownedGamesSync", current.ui.steamAutoSync),
                    storeHideOwned = bool(ui, "storeHideOwned", current.ui.storeHideOwned),
                    hideNotInstalled = bool(ui, "hideNotInstalled", current.ui.hideNotInstalled),
                    autoPlatforms = bool(ui, "autoPlatforms", current.ui.autoPlatforms),
                    secondScreen = bool(ui, "secondScreen", current.ui.secondScreen),
                    perfOverlay = ui.optInt("perfOverlay", current.ui.perfOverlay).coerceIn(0, 4),
                    storeArtBackground = bool(ui, "storeArtBackground", current.ui.storeArtBackground),
                    discordRichPresence = bool(ui, "discordRichPresence", current.ui.discordRichPresence),
                    notifications = current.ui.notifications.let { n ->
                        NotificationSettings(
                            sessionCard = bool(notifications, "sessionCard", n.sessionCard),
                            progressCards = bool(notifications, "progressCards", n.progressCards),
                            sound = bool(notifications, "sound", n.sound),
                            time = enumOr(notifications.optString("time"), n.time),
                            updateChecks = bool(notifications, "updateChecks", n.updateChecks),
                        )
                    },
                ),
                downloads = downloads?.let {
                    val base = current.downloads ?: MediaDownloads()
                    MediaDownloads(
                        consent = enumOr(it.optString("consent"), base.consent),
                        gameArt = bool(it, "gameArt", base.gameArt),
                        trailers = bool(it, "trailers", base.trailers),
                        trailerCache = enumOr(it.optString("trailerCache"), base.trailerCache),
                        paused = bool(it, "paused", base.paused),
                        installedOnly = bool(it, "installedOnly", base.installedOnly),
                    )
                } ?: current.downloads,
                favourites = ids("favourites", current.favourites),
                hidden = ids("hidden", current.hidden),
                emulators = root.optJSONObject("emulators")?.let {
                    EmulatorChoices(
                        systems = packages(it.optJSONObject("systems")),
                        games = packages(it.optJSONObject("games")),
                        custom = it.optJSONArray("custom")?.let { list -> (0 until list.length()).mapNotNull { i -> dev.odinportal.lumen.core.library.CustomEmulator.decode(list.optString(i)) } }.orEmpty(),
                        runners = if (it.has("runners")) packages(it.optJSONObject("runners")) else current.emulators.runners,
                    )
                } ?: current.emulators,
                collections = if (root.has("collections")) GameCollection.fromJson(root.optJSONArray("collections")) else current.collections,
                parentalPin = root.optJSONObject("parental")?.let { parental ->
                    if (parental.optBoolean("pinSet")) parental.optString("pinHash").takeIf(ParentalPin::isHash) else null
                } ?: current.parentalPin,
                retroAchievementsUser = root.optJSONObject("retroAchievements")?.let { ra ->
                    ra.optString("username").takeIf { ra.has("username") && !ra.isNull("username") && RetroAchievementsKeys.isValidUsername(it) }
                } ?: current.retroAchievementsUser,
                // never [current]'s: a restore only adds the file's sessions to the history
                playHistory = sessionsFrom(root.optJSONArray("playHistory")),
            )
        }

        private fun sessionsJson(sessions: List<BackedUpSession>): JSONArray = JSONArray().apply {
            sessions.forEach { s ->
                put(JSONObject()
                    .put("game", s.gameId)
                    .put("package", s.packageName)
                    .put("source", s.source)
                    .put("start", s.startedAt)
                    .put("end", s.endedAt)
                    .put("reason", s.endReason ?: JSONObject.NULL))
            }
        }

        /** The file's sessions; ones without a game or times are skipped (older files have none). */
        private fun sessionsFrom(array: JSONArray?): List<BackedUpSession> {
            array ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val game = o.optString("game")
                val start = o.optLong("start", -1)
                val end = o.optLong("end", -1)
                if (game.isEmpty() || start <= 0 || end < start) return@mapNotNull null
                BackedUpSession(
                    gameId = game,
                    packageName = o.optString("package"),
                    source = o.optString("source"),
                    startedAt = start,
                    endedAt = end,
                    endReason = o.optString("reason").takeIf { o.has("reason") && !o.isNull("reason") && it.isNotEmpty() },
                )
            }
        }

        private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}

/** Saving and opening a backup file where the user picks (Android's document picker). */
interface BackupFiles {
    /** Asks where to save [text] as [name]; [done] says whether it was written. False when no picker could open. */
    fun save(name: String, text: String, done: (Boolean) -> Unit): Boolean

    /** Asks for a backup file; [done] gets its text, or null when none was picked or it couldn't be read. */
    fun open(done: (String?) -> Unit): Boolean
}

object NoBackupFiles : BackupFiles {
    override fun save(name: String, text: String, done: (Boolean) -> Unit): Boolean = false
    override fun open(done: (String?) -> Unit): Boolean = false
}
