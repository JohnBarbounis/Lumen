package dev.odinportal.lumen.home.ui

import coil3.request.transformations
import android.graphics.Matrix
import android.graphics.SweepGradient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import kotlinx.coroutines.launch
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenAlpha
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenScale
import dev.odinportal.lumen.home.theme.LumenShapes
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.cos
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import dev.odinportal.lumen.home.theme.LumenEasing

fun GameSource.label(): String = when (this) {
    GameSource.ANDROID_NATIVE -> "Android"
    GameSource.GAMENATIVE -> "GameNative"
    GameSource.MOONLIGHT -> "Moonlight"
    GameSource.DROIDDECK -> "DroidDeck"
    GameSource.EMULATION -> "Emulators"
}

/** Decode width per DESIGN_SYSTEM §9: min(900, ceil(displayPx × focusScale / 16) × 16). */
fun decodePx(scale: LumenScale, su: Float, focusScale: Float): Int =
    min(900, (ceil(scale.px(su) * focusScale / 16f) * 16f).toInt())

/**
 * Selene's adaptive shade depth (`Contrast.cs:11-30`): base 0.42, deepened with the art's brightness up to 0.88.
 * Without a measured brightness the shades sit at a neutral 0.6.
 */
fun shadeStrength(heroBrightness: Float?): Float {
    if (heroBrightness == null) return 0.6f
    return (0.42f + (heroBrightness - 0.35f) * 1.5f).coerceIn(0.42f, 0.88f)
}

/**
 * The size [ArtImage] asks Coil for: both sides when given; a width alone (logos, full-width pictures) keeps the picture's
 * own aspect ratio. With neither, Coil decodes at the laid-out size, which is too small for anything drawn zoomed.
 */
internal fun artRequestSize(decodeWidth: Int?, decodeHeight: Int?): CoilSize? = when {
    decodeWidth != null && decodeHeight != null -> CoilSize(decodeWidth, decodeHeight)
    decodeWidth != null -> CoilSize(Dimension(decodeWidth), Dimension.Undefined)
    decodeHeight != null -> CoilSize(Dimension.Undefined, Dimension(decodeHeight))
    else -> null
}

/** [fallback] replaces the image when [model] fails to load (a missing or unreadable file), so no empty face is left. */
@Composable
fun ArtImage(
    model: String,
    modifier: Modifier = Modifier,
    decodeWidth: Int? = null,
    decodeHeight: Int? = null,
    contentScale: ContentScale = ContentScale.Crop,
    filterQuality: FilterQuality = FilterQuality.Medium,
    alignment: Alignment = Alignment.Center,
    fallback: (@Composable () -> Unit)? = null,
    /** When above 0, the picture fades in over this long (cubic out) once it has loaded, as Selene's store pictures do. */
    fadeInMillis: Int = 0,
    /** The loaded picture's own width and height (as decoded), for layouts that depend on its shape. */
    onLoaded: ((Int, Int) -> Unit)? = null,
    /** Coil transformations on the decoded picture (a logo's empty border trimmed). */
    transformations: List<coil3.transform.Transformation> = emptyList(),
) {
    var failed by remember(model) { mutableStateOf(false) }
    if (failed && fallback != null) {
        fallback()
        return
    }
    val context = LocalContext.current
    val request = remember(model, decodeWidth, decodeHeight, transformations) {
        ImageRequest.Builder(context).data(model).apply {
            artRequestSize(decodeWidth, decodeHeight)?.let { size(it) }
            if (transformations.isNotEmpty()) transformations(transformations)
        }.build()
    }
    val fade = if (fadeInMillis > 0) remember(model) { androidx.compose.animation.core.Animatable(0f) } else null
    // a picture already in memory shows at once: a card scrolled back into view faded in from black every time (Store,
    // user 2026-12-07); only one decoded now fades in
    var fromMemory by remember(model) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = if (fade != null) modifier.graphicsLayer { alpha = if (fromMemory) 1f else fade.value } else modifier,
        alignment = alignment,
        contentScale = contentScale,
        filterQuality = filterQuality,
        onError = { if (fallback != null) failed = true },
        onSuccess = if (fade != null || onLoaded != null) {
            { state ->
                onLoaded?.invoke(state.result.image.width, state.result.image.height)
                if (fade != null) {
                    if (state.result.dataSource == coil3.decode.DataSource.MEMORY_CACHE) {
                        fromMemory = true
                    } else {
                        scope.launch { fade.animateTo(1f, androidx.compose.animation.core.tween(fadeInMillis, easing = dev.odinportal.lumen.home.theme.LumenEasing.CubicOut)) }
                    }
                }
            }
        } else {
            null
        },
    )
}

