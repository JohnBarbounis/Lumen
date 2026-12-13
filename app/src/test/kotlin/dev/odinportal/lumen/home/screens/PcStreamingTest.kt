package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.pchost.FoundHost
import dev.odinportal.lumen.core.pchost.HostAddress
import dev.odinportal.lumen.core.pchost.PcHostState
import dev.odinportal.lumen.core.pchost.PcHostSummary
import dev.odinportal.lumen.home.fakes.FakePcHosts
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** PC streaming: the card in Game sources, finding and setting up a PC, its rows, and "PC offline" on A. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class PcStreamingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null
    private val hosts = FakePcHosts()

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        router?.reset()
        scope.cancel()
    }

    private fun start(destination: Destination?, games: List<dev.odinportal.lumen.core.library.GameEntry> = listOf(fakeGame(1))) {
        shell = FakeShell(games = games, scope = scope, pcHosts = hosts)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        if (destination != null) compose.runOnUiThread { controller.navigate(destination) }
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

    private val current get() = controller.navigator.current.destination

    @Test
    fun gameSourcesHasAPcStreamingCardThatOpensIt() {
        start(Destination.GameSources)
        val card = compose.onNodeWithTag(GameSourcesKeys.card(GameSourcesKeys.PC))
        card.assertExists()
        // streaming is the list's last group
        repeat(7) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        card.assertIsSelected()
        compose.onAllNodesWithText(PC_STREAMING_ABOUT).onFirst().assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.PcStreaming, current)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.GameSources, current)
    }

    @Test
    fun foundPcsAndEnterAddressAreReachableWithTheDpad() {
        hosts.foundFlow.value = listOf(FoundHost("gaming-pc", HostAddress("192.168.1.20")))
        start(Destination.PcStreaming)
        assertTrue("the network is searched while the screen is open", hosts.discovering)
        compose.onNodeWithText("gaming-pc").assertExists()
        compose.onNodeWithText(PLAYNITE_HELP).assertExists()
        compose.onNodeWithTag(PcStreamingKeys.found("192.168.1.20")).assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(PcStreamingKeys.ENTER).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.PcStreamingLogin(null, null), current)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.PcStreaming, current)

        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.PcStreamingLogin("192.168.1.20", "gaming-pc"), current)
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals("searching stops with the screen", false, hosts.discovering)
    }

    @Test
    fun noPcFoundStillOffersTheAddress() {
        start(Destination.PcStreaming)
        compose.onNodeWithText("Looking for PCs…").assertExists()
        compose.onNodeWithTag(PcStreamingKeys.ENTER).performClick()
        compose.waitForIdle()
        assertEquals(Destination.PcStreamingLogin(null, null), current)
    }

    @Test
    fun theLoginIsEnteredWithTheDpadAndConnects() {
        start(Destination.PcStreaming)
        compose.runOnUiThread { controller.navigate(Destination.PcStreamingLogin("192.168.1.20", "gaming-pc")) }
        compose.waitForIdle()
        compose.onNodeWithText(PC_LOGIN_ABOUT).assertExists()
        compose.onNodeWithTag(PcStreamingKeys.ADDRESS).assertDoesNotExist()
        compose.onNodeWithTag(PcStreamingKeys.USER).assertIsFocused()

        compose.onNodeWithTag(RetroAchievementsKeysUi.editor(PcStreamingKeys.USER)).performTextInput("player")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(PcStreamingKeys.PASSWORD).assertIsFocused()
        compose.onNodeWithTag(RetroAchievementsKeysUi.editor(PcStreamingKeys.PASSWORD)).performTextInput("s3cret")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(PcStreamingKeys.CONNECT).assertIsFocused()

        hosts.answer = "Wrong username or password."
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Wrong username or password.").assertExists()
        assertEquals(Destination.PcStreamingLogin("192.168.1.20", "gaming-pc"), current)

        hosts.answer = null
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Triple(HostAddress("192.168.1.20"), "player", "s3cret"), hosts.connected.last())
        assertEquals(Destination.PcStreaming, current)
    }

    @Test
    fun anAddressEnteredByHandIsChecked() {
        start(Destination.PcStreamingLogin(null, null))
        compose.onNodeWithTag(PcStreamingKeys.ADDRESS).assertIsFocused()
        compose.onNodeWithTag(RetroAchievementsKeysUi.editor(PcStreamingKeys.ADDRESS)).performTextInput("pc:notaport")
        compose.onNodeWithTag(RetroAchievementsKeysUi.editor(PcStreamingKeys.USER)).performTextInput("player")
        compose.onNodeWithTag(RetroAchievementsKeysUi.editor(PcStreamingKeys.PASSWORD)).performTextInput("pw")
        compose.onNodeWithTag(PcStreamingKeys.CONNECT).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Enter the PC's address, such as 192.168.1.20.").assertExists()
        assertTrue(hosts.connected.isEmpty())
    }

    @Test
    fun aSetUpPcShowsItsStateAndThePcGamesSwitch() {
        hosts.stateFlow.value = PcHostState(
            loaded = true,
            host = PcHostSummary("gaming-pc", "192.168.1.20", "uuid", autoAddSteam = false),
            reachable = true,
            games = 12,
        )
        start(Destination.PcStreaming)
        assertEquals("nothing searched once set up", false, hosts.discovering)
        compose.onNodeWithText("Online").assertExists()
        compose.onNodeWithText("12 games").assertExists()
        compose.onNodeWithText("Add games from gaming-pc").assertExists()
        compose.onNodeWithText("Find games in PC folders and Playnite.").assertExists()

        compose.onNodeWithTag(PcStreamingKeys.HOST).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(PcStreamingKeys.SYNC).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, hosts.syncs)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(PcStreamingKeys.STEAM).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(true), hosts.steamSwitches)

        compose.onNodeWithTag(PcStreamingKeys.FORGET).performClick()
        compose.waitForIdle()
        assertEquals(1, hosts.forgets)
    }

    @Test
    fun anOfflinePcsGameSaysSoAndAIsNotALaunch() {
        val game = fakeGame(1, GameSource.MOONLIGHT).copy(
            title = "Hades II",
            packageName = Integrations.MOONLIGHT_PACKAGE,
            launchExtras = mapOf(Integrations.MOONLIGHT_EXTRA_UUID to "uuid", Integrations.MOONLIGHT_EXTRA_NAME to "gaming-pc", Integrations.MOONLIGHT_EXTRA_APP_ID to "5"),
            hostOffline = true,
        )
        start(null, games = listOf(game))
        compose.onAllNodesWithText(PC_OFFLINE).onFirst().assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(PC_OFFLINE, controller.notice?.title)
        assertEquals("Turn on gaming-pc", controller.notice?.body)
        assertTrue(shell.launcher.launched.isEmpty())
    }
}
