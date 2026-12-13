package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.MemoryProfileStore
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ProfileBook
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The profile menu as drawn: Selene's list, its first row filled with the theme's focus colour. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ProfileMenuLookTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var router: InputRouter

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun theFocusedRowIsFilledWithTheFocusColour() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..6).map { fakeGame(it).copy(artwork = GameArtwork(coverUri = "file:///missing/g$it.png")) }
        val profiles = MemoryProfileStore().apply {
            write(ProfileBook(listOf(Profile("p", "Alex", emptySet(), HomeMode.SPOTLIGHT)), activeId = "p", askAtStart = false))
        }
        val shell = FakeShell(games = games, scope = scope, profileStore = profiles)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
        // the menu's profile item opens it (no avatar in the top bar): Start, Left from Achievements to it, A
        press(KeyEvent.KEYCODE_BUTTON_START)
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        System.getenv("LUMEN_SHOT_DIR")?.let { dir ->
            java.io.File(dir).mkdirs()
            java.io.FileOutputStream(java.io.File(dir, "profile-menu.png")).use { screen.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val row = compose.onNodeWithTag(profileMenuItemTag(ProfileMenu.ITEM_PROFILE)).fetchSemanticsNode()
        // a point inside the first row, in its end padding past the name
        val x = (row.positionInRoot.x + row.size.width - 12).toInt()
        val y = (row.positionInRoot.y + row.size.height / 2).toInt()
        val focus = dev.odinportal.lumen.home.theme.LumenColors.Vantablack.focus.toArgb()
        val pixel = screen.getPixel(x, y)
        fun near(a: Int, b: Int) = kotlin.math.abs(a - b) <= 24
        assertTrue(
            "focused row at ($x, $y) is ${Integer.toHexString(pixel)}, focus ${Integer.toHexString(focus)}",
            near(android.graphics.Color.red(pixel), android.graphics.Color.red(focus)) &&
                near(android.graphics.Color.green(pixel), android.graphics.Color.green(focus)) &&
                near(android.graphics.Color.blue(pixel), android.graphics.Color.blue(focus)),
        )
    }
}