/**
 * Pre-blurred backdrop: the image decoded once at a tiny size (cached by Coil) and stretched with
 * bilinear filtering. No live blur.
 */
@Composable
fun BlurredBackdrop(model: String, modifier: Modifier = Modifier, darken: Float = 0.45f) {
    Box(modifier) {
        ArtImage(
            model = model,
            modifier = Modifier.fillMaxSize(),
            decodeWidth = 16,
            decodeHeight = 9,
            filterQuality = FilterQuality.Low,
        )
        Box(Modifier.fillMaxSize().background(Lumen.colors.scrimAt(darken)))
    }
}

/**
 * Full-bleed art for a game, decoded at the stage's size (the size [ArtPrefetch] warms, so a neighbour's art is ready).
 * A new game's picture fades in over the last one as soon as it has decoded; the last one stays whole under it until
 * then ([HeldLayers]), so a move never dips to black or to the wallpaper (the old Crossfade faded the old art out at
 * once while the new one was still decoding: on a busy decoder the art came in seconds late, user 2026-12-07). No
 * game: the art fades away. [artAlpha] fades the art toward black (a trailer taking over the background).
 */
@Composable
fun BackgroundStage(
    game: GameView?,
    crossfadeMillis: Int,
    modifier: Modifier = Modifier,
    artAlpha: () -> Float = { 1f },
    shades: @Composable BoxScope.() -> Unit = {},
) {
    val motion = Lumen.motion
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val width = constraints.maxWidth.takeIf { it in 1 until Constraints.Infinity }
        val height = constraints.maxHeight.takeIf { it in 1 until Constraints.Infinity }
        val held = remember { HeldLayers(StageKey(game)) }
        LaunchedEffect(StageKey(game)) { held.show(StageKey(game)) }
        // Settings > Parallax: the art drifts a little as the device is tilted
        Box(Modifier.fillMaxSize().backdropParallax().graphicsLayer { alpha = artAlpha() }) {
            val layers = held.layers
            layers.forEachIndexed { i, layer ->
                androidx.compose.runtime.key(layer) {
                    val shown = layer.key.game
                    LaunchedEffect(layer, layer.ready) {
                        if (!layer.ready) return@LaunchedEffect
                        shown?.let { BackdropProgress.loaded = it.id }
                        layer.alpha.animateTo(1f, motion.fade(crossfadeMillis))
                        held.revealed(layer)
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // an opaque picture covers the ones under it; an empty one (no game) fades them out
                                var a = layer.alpha.value
                                for (j in i + 1 until layers.size) if (layers[j].key.game == null) a *= 1f - layers[j].alpha.value
                                alpha = a
                            }
                            .testTag(backgroundStageTag(shown?.id)),
                    ) {
                        if (shown == null) {
                            LaunchedEffect(Unit) { layer.ready = true }
                        } else {
                            StageFace(shown, width, height) { layer.ready = true }
                        }
                    }
                }
            }
        }
        shades()
    }
}

/** One background: the hero (ready once decoded), else the blurred cover, else the generated colours (ready at once). */
@Composable
private fun StageFace(game: GameView, width: Int?, height: Int?, ready: () -> Unit) {
    val hero = game.heroArt
    val cover = game.coverArt
    val instead: @Composable () -> Unit = {
        if (cover != null) {
            BlurredBackdrop(cover, Modifier.fillMaxSize())
        } else {
            // no art (yet): the generated cover's colours, never a blown-up app icon
            GeneratedBackdrop(game.entry, Modifier.fillMaxSize(), game.meta?.dominantColor)
        }
        LaunchedEffect(Unit) { ready() }
    }
    if (hero == null) {
        instead()
    } else {
        ArtImage(hero, Modifier.fillMaxSize(), decodeWidth = width, decodeHeight = height, onLoaded = { _, _ -> ready() }, fallback = instead)
    }
}

