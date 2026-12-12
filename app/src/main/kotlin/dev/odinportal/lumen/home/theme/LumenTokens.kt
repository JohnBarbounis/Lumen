package dev.odinportal.lumen.home.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

object LumenAlpha {
    const val INK = 1.0f
    const val INK90 = 0.90f
    const val INK85 = 0.85f
    const val INK82 = 0.82f
    const val INK75 = 0.75f
    const val INK70 = 0.70f
    const val INK60 = 0.60f
    const val INK55 = 0.55f
    const val INK25 = 0.25f
    const val INK22 = 0.22f
    const val INK15 = 0.15f
    const val INK12 = 0.12f
    const val INK10 = 0.10f
    const val SCRIM65 = 0.65f
    const val SCRIM62 = 0.62f
    const val SCRIM45 = 0.45f
    const val GLASS97 = 0.97f
    const val GLASS96 = 0.96f
    const val GLASS88 = 0.88f
    const val GLASS86 = 0.86f
    const val GLASS70 = 0.70f
    const val GLASS45 = 0.45f

    /**
     * The popup panels' frosted glass (menus, dropdowns, the control center; user 2026-12-06: "like frosted glass"): the
     * theme's glass tint over the blurred screen behind, so its colour bleeds through but no detail.
     */
    const val PANEL_FROST = 0.55f

    /**
     * The popup panels' glass where nothing behind can be blurred (before Android 12, or no blur source: dialogs, the
     * in-game panel): near-opaque, as the frost reads. Opaque with high contrast ([LumenColors.glassAt]).
     */
    const val PANEL_GLASS = 0.9f

    /** A panel drawn over other controls (a Settings dropdown over its rows): opaque, so nothing under it reads through (the look stays: sheen, edge, corner). */
    const val PANEL_GLASS_OVER_CONTROLS = 1f
    const val OVERLAY_SCRIM_HOME = 0.88f
    const val OVERLAY_SCRIM_SCREEN = 0.70f
    const val DISABLED = 0.50f

    /** Art of a game the provider has not installed (owned on Steam, not in GameNative); full again while focused. */
    const val NOT_INSTALLED = 0.60f
}

@Immutable
class FixedColors(
    val noticeRed: Color = Color(0xFFFF453A),
    val gold: Color = Color(0xFFE8C46A),
    val silver: Color = Color(0xFFB8BBC0),
    val bronze: Color = Color(0xFFCD8E5E),
    val platinum: Color = Color(0xFFB9C8F6),
)

