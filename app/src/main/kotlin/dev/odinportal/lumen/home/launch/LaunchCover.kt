package dev.odinportal.lumen.home.launch

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import dev.odinportal.lumen.home.shell.LaunchOrigin
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.ArtOrGeneratedCover
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.roundToInt

/** Selene's launch timings (`HomeNav.ShowCoverWindow`, `CloseCoverWindow`). */
object LaunchCoverTiming {
    const val FADE_IN_MS = 480
    const val EXPAND_MS = 960
    const val LOGO_DELAY_MS = 90
    const val EXPAND_LOGO_DELAY_MS = 420
    const val LOGO_FADE_MS = 950
    const val LOGO_RISE_MS = 1200
    const val LOGO_RISE_SU = 30f
    const val ART_DRIFT = 0.08f
    const val ART_DRIFT_MS = 20_000

    const val TO_BLACK_MS = 800
    const val DARKEN_MS = 1000
    const val BRIGHTEN_MS = 500
    const val BLACK_HOLD_MS = 300L
    const val MELT_MS = 700

    /** Selene's "Soft" launch shade (the default): the radial dim's alpha at the centre and the edge. */
    const val DIM_CENTRE = 0x60 * 0.5f / 255f
    const val DIM_EDGE = 0xE0 * 0.5f / 255f
}

private val CubicOut = Easing { 1f - (1f - it).pow(3) }
private val SineOut = Easing { sin(it * PI.toFloat() / 2f) }
private val SineInOut = Easing { -(cos(PI.toFloat() * it) - 1f) / 2f }
private val QuinticOut = Easing { 1f - (1f - it).pow(5) }

/**
 * The cover art's drift as a function of time, so it never comes to rest (an ease to a maximum scale looked frozen once
 * it got there): the zoom swings 1.02 → 1.10 → 1.02 over two of Selene's 20 s drifts, eased at both ends, while a
 * slight sideways pan, a quarter turn out of step, is fastest just where the zoom turns. The 2 % of zoom at rest keeps
 * the pan's edges off the screen.
 */
object CoverDrift {
    const val PERIOD_MS = 2 * LaunchCoverTiming.ART_DRIFT_MS
    private const val REST = 1.02f

    /** The pan's reach, as a share of the art's width; under the [REST] zoom's 1 % overscan on each side. */
    private const val PAN = 0.008f

    private fun phase(millis: Float): Float = 2f * PI.toFloat() * millis / PERIOD_MS

    fun scale(millis: Float): Float = REST + LaunchCoverTiming.ART_DRIFT * (1f - cos(phase(millis))) / 2f

    /** The sideways pan as a share of the art's width. */
    fun pan(millis: Float): Float = PAN * sin(phase(millis))
}

/**
 * The cover's endless motion: the art's drift ([CoverDrift]) and the logo's breathing, started with the cover;
 * reduced motion holds both still. Read the values only in graphics layers: they redraw a layer each frame and never
 * recompose.
 */
@Stable
class CoverMotion internal constructor(private val reducedMotion: Boolean) {
    internal val clock = Animatable(0f)
    internal val breath = Animatable(1f)

    val zoom: Float get() = if (reducedMotion) 1f else CoverDrift.scale(clock.value)

    /** The sideways pan as a share of the art's width. */
    val pan: Float get() = if (reducedMotion) 0f else CoverDrift.pan(clock.value)

    /** The logo's alpha factor. */
    val pulse: Float get() = breath.value
}

