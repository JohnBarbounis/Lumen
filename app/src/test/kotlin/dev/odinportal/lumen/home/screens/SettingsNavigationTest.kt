package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.ui.ChoiceListKeys
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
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

/** Selene's two-pane settings: Up/Down picks a group, Right or A goes into its rows, Left or B comes back, B closes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SettingsNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private var updateChecks = 0

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val updates = dev.odinportal.lumen.home.update.UpdateCheck(
            scope,
            { updateChecks++; dev.odinportal.lumen.home.update.ReleaseLookup.NothingPublished },
            "3.0",
            java.io.File(System.getProperty("java.io.tmpdir"), "lumen-update-test-unused"),
        )
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, updates = updates)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        controller.navigate(Destination.Settings)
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

    /** Up / Down along the groups from the focused one to [target] (Settings opens on Home Screen, not the first group). */
    private fun toGroup(target: SettingsGroup) {
        val from = SettingsGroup.fromKey(focusedTag()) ?: error("no group focused: ${focusedTag()}")
        // (groups with nothing to show are left out of the list, so step until it is reached)
        val key = if (target.ordinal > from.ordinal) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
        repeat(SettingsGroup.entries.size) { if (focusedTag() != target.key) press(key) }
        compose.onNodeWithTag(target.key).assertIsFocused()
    }

    @Test
    fun opensOnTheFirstGroupAndDownShowsTheNextGroupsRows() {
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()
        compose.onNodeWithTag("use_as_home").assertExists()

        // Home Screen first (user, 2026-12-07: "first one should be home"), then the layouts' own settings (user, 2026-12-10)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(SettingsGroup.LAYOUTS.key).assertIsFocused()
        compose.onNodeWithTag("spotlight_order").assertExists()
        compose.onNodeWithTag("use_as_home").assertDoesNotExist()
    }

    @Test
    fun removedControlsAreAbsentFromGroupsAndSearch() {
        compose.onNodeWithText("Theme and Display").assertDoesNotExist()
        compose.onNodeWithTag(SettingsGroup.ACCESSIBILITY.key).assertDoesNotExist()
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(SettingsSearchKeys.FIELD).performTextInput("trailer")
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
        compose.onNodeWithText("No setting matches that.").assertExists()
    }

    @Test
    fun steamAccountSettingsAreAbsent() {
        toGroup(SettingsGroup.ACCOUNTS)
        compose.onNodeWithTag(SettingsKeys.STEAM_ACCOUNT).assertDoesNotExist()
        compose.onNodeWithTag(SettingsKeys.STEAM_WEB_API_KEY).assertDoesNotExist()
        compose.onNodeWithTag(SettingsKeys.RA_ACCOUNT).assertExists()
    }

    @Test
    fun systemUpdateCheckRunsWhenSelected() {
        toGroup(SettingsGroup.ADVANCED)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(SettingsKeys.CHECK_UPDATES).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, updateChecks)
        compose.onNodeWithText("No updates yet").assertExists()
    }

    /** QA 2026-12-05: scrolling down a group left its top row half cut off under the group's name. */
    @Test
    fun scrollingDownNeverLeavesTheTopRowHalfCutOff() {
        // Home Screen: the longest group (a section per layout)
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(14) { step ->
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val list = compose.onNodeWithTag(dev.odinportal.lumen.home.ui.SETTINGS_ROWS_TAG, useUnmergedTree = true).fetchSemanticsNode()
            val top = list.positionInRoot.y
            // scrolled to its end, the last row rests on the list's foot (user, 2026-12-07: no gap under it), and the row
            // at the top is where the end puts it
            val range = list.config[androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange]
            if (range.value() >= range.maxValue() - 1f) return@repeat
            list.children.forEach { row ->
                val rowTop = row.positionInRoot.y
                val rowBottom = rowTop + row.size.height
                assertFalse("after Down ${step + 1} a row runs from $rowTop to $rowBottom across the list's top ($top)", rowTop < top - 1f && rowBottom > top + 1f)
            }
        }
    }

    @Test
    fun homeComesFirstSearchAndChangedLastAndTheGroupsStopAtTheirEnds() {
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()
        // the categories don't go round (user, 2026-12-07)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(SettingsGroup.SEARCH.key).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(SettingsGroup.CHANGED.key).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(SettingsGroup.ADVANCED.key).assertIsFocused()
    }

    @Test
    fun aGroupsRowsGoRoundOnAFreshPressButAHeldOneStopsAtTheEnd() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("use_as_home").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        val last = focusedTag()
        assertTrue("Up on the first row goes to the last one: $last", last != null && last != "use_as_home" && SettingsGroup.fromKey(last) == null)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("use_as_home").assertIsFocused()
        // held: the repeats stop on the first row
        compose.runOnUiThread { controller.onAction(dev.odinportal.lumen.home.input.InputAction.UP, isRepeat = true) }
        compose.waitForIdle()
        compose.onNodeWithTag("use_as_home").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(last, focusedTag())
        compose.runOnUiThread { controller.onAction(dev.odinportal.lumen.home.input.InputAction.DOWN, isRepeat = true) }
        compose.waitForIdle()
        assertEquals("a held Down stops on the last row", last, focusedTag())
    }

    @Test
    fun removedGameMusicDoesNotAppearInSettingsOrChanged() {
        shell.preferences.setHomeMode(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.HOME_MODE)
        shell.preferences.setBatterySaver(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.BATTERY_SAVER)
        shell.settings.state.value = dev.odinportal.lumen.core.settings.UiSettings()
        shell.preferences.setGameSongs(enabled = true)
        compose.waitForIdle()

        toGroup(SettingsGroup.SOUND)
        compose.onNodeWithText("Game music").assertDoesNotExist()
        compose.onNodeWithTag("game_songs").assertDoesNotExist()
        compose.onNodeWithTag("music_volume").assertExists()
        compose.onNodeWithTag("background_music").assertExists()

        toGroup(SettingsGroup.CHANGED)
        compose.onNodeWithTag("game_songs").assertDoesNotExist()
        compose.onNodeWithText("Nothing changed yet.").assertExists()
    }

    @Test
    fun searchFindsASettingByNameAndOpensItsGroupOnIt() {
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Find a setting").assertExists()

        compose.onNodeWithTag(SettingsSearchKeys.FIELD).assertIsFocused()
        compose.onNodeWithTag(SettingsSearchKeys.FIELD).performTextInput("music volume")
        compose.mainClock.advanceTimeBy(200) // the search's settle
        compose.waitForIdle()
        compose.onNodeWithTag(SettingsSearchKeys.hit("music_volume")).assertExists()

        // Down puts the keyboard away and goes into the matches, A opens the first
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("Find a setting").assertDoesNotExist()
        compose.onNodeWithTag("music_volume").assertIsFocused()
        compose.onNodeWithText("Music").assertExists()
    }

    /** QA 2026-12-05: a setting opened from the search left its section's title half cut off under the group's name. */
    @Test
    fun aSettingOpenedFromTheSearchLeavesNoTitleHalfCutOff() {
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(SettingsSearchKeys.FIELD).performTextInput("installed games only")
        compose.mainClock.advanceTimeBy(200) // the search's settle
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithTag(DownloadSettingsKeys.INSTALLED_ONLY).assertIsFocused()
        val list = compose.onNodeWithTag(dev.odinportal.lumen.home.ui.SETTINGS_ROWS_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val top = list.positionInRoot.y
        val rows = compose.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(dev.odinportal.lumen.home.ui.SETTINGS_ROWS_TAG)), useUnmergedTree = true)
            .fetchSemanticsNodes()
        rows.forEach { node ->
            val nodeTop = node.positionInRoot.y
            val nodeBottom = nodeTop + node.size.height
            assertFalse("something runs from $nodeTop to $nodeBottom across the list's top ($top)", nodeTop < top - 1f && nodeBottom > top + 1f)
        }
    }

    @Test
    fun bClosesTheSearchBackOnTheSearchGroup() {
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(SettingsSearchKeys.FIELD).performTextInput("qq")
        compose.mainClock.advanceTimeBy(200) // the search's settle
        compose.waitForIdle()
        compose.onNodeWithText("No setting matches that.").assertExists()

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag(SettingsGroup.SEARCH.key).assertIsFocused()
    }

    @Test
    fun rightEntersTheRowsAndLeftComesBack() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("use_as_home").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("home_view").assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()

        // back on the row left
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag("home_view").assertIsFocused()
    }

    @Test
    fun aOpensTheLayoutPickerWhereLeftRightAndAPick() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("home_view").assertIsFocused()
        assertEquals(HomeMode.SHELF, shell.preferences.homeMode.value)

        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertExists()
        // the layouts in a row along the bottom of a full-screen preview (Spotlight, Library, Shelf, Art Book): left twice from Shelf
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertDoesNotExist()
        assertEquals(HomeMode.SPOTLIGHT, shell.preferences.homeMode.value)
        compose.onNodeWithTag("home_view").assertIsFocused()
    }

    @Test
    fun bClosesAChoicesListWithoutAChangeAndLeftOnAChoiceGoesBackToTheGroups() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertDoesNotExist()
        assertEquals(HomeMode.SHELF, shell.preferences.homeMode.value)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag("home_view").assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()
        assertEquals(HomeMode.SHELF, shell.preferences.homeMode.value)
    }

    @Test
    fun aNumberMovesAlongItsSliderWithLeftAndRightAndStopsAtTheEnds() {
        toGroup(SettingsGroup.SOUND)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("music_volume").assertIsFocused()
        assertEquals(50, shell.preferences.musicVolume.value)

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(75, shell.preferences.musicVolume.value)
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals(100, shell.preferences.musicVolume.value)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(100, shell.preferences.musicVolume.value)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertDoesNotExist()

        repeat(5) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(0, shell.preferences.musicVolume.value)
        compose.onNodeWithText("Off").assertExists()
        compose.onNodeWithTag("music_volume").assertIsFocused()
    }

    @Test
    fun resetAsksFirstThenPutsLumensSettingsBackAndKeepsTheRest() {
        val folder = "content://com.android.externalstorage.documents/tree/primary%3AGameNative"
        shell.library.folder.value = folder
        shell.settings.state.value = dev.odinportal.lumen.core.settings.UiSettings(oledBlack = true, reducedMotion = true)
        shell.preferences.setMusicVolume(0)
        shell.preferences.setGameSongs(enabled = true)
        compose.waitForIdle()

        compose.showSettingsRow(SettingsKeys.RESET)
        compose.onNodeWithTag(SettingsKeys.RESET).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset Lumen settings?").assertExists()
        // the safe answer first
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(0, shell.preferences.musicVolume.value)

        compose.onNodeWithTag(SettingsKeys.RESET).performClick()
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.MUSIC_VOLUME, shell.preferences.musicVolume.value)
        assertEquals(dev.odinportal.lumen.home.shell.ShellPreferenceDefaults.GAME_SONGS, shell.preferences.gameSongs.value)
        val ui = shell.settings.state.value
        assertEquals(false, ui.oledBlack)
        assertEquals(false, ui.reducedMotion)
        assertEquals(folder, shell.library.folder.value)
    }

    @Test
    fun bInTheRowsGoesBackToTheGroupsAndBOnTheGroupsCloses() {
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag("use_as_home").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag(SettingsGroup.START_UP.key).assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun reopenedSettingsComeBackToTheGroupLeft() {
        toGroup(SettingsGroup.SOUND)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(SettingsKeys.BACKGROUND_MUSIC).assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_B)
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        compose.onNodeWithTag(SettingsGroup.SOUND.key).assertIsFocused()
        compose.onNodeWithText("Music").assertExists()
    }

    @Test
    fun aRowLeftForAnotherScreenIsFocusedOnTheWayBack() {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.showSettingsRow(SettingsKeys.HIDDEN_GAMES)
        compose.onNodeWithTag(SettingsKeys.HIDDEN_GAMES).performClick()
        compose.waitForIdle()
        assertEquals(Destination.HiddenGames, controller.navigator.current.destination)

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag(SettingsKeys.HIDDEN_GAMES).assertIsFocused()
    }

    /** A first row opened from search keeps its section title visible. */
    @Test
    fun aFirstRowOpenedFromTheSearchShowsItsSectionTitle() {
        toGroup(SettingsGroup.SEARCH)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(SettingsSearchKeys.FIELD).performTextInput("music volume")
        compose.mainClock.advanceTimeBy(200) // the search's settle
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithTag("music_volume").assertIsFocused()
        val list = compose.onNodeWithTag(dev.odinportal.lumen.home.ui.SETTINGS_ROWS_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val title = compose.onNodeWithText("Music").fetchSemanticsNode()
        assertTrue("the title (${title.positionInRoot.y}) shows below the list's top (${list.positionInRoot.y})", title.positionInRoot.y >= list.positionInRoot.y - 1f)
    }

    private fun focusedTag(): String? = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } }

    private fun quick(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
    }

    @Test
    fun rightThenLeftFasterThanAFrameEndsOnTheGroups() {
        quick(KeyEvent.KEYCODE_DPAD_RIGHT)
        quick(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.waitForIdle()
        assertEquals(SettingsGroup.START_UP.key, focusedTag())
    }

    @Test
    fun rightThenDownFasterThanAFrameEndsOnTheSecondRow() {
        quick(KeyEvent.KEYCODE_DPAD_RIGHT)
        quick(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        assertEquals("home_view", focusedTag())
    }
}
