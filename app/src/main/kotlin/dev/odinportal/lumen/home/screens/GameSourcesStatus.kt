package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.PinnedShortcuts
import dev.odinportal.lumen.core.library.RefreshReport

/** Where an export app (GameNative, DroidDeck) stands: Lumen reads the games it writes to its folder. */
sealed interface ExportState {
    /** No folder yet: folder access comes first. */
    data object NeedsAccess : ExportState

    /** A folder is set but Lumen no longer holds access to it (a reinstall, a revoked grant). */
    data object AccessLost : ExportState

    /** The folder is there and readable, with no games in it: the export isn't on in the app yet. */
    data class NotExporting(val folder: String) : ExportState

    /** The folder is readable but can't be the export's: [reason] says why and what to choose instead. */
    data class WrongFolder(val folder: String, val reason: String) : ExportState

    data class Connected(val folder: String, val games: Int) : ExportState

    /**
     * GameNative with no folder: Lumen works out which games it installed by itself ([games] of them so far); a Frontend
     * Sync folder is optional, for exact install info.
     */
    data class Automatic(val games: Int) : ExportState
}

sealed interface RomsState {
    /** No ROMs folder, none found: optional. */
    data object NotSet : RomsState

    /** No ROMs folder set, but an ES-DE `ROMs` folder is on storage ([folder], a document URI to open the picker at). */
    data class Found(val folder: String) : RomsState

    data object AccessLost : RomsState

    data class Empty(val folder: String) : RomsState

    data class Connected(val folder: String, val systems: Int, val games: Int) : RomsState
}

/** The library's folders as stored (null: not chosen); [extraRoms] are the other folders read for ROMs. */
data class StoredFolders(
    val library: String?,
    val gameNative: String?,
    val droidDeck: String?,
    val roms: String?,
    val extraRoms: List<String> = emptyList(),
)

/**
 * Everything the Game sources screen and its Settings row show. [gameNative] / [droidDeck] are null when that app isn't
 * installed. Folder access is [accessNeeded] when DroidDeck is installed, a GameNative folder is set, or GameNative has
 * no discovered games. ROMs are always optional.
 */
data class GameSourcesStatus(
    val accessAllowed: Boolean,
    val accessNeeded: Boolean,
    val gameNative: ExportState?,
    val droidDeck: ExportState?,
    val roms: RomsState,
    /** Each of [StoredFolders.extraRoms], in order. */
    val extraRoms: List<RomsState> = emptyList(),
) {
    val needsAttention: Boolean
        get() = (accessNeeded && !accessAllowed) ||
            // GameNative's folder is optional: only a lost one needs the player
            gameNative == ExportState.AccessLost || (droidDeck != null && droidDeck !is ExportState.Connected) ||
            roms == RomsState.AccessLost || RomsState.AccessLost in extraRoms

    /**
     * The Settings row's status: "Set up" until a source is connected (or when access is lost), else the one connected source and its games
     * ("GameNative · 21 games"), or how many sources and games ("3 sources · 40 games").
     */
    val summary: String
        get() {
            // "Set up" only when nothing works yet or access was lost: a connected GameNative with a DroidDeck that isn't
            // exporting reads as working (device check 2026-12-05: the row said "Set up" with 21 games connected)
            if ((accessNeeded && !accessAllowed) || roms == RomsState.AccessLost) return SET_UP
            val connected = listOfNotNull(
                when (gameNative) {
                    is ExportState.Connected -> "GameNative" to gameNative.games
                    is ExportState.Automatic -> "GameNative" to gameNative.games
                    else -> null
                },
                (droidDeck as? ExportState.Connected)?.let { "DroidDeck" to it.games },
                (listOf(roms) + extraRoms).filterIsInstance<RomsState.Connected>().takeIf { it.isNotEmpty() }?.let { found -> "ROMs" to found.sumOf { it.games } },
            )
            return when (connected.size) {
                0 -> SET_UP
                // GameNative found automatically before any installed game is known: its name alone
                1 -> if (connected[0].second == 0) connected[0].first else "${connected[0].first} · ${gamesLabel(connected[0].second)}"
                else -> "${connected.size} sources · ${gamesLabel(connected.sumOf { it.second })}"
            }
        }

    /**
     * At least one source is connected and no access is missing or lost: the Setup check's "Set". A DroidDeck that isn't
     * exporting next to a connected GameNative still works (QA 2026-12-05: the card said "Not set" with GameNative and
     * DroidDeck games in the library); the Game sources screen still flags it.
     */
    val working: Boolean
        get() = summary != SET_UP

    companion object {
        const val SET_UP = "Set up"
    }
}

fun gamesLabel(count: Int): String = if (count == 1) "1 game" else "$count games"

fun systemsLabel(count: Int): String = if (count == 1) "1 system" else "$count systems"

