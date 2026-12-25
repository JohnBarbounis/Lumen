package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.gestures.detectTapGestures
import dev.odinportal.lumen.home.ui.systemBadge
import dev.odinportal.lumen.home.ui.SystemStatLogo
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.core.library.GameSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import dev.odinportal.lumen.home.images.rememberDrawnLogo
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.odinportal.lumen.core.settings.SourceLogos
import dev.odinportal.lumen.home.ui.GlyphIcon
import dev.odinportal.lumen.home.ui.drawSystem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.odinportal.lumen.home.images.SourceLogo
import dev.odinportal.lumen.home.images.rememberSourceLogo
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.Stat
import dev.odinportal.lumen.home.ui.StoreMark
import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.drawAndroidHead
import dev.odinportal.lumen.home.ui.drawCrescent
import dev.odinportal.lumen.home.ui.drawGamepad
import dev.odinportal.lumen.home.ui.drawGrid
import dev.odinportal.lumen.home.ui.drawHandheld
import dev.odinportal.lumen.home.ui.easedStops
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.pow
import kotlin.math.sqrt

private const val LOGO_SU = 58f
private const val PITCH_SU = 100f
private const val GLYPH_SU = LOGO_SU * 0.9f
private const val GLYPH_MAX_WIDTH_SU = PITCH_SU * 0.9f

/** Width and height (su) that give a glyph of this aspect ratio the same visible area as a square one, so wide logos don't look smaller. */
internal fun opticalBox(aspect: Float): Pair<Float, Float> {
    val stretch = sqrt(aspect.coerceIn(0.4f, 3f))
    val width = minOf(GLYPH_SU * stretch, GLYPH_MAX_WIDTH_SU)
    val height = minOf(GLYPH_SU / stretch, GLYPH_SU)
    return width to height
}
private const val VIEWPORT_SLOTS = 5.8f
private const val EDGE_FADE = 0.3f
private const val DIMMED_ALPHA = 0.42f

/** Logos are sized so each carries about this much ink in its box; [INK_BALANCE] of the way from equal boxes to equal ink. */
private const val INK_REFERENCE = 0.55f
private const val INK_BALANCE = 0.6f
private const val INK_MIN_FACTOR = 0.78f
private const val INK_MAX_FACTOR = 1.3f

/**
 * The box (su, at the carousel's logo size) for a glyph of this aspect ratio whose ink fills [coverage] of its own box: the
 * optical box, grown for a sparse, open logo and shrunk for a dense, solid one so all logos look the same size.
 */
internal fun balancedBox(aspect: Float, coverage: Float): Pair<Float, Float> {
    val (width, height) = opticalBox(aspect)
    // equal ink would scale the side by (reference / coverage)^0.5; part of the way keeps thin logos from ballooning
    val factor = (INK_REFERENCE / coverage.coerceIn(0.05f, 1f)).pow(0.5f * INK_BALANCE).coerceIn(INK_MIN_FACTOR, INK_MAX_FACTOR)
    return width * factor to height * factor
}
private const val LOGO_LIFT_SU = 8f
private const val CAPTION_HOLD_MILLIS = 1_200L
private const val CAPTION_FADE_OUT_MILLIS = 420

/**
 * Where tab [index] sits relative to the centre, in slots, while the carousel is at [position]. A wrapping carousel
 * keeps every tab within half a turn of the centre, so tabs leaving one edge come back in at the other.
 */
internal fun carouselOffset(index: Int, position: Float, count: Int, wraps: Boolean): Float {
    val offset = index - position
    if (!wraps) return offset
    val half = count / 2f
    val shifted = (offset + half) % count
    return (if (shifted < 0f) shifted + count else shifted) - half
}

/** The step from slot [from] to tab [to] the short way round a wrapping carousel of [count] tabs. */
internal fun shortestStep(from: Int, to: Int, count: Int): Int {
    val delta = Math.floorMod(to - Math.floorMod(from, count), count)
    return if (delta > count / 2) delta - count else delta
}

