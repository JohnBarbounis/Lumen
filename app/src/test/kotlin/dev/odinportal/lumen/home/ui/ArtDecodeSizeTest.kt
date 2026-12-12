package dev.odinportal.lumen.home.ui

import coil3.size.Dimension
import coil3.size.Size
import dev.odinportal.lumen.core.settings.UiSize
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenScale
import dev.odinportal.lumen.home.theme.LumenSpacing
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Art is never decoded smaller than it is drawn on the device's 1920 x 1080 panel, focus zoom included (else it blurs). */
class ArtDecodeSizeTest {
    private val scales = UiSize.entries.map { LumenScale.from(1920, 1080, 2.30625f, it.scale, 1f) }

    @Test
    fun tilesAreDecodedAtLeastAsBigAsTheyAreDrawnZoomed() {
        // the art drawn through decodePx: Spotlight tiles and expanded art, Collection covers, the screenshot
        // strip (448 su, 1.03), Spotlight card pictures (420 x 236, 1.04), Store and News tiles (420 x 236, 1.04 to 1.06)
        val drawn = listOf(
            LumenSpacing.SPOTLIGHT_TILE to LumenFocus.tile.scale,
            SPOTLIGHT_ARTWORK_WIDTH to 1f,
            SPOTLIGHT_ARTWORK_HEIGHT to 1f,
            LumenSpacing.LIBRARY_COVER_WIDTH to LumenFocus.cover.scale,
            LumenSpacing.LIBRARY_COVER_HEIGHT to LumenFocus.cover.scale,
            448f to 1.03f,
            420f to 1.06f,
            260f to 1.06f,
        )
        for (scale in scales) {
            for ((su, zoom) in drawn) {
                val onScreen = ceil(scale.px(su) * zoom).toInt()
                val decoded = decodePx(scale, su, zoom)
                assertTrue("$su su at ${scale.pxPerSu} px/su, zoom $zoom: decoded $decoded px, drawn $onScreen px", decoded >= onScreen)
            }
        }
    }

    @Test
    fun aWidthAloneIsStillHonouredAndKeepsTheAspectRatio() {
        assertEquals(Size(Dimension(620), Dimension.Undefined), artRequestSize(620, null))
        assertEquals(Size(620, 215), artRequestSize(620, 215))
        assertNull("no size: Coil decodes at the laid-out size", artRequestSize(null, null))
    }
}
