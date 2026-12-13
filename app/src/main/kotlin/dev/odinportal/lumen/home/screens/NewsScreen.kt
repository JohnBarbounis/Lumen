package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.ui.EasedScrim
import dev.odinportal.lumen.home.ui.easedScrim
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.news.NewsArticle
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LumenTabs
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LoadingCard
import dev.odinportal.lumen.home.ui.SeleneTile
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val NEWS_TILE_W = 420f
private const val NEWS_TILE_H = 236f
private const val NEWS_GAP = 22f

/** The page's rows (in 1080 units): the row under the headline, the source tabs, then a lane per source below. */
private const val ROW_TOP = 570f
private const val TABS_TOP = 872f
private const val LANES_TOP = 500f
private const val LANE_TITLE = 40f
private const val FIRST_LANE_ROW = 1000f
private const val LANE_PITCH = NEWS_TILE_H + 26f + LANE_TITLE + 30f
private const val LANE_ARTICLES = 20

private fun laneRowTop(lane: Int): Float = if (lane == 0) ROW_TOP else FIRST_LANE_ROW + (lane - 1) * LANE_PITCH

/** A row of articles: the filtered row on top ([source] null), then one per source. */
private class NewsLane(val source: String?, val articles: List<NewsArticle>)

/** Selene's age of an article: "Just now", "5 h ago", "2 days ago". */
fun newsAge(publishedAt: Long, now: Long = System.currentTimeMillis()): String {
    if (publishedAt <= 0) return "—"
    val minutes = (now - publishedAt) / 60_000
    return when {
        minutes < 60 -> "Just now"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "1 day ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** Selene's News page date (`NewsPage.When`): "just now", "5 h ago", "1 day ago", "3 days ago", then "Mar 4"; null when unknown. */
fun newsPageWhen(publishedAt: Long, now: Long = System.currentTimeMillis()): String? {
    if (publishedAt <= 0) return null
    val minutes = (now - publishedAt) / 60_000
    return when {
        minutes < 60 -> "just now"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 7 * 24 * 60 -> "${minutes / (24 * 60)}" + if (minutes < 48 * 60) " day ago" else " days ago"
        else -> java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(java.util.Date(publishedAt))
    }
}

/** The sources as tabs (All, then those with the most articles, five at most). */
fun newsSources(articles: List<NewsArticle>): List<String> =
    articles.groupBy { it.source }.entries.sortedByDescending { it.value.size }.map { it.key }.take(5)

/**
 * Selene's NewsPage: the news in the style of the Store. The picked article's picture big at the top right, its source,
 * headline and the start of its text on the left, a row of picture tiles that glides (Left / Right). L1 / R1 pick a
 * source, A reads it in the browser, Y the feeds, X reads them again.
 */
@Composable
fun NewsScreen(controller: ShellController, entry: BackStackEntry) {
    val news = controller.deps.news ?: return
    val state by news.state.collectAsStateWithLifecycle()
    LaunchedEffect(news) { news.refresh() }
    // kept for Back from Manage feeds
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var flash by remember { mutableIntStateOf(0) }
    val sources = remember(state.articles) { newsSources(state.articles) }
    val articles = remember(state.articles, filter) { state.articles.filter { filter == null || it.source == filter }.take(40) }
    // below the row (Down): a lane for each source, as many as there are sources
    var lane by rememberSaveable { mutableIntStateOf(0) }
    val laneIndex = remember { mutableStateMapOf<String, Int>() }
    val lanes = remember(articles, state.articles, sources) {
        listOf(NewsLane(null, articles)) + sources.map { source -> NewsLane(source, state.articles.filter { it.source == source }.take(LANE_ARTICLES)) }
    }
    val laneNow = lane.coerceIn(0, lanes.lastIndex)
    // kept within the lane: a refresh can leave a source with fewer articles than the one that was focused
    fun indexOf(at: Int): Int = (if (at == 0) index else laneIndex[lanes[at].source] ?: 0).coerceIn(0, (lanes[at].articles.size - 1).coerceAtLeast(0))
    val current = lanes[laneNow].articles
    val focused = current.getOrNull(indexOf(laneNow))

    fun switchSource(to: String?) {
        filter = to
        index = 0
        lane = 0
        flash++
        controller.sounds.play(UiSound.MOVE)
    }

    // touch: a tap focuses an article (the next tap is A), a drag steps along a row or between the rows
    val dispatch = LocalInputDispatch.current
    fun focusAt(at: Int, i: Int) {
        if (at !in lanes.indices || i !in lanes[at].articles.indices) return
        lane = at
        if (at == 0) index = i else laneIndex[lanes[at].source!!] = i
    }
    fun rowStep(at: Int, step: Int) {
        if (at != laneNow) focusAt(at, indexOf(at)) else dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT)
    }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                val next = indexOf(laneNow) + if (action == InputAction.RIGHT) 1 else -1
                if (next in current.indices) {
                    if (laneNow == 0) index = next else laneIndex[lanes[laneNow].source!!] = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.UP, InputAction.DOWN -> {
                val next = laneNow + if (action == InputAction.DOWN) 1 else -1
                if (next in lanes.indices && lanes[next].articles.isNotEmpty()) {
                    lane = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.PREV_TAB, InputAction.NEXT_TAB -> if (sources.isNotEmpty()) {
                val names = listOf<String?>(null) + sources
                val now = names.indexOf(filter).coerceAtLeast(0)
                switchSource(names[Math.floorMod(now + if (action == InputAction.NEXT_TAB) 1 else -1, names.size)])
            }
            InputAction.CONFIRM -> focused?.let {
                controller.sounds.play(UiSound.CONFIRM)
                controller.deps.systemActions.openUrl(it.url)
            }
            InputAction.ALT -> {
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.NewsFeeds)
            }
            InputAction.INFO -> {
                controller.sounds.play(UiSound.MOVE)
                news.refresh(force = true)
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.ALT, "Manage feeds"), Hint(InputAction.INFO, "Refresh")),
            right = if (focused != null) listOf(Hint(InputAction.CONFIRM, "Read")) else emptyList(),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrim)) {
        NewsHero(focused, k)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to colors.scrimAt(0.85f), 0.45f to colors.scrimAt(0.35f), 0.7f to colors.scrimAt(0f)),
            ),
        )
        if (focused != null) {
            // Selene's Ui.Rise(info, 0, 8, 220): the words rise 8 and fade in on each move
            val appear = remember { Animatable(1f) }
            LaunchedEffect(focused) {
                appear.snapTo(0f)
                appear.animateTo(1f, tween(220, easing = LumenEasing.CubicOut))
            }
            Column(
                Modifier.padding(start = (96f * k).su, top = (130f * k).su).widthIn(max = (860f * k).su).graphicsLayer {
                    alpha = appear.value
                    translationY = (1f - appear.value) * 8f * k * scale.pxPerSu
                },
            ) {
                LText(
                    focused.source.uppercase() + (newsPageWhen(focused.publishedAt)?.let { "  ·  $it" } ?: ""),
                    type.microCaps.copy(fontSize = scale.sp(15f * k), fontWeight = FontWeight.SemiBold),
                    color = colors.accentInk,
                )
                LText(focused.title, type.displayLarge.copy(fontSize = scale.sp(50f * k), fontWeight = FontWeight.SemiBold), Modifier.padding(top = (6f * k).su), maxLines = 3)
                if (focused.summary.isNotEmpty()) {
                    LText(
                        focused.summary,
                        type.body.copy(fontSize = scale.sp(20f * k), lineHeight = scale.sp(28f * k)),
                        Modifier.padding(top = (14f * k).su),
                        maxLines = 4,
                        color = colors.ink82,
                    )
                }
            }
        }
        if (articles.isNotEmpty()) {
            val glide by animateFloatAsState(laneRowTop(laneNow) - ROW_TOP, tween(260, easing = LumenEasing.CubicOut), label = "newsLanes")
            val pxPerSu = scale.pxPerSu
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = (LANES_TOP * k).su)
                    .swipeSteps(horizontal = false, stepPx = scale.px(LANE_SWIPE_SU * k)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
                    .clipToBounds()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fade = scale.px(30f * k) / size.height
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, fade to Color.Black), blendMode = BlendMode.DstIn)
                    },
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = -glide * k * pxPerSu }) {
                    key(filter) { NewsRow(articles, indexOf(0), laneNow == 0, k, Modifier.offset(y = ((ROW_TOP - LANES_TOP) * k).su), onTap = { focusAt(0, it) }, onStep = { rowStep(0, it) }) }
                    if (laneNow == 0) {
                        LText(
                            "${index + 1} / ${articles.size}",
                            type.label.copy(fontSize = scale.sp(16f * k)),
                            Modifier.align(Alignment.TopEnd).padding(top = ((ROW_TOP - 50f - LANES_TOP) * k).su, end = (96f * k).su),
                            color = colors.inkAt(0.55f),
                        )
                    }
                    NewsSourceTabs(sources, filter, flash, k, Modifier.offset(y = ((TABS_TOP - LANES_TOP) * k).su).padding(start = (96f * k).su)) { name -> if (name != filter) switchSource(name) }
                    for (at in maxOf(1, laneNow - 1)..minOf(lanes.lastIndex, laneNow + 2)) {
                        val lane = lanes[at]
                        val rowTop = laneRowTop(at)
                        LText(
                            lane.source.orEmpty(),
                            type.bodyStrong.copy(fontSize = scale.sp(22f * k)),
                            Modifier.offset(y = ((rowTop - LANE_TITLE - LANES_TOP) * k).su).padding(start = (98f * k).su),
                        )
                        if (at == laneNow) {
                            LText(
                                "${indexOf(at) + 1} / ${lane.articles.size}",
                                type.label.copy(fontSize = scale.sp(16f * k)),
                                Modifier.align(Alignment.TopEnd).padding(top = ((rowTop - LANE_TITLE - LANES_TOP) * k).su, end = (96f * k).su),
                                color = colors.inkAt(0.55f),
                            )
                        }
                        key(lane.source) { NewsRow(lane.articles, indexOf(at), at == laneNow, k, Modifier.offset(y = ((rowTop - LANES_TOP) * k).su), onTap = { focusAt(at, it) }, onStep = { rowStep(at, it) }) }
                    }
                }
            }
        } else if (state.busy || state.fetchedAt == 0L) {
            LoadingCard("Loading the news…", Modifier.align(Alignment.Center))
        } else {
            LText(
                if (state.feeds.isEmpty()) "Nothing is followed yet. Y adds feeds." else "No articles came back. Y checks your feeds.",
                type.body.copy(fontSize = scale.sp(20f * k)),
                Modifier.padding(start = (96f * k).su, top = (560f * k).su),
                color = colors.ink70,
            )
        }
        // the shade under the hints, as on Spotlight: bright article art must not show through them (QA 2026-12-05)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height((LumenSpacing.HINT_BAR_HEIGHT + NEWS_FOOT_RISE).su)
                .testTag(NEWS_FOOT_SHADE_TAG)
                .easedScrim(EasedScrim(colors.scrim, topAlpha = 0f, bottomAlpha = 0xF7 / 255f)),
        )
    }
}

