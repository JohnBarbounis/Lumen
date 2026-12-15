package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.core.metadata.ArtChoice
import dev.odinportal.lumen.core.metadata.ArtKind
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.lumenFocusable
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SeleneLoadingMark
import dev.odinportal.lumen.home.ui.glideHost
import dev.odinportal.lumen.home.ui.glideTarget
import dev.odinportal.lumen.home.ui.rememberGlideHighlight
import kotlinx.coroutines.launch

private sealed interface ArtChoicesLoad {
    data object Loading : ArtChoicesLoad
    data class Loaded(val choices: List<ArtChoice>) : ArtChoicesLoad
    data object Failed : ArtChoicesLoad
}

/**
 * Game options > Artwork > Choose: SteamGridDB's pictures of [kind] for a game in a grid, best first. The D-pad moves, A
 * keeps the focused one as the game's [kind] (as Next art does) and goes back, B goes back.
 */
@Composable
fun ArtworkPickerScreen(controller: ShellController, entry: BackStackEntry, gameId: String, kind: ArtKind, discordOnly: Boolean = false) {
    val game = controller.deps.library.game(gameId)
    var load by remember(gameId, kind) { mutableStateOf<ArtChoicesLoad>(ArtChoicesLoad.Loading) }
    LaunchedEffect(gameId, kind) {
        load = try {
            ArtChoicesLoad.Loaded(controller.deps.metadata.providerArtChoices(gameId, kind))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            dev.odinportal.lumen.core.diagnostics.LumenLog.w("ArtworkPicker", "SteamGridDB couldn't be read", e.message)
            ArtChoicesLoad.Failed
        }
    }
    val choices = (load as? ArtChoicesLoad.Loaded)?.choices.orEmpty()
    val focus = rememberScreenFocus(entry)
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val columns = artPickerColumns(kind)
    val keys = choices.map(::artChoiceKey)
    val gapPx = Lumen.scale.px(GRID_GAP_SU).toInt()

    fun pick(choice: ArtChoice) {
        if (game == null) return
        controller.sounds.play(UiSound.CONFIRM)
        if (discordOnly) {
            val current = controller.deps.metadata.gameOverrides.value[gameId] ?: dev.odinportal.lumen.core.metadata.GameMetadataOverrides()
            controller.deps.scope.launch {
                controller.deps.metadata.setGameOverrides(gameId, current.copy(discordArtworkUrl = choice.url))
                controller.showNotice(game.title, "Discord image set", dev.odinportal.lumen.home.shell.NoticeKind.DONE)
                controller.back()
            }
        } else {
            controller.useProviderArt(game, kind, choice)
            controller.back()
        }
    }

    InitialFocus(focus, choices.size) { keys.take(1) }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN, InputAction.LEFT, InputAction.RIGHT -> {
                val current = keys.indexOf(focus.focusedKey)
                if (current < 0) {
                    focus.ensureFocus(keys.take(1))
                    return@ScreenInput true
                }
                val next = gridMove(current, action, keys.size, columns) ?: return@ScreenInput true
                scope.launch {
                    // a row not laid out yet can't take the focus: a row's step brings it in first
                    val shown = grid.layoutInfo.visibleItemsInfo
                    if (shown.none { it.index == next }) {
                        val step = (shown.firstOrNull()?.size?.height ?: 0) + gapPx
                        grid.animateScrollBy(if (next > current) step.toFloat() else -step.toFloat())
                    }
                    focus.focus(keys[next])
                }
                true
            }
            InputAction.CONFIRM -> focus.activateFocused()
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = if (choices.isEmpty()) emptyList() else listOf(Hint(InputAction.CONFIRM, "Select")),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val gridWidthSu = scale.viewWidthSu - 2 * SIDE_SU - 2 * OUTLINE_ROOM_SU
    val tileWidthSu = (gridWidthSu - (columns - 1) * GRID_GAP_SU) / columns
    val aspect = kind.derivative.width.toFloat() / kind.derivative.height
    val decodeWidth = scale.px(tileWidthSu).toInt()
    val decodeHeight = (decodeWidth / aspect).toInt()
    Column(Modifier.fillMaxSize().padding(start = SIDE_SU.su, end = SIDE_SU.su, top = TOP_SU.su)) {
        LText(
            listOfNotNull(game?.title, OptionLevel.ARTWORK.title).joinToString("  ›  ").uppercase(),
            type.captionStrong,
            Modifier.padding(start = 2.su, bottom = 4.su),
            color = colors.inkAt(0.5f),
            maxLines = 1,
        )
        LText(if (discordOnly) "Discord image" else kind.label, type.screenTitle, Modifier.padding(bottom = 24.su), maxLines = 1)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (val state = load) {
                ArtChoicesLoad.Loading -> SeleneLoadingMark(colors.ink, Modifier.align(Alignment.Center).size(96.su))
                ArtChoicesLoad.Failed -> LText("Can't reach SteamGridDB.", type.headlineQuiet, Modifier.align(Alignment.Center))
                is ArtChoicesLoad.Loaded -> if (state.choices.isEmpty()) {
                    LText("SteamGridDB has none for this game.", type.headlineQuiet, Modifier.align(Alignment.Center))
                } else {
                    val glide = rememberGlideHighlight()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = grid,
                        modifier = Modifier.fillMaxSize().glideHost(glide, fill = false, clipToBounds = true).testTag(ART_PICKER_GRID_TAG),
                        // room round the tiles for the outline
                        contentPadding = PaddingValues(start = OUTLINE_ROOM_SU.su, top = OUTLINE_ROOM_SU.su, end = OUTLINE_ROOM_SU.su, bottom = LumenSpacing.HINT_BAR_FULL.su),
                        horizontalArrangement = Arrangement.spacedBy(GRID_GAP_SU.su),
                        verticalArrangement = Arrangement.spacedBy(GRID_GAP_SU.su),
                    ) {
                        itemsIndexed(state.choices, key = { _, choice -> artChoiceKey(choice) }) { _, choice ->
                            val key = artChoiceKey(choice)
                            var focused by remember { mutableStateOf(false) }
                            Box(
                                Modifier
                                    .aspectRatio(aspect)
                                    .glideTarget(glide, key, focused)
                                    .lumenFocusable(focus, key, onActivate = { pick(choice) }, onFocusChanged = { focused = it })
                                    .clip(Lumen.shapes.tileClip)
                                    .background(colors.glass86),
                            ) {
                                ArtImage(
                                    choice.thumbUrl,
                                    Modifier.fillMaxSize().padding(if (kind == ArtKind.LOGO) 12.su else 0.su),
                                    decodeWidth = decodeWidth,
                                    decodeHeight = decodeHeight,
                                    contentScale = if (kind == ArtKind.LOGO) ContentScale.Fit else ContentScale.Crop,
                                    fallback = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Covers and tiles six to a row, the wide backgrounds and logos three. */
internal fun artPickerColumns(kind: ArtKind): Int = when (kind) {
    ArtKind.COVER, ArtKind.TILE -> 6
    ArtKind.WIDE_GRID, ArtKind.BACKGROUND, ArtKind.LOGO -> 3
}

internal fun artChoiceKey(choice: ArtChoice): String = "artchoice:${choice.index}"

internal const val ART_PICKER_GRID_TAG = "artpicker:grid"

private const val SIDE_SU = 80f
private const val TOP_SU = 60f
private const val GRID_GAP_SU = 16f
private const val OUTLINE_ROOM_SU = 6f
