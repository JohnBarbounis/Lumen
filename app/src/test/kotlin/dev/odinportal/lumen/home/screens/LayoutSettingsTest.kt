package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.ArtBookSettings
import dev.odinportal.lumen.core.settings.GameLibrarySettings
import dev.odinportal.lumen.core.settings.LibrarySettings
import dev.odinportal.lumen.core.settings.LibraryTileNames
import dev.odinportal.lumen.core.settings.LibraryTileSize
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.GameViewCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spotlight settings (user, 2026-12-07), as the home shows them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LayoutSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var router: InputRouter? = null

    private val games = listOf(
        fakeGame(1, GameSource.ANDROID_NATIVE),
        fakeGame(2, GameSource.GAMENATIVE),
        fakeGame(3, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "snes")),
        fakeGame(4, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "gba")),
    )

    private fun start(mode: HomeMode, ui: UiSettings = UiSettings()) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(mode)
        shell.settings.state.value = ui
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false }).also { it.sink = controller }
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router?.reset()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun change(transform: (UiSettings) -> UiSettings) {
        compose.runOnUiThread { shell.settings.state.value = transform(shell.settings.state.value) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            val active = checkNotNull(router)
            active.onKeyDown(keyCode)
            active.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun spotlightGameStatsGoWithTheirSwitch() {
        start(HomeMode.SPOTLIGHT)
        compose.onNodeWithTag(SPOTLIGHT_STATS_TAG).assertExists()
        change { it.copy(spotlight = SpotlightSettings(stats = false)) }
        compose.onNodeWithTag(SPOTLIGHT_STATS_TAG).assertDoesNotExist()
    }







}