/** A background's game: one layer per game and picture (the same game with new metadata keeps its layer). */
private class StageKey(val game: GameView?) {
    override fun equals(other: Any?): Boolean =
        other is StageKey && other.game?.id == game?.id && other.game?.heroArt == game?.heroArt && other.game?.coverArt == game?.coverArt
    override fun hashCode(): Int = listOf(game?.id, game?.heroArt, game?.coverArt).hashCode()
}

internal fun backgroundStageTag(id: String?) = "stage:${id ?: "none"}"

/**
 * The last game whose background has come in (decoded, or shown without a picture to decode). [ArtPrefetch] waits for
 * it, so the neighbours' art never queues ahead of the art on screen in the image decoder.
 */
internal object BackdropProgress {
    var loaded: String? by mutableStateOf(null)
}

/**
 * A game's [art] (decoded at [decodeWidth] x [decodeHeight]), or its [GeneratedCover] while it has none or the file
 * can't be read. Art that arrives while the generated cover is on screen fades in over it ([ART_ARRIVAL_FADE_MS]); art
 * that was already there when the face appeared shows at once. Same size either way, so nothing moves.
 */
@Composable
fun ArtOrGeneratedCover(
    game: GameView,
    art: String?,
    modifier: Modifier,
    decodeWidth: Int?,
    decodeHeight: Int?,
    contentScale: ContentScale = ContentScale.Crop,
    imageBackground: Boolean = true,
) {
    // whether this face has shown the generated cover: a plain holder, read and written only here
    val coverShown = remember(game.id) { booleanArrayOf(art == null) }
    if (art == null) coverShown[0] = true
    val arriving = art != null && coverShown[0]
    val generated = @Composable { GeneratedCover(game.entry, Modifier.fillMaxSize(), game.meta?.dominantColor) }
    Box(modifier) {
        if (art == null || arriving) generated()
        if (art != null) {
            ArtImage(
                art,
                if (arriving || !imageBackground) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(Lumen.colors.glass86),
                decodeWidth,
                decodeHeight,
                contentScale = contentScale,
                fallback = generated,
                fadeInMillis = if (arriving && !Lumen.motion.reduced) ART_ARRIVAL_FADE_MS else 0,
            )
        }
    }
}

/**
 * Focused-element ring drawn outside the face, compensating for the layer scale. Given a [sheen] (and no sweep) it is
 * the focus look: the outline ([drawFocusGlowLine]) and the PS5's sheen over the face ([drawFocusSheen]).
 */
internal fun Modifier.focusRing(
    progress: () -> Float,
    currentScale: () -> Float,
    gapPx: Float,
    strokePx: Float,
    cornerPx: Float,
    color: Color,
    sweepColors: List<Color>?,
    sweepPhase: () -> Float,
    sheen: FocusSheen? = null,
): Modifier = drawWithCache {
    val sweep = sweepColors?.let { colorsList ->
        SweepGradient(size.width / 2f, size.height / 2f, colorsList.map { it.toArgb() }.toIntArray(), null)
    }
    val matrix = Matrix()
    onDrawWithContent {
        drawContent()
        val p = progress()
        if (p <= 0f) return@onDrawWithContent
        val s = currentScale()
        val gap = gapPx / s
        val stroke = strokePx / s
        if (sweep == null && sheen != null) {
            drawFocusSheen(Rect(Offset.Zero, size), cornerPx, sheen.phase, p)
            val out = gap + stroke
            drawFocusGlowLine(
                Rect(-out, -out, size.width + out, size.height + out),
                color,
                stroke,
                (cornerPx + gapPx) / s + stroke / 2f,
                p,
            )
            return@onDrawWithContent
        }
        val inset = -gap - stroke / 2f
        val brush = if (sweep != null) {
            matrix.setRotate(sweepPhase() * 360f, size.width / 2f, size.height / 2f)
            sweep.setLocalMatrix(matrix)
            ShaderBrush(sweep)
        } else null
        val topLeft = Offset(inset, inset)
        val ringSize = Size(size.width - inset * 2, size.height - inset * 2)
        val radius = CornerRadius((cornerPx + gap) / 1f)
        if (brush != null) {
            drawRoundRect(brush, topLeft, ringSize, radius, alpha = p, style = Stroke(stroke))
        } else {
            drawRoundRect(color, topLeft, ringSize, radius, alpha = p, style = Stroke(stroke))
        }
    }
}

