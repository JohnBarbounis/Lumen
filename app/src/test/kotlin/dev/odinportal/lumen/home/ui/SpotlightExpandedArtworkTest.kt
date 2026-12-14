package dev.odinportal.lumen.home.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.theme.LumenTheme
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class SpotlightExpandedArtworkTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val files = TemporaryFolder()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).allowHardware(false).build())
    }

    @Test
    fun wideGridIsShownInsteadOfTileOrBackground() {
        render(image("hero.png", Color.RED), image("tile.png", Color.BLUE), image("wide.png", Color.GREEN, 920, 430))
        val pixel = centerPixel()
        assertTrue("the grid is green, not the tile or background", Color.green(pixel) > 200 && Color.red(pixel) < 50 && Color.blue(pixel) < 50)
    }

    @Test
    fun wideGridKeepsItsFullImageAndProportions() {
        val bitmap = Bitmap.createBitmap(920, 430, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = Color.RED }
        canvas.drawRect(0f, 0f, 100f, 430f, paint)
        paint.color = Color.GREEN
        canvas.drawRect(820f, 0f, 920f, 430f, paint)
        val file = files.newFile("striped-grid.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        render(hero = null, tile = null, wide = uri(file.absolutePath))
        val frame = capture()
        val left = frame.getPixel(frame.width / 20, frame.height / 2)
        val right = frame.getPixel(frame.width * 19 / 20, frame.height / 2)
        assertTrue("the left edge remains visible", Color.red(left) > 200 && Color.blue(left) < 50)
        assertTrue("the right edge remains visible", Color.green(right) > 200 && Color.blue(right) < 50)
        assertEquals(920f / 430f, frame.width.toFloat() / frame.height, 0.02f)
    }

    @Test
    fun unreadableGridUsesGeneratedCover() {
        val hero = image("hero.png", Color.RED)
        val missingGrid = uri(files.root.resolve("missing.png").absolutePath)
        render(hero, null, missingGrid)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Game 1").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun render(hero: String?, tile: String?, wide: String?) {
        compose.setContent {
            LumenTheme(settings = UiSettings(), reducedMotion = true) {
                ExpandedSpotlightArtwork(view(hero, tile, wide), Modifier.testTag("art"))
            }
        }
    }

    private fun view(hero: String?, tile: String?, wide: String?) = GameView(
        fakeGame(1),
        GameMetadata(gameId = "g1", heroUri = hero, squareUri = tile, wideGridUri = wide),
    )

    private fun image(name: String, color: Int, width: Int = 180, height: Int = 180): String {
        val file = files.newFile(name)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return uri(file.absolutePath)
    }

    private fun uri(path: String) = "file:///" + path.replace(java.io.File.separatorChar, '/').trimStart('/')

    private fun capture(): Bitmap {
        repeat(8) {
            compose.waitForIdle()
            Thread.sleep(50)
        }
        compose.mainClock.advanceTimeBy(1_000)
        return compose.onNodeWithTag("art").captureToImage().asAndroidBitmap()
    }

    private fun centerPixel(): Int {
        val bitmap = capture()
        return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
    }

}
