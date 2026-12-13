package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.steam.SteamQrState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeSourceApps
import dev.odinportal.lumen.home.fakes.FakeSteamAccount
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SteamAccountUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController

    private val notInstalled = steamGame(620, "Portal 2", InstallState.NOT_INSTALLED)
    private val unknown = steamGame(400, "Portal", InstallState.UNKNOWN)

    private fun steamGame(appId: Int, title: String, state: InstallState) = GameEntry(
        id = "gamenative:STEAM:$appId",
        title = title,
        packageName = Integrations.GAMENATIVE_PACKAGE,
        component = null,
        source = GameSource.GAMENATIVE,
        lastPlayedAtMillis = null,
        totalPlayMillis = 0L,
        launchExtras = mapOf("app_id" to appId.toString(), "game_source" to "STEAM"),
        installState = state,
    )

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun start(
        games: List<GameEntry> = listOf(fakeGame(1), notInstalled, unknown),
        steam: FakeSteamAccount = FakeSteamAccount(),
        installed: Set<GameSource> = setOf(GameSource.ANDROID_NATIVE, GameSource.GAMENATIVE),
        detection: dev.odinportal.lumen.home.shell.GameNativeDetection = dev.odinportal.lumen.home.shell.NoGameNativeDetection,
        profiles: dev.odinportal.lumen.home.shell.ProfileStore = dev.odinportal.lumen.home.shell.MemoryProfileStore(),
    ) {
        shell = FakeShell(games = games, scope = scope, sourceApps = FakeSourceApps(installed), steam = steam, gameNativeDetection = detection, profileStore = profiles)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    private fun press(action: InputAction) {
        compose.runOnUiThread { controller.onAction(action, isRepeat = false) }
        compose.waitForIdle()
    }

    private fun openSettingsRow(key: String) {
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        compose.showSettingsRow(key)
        compose.onNodeWithTag(key).assertExists()
    }

    @Test
    fun signedOutSettingsOfferSignInAndOpenTheQrScreen() {
        start()
        openSettingsRow(SettingsKeys.STEAM_ACCOUNT)
        compose.onNodeWithText("Sign in with Steam").assertExists()
        compose.onNodeWithText("Not signed in").assertExists()
        compose.onNodeWithTag(SettingsKeys.STEAM_SIGN_OUT).assertDoesNotExist()

        compose.runOnUiThread { controller.navigate(Destination.SteamSignIn) }
        compose.waitForIdle()

        assertEquals(1, shell.steam.qrStarts)
        compose.onNodeWithTag(SteamSignInKeys.QR).assertExists()
        STEAM_SIGN_IN_STEPS.forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Waiting for your phone").assertExists()

        press(InputAction.BACK)
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        assertTrue(shell.steam.qrCancels >= 1)
        assertEquals(SteamQrState.Idle, shell.steam.qrState.value)
    }

    @Test
    fun anErrorShowsItsMessageAndAAsksForANewCode() {
        start()
        compose.runOnUiThread { controller.navigate(Destination.SteamSignIn) }
        compose.waitForIdle()

        shell.steam.qrState.value = SteamQrState.Error("Steam didn't start a sign-in: HTTP 503 (eresult 20)")
        compose.waitForIdle()
        compose.onNodeWithText("Steam didn't start a sign-in: HTTP 503 (eresult 20)").assertExists()
        compose.onNodeWithTag(SteamSignInKeys.QR).assertDoesNotExist()
        compose.onNodeWithTag(SteamSignInKeys.RETRY).assertIsFocused()

        press(InputAction.CONFIRM)
        assertEquals(2, shell.steam.qrStarts)
        compose.onNodeWithTag(SteamSignInKeys.QR).assertExists()
    }

    @Test
    fun signedInSettingsNameTheAccountAndSignOut() {
        start(steam = FakeSteamAccount(SteamAccountState.SignedIn("gaben", "76561198000000001", gameCount = 523)))
        openSettingsRow(SettingsKeys.STEAM_SIGN_OUT)
        // a row's caption shows while it is focused
        compose.focusSettingsRow(SettingsKeys.STEAM_ACCOUNT)
        compose.onNodeWithText("gaben").assertExists()
        compose.onNodeWithText("523 games. A reloads them.").assertExists()

        compose.runOnUiThread { controller.signOutOfSteam() }
        compose.waitForIdle()

        assertEquals(1, shell.steam.signOuts)
        compose.onNodeWithText("Sign in with Steam").assertExists()
    }

    private fun twoProfiles() = dev.odinportal.lumen.home.shell.MemoryProfileStore().apply {
        val mode = dev.odinportal.lumen.home.shell.HomeMode.SPOTLIGHT
        write(
            dev.odinportal.lumen.home.shell.ProfileBook(
                listOf(
                    dev.odinportal.lumen.home.shell.Profile("p1", "Ana", emptySet(), mode),
                    dev.odinportal.lumen.home.shell.Profile("p2", "Ben", emptySet(), mode),
                ),
                activeId = "p1",
            ),
        )
    }

    /** #22: on the shared account, the signed-in profile can sign in to its own; the account follows the profile. */
    @Test
    fun aProfileOnTheSharedAccountCanSignInToItsOwn() {
        start(steam = FakeSteamAccount(SteamAccountState.SignedIn("family", "1", 3)), profiles = twoProfiles())
        assertEquals("p1", shell.steam.profilesUsed.last())
        openSettingsRow(SettingsKeys.STEAM_PROFILE_ACCOUNT)
        compose.onNodeWithText("Steam account for Ana").assertExists()

        compose.runOnUiThread { controller.navigate(Destination.SteamProfileSignIn) }
        compose.waitForIdle()
        assertEquals(1, shell.steam.profileQrStarts)
        compose.onNodeWithText(STEAM_PROFILE_SIGN_IN_NOTE).assertExists()
        press(InputAction.BACK)

        compose.runOnUiThread { scope.launch { controller.profiles.switchTo("p2") } }
        compose.waitForIdle()
        assertEquals("p2", shell.steam.profilesUsed.last())
        compose.runOnUiThread { scope.launch { controller.profiles.remove("p1") } }
        compose.waitForIdle()
        assertEquals(listOf("p1"), shell.steam.profilesForgotten)
    }

    @Test
    fun aProfilesOwnAccountHasNoSecondSignInAndSignsOutToTheSharedOne() {
        start(steam = FakeSteamAccount(SteamAccountState.SignedIn("kid", "2", 1, ownProfile = true)), profiles = twoProfiles())
        openSettingsRow(SettingsKeys.STEAM_SIGN_OUT)
        compose.onNodeWithTag(SettingsKeys.STEAM_PROFILE_ACCOUNT).assertDoesNotExist()
        compose.focusSettingsRow(SettingsKeys.STEAM_SIGN_OUT)
        compose.onNodeWithText(STEAM_PROFILE_SIGN_OUT_ABOUT).assertExists()
    }

    @Test
    fun notInstalledGameOpensGameNativeStraightAwayWithTheTitleCopied() {
        start()
        compose.runOnUiThread { controller.launch(notInstalled) }
        compose.waitForIdle()

        // no prompt first (user, 2026-12-05)
        assertTrue(shell.launcher.launched.isEmpty())
        compose.onNodeWithText("Not installed").assertDoesNotExist()
        assertEquals(listOf("Portal 2"), shell.systemActions.clipboard)
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun withLumensServiceTypingTheSearchNothingGoesOnTheClipboard() {
        val requested = mutableListOf<String>()
        start(
            detection = object : dev.odinportal.lumen.home.shell.GameNativeDetection {
                override fun searchesFor(game: GameEntry) = true
                override fun installRequested(game: GameEntry) {
                    requested += game.title
                }
            },
        )
        compose.runOnUiThread { controller.launch(notInstalled) }
        compose.waitForIdle()

        assertEquals(listOf("Portal 2"), requested)
        assertTrue(shell.systemActions.clipboard.isEmpty())
        assertEquals(listOf("test.gamenative"), shell.systemActions.openedApps)
    }

    @Test
    fun gameWithUnknownInstallStateLaunchesThroughGameNative() {
        start()
        compose.runOnUiThread { controller.launch(unknown) }
        compose.waitForIdle()

        assertEquals(listOf(unknown), shell.launcher.launched)
    }

    @Test
    fun emptyGameNativeTabShowsTheSteamCodeAndOffersTheSyncFolder() {
        start(games = listOf(fakeGame(1)))
        shell.folderPicker.result = "content://tree/gamenative"
        // tabs: GameNative, All, Android
        press(InputAction.PREV_TAB)

        compose.onNodeWithText("Add your Steam games").assertExists()
        assertEquals(1, shell.steam.qrStarts)
        compose.onNodeWithTag(HomeKeys.EMPTY_ACTION).assertIsFocused()
        press(InputAction.CONFIRM)
        assertEquals(Destination.GameSources, controller.navigator.current.destination)
        press(InputAction.CONFIRM)
        assertEquals(1, shell.folderPicker.opened)
    }

    @Test
    fun libraryRefreshAsksSteamForAStaleCheck() {
        start()
        compose.runOnUiThread { controller.refreshLibrary() }
        compose.waitForIdle()

        assertEquals(listOf(false), shell.steam.syncs)
    }

    @Test
    fun steamAboutTextNamesTheStateAndErrors() {
        assertEquals(STEAM_ABOUT, steamAccountAbout(SteamAccountState.SignedOut()))
        assertEquals("Sign in again.", steamAccountAbout(SteamAccountState.SignedOut("Sign in again.")))
        assertEquals(
            "Steam didn't send your games: HTTP 401 (eresult 8) A tries again.",
            steamAccountAbout(SteamAccountState.SignedIn(null, "1", 3, syncError = "Steam didn't send your games: HTTP 401 (eresult 8)")),
        )
        assertEquals("Loading your games…", steamAccountAbout(SteamAccountState.SignedIn(null, "1", null, syncing = true)))
    }

    /** GitHub #7: family games come only with the QR sign-in, and only once installed; Settings says which. */
    @Test
    fun theSteamFamilyRowSaysWhyFamilyGamesAreMissing() {
        val shared = SteamAccountState.SignedIn("gaben", "1", 3, familyGames = 12)
        val failed = SteamAccountState.SignedIn("gaben", "1", 3, familyError = dev.odinportal.lumen.core.steam.SteamAccountManager.FAMILY_SIGN_IN_AGAIN)
        assertTrue(showsSteamFamily(shared))
        assertTrue(showsSteamFamily(failed))
        assertEquals("no family, no row", false, showsSteamFamily(SteamAccountState.SignedIn("gaben", "1", 3)))
        assertEquals(false, showsSteamFamily(null))
        assertEquals(STEAM_FAMILY_ABOUT, steamFamilyAbout(shared))
        assertEquals(dev.odinportal.lumen.core.steam.SteamAccountManager.FAMILY_SIGN_IN_AGAIN, steamFamilyAbout(failed))

        start(steam = FakeSteamAccount(shared))
        openSettingsRow(SettingsKeys.STEAM_FAMILY)
        compose.onNodeWithText("12 games").assertExists()
    }

    @Test
    fun qrEncodesTheChallengeUrlWithFinderPatterns() {
        val matrix = encodeQr("https://s.team/q/1/4718228523496104727")

        assertTrue(matrix.width >= 25)
        assertEquals(matrix.width, matrix.height)
        assertTrue("top-left finder corner is dark", matrix[0, 0])
        assertTrue("finder separator is light", !matrix[7, 0])
        assertTrue("top-right finder corner is dark", matrix[matrix.width - 1, 0])
    }
}
