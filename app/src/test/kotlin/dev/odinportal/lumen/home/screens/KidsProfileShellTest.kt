package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsFocused
import dev.odinportal.lumen.core.session.PlaySession
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.KidsSettings
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.MemoryPinStore
import dev.odinportal.lumen.home.shell.MemoryProfileStore
import dev.odinportal.lumen.home.shell.ParentalPin
import dev.odinportal.lumen.home.shell.PinPad
import dev.odinportal.lumen.home.shell.PlayLimit
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ProfileBook
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.SignedInSpan
import dev.odinportal.lumen.home.ui.PIN_PAD_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A kids' profile in the shell: launches stop at the daily limit, Settings shows only the way out, leaving needs the PIN. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class KidsProfileShellTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private val games = (1..3).map { fakeGame(it).copy(packageName = "pkg.$it") }
    private val now = 1_800_000_000_000L
    private var played = 0L

    private fun start(limit: PlayLimit = PlayLimit.OFF, kidsSignedIn: Boolean = true) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val kids = KidsSettings(allowedGames = setOf("g1", "g2"), limit = limit, signedIn = listOf(SignedInSpan(now - 3_600_000L, null)))
        val profiles = MemoryProfileStore().apply {
            write(
                ProfileBook(
                    listOf(
                        Profile("parent", "Parent", emptySet(), HomeMode.SPOTLIGHT),
                        Profile("kid", "Kid", emptySet(), HomeMode.SPOTLIGHT, kids = kids),
                    ),
                    activeId = if (kidsSignedIn) "kid" else "parent",
                    askAtStart = false,
                ),
            )
        }
        shell = FakeShell(
            games = games,
            scope = scope,
            profileStore = profiles,
            parentalPin = MemoryPinStore(ParentalPin.hash("2580")),
            // the kid's session this morning, still open
            sessions = { until -> if (played == 0L) emptyList() else listOf(PlaySession("g1", now - played, until)) },
        )
        shell.processes.clock = now
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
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

    private fun launch(index: Int) {
        compose.runOnUiThread { controller.launch(games[index]) }
        compose.waitForIdle()
    }

    @Test
    fun launchesStopOnceTodaysPlayTimeIsUsedUp() {
        played = 20 * 60_000L
        start(PlayLimit.MIN_30)
        launch(0)
        assertEquals(listOf("g1"), shell.launcher.launched.map { it.id })

        played = 31 * 60_000L
        launch(1)
        assertEquals(listOf("g1"), shell.launcher.launched.map { it.id })
        assertEquals("Play time's up", controller.notice?.title)
    }

    @Test
    fun aGameThatIsNotAllowedDoesNotStartAndNoLimitLetsAllowedOnesStart() {
        start(PlayLimit.OFF)
        launch(2)
        assertTrue(shell.launcher.launched.isEmpty())
        launch(1)
        assertEquals(listOf("g2"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun theLimitDoesNotTouchAnyoneElse() {
        played = 5 * 3_600_000L
        start(PlayLimit.MIN_30, kidsSignedIn = false)
        launch(2)
        assertEquals(listOf("g3"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun settingsShowOnlyTheWayOutAndTheStoreAndNewsStayShut() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag(KidsProfileKeys.SWITCH).assertExists()
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("ui_size")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasTestTag(SettingsKeys.HIGH_CONTRAST)).fetchSemanticsNodes().isEmpty())

        compose.runOnUiThread {
            controller.navigator.popToRoot()
            controller.navigate(Destination.Store)
            controller.navigate(Destination.News)
            controller.navigate(Destination.SteamSignIn)
            controller.navigate(Destination.Apps)
        }
        compose.waitForIdle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        // the menu has no Edit profile, Apps or Theme
        val keys = ControlCenter(controller).items().map { it.key }
        assertFalse(keys.contains("apps"))
        assertFalse(keys.contains("theme"))
        assertFalse(keys.contains("editProfile"))
        assertTrue(keys.contains("settings"))
    }

    @Test
    fun leavingTheKidsProfileNeedsThePin() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(controller.navigator.current.destination is Destination.Who)
        // the Kid is focused: Left to the Parent, A asks for the PIN
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertNotNull(controller.pinPad)
        compose.onNodeWithTag(PIN_PAD_TAG).assertExists()
        "1111".forEach { compose.runOnUiThread { controller.tapPinKey(PinPad.KEYS.indexOf(it.toString())) } }
        compose.waitForIdle()
        assertEquals("kid", controller.profiles.book.activeId)
        assertEquals("Wrong PIN", controller.pinPad?.error)
        "2580".forEach { compose.runOnUiThread { controller.tapPinKey(PinPad.KEYS.indexOf(it.toString())) } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull(controller.pinPad)
        assertEquals("parent", controller.profiles.book.activeId)
        // the kid's play time stops counting when they leave; their past play stays
        val spans = controller.profiles.book.profiles.first { it.id == "kid" }.kids!!.signedIn
        assertTrue(spans.all { it.to != null })
    }

    @Test
    fun turningKidsModeOnFirstSetsAPinAndOffNeedsIt() {
        start(kidsSignedIn = false)
        shell.parentalPin.write(null)
        compose.runOnUiThread { controller.profiles.setKids("kid", null) }
        compose.runOnUiThread { controller.navigate(Destination.KidsProfile("kid")) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_A)
        // no PIN yet: choosing one comes first, twice
        assertNotNull(controller.pinPad)
        assertNull(controller.profiles.book.profiles.first { it.id == "kid" }.kids)
        repeat(2) { "1470".forEach { compose.runOnUiThread { controller.tapPinKey(PinPad.KEYS.indexOf(it.toString())) } } }
        compose.waitForIdle()
        assertNull(controller.pinPad)
        assertTrue(ParentalPin.verify("1470", shell.parentalPin.read()))
        assertNotNull(controller.profiles.book.profiles.first { it.id == "kid" }.kids)

        // from Who's playing?, the kids' settings now ask for the PIN
        compose.runOnUiThread {
            controller.navigator.popToRoot()
            controller.withParentalPin("Kids' profile") { controller.navigate(Destination.KidsProfile("kid")) }
        }
        compose.waitForIdle()
        assertNotNull(controller.pinPad)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    private fun enterPin(pin: String) {
        pin.forEach { compose.runOnUiThread { controller.tapPinKey(PinPad.KEYS.indexOf(it.toString())) } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun hasRemovePin() = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(KidsProfileKeys.REMOVE_PIN)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun thePinIsRemovedWithThePinOnceNoProfileIsAKidsProfile() {
        start(kidsSignedIn = false)
        compose.runOnUiThread { controller.navigate(Destination.KidsProfile("kid")) }
        compose.waitForIdle()
        assertFalse("not while a kids' profile needs it", hasRemovePin())

        // kids' mode off (the screen is behind the PIN already): Remove PIN shows
        compose.runOnUiThread { controller.profiles.setKids("kid", null) }
        compose.waitForIdle()
        assertTrue(hasRemovePin())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(KidsProfileKeys.REMOVE_PIN).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        // it asks for the PIN again; a wrong one keeps it
        assertNotNull(controller.pinPad)
        enterPin("1111")
        assertTrue(controller.hasParentalPin)
        assertEquals("Wrong PIN", controller.pinPad?.error)
        enterPin("2580")
        assertNull(controller.pinPad)
        assertNull(shell.parentalPin.read())
        assertFalse(controller.hasParentalPin)
        assertFalse("the row goes with the PIN", hasRemovePin())
        assertEquals("PIN removed", controller.notice?.title)
    }

    @Test
    fun removingThePinDoesNothingWhileAKidsProfileNeedsIt() {
        start(kidsSignedIn = false)
        compose.runOnUiThread { controller.removeParentalPin() }
        compose.waitForIdle()
        assertNull(controller.pinPad)
        assertNotNull(shell.parentalPin.read())
    }
}