/**
 * The top bar's source carousel (console-frontend style): one big monochrome logo per tab, the selected one centred
 * at full strength and the others dimmed, fading out toward both edges. The row glides with the row spring; an odd
 * number of tabs wraps around, an even number slides as a strip. Position, dimming and scale are read in the layers,
 * so a switch never recomposes the logos. The source's name shows under the logo while the bar has focus and for a
 * moment after each switch.
 */
@Composable
internal fun SourceCarousel(
    tabs: List<HomeTab>,
    selected: HomeTab,
    focus: ScreenFocus,
    logoPackage: (HomeTab) -> String?,
    onPick: (HomeTab) -> Unit,
    filterLabel: String? = null,
    /** A tap on the filter's name under the logo (touch): the next filter. */
    onFilterTap: () -> Unit = {},
    /** Settings > Top bar > Source logos: always, only while the name shows, or never (the name still shows). */
    logos: SourceLogos = SourceLogos.ALWAYS,
) {
    val scale = Lumen.scale
    val motion = Lumen.motion
    val colors = Lumen.colors
    val count = tabs.size
    val selectedIndex = tabs.indexOf(selected).coerceAtLeast(0)
    // it always wraps, so the selected logo stays in the middle with the others spread evenly to both sides
    val wraps = count >= 3
    val position = remember(tabs) { Animatable(selectedIndex.toFloat()) }
    val glide = remember(motion) { motion.glideSpec() }
    LaunchedEffect(position, selectedIndex) {
        val current = position.targetValue.roundToInt()
        val target = if (wraps) current + shortestStep(current, selectedIndex, count) else selectedIndex
        if (position.targetValue != target.toFloat()) position.animateTo(target.toFloat(), glide)
    }

    val barFocused by remember(focus) { derivedStateOf { focus.focusedKey?.startsWith("tab:") == true } }
    val focusProgress = animateFloatAsState(if (barFocused) 1f else 0f, motion.focusSpec(), label = "carouselFocus")
    val flash = remember { Animatable(0f) }
    // the caption flashes when the source or the filter changes, then fades (Selene: it never stays up)
    val caption = sourceCaption(selected, filterLabel)
    val shownCaption = remember { arrayOf(caption) }
    LaunchedEffect(caption) {
        if (shownCaption[0] == caption) return@LaunchedEffect
        shownCaption[0] = caption
        flash.animateTo(1f, motion.fade(motion.fast))
        delay(CAPTION_HOLD_MILLIS)
        flash.animateTo(0f, motion.fade(CAPTION_FADE_OUT_MILLIS))
    }

    val pitchPx = scale.px(PITCH_SU)
    val edgeMask = remember {
        Brush.horizontalGradient(
            *easedStops(Color.Transparent, Color.Black, count = 8, end = EDGE_FADE),
            *easedStops(Color.Black, Color.Transparent, count = 8, start = 1f - EDGE_FADE),
        )
    }
    Box(
        Modifier
            .width((PITCH_SU * VIEWPORT_SLOTS).su)
            .height(LumenSpacing.TOP_BAR_HEIGHT.su),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    alpha = sourceLogosAlpha(logos, nameShown = maxOf(flash.value, focusProgress.value))
                }
                .testTag(SOURCE_LOGOS_TAG)
                .drawWithContent {
                    drawContent()
                    drawRect(edgeMask, blendMode = BlendMode.DstIn)
                },
            contentAlignment = Alignment.Center,
        ) {
            tabs.forEachIndexed { index, tab ->
                key(tab.name) {
                    Box(
                        Modifier
                            .padding(bottom = LOGO_LIFT_SU.su)
                            .graphicsLayer {
                                val offset = carouselOffset(index, position.value, count, wraps)
                                val distance = abs(offset).coerceAtMost(1f)
                                val seam = if (wraps) ((count / 2f - abs(offset)) / 0.5f).coerceIn(0f, 1f) else 1f
                                translationX = offset * pitchPx
                                alpha = (1f - (1f - DIMMED_ALPHA) * distance) * seam
                            }
                            .size(LOGO_SU.su)
                            .semantics {
                                contentDescription = tab.label
                                this.selected = tab == selected
                            }
                            .lumenFocusable(focus, HomeKeys.tab(tab), onActivate = { onPick(tab) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (tab) {
                            is SourceTab -> SourceLogoGlyph(tab, logoPackage(tab), colors.ink)
                            is PlatformTab -> PlatformGlyph(tab.platform, colors.ink)
                        }
                    }
                }
            }
        }
        // The source, and a filter other than All ("All · Favourites"), named under the logo for a moment.
        LText(
            caption,
            Lumen.typography.captionStrong.copy(fontWeight = FontWeight.SemiBold, letterSpacing = CAPTION_TRACKING.em),
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LumenSpacing.S4.su)
                .graphicsLayer { alpha = maxOf(flash.value, focusProgress.value) }
                .then(if (filterLabel != null) Modifier.testTag(FILTER_LABEL_TAG).pointerInput(Unit) { detectTapGestures { onFilterTap() } } else Modifier),
            color = colors.ink70,
        )
    }
}