/** A section card's face: the theme's shade at [SPOTLIGHT_CARD_FILL_ALPHA] (opaque-ish with high contrast). */
internal fun spotlightCardFill(colors: dev.odinportal.lumen.home.theme.LumenColors): Color = colors.scrimAt(SPOTLIGHT_CARD_FILL_ALPHA)

/** How dark a section card's see-through face is (the PS5's are about 40 % black over the backdrop). */
internal const val SPOTLIGHT_CARD_FILL_ALPHA = 0.40f

internal const val SPOTLIGHT_CARD_FACE_TAG = "spotlightCardFace"

/** The focused tile's outline is gone by 1 / this of the artwork preview's opening. */
private const val CARD_OUTLINE_FADE = 8f

internal const val SPOTLIGHT_ARTWORK_WIDTH = 240f * 920f / 430f
internal const val SPOTLIGHT_ARTWORK_HEIGHT = 240f
internal const val SPOTLIGHT_ARTWORK_EXTRA_SHIFT_SU =
    SPOTLIGHT_ARTWORK_WIDTH + 21f - LumenSpacing.SPOTLIGHT_PITCH - LumenSpacing.SPOTLIGHT_TILE * (1.3f - 1f)

/**
 * Spotlight tile (160 su, focus 1.3 grown from the top-left, ring r19 + glow). Followers of the focused
 * tile are pushed right by [shift] ([animateTileShift]; further for expanded artwork, [cardPush]) so the enlarged
 * tile keeps its slot; transform-only, read in the layer so focus moves never recompose the row. The tile's own ring
 * and glow fade out under its expanded artwork ([cardProgress]), whose rounder corner would otherwise leave a
 * sliver showing.
 */
@Composable
fun SpotlightTile(
    game: GameView,
    focus: ScreenFocus,
    focusKey: String,
    shift: () -> Float,
    ambientAllowed: Boolean,
    cardProgress: () -> Float,
    cardPush: () -> Float,
    onActivate: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shadowAlpha: () -> Float = { 1f },
    glide: GlideHighlight? = null,
) {
    SpotlightTileFrame(focus, focusKey, shift, ambientAllowed, cardProgress, cardPush, onActivate, onFocusChanged, modifier, glint = true, shadowAlpha = shadowAlpha, glide = glide) {
        TileContent(game)
    }
}

/** A tile's face as the row draws it: its art (or fallback), dimmed with a download badge when not installed. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TileContent(game: GameView, zoom: Float = LumenFocus.tile.scale) {
    val notInstalled = game.entry.installState == InstallState.NOT_INSTALLED
    TileFace(game, Modifier.fillMaxSize().notInstalledDim(notInstalled).clip(Lumen.shapes.spotlightCardClip), zoom)
    if (notInstalled) DownloadBadge(Modifier.align(Alignment.BottomEnd).padding(end = 8.su, bottom = 8.su))
}

/**
 * How far (0 to 1) a Spotlight tile is pushed right for the enlarged focused tile before it ([shifted]), on the focus
 * curve. The row keeps each tile's state so fading artwork moves with its tile.
 */
@Composable
fun animateTileShift(shifted: Boolean): State<Float> =
    animateFloatAsState(if (shifted) 1f else 0f, Lumen.motion.focusSpec(), label = "tileShift")

/** The push of a fully shifted Spotlight tile, in px. */
fun spotlightTileShiftPx(scale: LumenScale): Float = scale.px(LumenSpacing.SPOTLIGHT_TILE * (LumenFocus.tile.scale - 1f))