@Composable
fun rememberCoverMotion(reducedMotion: Boolean): CoverMotion {
    val motion = remember(reducedMotion) { CoverMotion(reducedMotion) }
    LaunchedEffect(motion) {
        if (reducedMotion) return@LaunchedEffect
        launch {
            motion.clock.animateTo(
                CoverDrift.PERIOD_MS.toFloat(),
                infiniteRepeatable(tween(CoverDrift.PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
            )
        }
        // (the logo stays steady: no breathing pulse, user 2026-12-07)
    }
    return motion
}

/**
 * Selene's loading screen (`HomeNav.cs:7811`): the game's art full screen with a slow 8 % drift that never stops
 * ([CoverDrift]), a soft radial dim, and the logo (or the name) rising gently into the centre, then breathing while the
 * game loads. When [origin] is provided and [reducedMotion] is false, the tile's artwork expands smoothly from its
 * Spotlight tile bounds into full screen. Reduced motion keeps all of it still. It fades in over whatever is behind it
 * ([fadeIn]). [dark] (the game's window is up) darkens it slowly to black and keeps it there (`DarkenCover`);
 * [revealing] (the game is on screen) finishes the fade to black if needed (`CloseCoverWindow`), then [onBlack] runs so
 * the host can melt it away.
 */
@Composable
fun LaunchCover(
    game: GameView,
    fadeIn: Boolean,
    revealing: Boolean,
    reducedMotion: Boolean,
    dark: Boolean = false,
    origin: LaunchOrigin? = null,
    onBlack: () -> Unit,
) {
    val expanding = origin != null && !reducedMotion
    val alpha = remember { Animatable(if (fadeIn && !expanding) 0f else 1f) }
    val expand = remember { Animatable(if (expanding) 0f else 1f) }
    val motion = rememberCoverMotion(reducedMotion)
    val logoAlpha = remember { Animatable(0f) }
    val logoRise = remember { Animatable(LaunchCoverTiming.LOGO_RISE_SU) }
    val black = remember { Animatable(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var containerScreenOrigin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(Unit) {
        if (expanding) {
            launch { expand.animateTo(1f, tween(LaunchCoverTiming.EXPAND_MS, easing = QuinticOut)) }
        } else {
            launch { alpha.animateTo(1f, tween(LaunchCoverTiming.FADE_IN_MS, easing = CubicOut)) }
        }
        val logoDelay = if (expanding) LaunchCoverTiming.EXPAND_LOGO_DELAY_MS else LaunchCoverTiming.LOGO_DELAY_MS
        launch { logoAlpha.animateTo(1f, tween(LaunchCoverTiming.LOGO_FADE_MS, logoDelay, SineOut)) }
        launch { logoRise.animateTo(0f, tween(LaunchCoverTiming.LOGO_RISE_MS, logoDelay, QuinticOut)) }
    }
    LaunchedEffect(dark, revealing) {
        if (revealing) {
            if (black.value < 1f) black.animateTo(1f, tween(LaunchCoverTiming.TO_BLACK_MS, easing = SineInOut))
            onBlack()
            return@LaunchedEffect
        }
        val duration = if (dark) LaunchCoverTiming.DARKEN_MS else LaunchCoverTiming.BRIGHTEN_MS
        black.animateTo(if (dark) 1f else 0f, tween(duration, easing = SineInOut))
    }

    val scale = Lumen.scale
    val dimBrush = remember {
        Brush.radialGradient(
            0f to Color.Black.copy(alpha = LaunchCoverTiming.DIM_CENTRE),
            1f to Color.Black.copy(alpha = LaunchCoverTiming.DIM_EDGE),
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                containerSize = coords.size
                containerScreenOrigin = coords.localToScreen(Offset.Zero)
            },
    ) {
        if (expanding) {
            // Dim the home screen smoothly behind the expanding tile.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = (expand.value * 1.35f).coerceIn(0f, 1f) }
                    .background(Color.Black),
            )
            if (containerSize.width > 0 && containerSize.height > 0) {
                val fullW = containerSize.width.toFloat()
                val fullH = containerSize.height.toFloat()
                val startLeft = origin.leftPx - containerScreenOrigin.x
                val startTop = origin.topPx - containerScreenOrigin.y
                val hero = game.heroArt
                val tileArt = if (origin.wide) game.wideGridArt ?: game.tileArt else game.tileArt
                Box(
                    Modifier
                        .testTag(LAUNCH_EXPANDING_TILE_TAG)
                        .layout { measurable, _ ->
                            val p = expand.value
                            val w = lerp(origin.widthPx, fullW, p).roundToInt().coerceAtLeast(1)
                            val h = lerp(origin.heightPx, fullH, p).roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(placeable.width, placeable.height) {
                                val x = lerp(startLeft, 0f, p).roundToInt()
                                val y = lerp(startTop, 0f, p).roundToInt()
                                placeable.place(x, y)
                            }
                        }
                        .graphicsLayer {
                            clip = true
                            shape = RoundedCornerShape(lerp(origin.cornerPx, 0f, expand.value))
                        }
                        .background(Color.Black),
                ) {
                    val p = expand.value
                    val heroFade = ((p - 0.10f) / 0.65f).coerceIn(0f, 1f)
                    if (hero == null || heroFade < 1f) {
                        ArtOrGeneratedCover(
                            game = game,
                            art = tileArt,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    this.alpha = if (hero != null) 1f - heroFade else 1f
                                    val tileWarp = lerp(1f, 1.14f, heroFade)
                                    scaleX = tileWarp
                                    scaleY = tileWarp
                                },
                            decodeWidth = null,
                            decodeHeight = null,
                        )
                    }
                    if (hero != null) {
                        ArtImage(
                            hero,
                            Modifier.fillMaxSize().graphicsLayer {
                                this.alpha = heroFade
                                val zoom = lerp(0.82f, motion.zoom, p)
                                scaleX = zoom
                                scaleY = zoom
                                translationX = motion.pan * size.width * p
                            },
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { this.alpha = (p * 1.2f).coerceIn(0f, 1f) }
                            .background(dimBrush),
                    )
                }
            }
        } else {
            Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(Color.Black)) {
                val hero = game.heroArt
                if (hero != null) {
                    ArtImage(
                        hero,
                        Modifier.fillMaxSize().graphicsLayer {
                            val zoom = motion.zoom
                            scaleX = zoom
                            scaleY = zoom
                            translationX = motion.pan * size.width
                        },
                    )
                }
                // the dim is part of the picture from its first frame, not faded in: the in-app cover and the overlay cover that
                // takes over from it each faded theirs in from nothing, so it dipped and came back while the game loaded (user
                // 2026-12-07)
                Box(Modifier.fillMaxSize().background(dimBrush))
            }
        }
        val logoScale = if (expanding) lerp(0.78f, 1f, expand.value) else 1f
        val logoModifier = Modifier
            .align(Alignment.Center)
            .graphicsLayer {
                this.alpha = logoAlpha.value * motion.pulse
                scaleX = logoScale
                scaleY = logoScale
                translationY = scale.px(logoRise.value)
            }
        LaunchGameLogo(game, logoModifier)
        Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = black.value }.background(Color.Black))
    }
}

@Composable
internal fun LaunchGameLogo(game: GameView, modifier: Modifier = Modifier) {
    val scale = Lumen.scale
    val name = @Composable {
        LText(
            game.title,
            Lumen.typography.displayLarge.copy(fontSize = scale.sp(76f)),
            modifier.widthIn(max = minOf(1200f, scale.viewWidthSu * 0.7f).su),
            maxLines = 3,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
    val logo = game.logoArt
    if (logo != null) {
        dev.odinportal.lumen.home.ui.GameLogo(
            logo,
            modifier
                .width(minOf(980f, scale.viewWidthSu * 0.5f).su)
                .height(minOf(420f, scale.viewHeightSu * 0.38f).su),
            alignment = Alignment.Center,
            fallback = name,
        )
    } else {
        name()
    }
}

internal const val LAUNCH_EXPANDING_TILE_TAG = "launchCover:expandingTile"

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
