package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.GameCollection
import org.junit.Assert.assertEquals
import org.junit.Test

/** #24: games sorted into platform tabs by themselves (Settings > Games > Platforms > Sort automatically). */
class AutoPlatformsTest {
    private fun rom(index: Int, system: String) =
        fakeGame(index, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to system))

    private val games = listOf(
        rom(1, "ps2"),
        rom(2, "psx"),
        rom(3, "ps2"),
        fakeGame(4, GameSource.GAMENATIVE),
        fakeGame(5, GameSource.MOONLIGHT),
        fakeGame(6, GameSource.ANDROID_NATIVE),
    )

    @Test
    fun offShowsOnlyThePlayersPlatforms() {
        val mine = listOf(GameCollection("p1", "Favs", listOf("g1")))
        assertEquals(mine, withAutoPlatforms(mine, games, auto = false))
    }

    @Test
    fun eachConsoleWithRomsAndSteamGetATab() {
        val tabs = platformTabs(withAutoPlatforms(emptyList(), games, auto = true), games)
        assertEquals(listOf("PlayStation", "PlayStation 2", "Steam"), tabs.map { it.label })
        assertEquals(listOf("g1", "g3"), tabs[1].platform.gameIds)
        assertEquals(listOf("g4", "g5"), tabs[2].platform.gameIds)
    }

    @Test
    fun aPlayersPlatformWithTheSameNameBecomesOneTab() {
        val mine = listOf(GameCollection("p1", "playstation 2", listOf("g6")))
        val tabs = platformTabs(withAutoPlatforms(mine, games, auto = true), games)
        assertEquals(1, tabs.count { it.label.equals("PlayStation 2", ignoreCase = true) })
        val ps2 = tabs.single { it.platform.id == "p1" }
        assertEquals(setOf("g6", "g1", "g3"), ps2.platform.gameIds.toSet())
    }

    @Test
    fun consoleNamedPlatformsComeFirstInConsoleOrderThenTheRestByName() {
        val mine = listOf(
            GameCollection("a", "Zelda", listOf("g6")),
            GameCollection("b", "PlayStation 2", listOf("g6")),
            GameCollection("c", "NES", listOf("g6")),
            GameCollection("d", "Arcade sticks", listOf("g6")),
        )
        assertEquals(listOf("NES", "PlayStation 2", "Arcade sticks", "Zelda"), platformTabs(mine, games).map { it.label })
    }

    @Test
    fun platformTabsShowOneCopyOfASteamGameLikeAll() {
        val tab = platformTabs(withAutoPlatforms(emptyList(), games, auto = true), games).single { it.label == "Steam" }
        assertEquals(true, oneCopyIn(tab))
        assertEquals(true, oneCopyIn(SourceTab.ALL))
        assertEquals(false, oneCopyIn(SourceTab.GAMENATIVE))
    }

    @Test
    fun automaticSortingHidesDroidDeckAndEmulatorSourcesButKeepsTheirGames() {
        val library = games + fakeGame(7, GameSource.DROIDDECK)
        val installed = setOf(GameSource.DROIDDECK, GameSource.EMULATION)
        val tabs = homeTabs(library, installed, emptyList(), autoPlatforms = true, pinnedApps = emptyList())

        assertEquals(false, SourceTab.DROIDDECK in tabs)
        assertEquals(false, SourceTab.EMULATION in tabs)
        assertEquals(true, SourceTab.ALL in tabs)
        assertEquals(true, SourceTab.GAMENATIVE in tabs)
        assertEquals(true, tabs.single { it.label == "Steam" }.matches(library.last()))
        assertEquals(true, tabs.single { it.label == "PlayStation 2" }.matches(library.first()))
        assertEquals(1, tabs.count { it.label == "Android" })
        assertEquals(SourceTab.ANDROID, tabs.single { it.label == "Android" })

        val withoutAuto = homeTabs(library, installed, emptyList(), autoPlatforms = false, pinnedApps = emptyList())
        assertEquals(true, SourceTab.DROIDDECK in withoutAuto)
        assertEquals(true, SourceTab.EMULATION in withoutAuto)
    }

    @Test
    fun automaticSortingHidesEmptyInstalledDroidDeckAndEmulatorSources() {
        val tabs = homeTabs(
            emptyList(), setOf(GameSource.DROIDDECK, GameSource.EMULATION), emptyList(),
            autoPlatforms = true, pinnedApps = emptyList(),
        )
        assertEquals(listOf(SourceTab.ALL), tabs)
    }

    @Test
    fun existingPcPlatformKeepsItsIdAndGamesWhenMergedWithSteam() {
        val mine = listOf(GameCollection("p1", "PC", listOf("g6")))
        val merged = withAutoPlatforms(mine, games, auto = true).single { it.name == "Steam" }
        assertEquals("p1", merged.id)
        assertEquals(setOf("g4", "g5", "g6"), merged.gameIds.toSet())
        assertEquals(mine, withAutoPlatforms(mine, games, auto = false))
    }
}