/**
 * Works out [GameSourcesStatus] from the stored [folders], whether Lumen still holds access to a folder ([hasAccess]),
 * the library's games (visible and hidden: an export app's installed games are the files it wrote, a ROM is a game in a
 * system folder), an ES-DE ROMs folder found on storage ([romsFound]) and what the last DroidDeck scan said about its
 * folder ([droidDeckProblem]).
 */
fun gameSourcesStatus(
    installed: Set<GameSource>,
    folders: StoredFolders,
    hasAccess: (String) -> Boolean,
    games: List<GameEntry>,
    romsFound: String?,
    droidDeckProblem: String? = null,
): GameSourcesStatus {
    fun readable(folder: String?) = folder != null && hasAccess(folder)
    fun export(source: GameSource, folder: String?): ExportState? {
        if (source !in installed) return null
        val count = games.count { it.source == source && it.installState == InstallState.INSTALLED }
        val needsSync = source == GameSource.GAMENATIVE && count == 0
        if (folder == null) {
            return if (source == GameSource.GAMENATIVE && !needsSync) ExportState.Automatic(count) else ExportState.NeedsAccess
        }
        if (!hasAccess(folder)) return ExportState.AccessLost
        if (source == GameSource.GAMENATIVE) return if (needsSync) ExportState.NotExporting(folder) else ExportState.Automatic(count)
        // both apps write `.steam` files, and each clears the folder's files it doesn't know
        if (folders.gameNative != null && sameFolder(folder, folders.gameNative)) {
            return ExportState.WrongFolder(folder, DROIDDECK_SHARES_GAMENATIVE_FOLDER)
        }
        if (count == 0 && droidDeckProblem != null) return ExportState.WrongFolder(folder, droidDeckProblem)
        return if (count == 0) ExportState.NotExporting(folder) else ExportState.Connected(folder, count)
    }
    val gameNative = export(GameSource.GAMENATIVE, folders.gameNative)
    val droidDeck = export(GameSource.DROIDDECK, folders.droidDeck)
    fun romsIn(folder: String, romGames: List<GameEntry>): RomsState {
        if (romGames.isEmpty()) return RomsState.Empty(folder)
        val systems = romGames.mapNotNull { it.launchExtras[Emulation.EXTRA_SYSTEM] }.toSet().size.coerceAtLeast(1)
        return RomsState.Connected(folder, systems, romGames.size)
    }
    val allRoms = games.filter { it.source == GameSource.EMULATION }
    // a ROM found in another folder counts there (its document is addressed through that folder's tree)
    val byExtra = folders.extraRoms.associateWith { folder -> allRoms.filter { it.launchExtras[Emulation.EXTRA_DOCUMENT_URI]?.startsWith("$folder/document/") == true } }
    val extraRoms = folders.extraRoms.map { folder -> if (!hasAccess(folder)) RomsState.AccessLost else romsIn(folder, byExtra.getValue(folder)) }
    val roms = when {
        folders.roms == null -> romsFound?.let(RomsState::Found) ?: RomsState.NotSet
        !hasAccess(folders.roms) -> RomsState.AccessLost
        else -> romsIn(folders.roms, allRoms - byExtra.values.flatten().toSet())
    }
    val exportApps = listOfNotNull(gameNative, droidDeck).filter { it !is ExportState.Automatic }
    // a library folder, or (folders chosen one by one before it existed) every export app's folder readable
    val accessAllowed = readable(folders.library) ||
        (exportApps.isNotEmpty() && exportApps.all { it is ExportState.NotExporting || it is ExportState.Connected || it is ExportState.WrongFolder }) ||
        (exportApps.isEmpty() && readable(folders.roms))
    return GameSourcesStatus(
        accessAllowed = accessAllowed,
        accessNeeded = exportApps.isNotEmpty(),
        gameNative = gameNative,
        droidDeck = droidDeck,
        roms = roms,
        extraRoms = extraRoms,
    )
}

/** Whether two stored folders are one: a granted tree and a folder inside another tree name it by the same document id. */
private fun sameFolder(a: String, b: String): Boolean {
    fun documentId(location: String): String {
        val encoded = location.substringAfterLast("/document/", missingDelimiterValue = location.substringAfterLast("/tree/"))
        return java.net.URLDecoder.decode(encoded, Charsets.UTF_8).trimEnd('/')
    }
    return documentId(a) == documentId(b)
}

internal const val DROIDDECK_SHARES_GAMENATIVE_FOLDER ="GameNative uses this folder. Choose another one for DroidDeck."

/** Other apps' home screen shortcuts as games: [games] of them, and whether Lumen is the home app they reach. */
data class ShortcutsState(val lumenIsHome: Boolean, val games: Int)

fun shortcutsState(lumenIsHome: Boolean, games: List<GameEntry>): ShortcutsState =
    ShortcutsState(lumenIsHome, games.count { PinnedShortcuts.shortcutId(it.launchExtras) != null })

/** What the last scan found wrong with DroidDeck's folder (its files one folder down), or null. */
fun droidDeckFolderProblem(report: RefreshReport?): String? =
    report?.results?.firstOrNull { it.source == GameSource.DROIDDECK }?.folderProblem
