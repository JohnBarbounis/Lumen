package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.CustomEmulator
import dev.odinportal.lumen.core.library.CustomLaunchStyle
import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.FakeRetroAchievements
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.screens.CollectionFilter
import dev.odinportal.lumen.home.screens.HomeFilter
import dev.odinportal.lumen.home.screens.SourceTab
import dev.odinportal.lumen.home.screens.homeLibrary
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SettingsKeys
import dev.odinportal.lumen.home.screens.movedTab
import dev.odinportal.lumen.home.screens.offHomeWithCopies
import dev.odinportal.lumen.home.screens.onHome
import dev.odinportal.lumen.home.screens.settingsGroupOf
import dev.odinportal.lumen.home.screens.settingsSectionOf
import dev.odinportal.lumen.home.screens.orderedTabs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The 2.1 fixes: RetroAchievements sign-in, copies in several sources and curating the home. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class IssueFixesTest {
    private fun TestScope.shell(
        games: List<dev.odinportal.lumen.core.library.GameEntry> = (1..3).map { fakeGame(it) },
        retro: dev.odinportal.lumen.core.retro.RetroAchievements = dev.odinportal.lumen.core.retro.NoRetroAchievements,
    ): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = games, scope = backgroundScope, retro = retro)
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    // issue 3

    @Test
    fun aSignInThatFailsAnswersWithAMessageInsteadOfCrashing() = runTest {
        for (failure in listOf<Throwable>(java.security.ProviderException("keystore"), java.security.GeneralSecurityException("seal"), dev.odinportal.lumen.core.retro.RaException(dev.odinportal.lumen.core.retro.RetroAchievementsApi.UNREACHABLE))) {
            val retro = FakeRetroAchievements().apply { signInThrows = failure }
            val (_, controller) = shell(retro = retro)
            var answer: String? = null
            var answered = false
            controller.signInToRetroAchievements("Player", "AbCdEf0123456789AbCdEf0123456789") {
                answered = true
                answer = it
            }
            runCurrent()
            assertTrue(failure.toString(), answered)
            assertNotNull(failure.toString(), answer)
        }
    }

    // issue 4

    private val elden = "Elden Ring"
    private fun copies() = listOf(
        fakeGame(1, GameSource.DROIDDECK).copy(title = elden),
        fakeGame(2, GameSource.MOONLIGHT).copy(title = elden),
        fakeGame(3, GameSource.ANDROID_NATIVE),
    )

    @Test
    fun playOnAGameInTwoSourcesAsksWhereAndLaunchesNothingYet() = runTest {
        val (shell, controller) = shell(copies())
        controller.launch(shell.library.games.value.first { it.id == "g1" })
        runCurrent()
        assertEquals(Destination.GameOptions("g1", playOn = true), controller.navigator.current.destination)
        assertTrue(shell.launcher.launched.isEmpty())
    }

    @Test
    fun fromASourcesOwnTabThatSourcesCopyStartsAtOnce() = runTest {
        val (shell, controller) = shell(copies())
        shell.deps.preferences.setLastHomeTab("DROIDDECK")
        controller.launch(shell.library.games.value.first { it.id == "g1" })
        runCurrent()
        assertEquals(listOf("g1"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun chosenFromThatListACopyStartsWithoutAskingAgain() = runTest {
        val (shell, controller) = shell(copies())
        val moonlight = shell.library.games.value.first { it.id == "g2" }
        controller.launch(moonlight, askSource = false)
        runCurrent()
        assertEquals(listOf("g2"), shell.launcher.launched.map { it.id })
    }

    @Test
    fun aGameWithNoOtherPlaceToStartFromStartsAtOnce() = runTest {
        val games = listOf(fakeGame(1, GameSource.DROIDDECK).copy(title = elden), fakeGame(2, GameSource.MOONLIGHT).copy(title = elden, installState = InstallState.NOT_INSTALLED))
        val (shell, controller) = shell(games)
        controller.launch(games[0])
        runCurrent()
        assertEquals(listOf("g1"), shell.launcher.launched.map { it.id })
    }

    // issues 1 and 2

    @Test
    fun hidingGamesNotInstalledLeavesTheRestAndOnlyWhenOn() {
        val games = listOf(
            fakeGame(1).copy(installState = InstallState.INSTALLED),
            fakeGame(2).copy(installState = InstallState.NOT_INSTALLED),
            fakeGame(3).copy(installState = InstallState.UNKNOWN),
        )
        assertEquals(listOf("g1", "g3"), homeLibrary(games, hideNotInstalled = true).map { it.id })
        assertEquals(games, homeLibrary(games, hideNotInstalled = false))
    }

    @Test
    fun aGameLeftOffTheHomeIsOutOfAllButStaysInItsOwnTabAndCollections() {
        val off = setOf("g1")
        assertFalse(onHome("g1", SourceTab.ALL, HomeFilter.ALL, off))
        assertTrue(onHome("g1", SourceTab.ANDROID, HomeFilter.ALL, off))
        assertTrue(onHome("g1", SourceTab.ALL, CollectionFilter(dev.odinportal.lumen.home.shell.GameCollection("c", "Mine", listOf("g1"))), off))
        assertTrue(onHome("g2", SourceTab.ALL, HomeFilter.ALL, off))
    }

    /** One tile in All stands for every copy: left off the home, its other copy no longer took its place. */
    @Test
    fun aGameLeftOffTheHomeTakesItsOtherCopiesWithIt() {
        val off = offHomeWithCopies(listOf("g1"), copies())
        assertEquals(setOf("g1", "g2"), off)
        assertFalse(onHome("g2", SourceTab.ALL, HomeFilter.ALL, off))
        assertTrue("still in its own tab", onHome("g2", SourceTab.MOONLIGHT, HomeFilter.ALL, off))
        assertTrue(onHome("g3", SourceTab.ALL, HomeFilter.ALL, off))
        assertTrue(offHomeWithCopies(emptyList(), copies()).isEmpty())
    }

    @Test
    fun showOnHomeTurnsEveryCopyOffAndOnTogether() = runTest {
        val (shell, controller) = shell(copies())
        val games = shell.library.games.value
        controller.setShownOnHome(games.first { it.id == "g1" }, shown = false)
        assertEquals(listOf("g1"), shell.deps.preferences.offHomeGames.value)
        controller.setShownOnHome(games.first { it.id == "g2" }, shown = false)
        assertEquals("already off through its copy", listOf("g1"), shell.deps.preferences.offHomeGames.value)
        controller.setShownOnHome(games.first { it.id == "g2" }, shown = true)
        assertTrue(shell.deps.preferences.offHomeGames.value.isEmpty())
    }

    /** "Why does it show my entire Steam library?": the switch sits on the Home Screen beside the starting filter. */
    @Test
    fun hideGamesNotInstalledSitsWithTheHomesStartingFilter() {
        assertEquals(SettingsGroup.START_UP, settingsGroupOf(SettingsKeys.HIDE_NOT_INSTALLED))
        assertEquals("Games shown", settingsSectionOf(SettingsKeys.HIDE_NOT_INSTALLED))
    }

    @Test
    fun theSavedTabOrderWinsAndANewTabGoesAfterTheOneItFollows() {
        val shown = listOf(SourceTab.ANDROID, SourceTab.ALL, SourceTab.EMULATION, SourceTab.MOONLIGHT)
        assertEquals(shown, orderedTabs(shown, emptyList()))
        assertEquals(
            listOf(SourceTab.EMULATION, SourceTab.MOONLIGHT, SourceTab.ALL, SourceTab.ANDROID),
            orderedTabs(shown, listOf("EMULATION", "ALL", "ANDROID")),
        )
        // a saved tab no longer shown is skipped, and tabs not saved keep their place as shipped
        assertEquals(shown, orderedTabs(shown, listOf("ALL", "GAMENATIVE")))
    }

    @Test
    fun movingATabStopsAtTheEnds() {
        val names = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), movedTab(names, "a", 1))
        assertEquals(listOf("a", "c", "b"), movedTab(names, "c", -1))
        assertEquals(names, movedTab(names, "a", -1))
        assertEquals(names, movedTab(names, "c", 1))
        assertEquals(names, movedTab(names, "z", 1))
    }

    // custom emulators

    @Test
    fun addingAndRemovingACustomEmulatorGoesThroughTheLibrary() = runTest {
        val (shell, controller) = shell()
        val gopher = CustomEmulator("n64", "io.github.gopher64", "Gopher64", CustomLaunchStyle.OPEN)
        controller.addCustomEmulator(gopher)
        runCurrent()
        assertEquals(listOf(gopher), shell.library.emulators.value.custom)
        controller.removeCustomEmulator(gopher)
        runCurrent()
        assertEquals(EmulatorChoices(), shell.library.emulators.value)
    }

    @Test
    fun theTabOrderAndOffHomeGamesAreKeptInThePreferences() = runTest {
        val (shell, controller) = shell()
        val game = shell.library.games.value.first()
        controller.setShownOnHome(game, shown = false)
        assertEquals(listOf(game.id), shell.deps.preferences.offHomeGames.value)
        controller.setShownOnHome(game, shown = false)
        assertEquals("not twice", listOf(game.id), shell.deps.preferences.offHomeGames.value)
        controller.setShownOnHome(game, shown = true)
        assertTrue(shell.deps.preferences.offHomeGames.value.isEmpty())
        shell.deps.preferences.setTabOrder(listOf("ALL"))
        assertEquals(listOf("ALL"), shell.deps.preferences.tabOrder.value)
        assertNull(null)
    }

    @Test
    fun steamFamilyAndAProfilesOwnAccountSitUnderSteamNotAdvanced() {
        // GitHub #7 and #22: rows missing from the layout went to Advanced > More, where nobody looks
        for (key in listOf(SettingsKeys.STEAM_FAMILY, SettingsKeys.STEAM_PROFILE_ACCOUNT)) {
            assertEquals(key, SettingsGroup.ACCOUNTS, settingsGroupOf(key))
            assertEquals(key, "Steam", settingsSectionOf(key))
        }
    }

    @Test
    fun whatTheHomeShowsIsUnderHomeScreen() {
        for (key in listOf(
            SettingsKeys.HIDE_NOT_INSTALLED, SettingsKeys.HIDDEN_GAMES, SettingsKeys.PLATFORMS, SettingsKeys.COLLECTIONS,
            SettingsKeys.TOP_BAR_CLOCK, SettingsKeys.TOP_BAR_BATTERY, SettingsKeys.TAB_ORDER,
        )) {
            assertEquals(key, SettingsGroup.START_UP, settingsGroupOf(key))
        }
        assertEquals("Top bar", settingsSectionOf(SettingsKeys.TOP_BAR_CLOCK))
    }
}