/**
 * One of Selene's section cards at the start of Spotlight's row (Activity, Surprise me, Collection...): a dark
 * see-through face (the backdrop shows through, as the PS5's cards) with a faint edge and the card's mark drawn large,
 * with the same focus as a game's tile.
 */
@Composable
fun SpotlightCardTile(
    focus: ScreenFocus,
    focusKey: String,
    shift: () -> Float,
    ambientAllowed: Boolean,
    onActivate: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: LumenIcon,
    shadowAlpha: () -> Float = { 1f },
    glide: GlideHighlight? = null,
) {
    SpotlightTileFrame(focus, focusKey, shift, ambientAllowed, { 0f }, { 0f }, onActivate, onFocusChanged, modifier, shadowAlpha = shadowAlpha, glide = glide, translucent = true) {
        val colors = Lumen.colors
        Box(
            Modifier
                .fillMaxSize()
                .clip(Lumen.shapes.spotlightCardClip)
                .background(spotlightCardFill(colors))
                .border(Lumen.strokes.hairline, colors.ink10, Lumen.shapes.spotlightCardClip)
                .testTag(SPOTLIGHT_CARD_FACE_TAG),
            contentAlignment = Alignment.Center,
        ) {
            LumenIconImage(icon, colors.ink, Modifier.size(68.su))
        }
    }
}

@Composable
private fun SpotlightTileFrame(
    focus: ScreenFocus,
    focusKey: String,
    shift: () -> Float,
    ambientAllowed: Boolean,
    cardProgress: () -> Float,
    cardPush: () -> Float,
    onActivate: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier,
    glint: Boolean = false,
    /**
     * The tile's drop shadow, 0 to 1. The first-open fly-in brings it in only as the tile lands: mid-flight the tiles sit
     * closer than at rest and each one's shadow darkened the right side of the tile before it (user, 2026-12-05).
     */
    shadowAlpha: () -> Float = { 1f },
    /**
     * The row's gliding outline: given, it takes the place of Selene's ring and pulsing glow. It is measured from inside
     * the tile's layer while drawing, so it grows with the tile and moves with its push and the row's scroll.
     */
    glide: GlideHighlight? = null,
    /** A see-through face (the section cards): its drop shadow stays outside it, so it doesn't darken the glass. */
    translucent: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(progress: () -> Float) -> Unit,
) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val motion = Lumen.motion
    val scale = Lumen.scale
    val strokes = Lumen.strokes
    var focused by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (focused) 1f else 0f, motion.focusSpec(), label = "tileFocus")
    val shiftPx = spotlightTileShiftPx(scale)
    val cardShiftPx = scale.px(SPOTLIGHT_ARTWORK_EXTRA_SHIFT_SU)
    var phase by remember { mutableFloatStateOf(0f) }
    var pulse by remember { mutableFloatStateOf(LumenFocus.TILE_GLOW_PULSE_MAX) }
    var shine by remember { mutableFloatStateOf(SHINE_REST) }
    val animateAmbient = focused && ambientAllowed && !motion.reduced && glide == null
    LaunchedEffect(animateAmbient) {
        if (!animateAmbient) {
            pulse = LumenFocus.TILE_GLOW_PULSE_MAX
            shine = SHINE_REST
            return@LaunchedEffect
        }
        ambientFrames(motion) { t ->
            phase = (t % LumenFocus.RING_SPIN_MS) / LumenFocus.RING_SPIN_MS.toFloat()
            // from its low point, as Selene's From 0.2 To 0.55 auto-reversing
            val wave = (1.0 - cos(2.0 * Math.PI * t / LumenFocus.TILE_GLOW_PULSE_MS)) / 2.0
            pulse = LumenFocus.TILE_GLOW_PULSE_MIN +
                (LumenFocus.TILE_GLOW_PULSE_MAX - LumenFocus.TILE_GLOW_PULSE_MIN) * wave.toFloat()
            shine = shineOffset(t % LumenFocus.TILE_SHINE_MS)
        }
    }
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + (LumenFocus.tile.scale - 1f) * progress
                scaleX = s
                scaleY = s
                translationX = shift() * shiftPx + cardShiftPx * cardPush()
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .size(LumenSpacing.SPOTLIGHT_TILE.su)
            .lumenDropShadow(shapes.spotlightCardFace, Shadow(radius = scale.dp(18f), color = Color.Black, alpha = 0.55f), outsideOnly = translucent) { shadowAlpha() }
            .then(
                if (glide != null) {
                    // The grow and push move the tile in its layer; the outline fades under expanded artwork.
                    val look = GlideLook(
                        cornerPx = scale.px(LumenShapes.SPOTLIGHT_CARD_SU),
                        outsetPx = scale.px(LumenFocus.tile.ringGapSu),
                        live = true,
                        alpha = {
                            val moving = progress + shift() + cardPush()
                            // gone in the card's first few frames: the outline is drawn over the row, so a slow fade
                            // left the tile's outline standing on the growing card (user 2026-12-07)
                            if (moving.isNaN()) 0f else (1f - cardProgress() * CARD_OUTLINE_FADE).coerceIn(0f, 1f) * shadowAlpha()
                        },
                    )
                    Modifier.glideTarget(glide, focusKey, focused, look)
                } else {
                    Modifier
                        .lumenDropShadow(shapes.spotlightCardFace, Shadow(radius = scale.dp(LumenFocus.tile.glowRadiusSu), color = colors.focus)) {
                            pulse * (if (focused) 1f else 0f) * (1f - cardProgress())
                        }
                        // Selene's Ring (and its glow) is set on the selected tile, not animated: it jumps while the tiles zoom
                        .focusRing(
                            progress = { (if (focused) 1f else 0f) * (1f - cardProgress()) },
                            currentScale = { 1f + (LumenFocus.tile.scale - 1f) * progress },
                            gapPx = scale.px(LumenFocus.tile.ringGapSu),
                            strokePx = strokes.focusRingPx,
                            cornerPx = scale.px(LumenShapes.SPOTLIGHT_CARD_SU),
                            color = colors.focus,
                            sweepColors = if (motion.reduced) null else Lumen.brushes.ringSweepColors,
                            sweepPhase = { phase },
                        )
                },
            )
            .then(if (glint && glide == null) Modifier.tileGlint(shapes.spotlightCardFace, { shine }, { focused }, Lumen.brushes) else Modifier)
            .lumenFocusable(
                focus = focus,
                key = focusKey,
                onActivate = onActivate,
                tapActivatesUnfocused = false,
                onFocusChanged = {
                    focused = it
                    onFocusChanged(it)
                },
            ),
    ) {
        content { progress }
    }
}