internal const val NEWS_FOOT_SHADE_TAG = "news:foot"
private const val NEWS_FOOT_RISE = 120f

@Composable
internal fun NewsHero(article: NewsArticle?, k: Float) {
    val scale = Lumen.scale
    val image by produceState<String?>(null, article) {
        delay(160)
        value = article?.image
    }
    val mask = dev.odinportal.lumen.home.ui.rememberSoftEdgeMask()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .size((1500f * k).su, (844f * k).su)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    val imageMask = mask ?: return@drawWithContent
                    drawContent()
                    drawImage(imageMask, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), blendMode = BlendMode.DstIn)
                },
        ) {
            Crossfade(image, animationSpec = tween(300, easing = LumenEasing.CubicOut), label = "newsHero") { url ->
                if (url != null) ArtImage(url, Modifier.fillMaxSize(), decodeWidth = scale.px(1500f * k).roundToInt(), decodeHeight = scale.px(844f * k).roundToInt())
            }
        }
    }
}

@Composable
private fun NewsRow(articles: List<NewsArticle>, index: Int, focused: Boolean, k: Float, modifier: Modifier = Modifier, onTap: (Int) -> Unit = {}, onStep: (Int) -> Unit = {}) {
    val scale = Lumen.scale
    val type = Lumen.typography
    val pxPerSu = scale.pxPerSu
    val pitch = NEWS_TILE_W + NEWS_GAP
    val target = -index * pitch
    val shift = remember { Animatable(target) }
    LaunchedEffect(target) { shift.animateTo(target, tween(260, easing = LumenEasing.CubicOut)) }
    Box(modifier.padding(start = (96f * k).su).fillMaxWidth().height(((NEWS_TILE_H + 26f) * k).su).swipeSteps(horizontal = true, stepPx = scale.px(pitch * k), onStep = onStep)) {
        for (i in maxOf(0, index - 2) until minOf(articles.size, index + 6)) {
            val article = articles[i]
            key(article.url) {
                Box(Modifier.offset(x = (i * pitch * k).su).graphicsLayer { translationX = shift.value * k * pxPerSu }.tapToFocus(focused && i == index, onFocus = { onTap(i) })) {
                    val rise: @Composable () -> Unit = {
                        SeleneTile(NEWS_TILE_W * k, NEWS_TILE_H * k, 14f * k, focused && i == index, gapSu = 5f * k, strokeSu = 3f * k, focusScale = 1.04f) {
                            article.image?.let { ArtImage(it, Modifier.fillMaxSize(), decodePx(scale, NEWS_TILE_W * k, 1.04f), decodePx(scale, NEWS_TILE_H * k, 1.04f)) }
                            Box(
                                Modifier.align(Alignment.BottomStart).padding((10f * k).su)
                                    .background(Color(0xB4000000), Lumen.shapes.chip)
                                    .padding(start = (10f * k).su, end = (12f * k).su, top = (4f * k).su, bottom = (5f * k).su),
                            ) {
                                LText(article.title, type.bodyStrong.copy(fontSize = scale.sp(16f * k)), Modifier.widthIn(max = ((NEWS_TILE_W - 64f) * k).su), color = Color.White)
                            }
                        }
                    }
                    if (i < 7) Rising(delayMillis = 60 + i * 45, fromSu = 12f * k, millis = 260) { rise() } else rise()
                }
            }
        }
    }
}

@Composable
private fun NewsSourceTabs(sources: List<String>, filter: String?, flash: Int, k: Float, modifier: Modifier, onTap: (String?) -> Unit) {
    val names = listOf<String?>(null) + sources
    LumenTabs(names.map { it ?: "All" }, names.indexOf(filter).coerceAtLeast(0), modifier, flash = flash, style = Lumen.typography.label.copy(fontSize = Lumen.scale.sp(19f * k)), onTap = { onTap(names[it]) })
}

/** A drag this long down the lanes steps one row. */
private const val LANE_SWIPE_SU = 260f