@Immutable
class LumenColors(
    val accent: Color,
    val accentLight: Color,
    val accentInk: Color,
    val focus: Color,
    val onFocus: Color,
    val ink: Color,
    val scrim: Color,
    val glass: Color,
    val success: Color,
    val warning: Color,
    val overlay: Color,
    val controlTrack: Color,
    val controlDark: Color,
    val backdropStops: List<Pair<Float, Color>>,
    val fixed: FixedColors = FixedColors(),
    /** Settings > Look > High contrast: pure white ink, brighter secondary ink, opaque shades and glass, a white focus. */
    val highContrast: Boolean = false,
) {
    /** [ink] at [alpha]; with high contrast the secondary shades are brighter (0.6 reads as 0.86, 0.1 as 0.165). */
    fun inkAt(alpha: Float): Color = ink.copy(alpha = if (highContrast) HighContrast.ink(alpha) else alpha)

    /** [scrim] at [alpha]; with high contrast the shades behind text are at full strength (opaque from half up). */
    fun scrimAt(alpha: Float): Color = scrim.copy(alpha = if (highContrast) HighContrast.shade(alpha) else alpha)

    /** [glass] at [alpha]; opaque with high contrast (from half up, as the shades). */
    fun glassAt(alpha: Float): Color = glass.copy(alpha = if (highContrast) HighContrast.shade(alpha) else alpha)

    /** The share of an art shade to draw ([share]: Settings > Spotlight > Background shade); all of it with high contrast. */
    fun artShadeShare(share: Float): Float = if (highContrast) 1f else share

    /** These colours with high contrast: white ink and focus, opaque overlay; the palette's own colours otherwise. */
    fun withHighContrast(): LumenColors = if (highContrast) this else LumenColors(
        accent = accent, accentLight = accentLight, accentInk = accentInk,
        focus = Color.White, onFocus = Color.Black, ink = Color.White,
        scrim = scrim, glass = glass, success = success, warning = warning,
        overlay = overlay.copy(alpha = 1f), controlTrack = controlTrack, controlDark = controlDark,
        backdropStops = backdropStops, fixed = fixed, highContrast = true,
    )

    val ink90: Color get() = inkAt(LumenAlpha.INK90)
    val ink85: Color get() = inkAt(LumenAlpha.INK85)
    val ink82: Color get() = inkAt(LumenAlpha.INK82)
    val ink75: Color get() = inkAt(LumenAlpha.INK75)
    val ink70: Color get() = inkAt(LumenAlpha.INK70)
    val ink60: Color get() = inkAt(LumenAlpha.INK60)
    val ink55: Color get() = inkAt(LumenAlpha.INK55)
    val ink25: Color get() = inkAt(LumenAlpha.INK25)
    val ink22: Color get() = inkAt(LumenAlpha.INK22)
    val ink15: Color get() = inkAt(LumenAlpha.INK15)
    val ink12: Color get() = inkAt(LumenAlpha.INK12)
    val ink10: Color get() = inkAt(LumenAlpha.INK10)
    val scrim65: Color get() = scrimAt(LumenAlpha.SCRIM65)
    val scrim62: Color get() = scrimAt(LumenAlpha.SCRIM62)
    val scrim45: Color get() = scrimAt(LumenAlpha.SCRIM45)
    val glass97: Color get() = glassAt(LumenAlpha.GLASS97)
    val glass96: Color get() = glassAt(LumenAlpha.GLASS96)
    val glass88: Color get() = glassAt(LumenAlpha.GLASS88)
    val glass86: Color get() = glassAt(LumenAlpha.GLASS86)
    val glass70: Color get() = glassAt(LumenAlpha.GLASS70)
    val glass45: Color get() = glassAt(LumenAlpha.GLASS45)

    /** The popup panels' glass without a blur behind ([LumenAlpha.PANEL_GLASS]); opaque with high contrast. */
    val panelGlass: Color get() = glassAt(LumenAlpha.PANEL_GLASS)

    /** The tint of the popup panels' frosted glass over the blur ([LumenAlpha.PANEL_FROST]). */
    val panelFrost: Color get() = glass.copy(alpha = LumenAlpha.PANEL_FROST)

    /** The glass of a panel over other controls ([LumenAlpha.PANEL_GLASS_OVER_CONTROLS]); opaque with high contrast. */
    val panelGlassOverControls: Color get() = glassAt(LumenAlpha.PANEL_GLASS_OVER_CONTROLS)

    companion object {
        val Selene = LumenColors(
            accent = Color(0xFF9CCBFF),
            accentLight = Color(0xFFEAF3FF),
            accentInk = Color(0xFF9CCBFF),
            focus = Color(0xFFFFFFFF),
            onFocus = Color(0xFF111111),
            ink = Color(0xFFFFFFFF),
            scrim = Color(0xFF000000),
            glass = Color(0xFF14181F),
            success = Color(0xFF3DDC84),
            warning = Color(0xFFFF6B6B),
            overlay = Color(0xCC03081A),
            controlTrack = Color(0xFF1A2A4A),
            controlDark = Color(0xFF0A142C),
            backdropStops = listOf(0f to Color(0xFF17244A), 0.45f to Color(0xFF0C142C), 1f to Color(0xFF05080F)),
        )
    }
}

/** High contrast's alpha curves (Settings > Look > High contrast). */
internal object HighContrast {
    /** Secondary ink: from 0.5 up it gains 65 % of what it lacks (0.6 to 0.86); fainter tints grow by 65 % (meeting it at 0.5). */
    fun ink(alpha: Float): Float = if (alpha >= 0.5f) 1f - (1f - alpha) * 0.35f else alpha * 1.65f

