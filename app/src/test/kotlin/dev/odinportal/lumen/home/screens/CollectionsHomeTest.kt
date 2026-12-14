package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.CollectionOrder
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Collection's Sort (menu and Settings), and the player's collections in the filter strip, Settings and the home row. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class CollectionsHomeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    /** Game 1..6: Game 6 played most and last, Game 2 added last. */
    private val games = (1..6).map { i ->
        fakeGame(i).copy(
            lastPlayedAtMillis = if (i == 6) 9_000L else null,
            totalPlayMillis = if (i == 6) 60_000L else 0L,
            addedAtMillis = if (i == 2) 5_000L else 0L,
        )
    }

    private fun start(mode: HomeMode = HomeMode.SPOTLIGHT, setUp: (ShellController) -> Unit = {}) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(mode)
        shell.preferences.setSpotlightOrder(dev.odinportal.lumen.home.shell.SpotlightOrder.NAME)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        setUp(controller)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (!::router.isInitialized) return
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int, times: Int = 1) {
        repeat(times) {
            compose.runOnUiThread {
                router.onKeyDown(keyCode)
                router.onKeyUp(keyCode)
            }
            compose.waitForIdle()
        }
    }

    private fun focusedTile(): Int? =
        (1..6).firstOrNull { runCatching { compose.onNodeWithTag(HomeKeys.tile("g$it"), useUnmergedTree = true).assertIsFocused() }.isSuccess }

    // ---- Sort ----


    @Test
    fun theMenuHasNoSortInAnyLayout() {
        start()
        HomeMode.entries.forEach { mode ->
            compose.runOnUiThread { shell.preferences.setHomeMode(mode) }
            assertTrue("$mode", ControlCenter(controller).items().none { it.key == SORT_ITEM })
        }
    }


    // ---- collections in the filter strip ----

    @Test
    fun theStripShowsTheCollectionsAfterTheBuiltInFiltersAndR2ReachesThem() {
        start {
            it.collections.create("Couch co-op", firstGame = "g4")
            it.collections.setMember(it.collections.all.value.first().id, "g3", true)
            it.collections.create("Empty")
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_R2)
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_R2)
        }
        // the strip shows for a moment: catch it while it's up
        var frames = 0
        while (compose.onAllNodesWithTag(HOME_FILTER_STRIP_TAG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() && frames++ < 120) {
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.advanceTimeBy(100)
        val inStrip = hasAnyAncestor(hasTestTag(HOME_FILTER_STRIP_TAG))
        val lefts = (HomeFilter.entries.map { it.label } + listOf("Couch co-op", "Empty")).map { label ->
            val node = compose.onNode(hasText(label) and inStrip, useUnmergedTree = true).fetchSemanticsNode()
            node.positionInRoot.x
        }
        assertEquals("in strip order", lefts.sorted(), lefts)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // All games -> Favourites -> Not played yet -> Couch co-op: only its games, in the view's order
        press(KeyEvent.KEYCODE_BUTTON_R2, 2)
        compose.waitUntil(3_000) { focusedTile() == 3 }
        compose.onNodeWithTag(HomeKeys.tile("g4"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(HomeKeys.tile("g1"), useUnmergedTree = true).assertDoesNotExist()

        // the empty one is still a stop, and says so
        press(KeyEvent.KEYCODE_BUTTON_R2)
        compose.onNodeWithText("Nothing in Empty yet").assertExists()
        // and the strip goes round to the start (Installed: every game)
        press(KeyEvent.KEYCODE_BUTTON_R2)
        compose.waitUntil(3_000) { focusedTile() == 1 }
    }

    @Test
    fun aCollectionRemovedWhileItIsTheFilterLeavesAllGames() {
        start { it.collections.create("Couch co-op", firstGame = "g4") }
        press(KeyEvent.KEYCODE_BUTTON_R2, 3)
        compose.waitUntil(3_000) { focusedTile() == 4 }
        compose.runOnUiThread { controller.collections.delete(controller.collections.all.value.single().id) }
        compose.waitForIdle()
        compose.onNodeWithTag(HomeKeys.tile("g1"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aGameAddedToTheCollectionShownJoinsItsRow() {
        start { it.collections.create("Couch co-op", firstGame = "g4") }
        press(KeyEvent.KEYCODE_BUTTON_R2, 3)
        compose.waitUntil(3_000) { focusedTile() == 4 }
        compose.onNodeWithTag(HomeKeys.tile("g2"), useUnmergedTree = true).assertDoesNotExist()
        compose.runOnUiThread { controller.collections.setMember(controller.collections.all.value.single().id, "g2", true) }
        compose.waitForIdle()
        compose.onNodeWithTag(HomeKeys.tile("g2"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aGameGoneFromTheLibraryIsIgnored() {
        start { it.collections.create("Couch co-op", firstGame = "not-here") }
        press(KeyEvent.KEYCODE_BUTTON_R2, 3)
        compose.onNodeWithText("Nothing in Couch co-op yet").assertExists()
    }

    // ---- Settings > Games > Collections ----

    @Test
    fun collectionsAreRenamedAndDeletedFromSettingsAfterAsking() {
        start {
            it.collections.create("Couch co-op", firstGame = "g1")
            it.collections.create("Finish next")
        }
        compose.runOnUiThread { controller.navigate(Destination.Collections) }
        compose.waitForIdle()
        compose.onNodeWithText("New collection").assertExists()
        compose.onNodeWithText("1 game").assertExists()
        compose.onNodeWithText("0 games").assertExists()

        press(KeyEvent.KEYCODE_DPAD_DOWN) // Couch co-op
        press(KeyEvent.KEYCODE_BUTTON_A)
        val coop = controller.collections.all.value.first()
        assertEquals(Destination.CollectionName(collectionId = coop.id), controller.navigator.current.destination)
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextClearance()
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput("Co-op")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals(Destination.Collections, controller.navigator.current.destination)
        assertEquals("Co-op", controller.collections.get(coop.id)!!.name)

        // X asks; Keep it keeps it
        compose.waitUntil(3_000) { runCatching { compose.onNodeWithTag(CollectionsKeys.row(controller.collections.get(coop.id)!!)).assertIsFocused() }.isSuccess }
        press(KeyEvent.KEYCODE_BUTTON_X)
        assertEquals("Delete Co-op?", controller.dialog?.title)
        // QA 2026-12-05: the hints are the question's, not the list's X Delete / A Rename behind it
        compose.onNodeWithTag(dev.odinportal.lumen.home.ui.hintTag(dev.odinportal.lumen.home.input.InputAction.INFO)).assertDoesNotExist()
        compose.onNodeWithText("Rename").assertDoesNotExist()
        assertEquals("the answer and its hint", 2, compose.onAllNodesWithText("Keep it", useUnmergedTree = true).fetchSemanticsNodes().size)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(2, controller.collections.all.value.size)
        press(KeyEvent.KEYCODE_BUTTON_X)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertNull(controller.dialog)
        assertEquals(listOf("Finish next"), controller.collections.all.value.map { it.name })
        assertEquals("the game stays in the library", 6, shell.library.games.value.size)
    }

    @Test
    fun newCollectionFromSettingsStartsEmpty() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Collections) }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.CollectionName(), controller.navigator.current.destination)
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput("Finish next")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals(listOf("Finish next"), controller.collections.all.value.map { it.name })
        assertTrue(controller.collections.all.value.single().gameIds.isEmpty())
    }

    // ---- Settings > Games > Platforms (Reddit, 2.0.0: add platforms from Settings) ----

    @Test
    fun aPlatformMadeInSettingsStaysEmptyUntilGamesJoinIt() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.Platforms) }
        compose.waitForIdle()
        compose.onNodeWithText("New platform").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN) // past Sort automatically
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.CollectionName(platform = true), controller.navigator.current.destination)
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput("PS4")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals(Destination.Platforms, controller.navigator.current.destination)
        assertEquals(listOf("PS4"), controller.platforms.all.value.map { it.name })
        assertTrue("not a collection", controller.collections.all.value.isEmpty())
        val ps4 = controller.platforms.all.value.single()

        // another game moving between platforms leaves the empty one alone; the one a game leaves empty goes
        compose.runOnUiThread {
            val switch = controller.platforms.create("Switch ports", firstGame = "g1")!!
            controller.setPlatform("g1", null)
            assertNull(controller.platforms.get(switch.id))
            controller.setPlatform("g2", ps4.id)
            controller.setPlatform("g2", null)
            assertNull("emptied by the game leaving it", controller.platforms.get(ps4.id))
        }
    }

    @Test
    fun platformsAreRenamedAndDeletedFromSettings() {
        start { it.platforms.create("PS4", firstGame = "g1") }
        val ps4 = controller.platforms.all.value.single()
        compose.runOnUiThread { controller.navigate(Destination.Platforms) }
        compose.waitForIdle()
        compose.onNodeWithText("1 game").assertExists()
        press(KeyEvent.KEYCODE_DPAD_DOWN) // past Sort automatically
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.CollectionName(collectionId = ps4.id, platform = true), controller.navigator.current.destination)
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextClearance()
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput("PlayStation 4")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals("PlayStation 4", controller.platforms.get(ps4.id)!!.name)

        compose.waitUntil(3_000) { runCatching { compose.onNodeWithTag(CollectionsKeys.row(controller.platforms.get(ps4.id)!!)).assertIsFocused() }.isSuccess }
        press(KeyEvent.KEYCODE_BUTTON_X)
        assertEquals("Delete PlayStation 4?", controller.dialog?.title)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(controller.platforms.all.value.isEmpty())
        assertEquals("the game stays in the library", 6, shell.library.games.value.size)
    }

    @Test
    fun renamingTypesAfterTheNameThere() {
        // QA 2026-12-05: the cursor opened before the name, so typing went in front of it
        start { it.collections.create("Couch", firstGame = "g1") }
        val coop = controller.collections.all.value.single()
        compose.runOnUiThread { controller.navigate(Destination.CollectionName(collectionId = coop.id)) }
        compose.waitForIdle()
        compose.onNodeWithTag(COLLECTION_NAME_FIELD).performTextInput(" co-op")
        press(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals("Couch co-op", controller.collections.get(coop.id)!!.name)
    }
}
