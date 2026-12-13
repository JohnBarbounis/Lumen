package dev.odinportal.lumen.home.ui

import dev.odinportal.lumen.home.theme.LumenShapes
import dev.odinportal.lumen.home.theme.LumenColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** User, 2026-12-07: sharp corners everywhere but Spotlight's cards; PS5 buttons (translucent, solid ink when focused). */
class SharpLookTest {
    private val colors = LumenColors.Vantablack

    @Test
    fun tilesGoSharpButCirclesAndSpotlightCardsKeepTheirCorner() {
        assertEquals(LumenShapes.SHARP_SU, LumenShapes.tileRadiusSu(16f, 230f, 150f), 0f)
        assertEquals("an avatar stays round", 48f, LumenShapes.tileRadiusSu(48f, 96f, 96f), 0f)
        assertEquals("Spotlight's card keeps its corner", 14f, LumenShapes.tileRadiusSu(14f, 300f, 160f, keepRound = true), 0f)
        assertEquals("already sharper stays", 0f, LumenShapes.tileRadiusSu(0f, 100f, 100f), 0f)
        assertTrue(LumenShapes.SHARP_SU <= 2f)
    }

    @Test
    fun aButtonIsTranslucentAtRestAndSolidInkWithDarkTextWhenFocused() {
        val rest = buttonFill(colors, 0f)
        assertEquals("translucent glass at rest", BUTTON_GLASS_ALPHA, rest.alpha, 0.01f)
        assertEquals(colors.ink.copy(alpha = 1f), buttonFill(colors, 1f).copy(alpha = 1f))
        assertEquals(1f, buttonFill(colors, 1f).alpha, 0.01f)
        assertEquals(colors.ink, buttonText(colors, 0f))
        assertEquals("dark text on the focused fill", colors.scrim.copy(alpha = 1f), buttonText(colors, 1f))
    }
}
