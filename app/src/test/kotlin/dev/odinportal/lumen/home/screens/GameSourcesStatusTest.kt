package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.fakeGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Game sources screen and its Settings row say for each state of the folders and exports. */
class GameSourcesStatusTest {
    private val gn = "content://x/tree/primary%3ALumen/document/primary%3ALumen%2Fgamenative"
    private val dd = "content://x/tree/primary%3ALumen/document/primary%3ALumen%2Fdroiddeck"
    private val roms = "content://x/tree/primary%3AROMs"
    private val lib = "content://x/tree/primary%3ALumen"
    private val both = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK)

    private fun status(
        installed: Set<GameSource> = both,
        folders: StoredFolders = StoredFolders(null, null, null, null),
        lost: Set<String> = emptySet(),
        games: List<dev.odinportal.lumen.core.library.GameEntry> = emptyList(),
        romsFound: String? = null,
        droidDeckProblem: String? = null,
    ) = gameSourcesStatus(installed, folders, { it !in lost }, games, romsFound, droidDeckProblem)

    @Test
    fun nothingSetNeedsFolderAccessForBothSources() {
        val s = status()
        assertFalse(s.accessAllowed)
        assertTrue(s.accessNeeded)
        assertEquals(ExportState.NeedsAccess, s.gameNative)
        assertEquals(ExportState.NeedsAccess, s.droidDeck)
        assertEquals(RomsState.NotSet, s.roms)
        assertEquals("Set up", s.summary)
    }

    @Test
    fun appsNotInstalledGetNoCardAndFolderAccessIsOptional() {
        val s = status(installed = emptySet())
        assertEquals(null, s.gameNative)
        assertEquals(null, s.droidDeck)
        assertFalse(s.accessNeeded)
        assertFalse(s.needsAttention)
        assertEquals("nothing connected yet", "Set up", s.summary)
    }

    @Test
    fun gameNativeIsAutomaticWithOrWithoutASyncFolder() {
        val folders = StoredFolders(lib, gn, null, null)
        val installed = setOf(GameSource.GAMENATIVE)
        assertEquals(ExportState.NotExporting(gn), status(installed, folders).gameNative)
        assertTrue(status(installed, folders).accessAllowed)

        val games = (1..21).map { fakeGame(it, GameSource.GAMENATIVE) } +
            // owned on Steam but not installed: not in GameNative's export
            fakeGame(30, GameSource.GAMENATIVE).copy(installState = InstallState.NOT_INSTALLED) +
            fakeGame(31, GameSource.ANDROID_NATIVE)
        val s = status(installed, folders, games = games)
        assertEquals(ExportState.Automatic(21), s.gameNative)
        assertFalse(s.needsAttention)
        assertEquals("GameNative · 21 games", s.summary)
    }

    @Test
    fun aFolderWithoutAccessIsLostAndNeedsAttention() {
        val s = status(setOf(GameSource.GAMENATIVE), StoredFolders(lib, gn, null, roms), lost = setOf(gn, roms))
        assertEquals(ExportState.AccessLost, s.gameNative)
        assertEquals(RomsState.AccessLost, s.roms)
        assertEquals("Set up", s.summary)
    }

    @Test
    fun foldersChosenOneByOneBeforeTheLibraryFolderCountAsAllowed() {
        val s = status(folders = StoredFolders(null, gn, dd, null))
        assertTrue(s.accessAllowed)
        assertFalse(status(folders = StoredFolders(null, gn, null, null)).accessAllowed)
        assertFalse("a library folder Lumen lost access to", status(folders = StoredFolders(lib, null, null, null), lost = setOf(lib)).accessAllowed)
    }

    @Test
    fun romsCountSystemsAndGamesAndAnEsDeFolderIsOffered() {
        val found = "content://x/document/primary%3AROMs"
        assertEquals(RomsState.Found(found), status(installed = emptySet(), romsFound = found).roms)
        val folders = StoredFolders(null, null, null, roms)
        assertEquals(RomsState.Empty(roms), status(installed = emptySet(), folders = folders).roms)
        val games = listOf("nes", "nes", "psx").mapIndexed { i, system ->
            fakeGame(i, GameSource.EMULATION).copy(launchExtras = mapOf("system" to system))
        }
        val s = status(installed = emptySet(), folders = folders, games = games)
        assertEquals(RomsState.Connected(roms, systems = 2, games = 3), s.roms)
        assertTrue(s.accessAllowed)
        assertEquals("ROMs · 3 games", s.summary)
    }

    /** Reddit, 2.0.0: more than one ROM folder; each says its own games, and a lost one needs the player. */
    @Test
    fun otherRomsFoldersCountTheirOwnGames() {
        val switch = "content://x/tree/primary%3AGames%2FSwitch"
        fun rom(n: Int, tree: String, system: String) = fakeGame(n, GameSource.EMULATION).copy(
            launchExtras = mapOf("system" to system, "document_uri" to "$tree/document/primary%3A$n"),
        )
        val games = listOf(rom(1, roms, "nes"), rom(2, roms, "psx"), rom(3, switch, "switch"), rom(4, switch, "switch"))
        val folders = StoredFolders(null, null, null, roms, listOf(switch))
        val s = status(installed = emptySet(), folders = folders, games = games)
        assertEquals(RomsState.Connected(roms, systems = 2, games = 2), s.roms)
        assertEquals(listOf(RomsState.Connected(switch, systems = 1, games = 2)), s.extraRoms)
        assertEquals("ROMs · 4 games", s.summary)
        assertFalse(s.needsAttention)

        val lost = status(installed = emptySet(), folders = folders, games = games, lost = setOf(switch))
        assertEquals(listOf(RomsState.AccessLost), lost.extraRoms)
        assertTrue(lost.needsAttention)
        assertEquals(listOf<RomsState>(RomsState.Empty(switch)), status(installed = emptySet(), folders = folders).extraRoms)
    }

    @Test
    fun severalConnectedSourcesSumTheirGames() {
        val games = listOf(fakeGame(1, GameSource.GAMENATIVE), fakeGame(2, GameSource.DROIDDECK), fakeGame(3, GameSource.DROIDDECK))
        val s = status(folders = StoredFolders(lib, gn, dd, null), games = games)
        assertEquals(ExportState.Connected(dd, 2), s.droidDeck)
        assertEquals("2 sources · 3 games", s.summary)
        assertEquals("1 game", gamesLabel(1))
        assertEquals("1 system", systemsLabel(1))
    }

    @Test
    fun oneAppConnectedAndTheOtherNotExportingShowsTheConnectedOne() {
        val s = status(folders = StoredFolders(lib, gn, dd, null), games = listOf(fakeGame(1, GameSource.GAMENATIVE)))
        assertEquals(ExportState.NotExporting(dd), s.droidDeck)
        // the screen still flags DroidDeck; the Settings row shows what works
        assertTrue(s.needsAttention)
        assertEquals("GameNative · 1 game", s.summary)
        // QA 2026-12-05: the Setup check said "Not set" here; the sources work
        assertTrue(s.working)
    }

    @Test
    fun notWorkingUntilASourceConnectsOrWhenAccessIsLost() {
        assertFalse("nothing set", status().working)
        assertFalse("GameNative not exporting", status(folders = StoredFolders(lib, gn, dd, null)).working)
        assertFalse("DroidDeck alone, nothing exported yet", status(setOf(GameSource.DROIDDECK), StoredFolders(lib, null, dd, null)).working)
        assertFalse(
            "a lost ROMs folder",
            status(folders = StoredFolders(lib, gn, dd, roms), lost = setOf(roms), games = listOf(fakeGame(1, GameSource.GAMENATIVE))).working,
        )
        assertTrue(status(folders = StoredFolders(lib, gn, dd, null), games = listOf(fakeGame(1, GameSource.DROIDDECK))).working)
    }

    @Test
    fun gameNativeWithoutGamesNeedsFolderAccess() {
        val installed = setOf(GameSource.GAMENATIVE)
        val none = status(installed)
        assertEquals(ExportState.NeedsAccess, none.gameNative)
        assertTrue(none.accessNeeded)
        assertTrue(none.needsAttention)
        assertEquals("Set up", none.summary)
        assertFalse(none.working)

        val games = listOf(
            fakeGame(1, GameSource.GAMENATIVE),
            fakeGame(2, GameSource.GAMENATIVE),
            fakeGame(3, GameSource.GAMENATIVE).copy(installState = InstallState.UNKNOWN),
        )
        val found = status(installed, games = games)
        assertEquals(ExportState.Automatic(2), found.gameNative)
        assertEquals("GameNative · 2 games", found.summary)
    }

    @Test
    fun gameNativeWithNoGamesAsksForItsFrontendSyncFolder() {
        val installed = setOf(GameSource.GAMENATIVE)
        val none = status(installed)
        assertEquals(ExportState.NeedsAccess, none.gameNative)
        assertTrue(none.accessNeeded)
        assertTrue(none.needsAttention)
        assertEquals("Set up", none.summary)

        val empty = status(installed, StoredFolders(lib, gn, null, null))
        assertEquals(ExportState.NotExporting(gn), empty.gameNative)
        assertEquals("an empty sync folder isn't a connected source", "Set up", empty.summary)

        val synced = status(installed, StoredFolders(lib, gn, null, null), games = listOf(fakeGame(1, GameSource.GAMENATIVE)))
        assertEquals(ExportState.Automatic(1), synced.gameNative)
        assertEquals("GameNative · 1 game", synced.summary)
    }

    @Test
    fun droidDeckSharingGameNativesFolderIsTheWrongFolder() {
        // the same folder reached as a tree or as a folder inside one
        val gnTree = "content://x/tree/primary%3ALumen%2Fgamenative"
        val s = status(folders = StoredFolders(lib, gn, gnTree, null))
        assertEquals(ExportState.WrongFolder(gnTree, DROIDDECK_SHARES_GAMENATIVE_FOLDER), s.droidDeck)
        assertTrue(s.needsAttention)
        assertTrue("the folder itself is readable", s.accessAllowed)
    }

    @Test
    fun droidDeckFilesOneFolderDownAreSaidUntilItHasGames() {
        val problem = "DroidDeck's game files are in the droiddeck folder inside this one. Choose that folder."
        assertEquals(ExportState.WrongFolder(dd, problem), status(folders = StoredFolders(lib, gn, dd, null), droidDeckProblem = problem).droidDeck)
        assertEquals(
            ExportState.Connected(dd, 1),
            status(folders = StoredFolders(lib, gn, dd, null), droidDeckProblem = problem, games = listOf(fakeGame(1, GameSource.DROIDDECK))).droidDeck,
        )
    }

    @Test
    fun shortcutsCountOtherAppsShortcutsAndSayWhetherLumenIsHome() {
        val shortcut = fakeGame(1).copy(launchExtras = mapOf(dev.odinportal.lumen.core.library.PinnedShortcuts.EXTRA_SHORTCUT_ID to "uuid-1"))
        val games = listOf(shortcut, fakeGame(2))
        assertEquals(ShortcutsState(lumenIsHome = false, games = 1), shortcutsState(false, games))
        assertEquals(ShortcutsState(lumenIsHome = true, games = 0), shortcutsState(true, listOf(fakeGame(2))))
    }
}
