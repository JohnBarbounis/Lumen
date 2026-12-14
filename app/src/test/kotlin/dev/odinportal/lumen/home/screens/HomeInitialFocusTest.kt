package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class HomeInitialFocusTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = emptyList(), scope = scope)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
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

    private fun loadGames() {
        compose.runOnUiThread { shell.library.replaceAll((1..4).map { fakeGame(it) }) }
        compose.waitForIdle()
    }

    @Test
    fun firstTileTakesFocusWhenTheLibraryLoads() {
        compose.onNodeWithTag(HomeKeys.tab(SourceTab.ALL)).assertIsFocused()
        loadGames()
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun loadingTheLibraryKeepsFocusTheUserMoved() {
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_R1)
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_R1)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(HomeKeys.tab(SourceTab.ANDROID)).assertIsFocused()
        loadGames()
        compose.onNodeWithTag(HomeKeys.tab(SourceTab.ANDROID)).assertIsFocused()
    }
}
