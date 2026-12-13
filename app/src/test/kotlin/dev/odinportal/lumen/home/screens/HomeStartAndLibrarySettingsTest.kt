package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.settings.LibrarySettings
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.GameAchievements
import dev.odinportal.lumen.core.retro.AchievementInfo
import dev.odinportal.lumen.home.SharedPrefsShellPreferences
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HOME_START_LAST_USED
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Start-up's Opens on and Starting filter, and Settings > Library's switches, as the home shows them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HomeStartAndLibrarySettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private var router: InputRouter? = null

    private val steamGame = fakeGame(1, GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:620", title = "A Steam game", isFavourite = true)
    private val games = listOf(steamGame, fakeGame(2, GameSource.ANDROID_NATIVE), fakeGame(3, GameSource.MOONLIGHT))

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        router?.reset()
        scope.cancel()
    }

    private fun start(
        mode: HomeMode = HomeMode.SHELF,
        testGames: List<dev.odinportal.lumen.core.library.GameEntry> = games,
        retro: dev.odinportal.lumen.home.fakes.FakeRetroAchievements = dev.odinportal.lumen.home.fakes.FakeRetroAchievements(),
        metadata: FakeMetadataRepository = FakeMetadataRepository(),
        before: (FakeShell) -> Unit = {},
    ) {
        shell = FakeShell(games = testGames, scope = scope, sourceApps = FakeSourceApps(emptySet()), retro = retro, metadata = metadata)
        shell.preferences.setHomeMode(mode)
        before(shell)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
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

    private fun assertShown(vararg ids: String) {
        games.forEach { game ->
            val node = compose.onNodeWithTag("cover:${game.id}")
            if (game.id in ids) node.assertExists() else node.assertDoesNotExist()
        }
    }

    @Test
    fun asShippedTheHomeOpensOnAllWithEveryGame() {
        start()
        assertShown(steamGame.id, "g2", "g3")
    }

    @Test
    fun theHomeOpensOnTheChosenSource() {
        start { it.preferences.setHomeStartTab(SourceTab.MOONLIGHT.name) }
        assertShown("g3")
        compose.onNodeWithTag("cover:g3").assertIsFocused()
    }

    @Test
    fun lastUsedOpensOnTheSourceTheHomeWasLastOnAndAShoulderButtonRemembersIt() {
        start {
            it.preferences.setHomeStartTab(HOME_START_LAST_USED)
            it.preferences.setLastHomeTab(SourceTab.ANDROID.name)
        }
        assertShown("g2")
        // tabs: GameNative, All, Android, Moonlight
        press(KeyEvent.KEYCODE_BUTTON_R1)
        assertShown("g3")
        assertEquals(SourceTab.MOONLIGHT.name, shell.preferences.lastHomeTab.value)
    }

    @Test
    fun theRowStartsWithTheChosenFilter() {
        start { it.preferences.setHomeStartFilter(HomeFilter.FAVOURITES.name) }
        assertShown(steamGame.id)
    }

    @Test
    fun theStartChoicesAreKeptInTheShellPreferences() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val first = SharedPrefsShellPreferences(context)
        assertEquals(ShellPreferenceDefaults.HOME_START_TAB, first.homeStartTab.value)
        assertEquals(ShellPreferenceDefaults.HOME_START_FILTER, first.homeStartFilter.value)
        assertTrue(first.startUpAnimation.value)
        first.setHomeStartTab(HOME_START_LAST_USED)
        first.setLastHomeTab(SourceTab.EMULATION.name)
        first.setHomeStartFilter(HomeFilter.INSTALLED.name)
        first.setStartUpAnimation(false)
        val read = SharedPrefsShellPreferences(context)
        assertEquals(HOME_START_LAST_USED, read.homeStartTab.value)
        assertEquals(SourceTab.EMULATION.name, read.lastHomeTab.value)
        assertEquals(HomeFilter.INSTALLED.name, read.homeStartFilter.value)
        assertFalse(read.startUpAnimation.value)
    }

    @Test
    fun genresShowUnlessLibraryTurnsThemOff() {
        val metadata = FakeMetadataRepository(mapOf(steamGame.id to GameMetadata(gameId = steamGame.id, genres = listOf("Roguelike"))))
        start(metadata = metadata)
        compose.onNodeWithText("Roguelike").assertExists()
        compose.runOnUiThread { shell.settings.state.value = shell.settings.state.value.copy(library = LibrarySettings(genres = false)) }
        compose.waitForIdle()
        compose.onNodeWithText("Roguelike").assertDoesNotExist()
    }

    @Test
    fun achievementsShowUnlessLibraryTurnsThemOff() {
        val rom = dev.odinportal.lumen.home.fakes.fakeRom(1)
        val info = AchievementInfo("a", "a", "", null, null, false, 50.0)
        val set = GameAchievements(listOf(GameAchievement(info, true, 0L)), playerKnown = true, playerError = null)
        start(testGames = listOf(rom, fakeGame(2)), retro = dev.odinportal.lumen.home.fakes.fakeRetroWith(rom, set))
        // the achievements load in the background
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(LIBRARY_ACHIEVEMENTS_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { shell.settings.state.value = shell.settings.state.value.copy(library = LibrarySettings(achievements = false)) }
        compose.waitForIdle()
        compose.onNodeWithTag(LIBRARY_ACHIEVEMENTS_TAG).assertDoesNotExist()
    }
}