/** Where Selene's glint is at [t] ms into its 5 s loop, as a share of the tile's width: -1.5 (off left) to 1.5 (off right). */
internal fun shineOffset(t: Long): Float = when {
    t < LumenFocus.TILE_SHINE_START_MS -> SHINE_REST
    t < LumenFocus.TILE_SHINE_START_MS + LumenFocus.TILE_SHINE_SWEEP_MS ->
        SHINE_REST + 3f * LumenEasing.SineInOut.transform((t - LumenFocus.TILE_SHINE_START_MS).toFloat() / LumenFocus.TILE_SHINE_SWEEP_MS)
    else -> -SHINE_REST
}

private const val SHINE_REST = -1.5f

/**
 * Selene's Shine (`Main.xaml:591-600`): the light band of [brush] (along 1 x 0.6 of the tile) slides across the focused
 * tile's face by [offset] of its width. The brush and clip are cached; each frame only translates the drawing.
 */
private fun Modifier.tileGlint(shape: androidx.compose.ui.graphics.Shape, offset: () -> Float, focused: () -> Boolean, brushes: dev.odinportal.lumen.home.theme.LumenBrushes): Modifier =
    drawWithCache {
        val clip = androidx.compose.ui.graphics.Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val sweep = brushes.tileShine(size)
        onDrawWithContent {
            drawContent()
            val x = offset()
            if (!focused() || x <= -1f || x >= 1f) return@onDrawWithContent
            val dx = x * size.width
            clipPath(clip) {
                translate(left = dx) { drawRect(sweep, topLeft = Offset(-dx, 0f), size = size) }
            }
        }
    }