    /** Shades: opaque from 0.5 up, doubled below, so a gradient keeps its shape but text never sits on a thin shade. */
    fun shade(alpha: Float): Float = if (alpha >= 0.5f) 1f else alpha * 2f

    const val FOCUS_RING_SU = 5f
    const val FOCUS_BORDER_SU = 3.5f
}

private fun scrimStops(colors: LumenColors, vararg stops: Pair<Float, Int>): Array<Pair<Float, Color>> =
    stops.map { (offset, alphaByte) -> offset to colors.scrimAt(alphaByte / 255f) }.toTypedArray()

@Immutable
class LumenBrushes(colors: LumenColors, oledBlack: Boolean) {
    val backdrop: Brush = if (oledBlack) {
        Brush.linearGradient(
            colorStops = arrayOf(0f to colors.accent.copy(alpha = 0.06f), 0.45f to Color.Black, 1f to Color.Black),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    } else {
        Brush.linearGradient(colorStops = colors.backdropStops.toTypedArray(), start = Offset.Zero, end = Offset.Infinite)
    }
    val backdropBase: Color = if (oledBlack) Color.Black else colors.backdropStops.last().second

    val homeShadeLeft: Brush = Brush.horizontalGradient(colorStops = scrimStops(colors, 0f to 0xE0, 0.5f to 0x80, 1f to 0x26))
    val homeShadeBottom: Brush = Brush.verticalGradient(colorStops = scrimStops(colors, 0.4f to 0x00, 1f to 0xE6))

    val libraryShadeLeft: Brush = Brush.horizontalGradient(colorStops = scrimStops(colors, 0f to 0xF0, 0.5f to 0x00))

    val detailsVignetteLeft: Brush = Brush.horizontalGradient(colorStops = scrimStops(colors, 0f to 0xF2, 0.5f to 0xB3, 1f to 0x26))
    val detailsVignetteBottom: Brush = Brush.verticalGradient(colorStops = scrimStops(colors, 0.4f to 0x00, 1f to 0xE6))

    private val tileShineStops = arrayOf(
        0.2f to Color.White.copy(alpha = 0f),
        0.38f to Color.White.copy(alpha = 0x0A / 255f),
        0.5f to Color.White.copy(alpha = 0x2E / 255f),
        0.62f to Color.White.copy(alpha = 0x0A / 255f),
        0.8f to Color.White.copy(alpha = 0f),
    )

    /** Selene's Shine band (`Main.xaml` Shine's opacity mask, white), from the tile's corner to (1, 0.6) of it. */
    fun tileShine(size: androidx.compose.ui.geometry.Size): Brush = Brush.linearGradient(
        colorStops = tileShineStops,
        start = androidx.compose.ui.geometry.Offset.Zero,
        end = androidx.compose.ui.geometry.Offset(size.width, size.height * 0.6f),
    )

    val ringSweepColors: List<Color> = if (colors.highContrast) {
        List(5) { colors.focus }
    } else {
        listOf(
            colors.focus,
            colors.focus.copy(alpha = 0xE6 / 255f),
            colors.focus.copy(alpha = 0x99 / 255f),
            colors.focus.copy(alpha = 0xE6 / 255f),
            colors.focus,
        )
    }
}

/** Spacing scale and layout constants, all in su (DESIGN_SYSTEM §5). */
@Immutable
object LumenSpacing {
    const val S2 = 2f
    const val S4 = 4f
    const val S6 = 6f
    const val S8 = 8f
    const val S10 = 10f
    const val S12 = 12f
    const val S14 = 14f
    const val S16 = 16f
    const val S18 = 18f
    const val S22 = 22f
    const val S26 = 26f
    const val S34 = 34f
    const val S40 = 40f
    const val S64 = 64f
    const val S80 = 80f

    const val TOP_BAR_HEIGHT = 110f
    /** The button guide's own height. */
    const val HINT_BAR_FULL = 104f
    /** The room the screens keep at the foot when the button guide is off (user, 2026-12-07: no big empty band). */
    const val HINT_BAR_OFF_ROOM = 40f
    internal val hintRoom = mutableFloatStateOf(HINT_BAR_FULL)

