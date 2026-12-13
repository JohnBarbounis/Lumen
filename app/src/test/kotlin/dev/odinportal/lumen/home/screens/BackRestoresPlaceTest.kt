package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Screens that keep their place as an index: Back from a screen they opened comes back to the same place. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class BackRestoresPlaceTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun whoComesBackToTheProfileWhoseStepsWereOpened() {
        runBlocking {
            controller.profiles.add("Two")
            controller.profiles.add("Three") // signed in: Who opens on them
        }
        val first = controller.profiles.book.profiles.first()
        controller.navigate(Destination.Who())
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.ProfileEdit(first.id), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals("still on the first profile", Destination.ProfileEdit(first.id), controller.navigator.current.destination)
    }

    private fun focusedTag(): String? = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } }

    /** B pressed while the child screen is still sliding in: the screen coming back gets its focus back too. */
    @Test
    fun backDuringTheTransitionRestoresSettingsFocusEarly() = backDuringTheTransitionRestoresSettingsFocus(80)

    @Test
    fun backDuringTheTransitionRestoresSettingsFocusLate() = backDuringTheTransitionRestoresSettingsFocus(200)

    private fun backDuringTheTransitionRestoresSettingsFocus(afterMillis: Long) {
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller.navigate(Destination.Settings)
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.waitForIdle()
        val group = settingsGroupOf(SettingsKeys.HIDDEN_GAMES)
        repeat(SettingsGroup.entries.size) { if (focusedTag() != group.key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(40) { if (focusedTag() != SettingsKeys.HIDDEN_GAMES) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(SettingsKeys.HIDDEN_GAMES, focusedTag())
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { router.onKeyDown(KeyEvent.KEYCODE_BUTTON_A); router.onKeyUp(KeyEvent.KEYCODE_BUTTON_A) }
        compose.mainClock.advanceTimeBy(afterMillis)
        assertEquals(Destination.HiddenGames, controller.navigator.current.destination)
        compose.runOnUiThread { router.onKeyDown(KeyEvent.KEYCODE_BUTTON_B); router.onKeyUp(KeyEvent.KEYCODE_BUTTON_B) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        assertEquals(SettingsKeys.HIDDEN_GAMES, focusedTag())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("the D-pad moves on from it", false, focusedTag() == SettingsKeys.HIDDEN_GAMES || focusedTag() == null)
    }

    /** The Steam avatar arriving after the player has moved in the grid doesn't take the focus from their picture. */
    @Test
    fun aLateSteamAvatarLeavesTheFocusWhereThePlayerMovedIt() {
        val steamAvatar = kotlinx.coroutines.CompletableDeferred<String?>()
        val avatars = object : dev.odinportal.lumen.home.shell.AvatarPictures by dev.odinportal.lumen.home.shell.NoAvatarPictures {
            override fun builtIn() = listOf("avatars/a.png", "avatars/b.png", "avatars/c.png")
            override suspend fun steam(steamId: String) = steamAvatar.await()
        }
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(
            games = (1..3).map { fakeGame(it) },
            scope = scope,
            steam = dev.odinportal.lumen.home.fakes.FakeSteamAccount(dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn("p", "1", 1)),
            avatars = avatars,
        )
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        controller.profiles.ensureFirst()
        val profile = controller.profiles.book.profiles.first()
        controller.navigate(Destination.AvatarPicker(profile.id))
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT) // a.png -> b.png
        compose.runOnUiThread { steamAvatar.complete("/data/steam.png") }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("avatars/b.png", controller.profiles.profile(profile.id)?.avatar)
    }

    /** Start right after typing opens the first match for what is typed, not for the text the results still show. */
    @Test
    fun searchStartOpensTheFirstMatchForWhatIsTypedNow() {
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = listOf(fakeGame(1).copy(title = "Q-Bert"), fakeGame(2).copy(title = "Quake")), scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        controller.navigate(Destination.Search)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        compose.onNodeWithTag(SearchKeys.FIELD).performTextInput("q")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(SearchKeys.FIELD).performTextInput("u")
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_START)
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_START)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals("Quake (qu), not Q-Bert (q)", "g2", focusedTag()?.substringAfter(':'))
    }
}