/** Dims the art of a game that isn't installed, focused or not (user, 2026-12-05: the dim never lifts on focus). */
private fun Modifier.notInstalledDim(notInstalled: Boolean): Modifier =
    if (!notInstalled) this else graphicsLayer { alpha = LumenAlpha.NOT_INSTALLED }

/** 26 su disc like the trailer sound badge, holding a download arrow: the game is owned but not installed. */
@Composable
internal fun DownloadBadge(modifier: Modifier) {
    val colors = Lumen.colors
    val glyph = colors.ink90
    Box(
        modifier
            .size(26.su)
            .background(colors.scrim45, Lumen.shapes.circle)
            .border(Lumen.scale.strokeDp(1f), colors.ink25, Lumen.shapes.circle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(13.su)) {
            val w = size.width
            val h = size.height
            val stroke = w * 0.13f
            drawLine(glyph, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.64f), stroke, StrokeCap.Round)
            drawLine(glyph, Offset(w * 0.24f, h * 0.40f), Offset(w * 0.5f, h * 0.66f), stroke, StrokeCap.Round)
            drawLine(glyph, Offset(w * 0.76f, h * 0.40f), Offset(w * 0.5f, h * 0.66f), stroke, StrokeCap.Round)
            drawLine(glyph, Offset(w * 0.12f, h * 0.92f), Offset(w * 0.88f, h * 0.92f), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun TileFace(game: GameView, modifier: Modifier, zoom: Float) {
    val px = decodePx(Lumen.scale, LumenSpacing.SPOTLIGHT_TILE, zoom)
    ArtOrGeneratedCover(game, game.tileArt, modifier, px, px)
}

@Composable
internal fun ExpandedSpotlightArtwork(game: GameView, modifier: Modifier = Modifier) {
    val scale = Lumen.scale
    val shape = Lumen.shapes.spotlightCardFace
    Box(
        modifier
            .size(SPOTLIGHT_ARTWORK_WIDTH.su, SPOTLIGHT_ARTWORK_HEIGHT.su)
            .lumenDropShadow(shape, Shadow(radius = scale.dp(24f), color = Color.Black, alpha = 0.6f))
            .focusRing(
                progress = { 1f },
                currentScale = { 1f },
                gapPx = scale.px(LumenFocus.tile.ringGapSu),
                strokePx = Lumen.strokes.focusRingPx,
                cornerPx = scale.px(LumenShapes.SPOTLIGHT_CARD_SU),
                color = Lumen.colors.focus,
                sweepColors = null,
                sweepPhase = { 0f },
            )
            .background(Lumen.colors.glass86, shape),
    ) {
        val width = decodePx(scale, SPOTLIGHT_ARTWORK_WIDTH, 1f)
        val height = decodePx(scale, SPOTLIGHT_ARTWORK_HEIGHT, 1f)
        Box(
            Modifier.fillMaxSize()
                .notInstalledDim(game.entry.installState == InstallState.NOT_INSTALLED)
                .clip(Lumen.shapes.spotlightCardClip),
        ) {
            ArtOrGeneratedCover(
                game, game.wideGridArt, Modifier.fillMaxSize(), width, height,
                contentScale = ContentScale.Crop,
            )
        }
        if (game.entry.installState == InstallState.NOT_INSTALLED) {
            DownloadBadge(Modifier.align(Alignment.BottomEnd).padding(end = 8.su, bottom = 8.su))
        }
    }
}

/** Library cover (2:3, focus 1.05, ring r16). Without cover art it draws the glass fallback. */
@Composable
fun CoverCard(
    game: GameView,
    focus: ScreenFocus,
    focusKey: String,
    onActivate: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The row's gliding outline (the Shelf); it grows with the cover. Without it the cover draws its own. */
    glide: GlideHighlight? = null,
) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val motion = Lumen.motion
    val scale = Lumen.scale
    var focused by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (focused) 1f else 0f, motion.focusSpec(), label = "coverFocus")
    val sheen = rememberFocusSheen(focused && glide == null)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + (LumenFocus.cover.scale - 1f) * progress
                scaleX = s
                scaleY = s
            }
            .size(LumenSpacing.LIBRARY_COVER_WIDTH.su, LumenSpacing.LIBRARY_COVER_HEIGHT.su)
            .then(
                if (glide != null) {
                    val look = GlideLook(
                        cornerPx = scale.px(LumenShapes.SHARP_SU),
                        outsetPx = scale.px(LumenFocus.cover.ringGapSu),
                        live = true,
                        // the grow is in the layer: read here, it redraws the host on its frames
                        alpha = { if (progress.isNaN()) 0f else 1f },
                    )
                    Modifier.glideTarget(glide, focusKey, focused, look)
                } else {
                    Modifier.focusRing(
                        progress = { progress },
                        currentScale = { 1f + (LumenFocus.cover.scale - 1f) * progress },
                        gapPx = scale.px(LumenFocus.cover.ringGapSu),
                        strokePx = Lumen.strokes.focusRingPx,
                        cornerPx = scale.px(LumenShapes.SHARP_SU),
                        color = colors.focus,
                        sweepColors = null,
                        sweepPhase = { 0f },
                        sheen = sheen,
                    )
                },
            )
            .lumenFocusable(
                focus = focus,
                key = focusKey,
                onActivate = onActivate,
                tapActivatesUnfocused = false,
                onFocusChanged = {
                    focused = it
                    onFocusChanged(it)
                },
            ),
    ) {
        val cover = game.coverArt
        val notInstalled = game.entry.installState == InstallState.NOT_INSTALLED
        val faceModifier = Modifier
            .fillMaxSize()
            .notInstalledDim(notInstalled)
            .clip(shapes.coverClip)
        ArtOrGeneratedCover(
            game,
            cover,
            if (cover == null) faceModifier.border(Lumen.strokes.hairline, colors.ink15, shapes.coverClip) else faceModifier,
            decodePx(scale, LumenSpacing.LIBRARY_COVER_WIDTH, LumenFocus.cover.scale),
            decodePx(scale, LumenSpacing.LIBRARY_COVER_HEIGHT, LumenFocus.cover.scale),
        )
        if (notInstalled) DownloadBadge(Modifier.align(Alignment.BottomEnd).padding(end = 10.su, bottom = 10.su))
    }
}