    /**
     * The room the screens keep at the bottom for the button guide: its height, or [HINT_BAR_OFF_ROOM] when it's off
     * (Settings > Button guide). State: what reads it while composing follows a change.
     */
    val HINT_BAR_HEIGHT: Float get() = hintRoom.floatValue
    const val CHROME_MARGIN = 64f
    const val CONTENT_LEFT = 80f
    const val SPOTLIGHT_ROW_TOP = 120f
    const val SPOTLIGHT_ROW_HEIGHT = 270f
    const val SPOTLIGHT_TILE = 160f
    const val SPOTLIGHT_PITCH = 178f
    const val SPOTLIGHT_ANCHOR_SLOT = 2
    const val SPOTLIGHT_BLOCK_WIDTH = 900f
    const val SHOT_GAP = 22f
    const val LIBRARY_COVER_WIDTH = 211.9f
    const val LIBRARY_COVER_HEIGHT = 317.8f
    const val LIBRARY_COVER_PITCH = 225.9f
    const val LIBRARY_FIRST_COVER_X = 70.5f

    /** Selene's 1422x800 Library trailer box as a share of its 1920-su width, so it keeps its proportion when UI size grows. */
    const val LIBRARY_TRAILER_WIDTH = 1422f
    const val LIBRARY_TRAILER_HEIGHT = 800f
    const val DETAILS_LEFT = 110f
    const val DETAILS_TOP = 96f
    const val DETAILS_WIDTH = 1060f
    const val TOAST_TOP = 112f
    const val TOAST_EDGE = 28f
    const val TOAST_WIDTH = 520f
    const val DIALOG_WIDTH = 640f
    const val SETTINGS_WIDTH = 1040f
    const val SETTINGS_CHIP_MAX = 380f
    // Selene's visible pill (`Border x:Name="Pill" Height="52"` inside the 60-tall button)
    const val PILL_HEIGHT = 52f
    const val PILL_MIN_WIDTH = 180f
}

@Immutable
class LumenShapes(private val scale: LumenScale) {
    private fun r(su: Float) = RoundedCornerShape(scale.dp(su))

    // Sharp corners everywhere (user, 2026-12-07: "lets make all sharp ... except the cards in spotlight").
    val tileFace = r(SHARP_SU)
    val tileClip = r(SHARP_SU)
    val tileRing = r(SHARP_SU)
    val coverClip = r(SHARP_SU)
    val coverRing = r(SHARP_SU)
    // buttons stay pill-shaped as on the PS5 (user, 2026-12-07): round ends, so a square icon button is a circle
    val pill = RoundedCornerShape(50)
    val hintBadge = RoundedCornerShape(50)
    val shoulderBadge = r(8f)
    val settingsRow = r(SHARP_SU)
    val chip = r(SHARP_SU)
    val toast = r(SHARP_SU)
    val notice = r(SHARP_SU)
    val dialog = r(SHARP_SU)
    val iconTile = r(SHARP_SU)
    val switchTrack = r(15f)
    val circle = RoundedCornerShape(50)

    /** Spotlight's game cards keep their round corners: the one exception to the sharp look. */
    val spotlightCardFace = r(SPOTLIGHT_CARD_SU)
    val spotlightCardClip = r(SPOTLIGHT_CARD_CLIP_SU)

