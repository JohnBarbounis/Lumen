package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.retro.RaMatch
import dev.odinportal.lumen.core.retro.RaResult
import dev.odinportal.lumen.core.steam.GameAchievement
import dev.odinportal.lumen.core.steam.GameAchievements
import dev.odinportal.lumen.core.steam.SteamAchievementInfo
import dev.odinportal.lumen.home.fakes.FakeIme
import dev.odinportal.lumen.home.fakes.FakeRetroAchievements
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSteamAccount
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RetroAchievements for ROMs: the Details stat, the achievements list (points, hardcore) and the sign-in page. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class RetroAchievementsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private lateinit var view: android.view.View

    private val rom = fakeGame(1, GameSource.EMULATION).copy(
        id = "rom:snes:primary:ROMs/snes/Super Game (USA).sfc",
        title = "Super Game",
        launchExtras = mapOf(
            Emulation.EXTRA_SYSTEM to "snes",
            Emulation.EXTRA_DOCUMENT_ID to "primary:ROMs/snes/Super Game (USA).sfc",
            Emulation.EXTRA_DOCUMENT_URI to "content://docs/tree/x/document/primary%3AROMs%2Fsnes%2FSuper%20Game.sfc",
        ),
    )

    private fun achievement(id: Int, name: String, points: Int, unlocked: Boolean, hardcore: Boolean = false) = GameAchievement(
        SteamAchievementInfo(id.toString(), name, "Do $name", "https://media.retroachievements.org/Badge/$id.png", null, false, 40.0, points),
        unlocked,
        if (unlocked) 1_700_000_000L else 0L,
        hardcore,
    )

    private val progress = RaResult(
        raGameId = 228,
        raTitle = "Super Game",
        match = RaMatch.HASH,
        achievements = GameAchievements(
            listOf(achievement(1, "First steps", 5, unlocked = true, hardcore = true), achievement(2, "Halfway", 10, unlocked = true), achievement(3, "The end", 25, unlocked = false)),
            playerKnown = true,
            playerError = null,
        ),
    )

    private fun start(retro: FakeRetroAchievements, destination: Destination, ime: FakeIme? = null, steam: FakeSteamAccount = FakeSteamAccount()) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val steamGame = fakeGame(2, GameSource.GAMENATIVE).copy(id = "gamenative:STEAM:620")
        val shell = FakeShell(games = listOf(rom, steamGame), scope = scope, retro = retro, steam = steam)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent {
            view = LocalView.current
            if (ime != null) ime.Provide { LumenShell(controller, systemReducedMotion = true) } else LumenShell(controller, systemReducedMotion = true)
        }
        compose.runOnUiThread { controller.navigate(destination) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (!::router.isInitialized) return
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

    /** Copies a key, then Right to Paste and A: the key fills in and Save takes the focus. */
    private fun pasteKey() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        compose.runOnUiThread {
            context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("key", " AbCdEf0123456789AbCdEf0123456789 "))
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
    }

    @Test
    fun upReachesTheKeyThenTheUsernameAndDownComesBack() {
        start(FakeRetroAchievements(), Destination.RetroAchievementsSignIn)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(RetroAchievementsKeysUi.OPEN).assertIsFocused()
    }

    /** QA 2026-12-05: the D-pad onto a field brought the keyboard up at once; only A (the hint's "Keyboard") or a tap does. */
    @Test
    fun theDpadOntoAFieldLeavesTheKeyboardDownUntilA() {
        val ime = FakeIme()
        start(FakeRetroAchievements(), Destination.RetroAchievementsSignIn, ime)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        assertEquals("no keyboard from the D-pad", 0, ime.shows)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, ime.shows)
        assertTrue(ime.visible.value)
        ime.dismiss()
        compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).performClick()
        compose.waitForIdle()
        assertTrue("a tap brings it up too", ime.shows > 1 && ime.visible.value)
    }

    /**
     * QA 2026-12-05 (again, on the device): with the focused text field holding an input session, the system brought its
     * keyboard up on every D-pad move onto a field, whatever showKeyboardOnFocus said, and the fake keyboard above never
     * saw it. The D-pad now focuses the frame; the text field (and an input session, the system's cue to type) only on A.
     */
    @Test
    fun theDpadOntoAFieldStartsNoInputSessionUntilA() {
        val ime = FakeIme()
        start(FakeRetroAchievements(), Destination.RetroAchievementsSignIn, ime)
        fun editing() = compose.runOnUiThread<Boolean> { view.onCheckIsTextEditor() }
        val userText = RetroAchievementsKeysUi.editor(RetroAchievementsKeysUi.USER_FIELD)
        val keyText = RetroAchievementsKeysUi.editor(RetroAchievementsKeysUi.KEY_FIELD)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        compose.onNodeWithTag(keyText).assertIsNotFocused()
        assertFalse("no input session on the key field from the D-pad", editing())
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(userText).assertIsNotFocused()
        assertFalse("no input session on the username from the D-pad", editing())
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag(userText).assertIsFocused()
        assertTrue("A starts typing", editing() && ime.visible.value)
        // B puts the keyboard away and ends the session; the next move does not bring it back
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertFalse(ime.visible.value)
        assertEquals(Destination.RetroAchievementsSignIn, controller.navigator.current.destination)
        compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).assertIsFocused()
        assertFalse("B ends the input session", editing())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        compose.onNodeWithTag(keyText).assertIsNotFocused()
        assertFalse(editing())
        assertEquals("the keyboard came up once, for A", 1, ime.shows)
    }

    /** QA 2026-12-05: the key's keyboard (number row, taller) covered the key field whole; the page rises above it. */
    @Test
    fun eachFieldRisesAboveTheKeyboardThatTypesIt() {
        val ime = FakeIme()
        start(FakeRetroAchievements(), Destination.RetroAchievementsSignIn, ime)
        val screen = compose.onRoot().fetchSemanticsNode().size.height
        fun bottom(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        // the device's Gboard: the username's keyboard covers the lower 52 %, the key's (with its number row) 58 %
        ime.heightPx = (screen * 0.58f).toInt()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.KEY_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("the key field (bottom ${bottom(RetroAchievementsKeysUi.KEY_FIELD)}) shows above the keyboard (${screen - ime.heightPx})", bottom(RetroAchievementsKeysUi.KEY_FIELD) <= screen - ime.heightPx)
        ime.dismiss()
        ime.heightPx = (screen * 0.52f).toInt()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("the username field shows above the keyboard", bottom(RetroAchievementsKeysUi.USER_FIELD) <= screen - ime.heightPx)
        assertTrue("and not off the top", compose.onNodeWithTag(RetroAchievementsKeysUi.USER_FIELD).fetchSemanticsNode().positionInRoot.y >= 0f)
    }

    private fun signedIn() = FakeRetroAchievements(RaAccountState.SignedIn("player")).also { it.results[rom.id] = progress }

    @Test
    fun achievementsHubShowsRomProgressWithoutSteamSignIn() {
        start(signedIn(), Destination.AchievementsHub)
        compose.onNodeWithTag(HUB_ROW_TAG + rom.id).assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Achievements(rom.id), controller.navigator.current.destination)
        compose.onNodeWithText("First steps").assertExists()
    }

    @Test
    fun achievementsHubDoesNotLoadSteamGames() {
        val steam = FakeSteamAccount(dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn("p", "1", 1))
        val requests = mutableListOf<Int>()
        steam.achievementsFor = { id ->
            requests += id
            GameAchievements(emptyList(), playerKnown = true, playerError = null)
        }
        start(signedIn(), Destination.AchievementsHub, steam = steam)
        compose.runOnUiThread {
            requests.clear()
            controller.achievementsHub.load(force = true)
        }
        compose.waitForIdle()
        assertTrue("Hub must not request Steam achievements", requests.isEmpty())
        compose.onNodeWithTag(HUB_ROW_TAG + rom.id).assertExists()
        compose.onNodeWithTag(HUB_ROW_TAG + "gamenative:STEAM:620").assertDoesNotExist()
    }

    @Test
    fun steamAchievementsRequireARealSteamGameId() {
        assertEquals(123, achievementAppIdOf("gamenative:STEAM:123"))
        assertEquals(456, achievementAppIdOf("droiddeck:STEAM:456"))
        assertEquals(null, achievementAppIdOf(rom.id))
        assertEquals(null, achievementAppIdOf("android:com.example.game"))
    }

    @Test
    fun aRomsDetailsShowItsRetroAchievementsProgressAndYOpensTheList() {
        start(signedIn(), Destination.Details(rom.id))
        compose.onNodeWithTag(DetailsKeys.ACHIEVEMENTS_STAT).assertExists()
        compose.onNodeWithText(" / 3").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.Achievements(rom.id), controller.navigator.current.destination)
    }

    @Test
    fun signedOutARomHasNoStat() {
        start(FakeRetroAchievements().also { it.results[rom.id] = progress }, Destination.Details(rom.id))
        compose.onNodeWithTag(DetailsKeys.ACHIEVEMENTS_STAT).assertDoesNotExist()
    }

    @Test
    fun theListShowsPointsAndTheHardcoreUnlock() {
        start(signedIn(), Destination.Achievements(rom.id))
        compose.onNodeWithTag("$ACHIEVEMENT_ROW_TAG:1").assertExists()
        compose.onNodeWithTag("$ACHIEVEMENT_ROW_TAG:3").assertExists()
        compose.onAllNodesWithText("Hardcore", substring = true).fetchSemanticsNodes().let { assertEquals(1, it.size) }
        compose.onAllNodesWithText("25 points", substring = true).fetchSemanticsNodes().let { assertEquals(true, it.isNotEmpty()) }
        compose.onNodeWithText("2 of 3 unlocked  ·  15 / 40 points", substring = true).assertExists()
    }

    @Test
    fun aTitleMatchSaysSo() {
        val retro = signedIn().also { it.results[rom.id] = progress.copy(match = RaMatch.TITLE) }
        start(retro, Destination.Achievements(rom.id))
        compose.onNodeWithText("Matched by title", substring = true).assertExists()
    }

    @Test
    fun signedOutTheListSaysWhereToSignIn() {
        start(FakeRetroAchievements(), Destination.Achievements(rom.id))
        compose.onNodeWithText("Sign in to RetroAchievements in Settings > Users and Accounts to see them.").assertExists()
    }

    @Test
    fun theSignInChecksTheUsernameAndKeyThenCloses() {
        val retro = FakeRetroAchievements(RaAccountState.SignedOut(username = "player"))
        start(retro, Destination.RetroAchievementsSignIn)
        compose.onNodeWithTag(RetroAchievementsKeysUi.OPEN).assertIsFocused()
        compose.onNodeWithText("retroachievements.org/settings").assertExists()
        pasteKey()
        compose.onNodeWithTag(RetroAchievementsKeysUi.SAVE).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.waitForIdle()
        assertEquals(listOf("player" to "AbCdEf0123456789AbCdEf0123456789"), retro.signIns)
        assertNotEquals(Destination.RetroAchievementsSignIn, controller.navigator.current.destination)
    }

    @Test
    fun aRejectedSignInStaysWithTheReason() {
        val retro = FakeRetroAchievements(RaAccountState.SignedOut(username = "player")).also {
            it.signInError = "RetroAchievements didn't accept that username and key."
        }
        start(retro, Destination.RetroAchievementsSignIn)
        pasteKey()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("RetroAchievements didn't accept that username and key.").assertExists()
        assertEquals(Destination.RetroAchievementsSignIn, controller.navigator.current.destination)
    }

    @Test
    fun theAccountRowsLiveUnderUsersAndAccountsNextToSteam() {
        assertEquals(SettingsGroup.ACCOUNTS, settingsGroupOf(SettingsKeys.RA_ACCOUNT))
        assertEquals(SettingsGroup.ACCOUNTS, settingsGroupOf(SettingsKeys.RA_SIGN_OUT))
        assertEquals(settingsGroupOf(SettingsKeys.STEAM_ACCOUNT), settingsGroupOf(SettingsKeys.RA_ACCOUNT))
        assertEquals("RetroAchievements", settingsSectionOf(SettingsKeys.RA_ACCOUNT))
    }
}
