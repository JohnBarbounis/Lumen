package dev.odinportal.lumen.home.shell

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.SharedPrefsShellPreferences
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.screens.PIN_TO_HOME
import dev.odinportal.lumen.home.screens.SourceTab
import dev.odinportal.lumen.home.screens.UNPIN_FROM_HOME
import dev.odinportal.lumen.home.screens.appPinLabel
import dev.odinportal.lumen.home.screens.homeTabs
import dev.odinportal.lumen.home.screens.shows
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #19 (Reddit): an app pinned to Home shows in All without being a game anywhere else. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PinAppsTest {
    private val browser = "com.example.browser"
    private val browserId = "android:$browser"

    private fun TestScope.shell(games: List<GameEntry> = listOf(fakeGame(1, GameSource.GAMENATIVE))): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = games, scope = backgroundScope)
        shell.library.openableApps += browser
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    @Test
    fun pinningPutsTheAppInTheLibraryAsPinnedAndUnpinningTakesItOut() = runTest {
        val (shell, controller) = shell()
        controller.pinAppToHome(browser, "Browser")
        runCurrent()
        assertEquals(listOf(browserId), shell.deps.preferences.pinnedApps.value)
        assertTrue(shell.library.games.value.any { it.id == browserId })

        controller.unpinAppFromHome(browserId, "Browser", browser)
        runCurrent()
        assertTrue(shell.deps.preferences.pinnedApps.value.isEmpty())
        assertFalse(shell.library.games.value.any { it.id == browserId })
        assertFalse("not left among the removed games", shell.library.removedGames.value.any { it.id == browserId })
    }

    @Test
    fun noGameArtIsLookedUpForAPinnedApp() = runTest {
        val (shell, controller) = shell()
        runCurrent()
        controller.pinAppToHome(browser, "Browser")
        runCurrent()
        assertTrue(shell.metadata.ingestRequests.isNotEmpty())
        assertTrue(shell.metadata.ingestRequests.none { browserId in it })
    }

    @Test
    fun anAppThatCantBeOpenedIsNotPinned() = runTest {
        val (shell, controller) = shell()
        controller.pinAppToHome("com.example.nolauncher", "Nothing")
        runCurrent()
        assertTrue(shell.deps.preferences.pinnedApps.value.isEmpty())
    }

    @Test
    fun addingAPinnedAppToTheGamesMakesItAGame() = runTest {
        val (shell, controller) = shell()
        controller.pinAppToHome(browser, "Browser")
        runCurrent()
        controller.addAppAsGame(browser, "Browser")
        runCurrent()
        assertTrue(shell.deps.preferences.pinnedApps.value.isEmpty())
        assertTrue(shell.library.games.value.any { it.id == browserId })
    }

    @Test
    fun aPinnedAppIsInAllOnlyNeverASourceTab() {
        val app = fakeGame(9).copy(id = browserId)
        val pinned = setOf(browserId)
        assertTrue(SourceTab.ALL.shows(app, pinned))
        assertFalse(SourceTab.ANDROID.shows(app, pinned))
        assertTrue("unpinned, it is an Android game again", SourceTab.ANDROID.shows(app, emptySet()))
    }

    @Test
    fun aPinnedAppMakesNoAndroidTabNorAutomaticPlatform() {
        val library = listOf(fakeGame(1, GameSource.GAMENATIVE), fakeGame(9).copy(id = browserId))
        val tabs = homeTabs(library, emptySet(), emptyList(), autoPlatforms = true, pinnedApps = listOf(browserId)).map { it.name }
        assertFalse(SourceTab.ANDROID.name in tabs)
        assertFalse(tabs.any { it.contains("auto:android") })
        assertTrue(SourceTab.GAMENATIVE.name in tabs)

        val unpinned = homeTabs(library, emptySet(), emptyList(), autoPlatforms = true, pinnedApps = emptyList()).map { it.name }
        assertTrue(SourceTab.ANDROID.name in unpinned)
        assertFalse(unpinned.any { it.contains("auto:android") })
    }


    @Test
    fun appsOffersPinUnpinOrNothingForAGame() {
        assertEquals(PIN_TO_HOME, appPinLabel(browser, emptySet(), emptyList()))
        assertEquals(UNPIN_FROM_HOME, appPinLabel(browser, setOf(browserId), listOf(browserId)))
        assertNull("already a game on Home", appPinLabel(browser, setOf(browserId), emptyList()))
    }

    @Test
    fun pinsSurviveARestart() {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SharedPrefsShellPreferences.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        SharedPrefsShellPreferences(context).setPinnedApps(listOf(browserId, "android:b"))
        assertEquals(listOf(browserId, "android:b"), SharedPrefsShellPreferences(context).pinnedApps.value)
    }

}