    companion object {
        /** The corner of every panel, row, button, tile and notice. */
        const val SHARP_SU = 2f
        const val SPOTLIGHT_CARD_SU = 14f
        const val SPOTLIGHT_CARD_CLIP_SU = 12f

        /**
         * A [SeleneTile]'s corner: a circle (an avatar) stays one, Spotlight's cards ([keepRound]) keep [radiusSu], every
         * other tile goes sharp.
         */
        fun tileRadiusSu(radiusSu: Float, widthSu: Float, heightSu: Float, keepRound: Boolean = false): Float = when {
            keepRound -> radiusSu
            radiusSu * 2f >= minOf(widthSu, heightSu) -> radiusSu
            else -> minOf(radiusSu, SHARP_SU)
        }
    }
}

@Immutable
class LumenStrokes(scale: LumenScale, highContrast: Boolean = false) {
    private val ringSu = if (highContrast) HighContrast.FOCUS_RING_SU else 3f
    private val borderSu = if (highContrast) HighContrast.FOCUS_BORDER_SU else 2f
    val focusRing: Dp = scale.strokeDp(ringSu)
    val focusBorder: Dp = scale.strokeDp(borderSu)
    val hairline: Dp = scale.strokeDp(1f)
    val divider: Dp = scale.strokeDp(1f)
    val focusRingPx: Float = scale.strokePx(ringSu)
    val focusBorderPx: Float = scale.strokePx(borderSu)
    val hairlinePx: Float = scale.strokePx(1f)
}

object LumenEasing {
    val CubicOut: Easing = Easing { 1f - (1f - it).pow(3) }
    val CubicInOut: Easing = Easing { if (it < 0.5f) 4f * it * it * it else 1f - (-2f * it + 2f).pow(3) / 2f }
    val SineInOut: Easing = Easing { -(cos(PI * it).toFloat() - 1f) / 2f }
    val QuinticOut: Easing = Easing { 1f - (1f - it).pow(5) }
    val QuinticInOut: Easing = Easing { if (it < 0.5f) 16f * it.pow(5) else 1f - (-2f * it + 2f).pow(5) / 2f }
}

/** Ambient loop rate (DESIGN_SYSTEM §12): the largest even share of the display rate that is at most 40 fps. */
object AmbientRate {
    const val MAX_FPS = 40
    const val DEFAULT_REFRESH_HZ = 120f

    fun fpsFor(refreshHz: Float): Int {
        require(refreshHz > 0f) { "Display refresh rate must be positive, was $refreshHz" }
        var divisor = 1
        while (refreshHz / divisor > MAX_FPS + RATE_TOLERANCE_HZ) divisor++
        return (refreshHz / divisor).roundToInt()
    }