internal const val FILTER_LABEL_TAG = "home:filterLabel"
internal const val SOURCE_LOGOS_TAG = "home:sourceLogos"

/** The logos' strength for the Source logos setting, given how much the source's name shows now (0 to 1). */
internal fun sourceLogosAlpha(logos: SourceLogos, nameShown: Float): Float = when (logos) {
    SourceLogos.ALWAYS -> 1f
    SourceLogos.WITH_NAME -> nameShown
    SourceLogos.HIDDEN -> 0f
}

/** Letter spacing of the all-caps caption. */
private const val CAPTION_TRACKING = 0.12f

/** The caption under the selected logo, in capitals: the source's name, and the filter while one other than All is on. */
internal fun sourceCaption(selected: HomeTab, filterLabel: String?): String =
    (if (filterLabel != null) "${selected.label} · $filterLabel" else selected.label).uppercase()

/**
 * A tab's logo: the app's own silhouette for GameNative, DroidDeck and Moonlight when it has one, Lumen's glyph for All,
 * Android and Emulators (and for an app without a usable logo). Every logo is drawn the same way, as a white mask tinted
 * [color], and sized by [balancedBox] so they all look even.
 */
@Composable
internal fun SourceLogoGlyph(tab: SourceTab, packageName: String?, color: Color, logoSu: Float = LOGO_SU) {
    val ratio = logoSu / LOGO_SU
    val glyph = sourceGlyph(tab)
    val app = if (packageName != null && tab.source != null && tab != SourceTab.EMULATION && tab != SourceTab.ANDROID) {
        rememberSourceLogo(packageName).value
    } else {
        SourceLogo.Unavailable
    }
    val logo = if (app != SourceLogo.Unavailable) app else rememberDrawnLogo("glyph:${tab.name}", glyph(Color.White))
    when (logo) {
        is SourceLogo.Glyph -> {
            val box = balancedBox(logo.bitmap.width.toFloat() / logo.bitmap.height, logo.coverage)
            Image(
                bitmap = logo.bitmap,
                contentDescription = null,
                modifier = Modifier.size(width = (box.first * ratio).su, height = (box.second * ratio).su),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(color, BlendMode.SrcIn),
            )
        }
        SourceLogo.Loading -> Spacer(Modifier.size(logoSu.su))
        // the glyph couldn't be measured (no bitmap to draw it in): draw it straight, unbalanced
        SourceLogo.Unavailable -> GlyphIcon(logoSu * UNMEASURED_GLYPH, draw = glyph(color))
    }
}

private const val UNMEASURED_GLYPH = 0.8f

