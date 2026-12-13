package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.ArtBookSettings
import dev.odinportal.lumen.core.settings.GameLibrarySettings
import dev.odinportal.lumen.core.settings.LibrarySettings
import dev.odinportal.lumen.core.settings.LibraryTileNames
import dev.odinportal.lumen.core.settings.LibraryTileSize
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.GameViewCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Home Screen's options for each layout (user, 2026-12-07), as the home shows them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LayoutSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null

    private val games = listOf(
        fakeGame(1, GameSource.ANDROID_NATIVE),
        fakeGame(2, GameSource.GAMENATIVE),
        fakeGame(3, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "snes")),
        fakeGame(4, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "gba")),
    )

    private fun start(mode: HomeMode, ui: UiSettings = UiSettings()) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(mode)
        shell.settings.state.value = ui
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router?.reset()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun change(transform: (UiSettings) -> UiSettings) {
        compose.runOnUiThread { shell.settings.state.value = transform(shell.settings.state.value) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            val active = checkNotNull(router)
            active.onKeyDown(keyCode)
            active.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun spotlightGameStatsGoWithTheirSwitch() {
        start(HomeMode.SPOTLIGHT)
        compose.onNodeWithTag(SPOTLIGHT_STATS_TAG).assertExists()
        change { it.copy(spotlight = SpotlightSettings(stats = false)) }
        compose.onNodeWithTag(SPOTLIGHT_STATS_TAG).assertDoesNotExist()
    }

    @Test
    fun theLibraryTileSizeChangesHowManyTilesARowHolds() {
        assertEquals(6, libraryGridLayout(1536f, 864f, LibraryTileSize.SMALL).columns)
        assertEquals(5, libraryGridLayout(1536f, 864f, LibraryTileSize.MEDIUM).columns)
        assertEquals(4, libraryGridLayout(1536f, 864f, LibraryTileSize.LARGE).columns)
        // never fewer than three a row
        assertEquals(3, libraryGridLayout(1152f, 864f, LibraryTileSize.LARGE).columns)
    }

    @Test
    fun libraryNamesShowOnTheSelectedGameEveryGameOrNone() {
        start(HomeMode.LIBRARY)
        // as shipped: the selected tile's name only
        compose.onNodeWithTag(libraryTileNameTag("g1")).assertExists()
        compose.onNodeWithTag(libraryTileNameTag("g2")).assertDoesNotExist()
        change { it.copy(gameLibrary = GameLibrarySettings(names = LibraryTileNames.ALWAYS)) }
        compose.onNodeWithTag(libraryTileNameTag("g2")).assertExists()
        change { it.copy(gameLibrary = GameLibrarySettings(names = LibraryTileNames.OFF)) }
        compose.onNodeWithTag(libraryTileNameTag("g1")).assertDoesNotExist()
        compose.onNodeWithTag(libraryTileNameTag("g2")).assertDoesNotExist()
    }

    @Test
    fun theLibraryAlwaysShowsGameArtBehindTheGrid() {
        start(HomeMode.LIBRARY)
        compose.onNodeWithTag(LIBRARY_ART_TAG).assertExists()
        change { it.copy(gameLibrary = GameLibrarySettings(dimNotInstalled = false)) }
        compose.onNodeWithTag(LIBRARY_ART_TAG).assertExists()
    }

    @Test
    fun shelfStatsGoWithTheirSwitch() {
        start(HomeMode.SHELF)
        compose.onNodeWithTag(LIBRARY_STATS_TAG).assertExists()
        change { it.copy(library = LibrarySettings(stats = false)) }
        compose.onNodeWithTag(LIBRARY_STATS_TAG).assertDoesNotExist()
    }

    @Test
    fun artBookLeavesOutSourcePanelsWhenTurnedOff() {
        start(HomeMode.ART_BOOK)
        // panels: All games, GameNative, Android, Emulators, SNES, Game Boy Advance
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(artBookPanelTag("source:GAMENATIVE")).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        change { it.copy(artBook = ArtBookSettings(sources = false)) }
        compose.onNodeWithTag(artBookPanelTag("source:GAMENATIVE")).assertDoesNotExist()
        compose.onNodeWithTag(artBookPanelTag("source:ANDROID")).assertDoesNotExist()
        // the consoles come right after All games
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(artBookPanelTag("system:snes")).assertIsSelected()
    }

    @Test
    fun artBookSectionsFollowTheSourceAndConsoleSwitches() {
        val views = GameViewCache().build(games, emptyMap())
        val keys = { sources: Boolean, systems: Boolean -> artBookSections(views, sources = sources, systems = systems).map { it.entry.key } }
        assertTrue(keys(true, true).containsAll(listOf("source:GAMENATIVE", "system:snes")))
        assertFalse(keys(false, true).any { it.startsWith("source:") })
        assertFalse(keys(true, false).any { it.startsWith("system:") })
        assertEquals(listOf("all"), keys(false, false))
    }

    @Test
    fun gameArtPanelsUseOnlyTheGamesPictures() {
        val entry = ArtBookEntry("system:snes", "SNES", ArtBookTarget("EMULATION", "system:snes"), ArtBookGroup.SYSTEMS, "/art/1.jpg")
        assertEquals(listOf(PanelPicture("/art/1.jpg")), artBookPanelPictures(entry))
    }
}
