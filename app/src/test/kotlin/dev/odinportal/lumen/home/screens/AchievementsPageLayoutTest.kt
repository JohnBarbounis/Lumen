package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.TextSize
import dev.odinportal.lumen.core.settings.UiSize
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.GameAchievements
import dev.odinportal.lumen.core.retro.AchievementInfo
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The game page's stacking rule. */
class AchievementsPageRulesTest {
    @Test
    fun withRoomTheGamePageKeepsSelenesPlaces() {
        val tops = achievementsPageTops(headerBottom = 176, stripHeight = 170, tabsHeight = 38, preferredStrip = 196, preferredTabs = 382, preferredList = 452, gap = 16)
        assertEquals(AchievementsPageTops(196, 382, 452), tops)
    }

    @Test
    fun aTallerBlockPushesTheNextDownByTheGap() {
        val tops = achievementsPageTops(headerBottom = 173, stripHeight = 200, tabsHeight = 50, preferredStrip = 157, preferredTabs = 306, preferredList = 362, gap = 16)
        assertEquals(189, tops.strip)
        assertEquals(189 + 200 + 16, tops.tabs)
        assertEquals(tops.tabs + 50 + 16, tops.list)
    }

    @Test
    fun anEmptyBlockTakesNoRoom() {
        val tops = achievementsPageTops(headerBottom = 100, stripHeight = 0, tabsHeight = 0, preferredStrip = 196, preferredTabs = 382, preferredList = 452, gap = 16)
        assertEquals(AchievementsPageTops(196, 382, 452), tops)
    }
}

/** A game's achievements page on screen, at the default and at the largest UI and text sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class AchievementsPageScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var scope: CoroutineScope? = null
    private lateinit var router: InputRouter
    private lateinit var controller: ShellController

    private val persona = dev.odinportal.lumen.home.fakes.fakeRom(1, "Persona 5 Royal")
    private val detroit = dev.odinportal.lumen.home.fakes.fakeRom(2, "Detroit: Become Human")

    private fun achievement(name: String, percent: Double, unlocked: Boolean) =
        GameAchievement(AchievementInfo(name, name, "Words about $name", null, null, false, percent), unlocked, 0L)

    @After
    fun tearDown() {
        if (scope != null) router.reset()
        scope?.cancel()
    }

    private fun start(achievements: suspend (Int) -> GameAchievements, large: Boolean, destination: Destination) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { this.scope = it }
        val retro = dev.odinportal.lumen.home.fakes.FakeRetroAchievements(dev.odinportal.lumen.core.retro.RaAccountState.SignedIn("p"))
        retro.progressFor = { rom, _ ->
            val id = if (rom.libraryId == persona.id) 1687950 else 1222140
            dev.odinportal.lumen.core.retro.RaResult(id, rom.title, dev.odinportal.lumen.core.retro.RaMatch.HASH, achievements(id))
        }
        val shell = FakeShell(games = listOf(persona, detroit), scope = scope, retro = retro)
        if (large) shell.settings.state.value = shell.settings.state.value.copy(uiSize = UiSize.LARGE, textSize = TextSize.P150)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        controller.navigate(destination)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteractionsProvider.bounds(text: String, substring: Boolean = false): Rect =
        onNodeWithText(text, substring = substring).fetchSemanticsNode().boundsInRoot

    private fun waitFor(text: String, substring: Boolean = false) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    }

    // ---- a game's page: "Rarest unlocked" and its caption never reach the tabs ----

    private val longName = "I am thou, thou art I. Thou hast acquired a new vow, it shall become the wings of rebellion that breaketh thy chains of captivity"

    private fun personaSet(): (Int) -> GameAchievements = {
        GameAchievements(
            listOf(achievement(longName, 69.0, true), achievement("Locked one", 12.0, false), achievement("Locked two", 2.0, false)),
            playerKnown = true,
            playerError = null,
        )
    }

    private fun assertTheGamePageDoesNotOverlap(large: Boolean) {
        start(personaSet(), large, Destination.Achievements(persona.id))
        waitFor("All  3")
        // into the latest unlocks: the focused one's name, grade and share show under them
        press(KeyEvent.KEYCODE_DPAD_UP)
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val caption = compose.onAllNodes(hasText("% of players", substring = true)).fetchSemanticsNodes().single().boundsInRoot
        val tabs = compose.bounds("All  3")
        val strip = compose.bounds("Rarest unlocked")
        val header = compose.bounds("1 of 3 unlocked", substring = true)
        val firstRow = compose.bounds("Locked one")
        assertTrue("caption $caption runs into the tabs $tabs", caption.bottom <= tabs.top)
        assertTrue("caption $caption runs off screen", caption.right <= root.right + 1f)
        assertTrue("the strip $strip starts under the header $header", strip.top >= header.bottom)
        assertTrue("the list $firstRow starts under the tabs $tabs", firstRow.top >= tabs.bottom)
    }

    /** Loading looks the same everywhere (user, 2026-12-05): the Store's and News' loading card, not a line of text. */
    @Test
    fun whileStillLoadingThePageShowsTheSharedLoadingCard() {
        start({ kotlinx.coroutines.awaitCancellation() }, large = false, Destination.Achievements(persona.id))
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(dev.odinportal.lumen.home.ui.LOADING_CARD_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Loading achievements…").assertExists()
    }

    @Test
    fun aLongCaptionStaysAboveTheTabs() = assertTheGamePageDoesNotOverlap(large = false)

    @Test
    fun atTheLargestSizesNothingOnTheGamePageOverlaps() = assertTheGamePageDoesNotOverlap(large = true)

    @Test
    fun theGamePageFocusStillGoesIntoTheStripAndBack() {
        start(personaSet(), large = false, Destination.Achievements(persona.id))
        waitFor("All  3")
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_BUTTON_A)
        waitFor("of players have it", substring = true)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.waitUntil(2_000) { compose.onAllNodesWithText("of players have it", substring = true).fetchSemanticsNodes().isEmpty() }
        assertEquals(Destination.Achievements(persona.id), controller.navigator.current.destination)
    }
}