/** Lumen's own glyph for [tab], drawn in a given colour at whatever size it is given. */
@Composable
private fun sourceGlyph(tab: SourceTab): (Color) -> (DrawScope.() -> Unit) {
    val emulation = if (tab == SourceTab.EMULATION) painterResource(dev.odinportal.lumen.home.ui.LumenIcon.EMULATION.res) else null
    return { ink ->
        when (tab) {
            SourceTab.ALL -> { { drawGrid(ink) } }
            SourceTab.ANDROID -> { { drawAndroidHead(ink) } }
            SourceTab.EMULATION -> { { with(emulation!!) { draw(size, colorFilter = ColorFilter.tint(ink)) } } }
            SourceTab.GAMENATIVE -> { { drawGamepad(ink) } }
            SourceTab.DROIDDECK -> { { drawHandheld(ink) } }
            SourceTab.MOONLIGHT -> { { drawCrescent(ink) } }
        }
    }
}

/**
 * [tab]'s glyph drawn straight at [sizeSu] (vector paths, sharp at any size), for logos too large for [SourceLogoGlyph]'s
 * bitmaps (made at launcher-icon size, they blur blown up: Art Book's panels, user 2026-12-07).
 */
@Composable
internal fun SourceVectorGlyph(tab: SourceTab, color: Color, sizeSu: Float, modifier: Modifier = Modifier) {
    GlyphIcon(sizeSu, modifier, draw = sourceGlyph(tab)(color))
}

/**
 * A platform the player made, in place of a logo: its console icon ([platformShape]: the one picked, else one its name
 * suggests), drawn like the sources' logos; the caption names it.
 */
@Composable
internal fun PlatformGlyph(platform: dev.odinportal.lumen.home.shell.GameCollection, color: Color, logoSu: Float = LOGO_SU) {
    if (platform.icon == null && platform.name.equals(PC_PLATFORM, ignoreCase = true)) {
        StoreMark("Steam", color, Modifier.size((logoSu * PLATFORM_GLYPH).su))
    } else {
        val shape = dev.odinportal.lumen.home.ui.platformShape(platform.name, platform.icon)
        GlyphIcon(logoSu * PLATFORM_GLYPH) { drawSystem(shape, color) }
    }
}

/** A console silhouette fills its square more than a logo does: drawn a little smaller to look as big. */
private const val PLATFORM_GLYPH = 0.82f

/** The game's source as its logo, for the stat rows (Spotlight's Source, Details' and Collection's Platform). */
@Composable
internal fun SourceStatLogo(source: GameSource, packageName: String?) {
    val tab = SourceTab.entries.first { it.source == source }
    SourceLogoGlyph(tab, packageName, Lumen.colors.ink, STAT_LOGO_SU)
}

/**
 * A stat naming the game's source, shown as the source's logo. A ROM shows its [system] instead (an icon and its short
 * name, the full name spoken); a system Lumen doesn't know keeps the Emulators glyph.
 */
internal fun sourceStat(caption: String, source: GameSource, packageName: String?, system: String? = null, gameId: String? = null): Stat {
    // a game the player put in a platform of their own shows that platform
    gameId?.let { CustomPlatformNames.byGame[it] }?.let { platform ->
        val badge = dev.odinportal.lumen.home.ui.SystemBadge("platform", platform.name, platform.name, dev.odinportal.lumen.home.ui.platformShape(platform.name, platform.icon))
        return Stat(caption, platform.name, logo = { SystemStatLogo(badge) })
    }
    val badge = if (source == GameSource.EMULATION) systemBadge(system) else null
    return if (badge != null) {
        Stat(caption, badge.fullName, logo = { SystemStatLogo(badge) })
    } else {
        Stat(caption, source.label(), logo = { SourceStatLogo(source, packageName) })
    }
}

/** The stat's logo stands as tall as the stat's value line. */
private const val STAT_LOGO_SU = 30f
