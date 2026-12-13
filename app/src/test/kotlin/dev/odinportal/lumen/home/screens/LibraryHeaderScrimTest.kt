package dev.odinportal.lumen.home.screens

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.GameAchievements
import dev.odinportal.lumen.core.retro.AchievementInfo
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * QA 2026-12-05: on bright art Collection's achievements (right) and the end of the stat row (the release year) had no
 * shade under them. Over a white hero, the ground behind those words is dark enough to read them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class LibraryHeaderScrimTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("scrim").toFile()
        val context = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).allowHardware(false).build())
    }

    @After
    fun tearDown() {
        if (::scope.isInitialized) scope.cancel()
        dir.deleteRecursively()
    }

    private fun whiteHero(): String {
        val file = File(dir, "hero.png")
        val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "file:///" + file.absolutePath.replace(File.separatorChar, '/').trimStart('/')
    }

    private fun achievement(name: String, unlocked: Boolean) =
        GameAchievement(AchievementInfo(name, name, "", null, null, false, 50.0), unlocked, 0L)

    private fun settle() {
        repeat(6) {
            compose.waitForIdle()
            Thread.sleep(50)
        }
        compose.mainClock.advanceTimeBy(2_000L)
        compose.waitForIdle()
    }

    /** The share of [node]'s box that is dark (luminance under 0.5): the ground the white words sit on. */
    private fun darkShare(screen: Bitmap, node: androidx.compose.ui.semantics.SemanticsNode): Float {
        val root = compose.onNodeWithTag("library:root").fetchSemanticsNode().positionInRoot
        val left = (node.positionInRoot.x - root.x).toInt().coerceIn(0, screen.width - 1)
        val top = (node.positionInRoot.y - root.y).toInt().coerceIn(0, screen.height - 1)
        val right = (left + node.size.width).coerceAtMost(screen.width)
        val bottom = (top + node.size.height).coerceAtMost(screen.height)
        var dark = 0
        var all = 0
        for (y in top until bottom) for (x in left until right) {
            val c = screen.getPixel(x, y)
            val lum = (0.2126f * android.graphics.Color.red(c) + 0.7152f * android.graphics.Color.green(c) + 0.0722f * android.graphics.Color.blue(c)) / 255f
            if (lum < 0.5f) dark++
            all++
        }
        return dark.toFloat() / all.coerceAtLeast(1)
    }

    /** User, 2026-12-06: no shade behind Collection's stats and achievements (it flashed blocky while moving). */
    @Test
    fun theAchievementsAndTheStatsHaveNoShadeOfTheirOwn() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val game = dev.odinportal.lumen.home.fakes.fakeRom(1, "Bright")
        val set = GameAchievements(listOf(achievement("a", true), achievement("b", false)), playerKnown = true, playerError = null)
        val retro = dev.odinportal.lumen.home.fakes.fakeRetroWith(game, set)
        val metadata = mapOf(game.id to GameMetadata(game.id, heroUri = whiteHero(), releaseDate = "2019-11-08", genres = listOf("Survival", "Simulation")))
        val shell = FakeShell(games = listOf(game, fakeGame(2)), scope = scope, retro = retro, metadata = FakeMetadataRepository(metadata))
        shell.preferences.setHomeMode(HomeMode.SHELF)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent {
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.requiredSize(with(density) { 1920.toDp() }, with(density) { 1080.toDp() }).testTag("library:root")) {
                    LumenShell(controller, systemReducedMotion = true)
                }
            }
        }
        settle()
        val screen = compose.onNodeWithTag("library:root").captureToImage().asAndroidBitmap()
        File("build/screenshots").mkdirs()
        File("build/screenshots/library-scrim.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // the art itself shows white well away from the words (the hero did load)
        assertTrue("the hero is white at the top right", android.graphics.Color.red(screen.getPixel(screen.width - 400, 300)) > 200)
        val achievements = darkShare(screen, compose.onNodeWithTag(LIBRARY_ACHIEVEMENTS_TAG, useUnmergedTree = true).fetchSemanticsNode())
        // the last stat, furthest from the left shade
        val year = darkShare(screen, compose.onNodeWithText("2019", useUnmergedTree = true).fetchSemanticsNode())
        assertTrue("no shade behind the achievements ($achievements dark)", achievements < 0.3f)
        assertTrue("no shade behind the release year ($year dark)", year < 0.3f)
    }
}
