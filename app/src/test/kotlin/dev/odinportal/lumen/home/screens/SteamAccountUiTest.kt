package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SteamAccountUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController

    private val notInstalled = steamGame(620, "Portal 2", InstallState.NOT_INSTALLED)
    private val unknown = steamGame(400, "Portal", InstallState.UNKNOWN)

    private fun steamGame(appId: Int, title: String, state: InstallState) = GameEntry(
        id = "gamenative:STEAM:$appId",
        title = title,
        packageName = Integrations.GAMENATIVE_PACKAGE,
        component = null,
        source = GameSource.GAMENATIVE,
        lastPlayedAtMillis = null,
        totalPlayMillis = 0L,
        launchExtras = mapOf("app_id" to appId.toString(), "game_source" to "STEAM"),
        installState = state,
    )

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun start(
        games: List<GameEntry> = listOf(fakeGame(1), notInstalled, unknown),
        installed: Set<GameSource> = setOf(GameSource.ANDROID_NATIVE, GameSource.GAMENATIVE),
        detection: dev.odinportal.lumen.home.shell.GameNativeDetection = dev.odinportal.lumen.home.shell.NoGameNativeDetection,
        profiles: dev.odinportal.lumen.home.shell.ProfileStore = dev.odinportal.lumen.home.shell.MemoryProfileStore(),
    ) {
        shell = FakeShell(games = games, scope = scope, sourceApps = FakeSourceApps(installed), gameNativeDetection = detection, profileStore = profiles)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    private fun press(action: InputAction) {
        compose.runOnUiThread { controller.onAction(action, isRepeat = false) }
        compose.waitForIdle()
    }

    @Test
    fun notInstalledGameOpensGameNativeStraightAwayWithTheTitleCopied() {
        start()
        compose.runOnUiThread { controller.launch(notInstalled) }
        compose.waitForIdle()

        // no prompt first (user, 2026-12-05)
        assertTrue(shell.launcher.launched.isEmpty())
        compose.onNodeWithText("Not installed").assertDoesNotExist()
        assertEquals(listOf("Portal 2"), shell.systemActions.clipboard)
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun withLumensServiceTypingTheSearchNothingGoesOnTheClipboard() {
        val requested = mutableListOf<String>()
        start(
            detection = object : dev.odinportal.lumen.home.shell.GameNativeDetection {
                override fun searchesFor(game: GameEntry) = true
                override fun installRequested(game: GameEntry) {
                    requested += game.title
                }
            },
        )
        compose.runOnUiThread { controller.launch(notInstalled) }
        compose.waitForIdle()

        assertEquals(listOf("Portal 2"), requested)
        assertTrue(shell.systemActions.clipboard.isEmpty())
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)
    }

    @Test
    fun gameWithUnknownInstallStateLaunchesThroughGameNative() {
        start()
        compose.runOnUiThread { controller.launch(unknown) }
        compose.waitForIdle()

        assertEquals(listOf(unknown), shell.launcher.launched)
    }

    @Test
    fun qrEncodesTheChallengeUrlWithFinderPatterns() {
        val matrix = encodeQr("https://s.team/q/1/4718228523496104727")

        assertTrue(matrix.width >= 25)
        assertEquals(matrix.width, matrix.height)
        assertTrue("top-left finder corner is dark", matrix[0, 0])
        assertTrue("finder separator is light", !matrix[7, 0])
        assertTrue("top-right finder corner is dark", matrix[matrix.width - 1, 0])
    }
}
