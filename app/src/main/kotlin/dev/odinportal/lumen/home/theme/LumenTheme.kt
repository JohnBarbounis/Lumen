package dev.odinportal.lumen.home.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.odinportal.lumen.core.settings.UiSettings

private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

object Lumen {
    val colors: LumenColors @Composable get() = LocalLumenColors.current
    val brushes: LumenBrushes @Composable get() = LocalLumenBrushes.current
    val typography: LumenTypography @Composable get() = LocalLumenTypography.current
    val shapes: LumenShapes @Composable get() = LocalLumenShapes.current
    val strokes: LumenStrokes @Composable get() = LocalLumenStrokes.current
    val motion: LumenMotion @Composable get() = LocalLumenMotion.current
    val scale: LumenScale @Composable get() = LocalLumenScale.current
}

@Composable
fun LumenTheme(
    settings: UiSettings,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    colors: LumenColors = LumenColors.Vantablack,
    content: @Composable () -> Unit,
) {
    val themed = if (settings.highContrast) remember(colors) { colors.withHighContrast() } else colors
    LumenThemeWith(settings, reducedMotion, modifier, themed, content)
}

@Composable
private fun LumenThemeWith(
    settings: UiSettings,
    reducedMotion: Boolean,
    modifier: Modifier,
    colors: LumenColors,
    content: @Composable () -> Unit,
) {
    val platformDensity = LocalDensity.current
    val density = remember(platformDensity) {
        if (platformDensity.fontScale < 1f) Density(platformDensity.density, fontScale = 1f) else platformDensity
    }
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    // the whole window, system bars included: Lumen is edge to edge and hides the bars, but for its first frames they
    // still show and screenHeightDp / the constraints are shorter; sizing from them made everything jump when the bars
    // went (user, 2026-12-05: the start-up animation)
    val fullWindowPx = remember(configuration) { fullWindowSizePx(context) }
    val panelHeightInches = LocalPanelHeightInches.current
        ?: LumenScale.physicalHeightInches(
            fullWindowPx?.takeIf { (it.first / (configuration.densityDpi / 160f)).toInt() == configuration.screenWidthDp }
                ?.let { (it.second / (configuration.densityDpi / 160f)).toInt() } ?: configuration.screenHeightDp,
            configuration.densityDpi,
            metrics.xdpi,
            metrics.ydpi,
        )
    val uiScale = LumenScale.uiScaleFor(settings.uiSize.scale, panelHeightInches)
    BoxWithConstraints(modifier.fillMaxSize()) {
        // the bars' share at most: a smaller window (split screen, a test's frame) keeps its own size
        // only the bars' height is ignored, and only when the window is otherwise the full one (same width)
        val fullWindow = fullWindowPx?.takeIf { it.first == constraints.maxWidth }
        val widthPx = constraints.maxWidth
        val heightPx = steadySize(constraints.maxHeight, fullWindow?.second)
        val scale = remember(widthPx, heightPx, density.density, uiScale, settings.textSize) {
            LumenScale.from(widthPx, heightPx, density.density, uiScale, settings.textSize.multiplier)
        }
        val brushes = remember(colors, settings.oledBlack) { LumenBrushes(colors, settings.oledBlack) }
        val typography = remember(scale, colors) { LumenTypography(scale, colors) }
        val shapes = remember(scale) { LumenShapes(scale) }
        val strokes = remember(scale, colors.highContrast) { LumenStrokes(scale, colors.highContrast) }
        val refreshHz = LocalDisplayRefreshHz.current
        val motion = remember(reducedMotion, refreshHz) { LumenMotion(reducedMotion, refreshHz) }
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalIndication provides NoIndication,
            LocalLumenScale provides scale,
            LocalLumenColors provides colors,
            LocalLumenBrushes provides brushes,
            LocalLumenTypography provides typography,
            LocalLumenShapes provides shapes,
            LocalLumenStrokes provides strokes,
            LocalLumenMotion provides motion,
            content = content,
        )
    }
}

/**
 * [content] drawn with every su [factor] times its size (geometry, type, shapes and strokes alike), for a part of a
 * screen that must shrink as a whole to keep its place: the Collection's cover row on a short canvas (a large UI size,
 * a small panel), so the game's name and figures above it keep their room.
 */
@Composable
fun LumenScaled(factor: Float, content: @Composable () -> Unit) {
    if (factor == 1f) return content()
    val outer = Lumen.scale
    val colors = Lumen.colors
    val scale = remember(outer, factor) {
        LumenScale(outer.pxPerSu * factor, outer.density, outer.viewWidthSu / factor, outer.viewHeightSu / factor, outer.textMultiplier)
    }
    val typography = remember(scale, colors) { LumenTypography(scale, colors) }
    val shapes = remember(scale) { LumenShapes(scale) }
    val strokes = remember(scale, colors.highContrast) { LumenStrokes(scale, colors.highContrast) }
    CompositionLocalProvider(
        LocalLumenScale provides scale,
        LocalLumenTypography provides typography,
        LocalLumenShapes provides shapes,
        LocalLumenStrokes provides strokes,
        content = content,
    )
}

/** The window's full size in px (system bars included), or null where the platform can't say. */
internal fun fullWindowSizePx(context: android.content.Context): Pair<Int, Int>? = runCatching {
    val wm = context.getSystemService(android.view.WindowManager::class.java) ?: return null
    val bounds = wm.maximumWindowMetrics.bounds
    if (bounds.width() > 0 && bounds.height() > 0) bounds.width() to bounds.height() else null
}.getOrNull()

/**
 * [laidOutPx] grown to [fullPx] when the difference is only the system bars (at most 12 %): the size Lumen will have once
 * its bars are hidden, so its scale doesn't change when they go. Anything smaller is a real window size and stays.
 */
internal fun steadySize(laidOutPx: Int, fullPx: Int?): Int =
    if (fullPx != null && fullPx > laidOutPx && laidOutPx >= fullPx * 0.88f) fullPx else laidOutPx

