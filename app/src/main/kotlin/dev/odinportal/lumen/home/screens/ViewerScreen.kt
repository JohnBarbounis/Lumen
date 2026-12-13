package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

fun viewerItems(game: GameView): List<String> = game.screenshotsLarge

/** Selene's viewer (`GameMedia.OpenViewer`): opens over 200 ms with the picture growing 0.96 to 1 over 240, closes over 160. */
internal const val VIEWER_OPEN_MILLIS = 200
internal const val VIEWER_CLOSE_MILLIS = 160
private const val VIEWER_GROW_MILLIS = 240
private const val VIEWER_GROW_FROM = 0.96f

/** A flip slides the next picture in 40 su from that side over 220 ms while it brightens from 25 % over 200 (`Flip`). */
private const val FLIP_SLIDE = 40f
private const val FLIP_SLIDE_MILLIS = 220
private const val FLIP_FADE_MILLIS = 200
private const val FLIP_FADE_FROM = 0.25f

/**
 * Selene's large screenshot view: one picture over a 95 % scrim, a bare "n / N" under it. Left/Right step through the
 * game's media and wrap around at the ends; A or B closes.
 */
@Composable
fun ViewerScreen(controller: ShellController, entry: BackStackEntry, gameId: String, startIndex: Int) {
    val deps = controller.deps
    val library by deps.library.games.collectAsStateWithLifecycle()
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    // a hidden game's media too (its Details still opens, from Game options)
    val hidden by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val game = remember(library, hidden, metadata, gameId) {
        (library.firstOrNull { it.id == gameId } ?: hidden.firstOrNull { it.id == gameId })?.let { GameView(it, metadata[gameId]) }
    }
    val items = remember(game) { game?.let(::viewerItems).orEmpty() }
    var index by rememberSaveable { mutableIntStateOf(startIndex) }
    val shownIndex = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val item = items.getOrNull(shownIndex)

    // the side the last flip came from: the picture slides in from there
    var flipDirection by remember { mutableIntStateOf(0) }
    // touch: a tap hides the count and the hints (or brings them back); any button brings them back too
    var chrome by remember { mutableStateOf(true) }
    val dispatch = LocalInputDispatch.current
    ScreenInput(controller, entry) { action, _ ->
        chrome = true
        when (action) {
            InputAction.LEFT, InputAction.RIGHT, InputAction.PREV_TAB, InputAction.NEXT_TAB -> {
                if (items.size > 1) {
                    val step = if (action == InputAction.RIGHT || action == InputAction.NEXT_TAB) 1 else -1
                    index = Math.floorMod(shownIndex + step, items.size)
                    flipDirection = step
                    controller.sounds.play(UiSound.MOVE)
                }
                true
            }
            InputAction.CONFIRM -> {
                controller.back()
                true
            }
            InputAction.UP, InputAction.DOWN -> true
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        if (!chrome) {
            HintSet(left = emptyList(), right = emptyList())
        } else {
            HintSet(
                left = listOf(Hint(InputAction.BACK, "Back")),
                right = if (items.size > 1) listOf(Hint(InputAction.PREV_TAB, "Previous"), Hint(InputAction.NEXT_TAB, "Next")) else emptyList(),
            )
        },
    )

    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    val colors = Lumen.colors
    // the picture grows into place once as the viewer opens; each flip then slides and brightens the new one
    val grow = remember { Animatable(if (reduced) 1f else VIEWER_GROW_FROM) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(VIEWER_GROW_MILLIS, easing = LumenEasing.CubicOut)) }
    val slide = remember { Animatable(0f) }
    val bright = remember { Animatable(1f) }
    LaunchedEffect(shownIndex) {
        if (flipDirection == 0 || reduced) return@LaunchedEffect
        slide.snapTo(flipDirection * scale.px(FLIP_SLIDE))
        bright.snapTo(FLIP_FADE_FROM)
        launch { slide.animateTo(0f, tween(FLIP_SLIDE_MILLIS, easing = LumenEasing.CubicOut)) }
        bright.animateTo(1f, tween(FLIP_FADE_MILLIS, easing = LumenEasing.CubicOut))
    }
    Box(
        Modifier.fillMaxSize().background(colors.scrimAt(0.95f))
            .testTag(VIEWER_TAG)
            // touch: a swipe is the next or previous item (Right / Left), a tap shows or hides the count and hints
            .swipeSteps(horizontal = true, stepPx = scale.px(VIEWER_SWIPE_SU), fling = false) { dispatch(if (it > 0) InputAction.RIGHT else InputAction.LEFT) }
            .pointerInput(Unit) { detectTapGestures { chrome = !chrome } },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 60.su, top = 50.su, end = 60.su, bottom = 90.su)
                .graphicsLayer {
                    scaleX = grow.value
                    scaleY = grow.value
                    translationX = slide.value
                    alpha = bright.value
                },
        ) {
            if (item != null) {
                ArtImage(
                    item,
                    Modifier.fillMaxSize(),
                    decodeWidth = scale.px(scale.viewWidthSu).roundToInt(),
                    decodeHeight = scale.px(scale.viewHeightSu).roundToInt(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
        if (game == null) {
            LText("This game is no longer in your library", Lumen.typography.bodyLarge, Modifier.align(Alignment.Center), color = colors.ink85)
        } else if (items.size > 1 && chrome) {
            LText(
                "${shownIndex + 1} / ${items.size}",
                Lumen.typography.label.copy(fontSize = scale.sp(20f)),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 40.su),
                color = colors.inkAt(0.7f),
            )
        }
    }
}

internal const val VIEWER_TAG = "viewer"
