package dev.odinportal.lumen.home.screens

import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.launch.WatchSettings
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LaunchCoverPort
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.GameView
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

/** Setup's Loading screen card: says what the accessibility service enables, whether it is on, opens it, and can be skipped. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LoadingScreenSetupTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private var router: InputRouter? = null
    private val cover = FakeCover()

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        router?.reset()
        scope.cancel()
    }

    private fun start(on: Boolean, firstRun: Boolean = false) {
        cover.on = on
        // (a SteamGridDB key set: its card, needed, would take the first focus)
        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, launchCover = cover, artworkKeys = dev.odinportal.lumen.home.fakes.FakeArtworkKeys(dev.odinportal.lumen.core.metadata.CredentialState.PRESENT))
        controller = ShellController(shell.deps, startWithOnboarding = firstRun)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        if (!firstRun) compose.runOnUiThread { controller.navigate(Destination.SetupCheck) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            checkNotNull(router).onKeyDown(keyCode)
            checkNotNull(router).onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun chip(text: String) =
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(SetupKeys.card("loading"))), useUnmergedTree = true)

    /** Continue, then up to the last card and left to Loading screen (Game sources, Loading screen, Usage access, Shizuku). */
    private fun focusLoadingCard() {
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
    }

    @Test
    fun offSaysOffAndWhatItEnables() {
        start(on = false)
        chip("OFF").assertExists()
        focusLoadingCard()
        compose.onNodeWithText(
            "The loading screen over games, B to cancel a launch, and Close game. Turns on by itself with Shizuku.",
        ).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("A opens Android's accessibility settings", 1, cover.opened)
    }

    @Test
    fun withShizukuAOnTheCardTurnsItOnAndTheCardSaysOn() {
        cover.mayItself = true
        start(on = false)
        chip("OFF").assertExists()
        focusLoadingCard()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        assertEquals("Android's settings aren't needed", 0, cover.opened)
        chip("\u2713 ON").assertExists()
    }

    @Test
    fun onSaysOn() {
        start(on = true)
        chip("✓ ON").assertExists()
        chip("OFF").assertDoesNotExist()
    }

    @Test
    fun firstRunCanSkipIt() {
        start(on = false, firstRun = true)
        assertEquals(Destination.Onboarding, controller.navigator.current.destination)
        chip("OFF").assertExists()
        // nothing on the card is required: focus starts on Continue, and A leaves setup with the service still off
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(controller.navigator.current.destination != Destination.Onboarding)
        assertEquals(0, cover.opened)
    }

    @Test
    fun watchSettingsTriesTheServicePageThenTheHighlightedList() {
        val started = mutableListOf<Intent>()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                // stock Settings guards the details page with a system-only permission
                if (intent.action == WatchSettings.ACTION_DETAILS) throw SecurityException("not allowed")
                started += intent
            }

            // (Lumen pins what it opens to the main display, with options)
            override fun startActivity(intent: Intent, options: android.os.Bundle?) = startActivity(intent)
        }
        assertTrue(WatchSettings.open(context))
        val list = started.single()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, list.action)
        val service = "${app.packageName}/dev.odinportal.lumen.home.launch.GameScreenService"
        assertEquals(service, list.getStringExtra(":settings:fragment_args_key"))
        val details = WatchSettings.intents(app).first()
        assertEquals(WatchSettings.ACTION_DETAILS, details.action)
        assertEquals(service, details.getStringExtra(Intent.EXTRA_COMPONENT_NAME))
    }

    private class FakeCover : LaunchCoverPort {
        var on = false
        var opened = 0
        var mayItself = false
        override fun mayTurnOnItself(): Boolean = mayItself
        override suspend fun turnOn(): dev.odinportal.lumen.home.shell.ServiceTurnOn {
            on = true
            return dev.odinportal.lumen.home.shell.ServiceTurnOn.ON
        }
        override fun canCoverGames(): Boolean = on
        override fun isTurnedOn(): Boolean = on
        override fun show(game: GameView, launch: () -> Boolean, onCancel: (Boolean) -> Unit, onShowing: () -> Unit) {
            launch()
        }
        override fun dismissNow() = Unit
        override fun openWatchSettings(): Boolean {
            opened++
            return true
        }
    }
}
