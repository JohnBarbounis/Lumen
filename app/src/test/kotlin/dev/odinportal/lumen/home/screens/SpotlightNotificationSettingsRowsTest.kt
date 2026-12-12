package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.settings.ArtBookPanelArt
import dev.odinportal.lumen.core.settings.ArtBookSpeed
import dev.odinportal.lumen.core.settings.IdleScreenAfter
import dev.odinportal.lumen.core.settings.LibraryBackground
import dev.odinportal.lumen.core.settings.LibraryTileNames
import dev.odinportal.lumen.core.settings.LibraryTileSize
import dev.odinportal.lumen.core.settings.NoticeTime
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.TrailerDelay
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.ChoiceListKeys
import dev.odinportal.lumen.home.ui.SettingsItem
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

/** Settings > Spotlight and Notifications with the controller: every new row is reached, set and saved at once. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightNotificationSettingsRowsTest {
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

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private val ui: UiSettings get() = shell.settings.state.value

    private fun openGroup(group: SettingsGroup) {
        // the groups stop at their ends: up to the top, then down to it
        repeat(SettingsGroup.entries.size) { if (focused() != group.key) press(KeyEvent.KEYCODE_DPAD_UP) }
        repeat(SettingsGroup.entries.size) { if (focused() != group.key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(group.key, focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    private fun down(expected: String) {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(expected, focused())
    }

    /** Down until [key] has the focus (rows of the long Home Screen group). */
    private fun downTo(key: String) {
        repeat(60) { if (focused() != key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(key, focused())
    }

    /** A on a choice opens its list; [steps] down (or up) and A picks. */
    private fun pick(steps: Int) {
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertExists()
        repeat(kotlin.math.abs(steps)) { press(if (steps > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(ChoiceListKeys.LIST).assertDoesNotExist()
    }

    @Test
    fun everySpotlightRowIsReachedAndSetWithTheController() {
        // a section of Layouts (user, 2026-12-10: out of Home Screen, which they made long)
        openGroup(SettingsGroup.LAYOUTS)
        downTo("spotlight_order")

        // no "Start on the first game" row: Spotlight always opens on a game now (user, 2026-12-05)
        compose.onNodeWithTag("spotlight_start_first_game").assertDoesNotExist()

        down(SpotlightSettingsKeys.BACKGROUND_SHADE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(75, ui.spotlight.backgroundShade)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("stops at its end", 100, ui.spotlight.backgroundShade)
        assertEquals(SpotlightSettingsKeys.BACKGROUND_SHADE, focused())

        down(SpotlightSettingsKeys.ACHIEVEMENTS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.spotlight.achievements)
        down(SpotlightSettingsKeys.STATS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.spotlight.stats)
        down(SpotlightSettingsKeys.SCREENSHOTS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.spotlight.screenshots)
        down(SpotlightSettingsKeys.EXPANDED_ARTWORK)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.spotlight.expandedArtwork)
        down(SpotlightSettingsKeys.TRAILER_DELAY)
        pick(2)
        assertEquals(TrailerDelay.NEVER, ui.spotlight.trailerDelay)

        // no Idle screen row (the screensaver is off, user 2026-12-05)
        compose.onNodeWithTag(SpotlightSettingsKeys.IDLE_SCREEN).assertDoesNotExist()

        // no Store, News or Steam in the tests: those cards' switches aren't offered
        listOf(SpotlightCard.CAPTURES, SpotlightCard.ACTIVITY, SpotlightCard.SURPRISE).forEach { card ->
            down(SpotlightSettingsKeys.card(card))
            press(KeyEvent.KEYCODE_BUTTON_A)
            assertFalse(card.shownBy(ui.spotlight))
        }
        compose.onNodeWithTag(SpotlightSettingsKeys.card(SpotlightCard.STORE)).assertDoesNotExist()
        compose.onNodeWithTag("spotlight_card_library").assertDoesNotExist()
        compose.onNodeWithTag(SpotlightSettingsKeys.card(SpotlightCard.NEWS)).assertDoesNotExist()
        // the Achievements card is gone (the profile menu opens the hub, user 2026-12-05)
        compose.onNodeWithTag("spotlight_card_achievements").assertDoesNotExist()

        down(SpotlightSettingsKeys.CARD_PICTURES)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.spotlight.cardPictures)

        // the next layout's section follows
        down(GridSettingsKeys.TILE_SIZE)
    }

    @Test
    fun everyLibraryShelfAndArtBookRowIsReachedAndSetWithTheController() {
        openGroup(SettingsGroup.START_UP)
        downTo(SettingsKeys.COLLECTION_ORDER)
        pick(1)
        assertEquals(dev.odinportal.lumen.home.shell.CollectionOrder.entries[1], shell.preferences.collectionOrder.value)

        // Library: Left back to the groups, then Layouts
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        openGroup(SettingsGroup.LAYOUTS)
        downTo(GridSettingsKeys.TILE_SIZE)
        pick(-1)
        assertEquals(LibraryTileSize.SMALL, ui.gameLibrary.tileSize)
        down(GridSettingsKeys.NAMES)
        pick(1)
        assertEquals(LibraryTileNames.ALWAYS, ui.gameLibrary.names)
        down(GridSettingsKeys.BACKGROUND)
        // game art is the default (user, 2026-12-07)
        pick(-1)
        assertEquals(LibraryBackground.WALLPAPER, ui.gameLibrary.background)
        down(GridSettingsKeys.DIM)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.gameLibrary.dimNotInstalled)

        // Shelf
        down(LibrarySettingsKeys.LOGOS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.library.logos)
        down(LibrarySettingsKeys.STATS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.library.stats)
        down(LibrarySettingsKeys.GENRES)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.library.genres)
        down(LibrarySettingsKeys.ACHIEVEMENTS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.library.achievements)
        down(LibrarySettingsKeys.TRAILERS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.library.trailers)

        // Art Book
        down(ArtBookSettingsKeys.PANEL_ART)
        pick(1)
        assertEquals(ArtBookPanelArt.GAMES, ui.artBook.panelArt)
        down(ArtBookSettingsKeys.LOGOS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.artBook.logos)
        down(ArtBookSettingsKeys.SPEED)
        pick(1)
        assertEquals(ArtBookSpeed.FAST, ui.artBook.speed)
        down(ArtBookSettingsKeys.SOURCES)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.artBook.sources)
        down(ArtBookSettingsKeys.SYSTEMS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.artBook.systems)

        // the last row: Down goes round to the first (user, 2026-12-07)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("spotlight_order", focused())
        assertEquals(
            setOf(
                GridSettingsKeys.TILE_SIZE, GridSettingsKeys.NAMES, GridSettingsKeys.BACKGROUND, GridSettingsKeys.DIM,
                LibrarySettingsKeys.LOGOS, LibrarySettingsKeys.STATS, LibrarySettingsKeys.TRAILERS, LibrarySettingsKeys.GENRES,
                LibrarySettingsKeys.ACHIEVEMENTS, ArtBookSettingsKeys.PANEL_ART, ArtBookSettingsKeys.LOGOS, ArtBookSettingsKeys.SPEED,
                ArtBookSettingsKeys.SOURCES, ArtBookSettingsKeys.SYSTEMS,
            ),
            changedSpotlightAndNotifications(ui),
        )

        compose.runOnUiThread { resetLumenSettings(controller) }
        compose.waitForIdle()
        assertEquals(dev.odinportal.lumen.core.settings.GameLibrarySettings(), ui.gameLibrary)
        assertEquals(dev.odinportal.lumen.core.settings.ArtBookSettings(), ui.artBook)
        assertEquals(dev.odinportal.lumen.core.settings.LibrarySettings(), ui.library)
    }

    @Test
    fun everyStartUpRowIsReachedAndSetWithTheController() {
        openGroup(SettingsGroup.START_UP)
        assertEquals("use_as_home", focused())
        // one row opens Android's home apps: no Default home app beside it (owner, 2026-12-06)
        compose.onNodeWithTag("default_home").assertDoesNotExist()
        compose.onNodeWithText("Default home app").assertDoesNotExist()
        down("home_view")

        val prefs = shell.preferences
        down(SettingsKeys.HOME_START_TAB)
        compose.onNodeWithText("All").assertExists()
        // All (index 1) up to Last used
        pick(-1)
        assertEquals(dev.odinportal.lumen.home.shell.HOME_START_LAST_USED, prefs.homeStartTab.value)
        pick(3)
        assertEquals(SourceTab.DROIDDECK.name, prefs.homeStartTab.value)

        down(SettingsKeys.HOME_START_FILTER)
        compose.onNodeWithText("All games").assertExists()
        pick(1)
        assertEquals(HomeFilter.FAVOURITES.name, prefs.homeStartFilter.value)

        down(SettingsKeys.TAB_ORDER)
        down(SettingsKeys.COLLECTION_ORDER)

        // first of Games shown, where the "my whole Steam library shows" question looks (Reddit, 2026-12)
        down(SettingsKeys.HIDE_NOT_INSTALLED)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(ui.hideNotInstalled)

        downTo(SettingsKeys.START_UP_ANIMATION)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(prefs.startUpAnimation.value)

        down(SettingsKeys.START_UP_SOUND)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.startUpSound)

        val d = dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
        val changed = changedSettings(
            UiSettings(startUpSound = ui.startUpSound, hideNotInstalled = ui.hideNotInstalled), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME, d.TRAILER_SOUND, null, d.GAME_SONGS,
            d.SONGS_WITHOUT_TRAILERS, d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
            homeStartTab = prefs.homeStartTab.value, homeStartFilter = prefs.homeStartFilter.value, startUpAnimation = prefs.startUpAnimation.value,
        )
        assertEquals(
            setOf(
                SettingsKeys.HOME_START_TAB, SettingsKeys.HOME_START_FILTER, SettingsKeys.HIDE_NOT_INSTALLED, SettingsKeys.START_UP_ANIMATION,
                SettingsKeys.START_UP_SOUND,
            ),
            changed,
        )

        compose.runOnUiThread { resetLumenSettings(controller) }
        compose.waitForIdle()
        assertEquals(d.HOME_START_TAB, prefs.homeStartTab.value)
        assertEquals(d.HOME_START_FILTER, prefs.homeStartFilter.value)
        assertTrue(prefs.startUpAnimation.value)
        assertTrue(ui.startUpSound)
        assertFalse(ui.hideNotInstalled)
    }

    @Test
    fun theNewStartUpChoicesStartAsLumenAlwaysDid() {
        val d = dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
        assertEquals(SourceTab.ALL.name, d.HOME_START_TAB)
        assertEquals(HomeFilter.ALL.name, d.HOME_START_FILTER)
        assertTrue(d.START_UP_ANIMATION)
        assertEquals(dev.odinportal.lumen.core.settings.LibrarySettings(trailers = true, genres = true, achievements = true), UiSettings().library)
        // Opens on: the chosen source, the last one for Last used, All for a name Lumen doesn't know
        assertEquals("ALL", startTabName(d.HOME_START_TAB, "MOONLIGHT"))
        assertEquals("MOONLIGHT", startTabName(dev.odinportal.lumen.home.shell.HOME_START_LAST_USED, "MOONLIGHT"))
        assertEquals("EMULATION", startTabName("EMULATION", "ALL"))
        assertEquals("ALL", startTabName("STEAM", "ALL"))
        assertEquals(HomeFilter.UNPLAYED.key, startFilterKey("UNPLAYED"))
        assertEquals(HomeFilter.ALL.key, startFilterKey("nope"))
    }

    @Test
    fun everyKeyLivesInExactlyOneSection() {
        val keys = SETTINGS_LAYOUT.values.flatMap { sections -> sections.flatMap { it.keys } }
        assertEquals(keys.groupBy { it }.filterValues { it.size > 1 }.keys, emptySet<String>())
        assertFalse("default_home" in keys)
    }

    @Test
    fun everyNotificationRowIsReachedAndSetWithTheController() {
        openGroup(SettingsGroup.NOTIFICATIONS)
        assertEquals(NotificationSettingsKeys.SESSION_CARD, focused())
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.notifications.sessionCard)

        down(NotificationSettingsKeys.PROGRESS_CARDS)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.notifications.progressCards)

        down("gamenative_downloads")
        // no update check in the tests: its row isn't offered
        compose.onNodeWithTag(NotificationSettingsKeys.UPDATE_CHECKS).assertDoesNotExist()

        down(NotificationSettingsKeys.SOUND)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.notifications.sound)

        down(NotificationSettingsKeys.TIME)
        pick(1)
        assertEquals(NoticeTime.LONG, ui.notifications.time)
    }

    @Test
    fun theStartUpSoundSitsInStartUp() {
        assertEquals(SettingsGroup.START_UP, settingsGroupOf(SettingsKeys.START_UP_SOUND))
        openGroup(SettingsGroup.START_UP)
        repeat(30) { if (focused() != SettingsKeys.START_UP_SOUND) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(SettingsKeys.START_UP_SOUND, focused())
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(ui.startUpSound)
    }

    @Test
    fun changedListsTheNewRowsAndResetPutsThemBack() {
        compose.runOnUiThread {
            shell.settings.state.value = ui.copy(
                startUpSound = false,
                spotlight = SpotlightSettings(surpriseCard = false, trailerDelay = TrailerDelay.S5),
                library = dev.odinportal.lumen.core.settings.LibrarySettings(genres = false),
                notifications = NotificationSettings(sessionCard = false, time = NoticeTime.SHORT),
            )
        }
        compose.waitForIdle()
        assertEquals(
            setOf(
                SettingsKeys.START_UP_SOUND, SpotlightSettingsKeys.card(SpotlightCard.SURPRISE), SpotlightSettingsKeys.TRAILER_DELAY,
                LibrarySettingsKeys.GENRES, NotificationSettingsKeys.SESSION_CARD, NotificationSettingsKeys.TIME,
            ),
            changedSpotlightAndNotifications(ui),
        )
        // Settings opens on Home Screen; Changed is at the foot, above Search (user, 2026-12-07)
        repeat(SettingsGroup.entries.size) { if (focused() != SettingsGroup.CHANGED.key) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(SettingsGroup.CHANGED.key, focused())
        // Spotlight's come first under Changed, under its name
        compose.onNodeWithTag(SpotlightSettingsKeys.card(SpotlightCard.SURPRISE)).assertExists()
        compose.onNodeWithTag(SpotlightSettingsKeys.TRAILER_DELAY).assertExists()
        compose.onNodeWithTag(SpotlightSettingsKeys.IDLE_SCREEN).assertDoesNotExist()

        compose.runOnUiThread { resetLumenSettings(controller) }
        compose.waitForIdle()
        assertEquals(SpotlightSettings(), ui.spotlight)
        assertEquals(dev.odinportal.lumen.core.settings.LibrarySettings(), ui.library)
        assertEquals(NotificationSettings(), ui.notifications)
        assertTrue(ui.startUpSound)
        compose.onNodeWithText("Nothing changed yet.").assertExists()
    }

    @Test
    fun whoIsPlayingShowsOnceTwoPeoplePlayAndTurnsTheQuestionOff() {
        // with the profiles in Users and Accounts (user, 2026-12-07)
        assertEquals(SettingsGroup.ACCOUNTS, settingsGroupOf(SettingsKeys.WHO_AT_START))
        openGroup(SettingsGroup.ACCOUNTS)
        compose.onNodeWithTag(SettingsKeys.WHO_AT_START).assertDoesNotExist()

        compose.runOnUiThread { kotlinx.coroutines.runBlocking { controller.profiles.add("Player 2", "selene") } }
        compose.waitForIdle()
        assertTrue(controller.profiles.askAtStart)
        repeat(6) { if (focused() != SettingsKeys.WHO_AT_START) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(SettingsKeys.WHO_AT_START, focused())
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(controller.profiles.askAtStart)
        assertEquals(setOf(SettingsKeys.WHO_AT_START), changedSettingsNow())

        compose.runOnUiThread { resetLumenSettings(controller) }
        compose.waitForIdle()
        assertTrue(controller.profiles.askAtStart)
    }

    /** What Changed holds with everything else as Lumen ships. */
    private fun changedSettingsNow(): Set<String> {
        val d = dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
        return changedSettings(
            UiSettings(), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME, d.TRAILER_SOUND, null, d.GAME_SONGS,
            d.SONGS_WITHOUT_TRAILERS, d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
            askAtStart = controller.profiles.book.askAtStart,
        )
    }

    @Test
    fun searchFindsTheNewRows() {
        val items = listOf(
            SettingsItem.Toggle(SpotlightSettingsKeys.card(SpotlightCard.NEWS), "News card", checked = true, onToggle = {}),
            SettingsItem.Toggle(NotificationSettingsKeys.SOUND, "Notification sound", checked = true, onToggle = {}),
        )
        assertEquals(listOf(SpotlightSettingsKeys.card(SpotlightCard.NEWS)), findSettings(items, "news").map { it.key })
        assertEquals("Layouts · Spotlight cards", findSettings(items, "news card").single().where)
        assertEquals("Notifications", findSettings(items, "notification sound").single().where)
    }
}
