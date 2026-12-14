package dev.odinportal.lumen.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import coil3.SingletonImageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenFocus
import dev.odinportal.lumen.home.theme.LumenScale
import dev.odinportal.lumen.home.theme.LumenSpacing
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.snapshotFlow

/** A picture to warm: [model] decoded at [width] x [height] px, as the screen that shows it asks for it. */
internal data class ArtWarm(val model: String, val width: Int, val height: Int)

/** Up to [reach] games each side of [selected] (nearest first), never [selected] itself. */
internal fun neighbourIndices(selected: Int, count: Int, reach: Int = ART_PREFETCH_REACH): List<Int> =
    (1..reach).flatMap { d -> listOf(selected + d, selected - d) }.filter { it in 0 until count && it != selected }

/**
 * What Spotlight would draw for [games] when focused: the background (BackgroundStage decodes it at the home's size, here the
 * window's) and the row's tile at its own decode size. Coil's memory cache key is the
 * model alone (no transformations), and a picture decoded at the same size or larger serves the screen's request.
 */
internal fun artToWarm(games: List<GameView>, scale: LumenScale, windowWidth: Int, windowHeight: Int): List<ArtWarm> {
    val tileSize = decodePx(scale, LumenSpacing.SPOTLIGHT_TILE, LumenFocus.tile.scale)
    return games.flatMap { game ->
        listOfNotNull(
            game.heroArt?.takeIf { windowWidth > 0 && windowHeight > 0 }?.let { ArtWarm(it, windowWidth, windowHeight) },
            game.tileArt?.let { ArtWarm(it, tileSize, tileSize) },
        )
    }
}

/**
 * Warms the art of the [ART_PREFETCH_REACH] games either side of the selection once it has rested [ART_PREFETCH_SETTLE_MS]
 * (longer than the first held-key repeat, so a held direction never starts any), so a single step shows its background and
 * picture at once. A move cancels what is still loading. The requests match [ArtImage]'s (same size, inexact, crop), so
 * they land in the memory cache under the keys the screens look up.
 */
@Composable
fun ArtPrefetch(
    games: List<GameView>,
    selectedId: String?,
    enqueue: ((ImageRequest) -> Disposable)? = null,
    /** The game whose background has come in ([BackdropProgress]): the warming waits for the selection's (a while at most). */
    backdropLoaded: () -> String? = { BackdropProgress.loaded },
) {
    val context = LocalContext.current
    val scale = Lumen.scale
    val window = LocalWindowInfo.current.containerSize
    val currentGames by rememberUpdatedState(games)
    LaunchedEffect(selectedId, games.size, scale, window) {
        delay(ART_PREFETCH_SETTLE_MS)
        // the art on screen first: the decoder takes a few pictures at a time, and four neighbours' backgrounds queued
        // ahead of the selection's held it back (user 2026-12-07)
        withTimeoutOrNull(ART_PREFETCH_BACKDROP_WAIT_MS) { snapshotFlow { backdropLoaded() }.first { it == selectedId } }
        val list = currentGames
        val selected = list.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        val wanted = artToWarm(neighbourIndices(selected, list.size).map(list::get), scale, window.width, window.height)
        if (wanted.isEmpty()) return@LaunchedEffect
        val send = enqueue ?: SingletonImageLoader.get(context)::enqueue
        val pending = wanted.distinct().map { art ->
            send(
                ImageRequest.Builder(context)
                    .data(art.model)
                    .size(art.width, art.height)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .build(),
            )
        }
        try {
            awaitCancellation()
        } finally {
            pending.forEach(Disposable::dispose)
        }
    }
}

internal const val ART_PREFETCH_REACH = 2

/** The longest the warming waits for the selection's own background. */
internal const val ART_PREFETCH_BACKDROP_WAIT_MS = 1_500L

/** Just over [dev.odinportal.lumen.home.input.InputRouter]'s first repeat (250 ms): a held direction moves on before it. */
internal const val ART_PREFETCH_SETTLE_MS = 260L
