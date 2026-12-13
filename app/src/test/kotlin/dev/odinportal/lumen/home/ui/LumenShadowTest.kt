package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Compose's `Modifier.dropShadow` caches a shadow bitmap per size and per Shadow (alpha included) for the window's
 * lifetime. [lumenDropShadow] keeps one bitmap per modifier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w400dp-h400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LumenShadowTest {
    @get:Rule
    val rule = createComposeRule()

    private var alpha by mutableFloatStateOf(1f)
    private var side by mutableStateOf(40.dp)

    private fun show() = rule.setContent {
        Box(Modifier.size(120.dp).background(Color.White), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(side)
                    .lumenDropShadow(RoundedCornerShape(6.dp), Shadow(radius = 10.dp, color = Color.Black)) { alpha }
                    .background(Color.Red),
            )
        }
    }

    private fun frame(): ImageBitmap = rule.onRoot().captureToImage()

    /** Brightness of the pixel 5 px left of the 40 px box, in the shadow's reach. */
    private fun shadowPixel(image: ImageBitmap): Float {
        val c = image.toPixelMap()[60 - 20 - 5, 60]
        return (c.red + c.green + c.blue) / 3f
    }

    @Test
    fun animatingTheAlphaReusesOneShadowBitmap() {
        show()
        val before = LumenDropShadowNode.shadowsRecorded
        val dark = shadowPixel(frame())
        for (i in 1..30) {
            alpha = i / 30f
            frame()
        }
        assertEquals("30 alphas, one shadow bitmap", 1, LumenDropShadowNode.shadowsRecorded - before)
        assertTrue("the shadow is drawn: $dark", dark < 0.95f)
    }

    @Test
    fun aHiddenShadowDrawsNothingAndFreesItsBitmap() {
        show()
        frame()
        val before = LumenDropShadowNode.shadowsRecorded
        alpha = 0f
        assertEquals("alpha 0 leaves the background untouched", 1f, shadowPixel(frame()), 0.01f)
        alpha = 1f
        frame()
        assertEquals("shown again, the freed bitmap is made once more", 1, LumenDropShadowNode.shadowsRecorded - before)
    }

    @Test
    fun aGrowingBoxMakesOneBitmapPerSizeAndKeepsOnlyTheLast() {
        show()
        frame()
        val before = LumenDropShadowNode.shadowsRecorded
        for (s in 41..50) {
            side = s.dp
            frame()
            frame()
        }
        assertEquals(10, LumenDropShadowNode.shadowsRecorded - before)
    }

    /** Compose's own dropShadow must not come back: its window-wide cache never frees a bitmap. */
    @Test
    fun noScreenUsesComposesUnboundedDropShadow() {
        val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("app sources found", sources.size > 50)
        val offenders = sources
            .filter { file -> file.readLines().any { it.trim() == "import androidx.compose.ui.draw.dropShadow" } }
            .map { it.name }.toList()
        assertTrue("use lumenDropShadow instead: $offenders", offenders.isEmpty())
    }
}