    private const val RATE_TOLERANCE_HZ = 0.5f
}

/** [refreshHz] is the display's current rate; ambient loops read [ambientFps] each frame to follow it. */
@Immutable
class LumenMotion(
    val reduced: Boolean,
    private val refreshHz: FloatState = mutableFloatStateOf(AmbientRate.DEFAULT_REFRESH_HZ),
) {
    val micro = 120
    val fast = 150
    val focus = 180
    val press = 200
    val pop = 220
    val exit = 240
    val enter = 260
    val screen = 320
    val artCrossfadeSpotlight = 380
    val artCrossfadeLibrary = 350
    val shade = 450
    val backdrop = 700
    val hintHide = 300
    val hintShow = 150
    val ambientFps: Int get() = AmbientRate.fpsFor(refreshHz.floatValue)
    /** One display frame in seconds, for frame-stepped motion's first step (Selene's `1 / Ui.FrameRate`). */
    val frameSeconds: Float get() = 1f / refreshHz.floatValue
    val trailerCard = 480
    val trailerVideoFade = 400
    val trailerVideoDelay = 200
    val trailerClose = 230
    val trailerLogo = 420

    /** Selene's library trailer (`LibraryStage.Fade`): in over 700 ms while the art goes, out in 250, the art back in 300. */
    val libraryTrailerIn = 700
    val libraryTrailerOut = 250
    val libraryArtBack = 300
    val stripLift = 460

    fun <T> tween(durationMillis: Int, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) androidx.compose.animation.core.tween(minOf(durationMillis, fast), easing = LumenEasing.CubicOut)
        else androidx.compose.animation.core.tween(durationMillis, delayMillis, LumenEasing.CubicOut)

    fun <T> focusSpec(): FiniteAnimationSpec<T> = if (reduced) snap() else tween(focus)

    /** The few in-out curves Selene uses: the trailer-card morph (CubicInOut) and the strip lift (QuinticInOut). */
    fun <T> inOut(durationMillis: Int, easing: Easing): FiniteAnimationSpec<T> =
        if (reduced) androidx.compose.animation.core.tween(fast, easing = LumenEasing.CubicOut)
        else androidx.compose.animation.core.tween(durationMillis, easing = easing)

    fun <T> fade(durationMillis: Int, delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) androidx.compose.animation.core.tween(fast, easing = LumenEasing.CubicOut)
        else androidx.compose.animation.core.tween(durationMillis, delayMillis, LumenEasing.CubicOut)

    /**
     * Selene's row glide (`HomeNav.Glide`): a tap starts at full speed and eases out exponentially, x(t) = e^(-wt) with
     * w = 18/s (about 95 % there after 0.17 s), so the row keeps pace with the 180 ms focus growth instead of lagging it.
     */
    fun glideSpec(): AnimationSpec<Float> =
        if (reduced) androidx.compose.animation.core.tween(100) else androidx.compose.animation.core.tween(GLIDE_MILLIS, easing = GlideEasing)

    /** The row glide's curve as a tween (a reordered row's items slide on it, so they keep pace with the row's own glide). */
    fun <T> glideTween(): FiniteAnimationSpec<T> =
        if (reduced) androidx.compose.animation.core.tween(100) else androidx.compose.animation.core.tween(GLIDE_MILLIS, easing = GlideEasing)

    companion object {
        private const val GLIDE_OMEGA = 18f

        /** The row glide's length and curve; the gliding focus outline moves on them too, so it keeps pace with a row. */
        internal const val GLIDE_MILLIS = 333
        internal val GlideEasing: Easing = run {
            val span = GLIDE_OMEGA * GLIDE_MILLIS / 1000f
            val end = 1f - kotlin.math.exp(-span)
            Easing { t -> (1f - kotlin.math.exp(-span * t)) / end }
        }
    }
}

@Immutable
class FocusSpec(val scale: Float, val ringGapSu: Float, val glowRadiusSu: Float, val glowAlpha: Float)

@Immutable
object LumenFocus {
    val tile = FocusSpec(scale = 1.3f, ringGapSu = 5f, glowRadiusSu = 18f, glowAlpha = 0.55f)
    val cover = FocusSpec(scale = 1.05f, ringGapSu = 4f, glowRadiusSu = 18f, glowAlpha = 0.55f)
    val action = FocusSpec(scale = 1.06f, ringGapSu = 0f, glowRadiusSu = 18f, glowAlpha = 0.40f)
    val row = FocusSpec(scale = 1.0f, ringGapSu = 0f, glowRadiusSu = 0f, glowAlpha = 0f)
    const val TILE_GLOW_PULSE_MIN = 0.2f
    const val TILE_GLOW_PULSE_MAX = 0.55f
    /** Selene's RingGlow: 0.2 to 0.55 over 1.8 s and back (SineInOut, auto-reverse), so 3.6 s a cycle. */
    const val TILE_GLOW_PULSE_MS = 3600
    /** Selene's Shine: a glint sweeps the focused tile every 5 s (still 0.6 s, across in 1.8 s SineInOut, then still). */
    const val TILE_SHINE_MS = 5000
    const val TILE_SHINE_START_MS = 600
    const val TILE_SHINE_SWEEP_MS = 1800
    const val RING_SPIN_MS = 5000
}

val LocalLumenColors = staticCompositionLocalOf<LumenColors> { error("LumenTheme missing") }
val LocalLumenBrushes = staticCompositionLocalOf<LumenBrushes> { error("LumenTheme missing") }
val LocalLumenShapes = staticCompositionLocalOf<LumenShapes> { error("LumenTheme missing") }
val LocalLumenStrokes = staticCompositionLocalOf<LumenStrokes> { error("LumenTheme missing") }
val LocalLumenMotion = staticCompositionLocalOf<LumenMotion> { error("LumenTheme missing") }
val LocalDisplayRefreshHz = staticCompositionLocalOf<FloatState> { mutableFloatStateOf(AmbientRate.DEFAULT_REFRESH_HZ) }
val LocalLumenSpacing = staticCompositionLocalOf { LumenSpacing }
val LocalLumenFocus = staticCompositionLocalOf { LumenFocus }