/**
 * A 16:9 media tile (Spotlight's screenshot strip, the details band): glass face r14, ring r17 at −4 and a small
 * grow on focus (`Main.xaml:1441-1456`). [overlay] draws on top (the trailer's play mark).
 */
@Composable
fun MediaTile(
    model: String?,
    widthSu: Float,
    heightSu: Float,
    focus: ScreenFocus,
    focusKey: String,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    focusScale: Float = 1.03f,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val motion = Lumen.motion
    val scale = Lumen.scale
    var focused by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(if (focused) 1f else 0f, motion.focusSpec(), label = "mediaFocus")
    val sheen = rememberFocusSheen(focused)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + (focusScale - 1f) * progress
                scaleX = s
                scaleY = s
            }
            .size(widthSu.su, heightSu.su)
            .focusRing(
                progress = { progress },
                currentScale = { 1f + (focusScale - 1f) * progress },
                gapPx = scale.px(4f) - Lumen.strokes.focusRingPx / 2f,
                strokePx = Lumen.strokes.focusRingPx,
                cornerPx = scale.px(LumenShapes.SHARP_SU),
                color = colors.focus,
                sweepColors = null,
                sweepPhase = { 0f },
                sheen = sheen,
            )
            // touch: the first tap focuses, the next opens (as the row's tiles)
            .lumenFocusable(focus, focusKey, onActivate, tapActivatesUnfocused = false, onFocusChanged = { focused = it }),
    ) {
        Box(Modifier.fillMaxSize().clip(shapes.tileFace).background(colors.glass86)) {
            if (model != null) {
                ArtImage(model, Modifier.fillMaxSize(), decodePx(scale, widthSu, focusScale), decodePx(scale, heightSu, focusScale))
            }
            overlay()
        }
    }
}
