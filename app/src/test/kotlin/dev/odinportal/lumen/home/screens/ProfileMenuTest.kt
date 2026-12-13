package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.KidsSettings
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.MemoryPinStore
import dev.odinportal.lumen.home.shell.MemoryProfileStore
import dev.odinportal.lumen.home.shell.ParentalPin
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The signed-in profile's menu (after the PS5's): the menu's profile item opens it (user, 2026-12-07: no avatar in the
 * top bar any more, the profile is only in the menu), B closes. Its rows are the PS5's (user, 2026-12-06): Profile,
 * Trophies, Switch user and Log out (no Online status).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ProfileMenuTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val parent = Profile("parent", "Alex", emptySet(), HomeMode.SPOTLIGHT)
    private val kid = Profile(
        "kid", "Sam", emptySet(), HomeMode.SPOTLIGHT,
        kids = KidsSettings(allowedGames = (1..6).map { "g$it" }.toSet(), signedIn = listOf(SignedInSpan(1L, null))),
    )

    private fun start(
        book: ProfileBook? = ProfileBook(listOf(parent, kid), activeId = "parent", askAtStart = false),
        mode: HomeMode = HomeMode.SPOTLIGHT,
        reducedMotion: Boolean = true,
    ) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..6).map { fakeGame(it).copy(artwork = GameArtwork(coverUri = "file:///missing/g$it.png")) }
        val profiles = MemoryProfileStore().apply { if (book != null) write(book) }
        shell = FakeShell(games = games, scope = scope, profileStore = profiles, parentalPin = MemoryPinStore(ParentalPin.hash("2580")))
        shell.preferences.setHomeMode(mode)
        if (!reducedMotion) shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = reducedMotion) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun shown(tag: String): Boolean = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Start opens the menu (on Search); Left to its profile item, A opens the profile menu. */
    private fun openMenu() {
        press(KeyEvent.KEYCODE_BUTTON_START)
        val menu = ControlCenter(controller)
        val items = menu.items().map { it.key }
        repeat(menu.openIndex(menu.items()) - items.indexOf("profile")) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(shown(PROFILE_MENU_TAG))
    }

    /** The rows shown, top to bottom. */
    private fun rows(): List<String> = ALL_ROWS
        .filter { shown(profileMenuItemTag(it)) }
        .sortedBy { compose.onNodeWithTag(profileMenuItemTag(it)).fetchSemanticsNode().positionInRoot.y }

    /** B fades the menu out where it is, as every modal ([dev.odinportal.lumen.home.ui.ModalMotion]): it used to drift up. */
    @Test
    fun closingFadesTheMenuOutInPlace() {
        start(reducedMotion = false)
        openMenu()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        fun panel() = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(PROFILE_MENU_TAG)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        val rest = panel()!!
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_B)
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_B)
        }
        val during = mutableListOf<androidx.compose.ui.geometry.Rect>()
        repeat(14) {
            compose.mainClock.advanceTimeBy(16)
            panel()?.let { during += it }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("the menu was still fading for a few frames", during.size >= 3)
        during.forEach { assertEquals("the menu stays put while it fades: $it vs $rest", rest, it) }
        assertFalse(shown(PROFILE_MENU_TAG))
    }

    @Test
    fun withNoProfilesUpStaysInTheRow() {
        start(book = null)
        assertEquals(HomeKeys.tile("g1"), focused())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(HomeKeys.tile("g1"), focused())
    }

    @Test
    fun theTopBarHasNoAvatar() {
        start()
        assertTrue(shown(HOME_TOP_BAR_TAG))
        assertFalse(shown(OLD_AVATAR_TAG))
    }

    /** The menu hangs at the top right, under the top bar, on screen. */
    @Test
    fun theMenuOpensAtTheTopRightUnderTheTopBar() {
        start()
        openMenu()
        val bar = compose.onNodeWithTag(HOME_TOP_BAR_TAG).fetchSemanticsNode()
        val panel = compose.onNodeWithTag(PROFILE_MENU_TAG).fetchSemanticsNode()
        val barRight = bar.positionInRoot.x + bar.size.width
        assertTrue("panel in the right half", panel.positionInRoot.x > barRight / 2)
        assertTrue("panel under the top bar", panel.positionInRoot.y >= bar.positionInRoot.y + bar.size.height - 1f)
        assertTrue("panel on screen", panel.positionInRoot.x + panel.size.width <= barRight + 1f)
    }

    /** Signed in, Up from a game, a card or a cover stays where it is, as with no profile (no avatar to reach). */
    @Test
    fun upFromTheRowStaysInIt() {
        start()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(HomeKeys.tile("g3"), focused())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(HomeKeys.tile("g3"), focused())
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        val card = focused()
        assertTrue("on a card: $card", card?.startsWith("card:") == true)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(card, focused())
    }

    @Test
    fun upFromACoverInTheShelfStaysToo() {
        start(mode = HomeMode.SHELF)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val cover = focused()
        assertTrue("on a cover: $cover", cover?.startsWith("cover:") == true)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(cover, focused())
    }

    @Test
    fun upFromTheButtonsBelowStillGoesBackToTheRow() {
        start()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(HomeKeys.PILL_PLAY, focused())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(HomeKeys.tile("g1"), focused())
    }

    @Test
    fun aOpensTheMenuWithTheProfilesNameAndItsRowsAndBClosesIt() {
        start()
        openMenu()
        compose.onNodeWithTag(PROFILE_MENU_TAG).assertExists()
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Alex")).fetchSemanticsNodes().isNotEmpty())
        // the PS5's rows, in its order, under the profile's name
        assertEquals(ALL_ROWS, rows())
        assertEquals(listOf("Profile", "Trophies", "Switch user", "Log out"), ProfileMenu(controller).items().map { it.label })
        listOf("Profile", "Trophies", "Switch user", "Log out").forEach {
            assertTrue(it, compose.onAllNodes(androidx.compose.ui.test.hasText(it)).fetchSemanticsNodes().isNotEmpty())
        }
        listOf("Online status", "Online", "Offline", "Edit profile", "Achievements", "Switch profile", "Sign out").forEach {
            assertTrue(it, compose.onAllNodes(androidx.compose.ui.test.hasText(it)).fetchSemanticsNodes().isEmpty())
        }
        // the menu's hints
        assertEquals(listOf(InputAction.BACK), controller.hints[controller.navigator.current.id]?.left?.map { it.action })
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertFalse(shown(PROFILE_MENU_TAG))
        assertEquals(HomeKeys.tile("g1"), focused())
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun upFromTheFirstRowClosesTheMenu() {
        start()
        openMenu()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(shown(PROFILE_MENU_TAG))
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertFalse(shown(PROFILE_MENU_TAG))
        assertEquals(HomeKeys.tile("g1"), focused())
    }

    @Test
    fun profileOpensTheSignedInProfilesSteps() {
        start()
        openMenu()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.ProfileEdit("parent"), controller.navigator.current.destination)
    }

    @Test
    fun trophiesOpensTheHub() {
        start()
        openMenu()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.AchievementsHub, controller.navigator.current.destination)
    }

    /** Switch user: Who's playing?, where B comes back to the same profile. */
    @Test
    fun switchUserOpensWhosPlayingWithBack() {
        start()
        openMenu()
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Who(atStart = false), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals("parent", controller.profiles.book.activeId)
    }

    /**
     * Log out: Who's playing? as at start, so B doesn't go back and someone has to sign in; nothing is deleted. Down past
     * the last row stays on it.
     */
    @Test
    fun logOutOpensWhosPlayingAsAtStartAndKeepsEveryProfile() {
        start()
        openMenu()
        repeat(6) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Who(atStart = true), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Who(atStart = true), controller.navigator.current.destination)
        assertEquals(listOf("parent", "kid"), controller.profiles.book.profiles.map { it.id })
        // signing in (the kid here) goes home as that profile
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals("kid", controller.profiles.book.activeId)
    }

    @Test
    fun aTapOnARowOpensIt() {
        start()
        openMenu()
        compose.onNodeWithTag(profileMenuItemTag(ProfileMenu.ITEM_TROPHIES)).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(Destination.AchievementsHub, controller.navigator.current.destination)
    }

    @Test
    fun aKidsProfileHasNoProfileRowAndSwitchingAsksForThePin() {
        start(book = ProfileBook(listOf(parent, kid), activeId = "kid", askAtStart = false))
        openMenu()
        assertEquals(listOf(ProfileMenu.ITEM_TROPHIES, ProfileMenu.ITEM_SWITCH, ProfileMenu.ITEM_LOG_OUT), rows())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(controller.navigator.current.destination is Destination.Who)
        // Who's playing? focuses the kid: Left to the parent, A asks for the PIN
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertNotNull(controller.pinPad)
        compose.onNodeWithTag(PIN_PAD_TAG).assertExists()
        assertEquals("kid", controller.profiles.book.activeId)
    }

    /** Log out from a kids' profile: signing someone else in on Who's playing? still asks for the parent's PIN. */
    @Test
    fun aKidsProfileLoggingOutStillNeedsThePinToSignSomeoneElseIn() {
        start(book = ProfileBook(listOf(parent, kid), activeId = "kid", askAtStart = false))
        openMenu()
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Who(atStart = true), controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertNotNull(controller.pinPad)
        assertEquals("kid", controller.profiles.book.activeId)
    }

    @Test
    fun homeClosesTheMenu() {
        start()
        openMenu()
        compose.runOnUiThread { controller.goHome() }
        compose.waitForIdle()
        assertFalse(shown(PROFILE_MENU_TAG))
    }

    private companion object {
        /** The avatar the top bar used to show. */
        const val OLD_AVATAR_TAG = "home:avatar"
        val ALL_ROWS = listOf(ProfileMenu.ITEM_PROFILE, ProfileMenu.ITEM_TROPHIES, ProfileMenu.ITEM_SWITCH, ProfileMenu.ITEM_LOG_OUT)
    }
}
