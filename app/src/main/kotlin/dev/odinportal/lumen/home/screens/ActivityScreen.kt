package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.scale
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.session.PlayActivity
import dev.odinportal.lumen.core.session.SessionFacts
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
import dev.odinportal.lumen.home.ui.SeleneTile
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.label
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private class ActivityRow(val title: String, val about: String?, val games: List<GameView>, val caption: (GameView) -> String, val bar: ((GameView) -> Float)?)

/**
 * Selene's Activity (`ActivityScreen`): the numbers under the title, the focused game at the right (its logo and
 * numbers), then rows of covers: this month so far, most played (with its share), played last, games to pick up again
 * and the ones still waiting. The focused game's art fades in behind. A shows it on Spotlight, X plays it, B goes back.
 * Selene's week chart is left out (user, 2026-12-05).
 */
@Composable
fun ActivityScreen(controller: ShellController, entry: BackStackEntry) {
    val deps = controller.deps
    val library by deps.library.games.collectAsStateWithLifecycle()
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val games = remember(library, metadata) { oneCopyPerGame(library.map { GameView(it, metadata[it.id]) }) }
    val sessionGame = remember(games) { shownGameIdFor(games) }
    val activity by produceState(PlayActivity.EMPTY, controller, sessionGame) { value = deps.activity(sessionGame) }
    val now = System.currentTimeMillis()

    val played = games.filter { it.entry.totalPlayMillis > 0 }
    val totalMillis = played.sumOf { it.entry.totalPlayMillis }
    val most = played.sortedByDescending { it.entry.totalPlayMillis }.take(PER_ROW)
    val rows = remember(games, activity) {
        buildList {
            val month = activity.monthByGame.entries.sortedByDescending { it.value }.mapNotNull { (id, _) -> games.firstOrNull { it.id == id } }.take(PER_ROW)
            if (month.isNotEmpty()) {
                val monthMillis = activity.monthByGame.values.sum()
                val today = LocalDate.now()
                val monthName = today.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                var about = playHours(monthMillis)
                if (activity.lastMonthMillis > 0) {
                    val diff = Math.round(100.0 * (monthMillis - activity.lastMonthMillis) / activity.lastMonthMillis).toInt()
                    val before = today.minusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                    about += "  ·  " + if (diff == 0) "as much as $before" else "${kotlin.math.abs(diff)}% ${if (diff > 0) "more" else "less"} than $before"
                }
                about += "  ·  most in ${month.first().title}"
                add(ActivityRow("$monthName so far", about, month, { playHours(activity.monthByGame[it.id] ?: 0L) }, null))
            }
            val longest = most.firstOrNull()?.entry?.totalPlayMillis ?: 1L
            add(ActivityRow("Most played", null, most, { playHours(it.entry.totalPlayMillis) }, { it.entry.totalPlayMillis.toFloat() / longest }))
            add(
                ActivityRow(
                    "Played last",
                    null,
                    games.filter { it.entry.lastPlayedAtMillis != null }.sortedByDescending { it.entry.lastPlayedAtMillis }.take(PER_ROW),
                    { agoMillis(it.entry.lastPlayedAtMillis) },
                    null,
                ),
            )
            add(
                ActivityRow(
                    "Pick up again",
                    null,
                    games.filter { it.entry.totalPlayMillis >= 3_600_000 && (it.entry.lastPlayedAtMillis ?: now) < now - 45L * 86_400_000 }
                        .sortedByDescending { it.entry.totalPlayMillis }.take(PER_ROW),
                    { agoMillis(it.entry.lastPlayedAtMillis) },
                    null,
                ),
            )
            add(
                ActivityRow(
                    "Still waiting",
                    null,
                    games.filter { it.entry.totalPlayMillis == 0L && it.entry.lastPlayedAtMillis == null }
                        .sortedBy { if (it.entry.installState == InstallState.INSTALLED) 0 else 1 }.take(PER_ROW),
                    {
                        when (it.entry.installState) {
                            InstallState.INSTALLED -> "Installed"
                            InstallState.NOT_INSTALLED -> "Not installed"
                            InstallState.UNKNOWN -> it.entry.source.label()
                        }
                    },
                    null,
                ),
            )
        }.filter { it.games.isNotEmpty() }
    }

    var zone by remember { mutableIntStateOf(0) }
    // each row's first cover on screen: it slides only when the focus reaches an edge, and keeps its place after
    val along = remember { mutableStateMapOf<Int, Int>() }
    var col by remember { mutableIntStateOf(0) }
    val hub by controller.achievementsHub.state.collectAsStateWithLifecycle()
    // The focused game gets its progress when the hub has read it.
    val retroAccount by controller.deps.retro.state.collectAsStateWithLifecycle()
    LaunchedEffect(retroAccount) { controller.achievementsHub.load() }
    val viewScale = Lumen.scale
    val across = run {
        val rowK = viewScale.seleneFit
        ((viewScale.viewWidthSu - SIDE - 40f) / ((TILE_W + 22f) * rowK)).toInt().coerceIn(4, PER_ROW)
    }
    zone = zone.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    val focused = rows.getOrNull(zone)?.games?.getOrNull(col)

    // touch: a tap focuses a cover (the next tap is A on it); a drag along a row or down the page steps the focus
    val dispatch = LocalInputDispatch.current
    fun focusAt(r: Int, i: Int) {
        if (r !in rows.indices || i !in rows[r].games.indices) return
        zone = r
        col = i
        var first = along[r] ?: 0
        if (col - first > across - 2) first = col - (across - 2) else if (col - first < 1) first = col - 1
        along[r] = first.coerceIn(0, (rows[r].games.size - across).coerceAtLeast(0))
    }
    val touch = ActivityTouch(
        onTap = ::focusAt,
        onRowStep = { r, step -> if (r != zone) focusAt(r, along[r] ?: 0) else dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT) },
        onPageStep = { step -> dispatch(if (step > 0) InputAction.DOWN else InputAction.UP) },
    )

    ScreenInput(controller, entry) { action, _ ->
        if (rows.isEmpty()) return@ScreenInput action != InputAction.BACK
        when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                val next = col + if (action == InputAction.RIGHT) 1 else -1
                if (next in rows[zone].games.indices) {
                    col = next
                    var first = along[zone] ?: 0
                    if (col - first > across - 2) first = col - (across - 2) else if (col - first < 1) first = col - 1
                    along[zone] = first.coerceIn(0, (rows[zone].games.size - across).coerceAtLeast(0))
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.UP, InputAction.DOWN -> {
                val next = zone + if (action == InputAction.DOWN) 1 else -1
                if (next in rows.indices) {
                    // the cover in the same place on screen in the next row (no sideways jump while the page glides)
                    val slot = col - (along[zone] ?: 0)
                    zone = next
                    col = ((along[next] ?: 0) + slot).coerceIn(0, rows[next].games.lastIndex)
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> focused?.let {
                controller.sounds.play(UiSound.CONFIRM)
                controller.showGameOnHome(it.id)
            }
            InputAction.INFO -> focused?.takeIf { it.entry.installState != InstallState.NOT_INSTALLED }?.let { controller.launch(it.entry) }
            else -> return@ScreenInput action != InputAction.BACK
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = if (rows.isEmpty()) emptyList() else listOf(Hint(InputAction.INFO, "Play"), Hint(InputAction.CONFIRM, "Show on Spotlight")),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrim)) {
        // The focused game's art behind the words, once the focus has rested on it (Selene's heroLater, 220 ms): dark on
        // the left, along the bottom, and a radial vignette.
        val rested by rememberSettled(focused, HERO_SETTLE_MILLIS) { it?.id }
        ActivityHero(rested)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to colors.scrimAt(0.94f), 0.5f to colors.scrimAt(0.72f), 1f to colors.scrimAt(0.3f)),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to colors.scrimAt(0.88f))))
        Box(Modifier.fillMaxSize().activityVignette(colors.scrim))

        Rising(delayMillis = 40, fromSu = 14f, millis = 320) {
            Column(Modifier.padding(start = SIDE.su, top = (56f * k).su)) {
                LText("Activity", type.title.copy(fontWeight = FontWeight.SemiBold, fontSize = scale.sp(44f * k)))
                // (never reaching the panel at the right, however big the numbers get)
                // (on a narrow panel the figures that don't fit whole are left out, not cut)
                dev.odinportal.lumen.home.ui.WholeItemsRow(Modifier.padding(start = 2.su, top = (72f * k).su).widthIn(max = statsMaxWidth(viewScale.viewWidthSu, k).su).testTag(ACTIVITY_STATS_TAG)) {
                    val week = games.count { (it.entry.lastPlayedAtMillis ?: 0L) > now - 7L * 86_400_000 }
                    val month = games.count { (it.entry.lastPlayedAtMillis ?: 0L) > now - 30L * 86_400_000 }
                    val installed = games.count { it.entry.installState == InstallState.INSTALLED }
                    val never = games.count { it.entry.totalPlayMillis == 0L && it.entry.lastPlayedAtMillis == null }
                    ActivityStat("$week", if (week == 1) "GAME THIS WEEK" else "GAMES THIS WEEK", first = true, k = k)
                    ActivityStat("$month", if (month == 1) "GAME THIS MONTH" else "GAMES THIS MONTH", first = false, k = k)
                    ActivityStat(if (totalMillis < 3_600_000) playHours(totalMillis) else "${totalMillis / 3_600_000} h", "PLAYTIME", first = false, k = k)
                    ActivityStat("${played.size}", "GAMES PLAYED", first = false, k = k)
                    ActivityStat("${games.size}", "$installed INSTALLED  ·  $never NEVER PLAYED", first = false, k = k)
                }
            }
        }
        // the panel follows the rested focus too (Selene fills it with the art), rising in the first time
        val panelGame = rested
        if (panelGame != null) {
            FocusedPanel(
                panelGame,
                rows.getOrNull(zone)?.title.orEmpty(),
                most,
                totalMillis,
                activity,
                hub.sets.firstOrNull { it.gameId == panelGame.id },
                Modifier.align(Alignment.TopEnd).padding(top = (PANEL_TOP * k).su, end = PANEL_END.su).testTag(ACTIVITY_PANEL_TAG),
                k,
            )
        }
        if (rows.isEmpty()) {
            LText(
                "Nothing played yet.",
                type.body,
                Modifier.padding(start = SIDE.su, top = ((ROW_TOP + 20f) * k).su),
                maxLines = 2,
                color = colors.ink60,
            )
        } else {
            ActivityRows(
                rows,
                zone,
                col,
                along,
                // (ending above the hint bar: the row peeking in below fades out there instead of running under it)
                Modifier.padding(top = ((ROW_TOP - 30f) * k).su).fillMaxWidth().height(
                    minOf((VISIBLE * ROW_PITCH + 60f) * k, scale.viewHeightSu - dev.odinportal.lumen.home.theme.LumenSpacing.HINT_BAR_HEIGHT - (ROW_TOP - 30f) * k).su,
                ),
                k,
                headerMaxWidth = statsMaxWidth(viewScale.viewWidthSu, k),
                touch = touch,
            )
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(130.su).background(
                Brush.verticalGradient(0f to Color.Transparent, 0.55f to colors.scrimAt(0.75f), 1f to colors.scrimAt(0.95f)),
            ),
        )
    }
}

@Composable
private fun ActivityStat(value: String, label: String, first: Boolean, k: Float) {
    val colors = Lumen.colors
    val type = Lumen.typography
    Row {
        if (!first) Box(Modifier.padding(horizontal = (28f * k).su, vertical = 6.su).width(1.su).height((52f * k).su).background(colors.inkAt(0.2f)))
        Column {
            LText(value, type.headline.copy(fontSize = Lumen.scale.sp(34f * k)))
            LText(label, type.microCaps.copy(fontWeight = FontWeight.SemiBold, fontSize = Lumen.scale.sp(12f * k)), Modifier.padding(start = 1.su, top = 2.su), color = colors.ink60)
        }
    }
}

/**
 * The focused game at the right: its place, its logo or name, its numbers and a few lines. It rises in the first time
 * (14 su, 320 ms); between games it fades out over 120 ms, changes, and fades back in over 220 (`ActivityScreen.FillCall`).
 */
@Composable
private fun FocusedPanel(game: GameView, rowTitle: String, most: List<GameView>, totalMillis: Long, activity: PlayActivity, trophies: AchievementSet?, modifier: Modifier, k: Float) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val reduced = Lumen.motion.reduced
    var shownGame by remember { androidx.compose.runtime.mutableStateOf(game) }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(game.id) {
        if (shownGame.id == game.id) {
            shownGame = game
            return@LaunchedEffect
        }
        if (!reduced) alpha.animateTo(0f, tween(PANEL_OUT_MILLIS, easing = LumenEasing.CubicOut))
        shownGame = game
        if (!reduced) alpha.animateTo(1f, tween(PANEL_IN_MILLIS, easing = LumenEasing.CubicOut)) else alpha.snapTo(1f)
    }
    Box(modifier.graphicsLayer { this.alpha = alpha.value }) {
    Rising(delayMillis = 0, fromSu = 14f, millis = 320) {
    val shown = shownGame
    run {
        Column(Modifier.width((PANEL_W * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
            val rank = most.indexOf(shown)
            LText(
                when {
                    rank == 0 -> "YOUR TOP GAME"
                    rank > 0 -> "#${rank + 1} MOST PLAYED"
                    else -> rowTitle.uppercase()
                },
                type.microCaps.copy(fontWeight = FontWeight.SemiBold),
                color = colors.ink60,
            )
            Box(Modifier.padding(top = (LOGO_GAP * k).su).height((LOGO_BOX * k).su), contentAlignment = Alignment.Center) {
                // the game's logo, fitted (Selene: at most 440 x 100; a little lower here, so the lines under the numbers
                // keep clear of the covers), else its name
                val logo = shown.logoArt
                val title = @Composable {
                    PanelTitle(shown.title, maxWidthSu = 480f * k, maxHeightSu = LOGO_BOX * k)
                }
                if (logo != null) {
                    dev.odinportal.lumen.home.ui.GameLogo(logo, Modifier.height((LOGO_BOX * k).su).width((440f * k).su), alignment = Alignment.Center, fallback = title)
                } else {
                    title()
                }
            }
            Row(Modifier.padding(top = (NUMS_GAP * k).su)) {
                val millis = shown.entry.totalPlayMillis
                if (millis > 0) {
                    ActivityStat(playHours(millis), "PLAYED", first = true, k = k)
                    val share = if (totalMillis > 0) Math.round(100.0 * millis / totalMillis).toInt() else 0
                    Row {
                        Box(Modifier.padding(horizontal = 28.su, vertical = 6.su).width(1.su).height((52f * k).su).background(colors.inkAt(0.2f)))
                        Column(Modifier.width(130.su)) {
                            LText(if (share < 1) "<1%" else "$share%", type.headline.copy(fontSize = scale.sp(34f * k)))
                            LText("OF YOUR PLAYTIME", type.microCaps.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(start = 1.su, top = 2.su), color = colors.ink60)
                            Box(Modifier.padding(start = 1.su, top = 8.su).fillMaxWidth().height(3.su).background(colors.inkAt(0.18f), RoundedCornerShape(2.su))) {
                                Box(Modifier.width((130f * minOf(100, share) / 100f).coerceAtLeast(4f).su).height(3.su).background(colors.focus, RoundedCornerShape(2.su)))
                            }
                        }
                    }
                } else {
                    ActivityStat(if (shown.entry.installState == InstallState.INSTALLED) "Installed" else "Not installed", "NEVER PLAYED", first = true, k = k)
                }
            }
            val lines = activityPanelLines(
                lastPlayed = shown.entry.lastPlayedAtMillis?.let { agoMillis(it).lowercase() },
                sessions = activity.facts[shown.id],
                genres = shown.meta?.genres.orEmpty(),
                // (the year out of "2023-04-26" or "Apr 26, 2023"; nothing when there's no year in it)
                releaseYear = shown.meta?.releaseDate?.takeIf { it.isNotBlank() }?.let(::releaseYear)?.takeIf { year -> year.length == 4 && year.all { it.isDigit() } },
                trophies = trophies?.takeIf { it.total > 0 && it.gameId == shown.id },
            )
            if (lines.isNotEmpty()) {
                Column(Modifier.padding(top = (LINES_GAP * k).su), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((LINE_GAP * k).su)) {
                    lines.forEach { PanelLine(it, maxWidthSu = PANEL_W * k) }
                }
            }
        }
    }
    }
    }
}

/**
 * A game's name in place of its logo: at the headline size when it fits the logo's box, else a step smaller, so a long
 * name gets its two lines (as Selene's wrapping name does) instead of one cut short.
 */
@Composable
private fun PanelTitle(title: String, maxWidthSu: Float, maxHeightSu: Float) {
    val type = Lumen.typography
    val scale = Lumen.scale
    val measurer = rememberTextMeasurer()
    val style = remember(title, maxWidthSu, maxHeightSu, type, scale) {
        val width = scale.px(maxWidthSu).toInt()
        val height = scale.px(maxHeightSu)
        val candidates = TITLE_SIZES.map { size ->
            type.headline.copy(
                fontSize = scale.sp(size),
                textAlign = TextAlign.Center,
                lineHeight = 1.15.em,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            )
        }
        val layouts = candidates.map { measurer.measure(title, it, maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = width)) }
        // the biggest that shows it all, else the biggest whose two lines fit (the second ends in an ellipsis)
        val index = layouts.indexOfFirst { !it.hasVisualOverflow && it.size.height <= height }.takeIf { it >= 0 }
            ?: layouts.indexOfFirst { it.size.height <= height }.takeIf { it >= 0 }
            ?: candidates.lastIndex
        candidates[index]
    }
    LText(title, style, Modifier.widthIn(max = maxWidthSu.su), maxLines = 2)
}

/** One line of the panel: as many of its parts as fit on one line (whole parts only), a trophy before it when it has one. */
@Composable
private fun PanelLine(line: ActivityPanelLine, maxWidthSu: Float) {
    // (the line's own height, without the font's padding: the gaps between the lines are set by the panel)
    val style = Lumen.typography.caption.copy(color = Lumen.colors.inkAt(0.7f), platformStyle = PlatformTextStyle(includeFontPadding = false))
    val measurer = rememberTextMeasurer()
    val scale = Lumen.scale
    val room = scale.px(maxWidthSu - if (line.trophy != null) TROPHY_ROOM else 0f)
    val text = remember(line, room, style) {
        fitParts(line.parts) { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        line.trophy?.let { TrophyIcon(it, 17f, Modifier.padding(end = 7.su)) }
        LText(text, style, maxLines = 1)
    }
}

/** A line of the focused game's panel: its parts, shown joined by [PANEL_SEPARATOR]; [trophy] draws a trophy before it. */
internal data class ActivityPanelLine(val parts: List<String>, val trophy: TrophyGrade? = null)

internal const val PANEL_SEPARATOR = "  ·  "

/**
 * The few lines under the focused game's numbers, at most [MAX_PANEL_LINES] so the panel never reaches the covers: when
 * it was played and its sessions, then its trophies, then what it is (two genres, the year). Nothing that only repeats
 * what's above: one session's longest is the session itself, the average follows from the time and the count, the
 * trophy share from the trophy count, and where a game is from shows on its cover.
 */
internal fun activityPanelLines(
    lastPlayed: String?,
    sessions: SessionFacts?,
    genres: List<String>,
    releaseYear: String?,
    trophies: AchievementSet?,
): List<ActivityPanelLine> {
    val played = buildList {
        lastPlayed?.let { add("Last played $it") }
        if (sessions != null && sessions.count > 0) {
            add(if (sessions.count == 1) "1 session" else "${sessions.count} sessions")
            if (sessions.count > 1) add("longest ${playHours(sessions.longestMillis)}")
        }
    }
    val trophyLine = trophies?.takeIf { it.total > 0 }?.let {
        ActivityPanelLine(listOf("${it.unlocked} of ${it.total} trophies"), if (it.platinum) TrophyGrade.PLATINUM else TrophyGrade.GOLD)
    }
    val about = genres.map(::shortGenre).filter { it.isNotEmpty() }.distinct().take(2) + listOfNotNull(releaseYear)
    return listOfNotNull(
        played.takeIf { it.isNotEmpty() }?.let { ActivityPanelLine(it) },
        trophyLine,
        about.takeIf { it.isNotEmpty() }?.let { ActivityPanelLine(it) },
    ).take(MAX_PANEL_LINES)
}

/** A genre without its bracketed short form ("Role-playing (RPG)" is "Role-playing"). */
internal fun shortGenre(genre: String): String = genre.replace(BRACKETED, "").trim()

private val BRACKETED = Regex("\\s*\\([^)]*\\)\\s*$")

/**
 * [parts] joined by [PANEL_SEPARATOR], as many as [fits] on one line, whole parts only (so a line never ends on a cut-off
 * word or starts with a separator); the first part alone when even it doesn't fit (it then ends in an ellipsis).
 */
internal fun fitParts(parts: List<String>, fits: (String) -> Boolean): String {
    if (parts.isEmpty()) return ""
    var shown = parts.first()
    for (part in parts.drop(1)) {
        val next = shown + PANEL_SEPARATOR + part
        if (!fits(next)) break
        shown = next
    }
    return shown
}

/** The widest the numbers under the title may get: up to the panel at the right, less a gap. */
internal fun statsMaxWidth(viewWidthSu: Float, k: Float): Float = viewWidthSu - SIDE - PANEL_END - PANEL_W * k - PANEL_GAP

internal const val ACTIVITY_PANEL_TAG = "activity:panel"
internal const val ACTIVITY_STATS_TAG = "activity:stats"
internal const val ACTIVITY_COVER_TAG = "activity:cover"
internal const val ACTIVITY_STRIP_TAG = "activity:strip"

private const val HERO_SETTLE_MILLIS = 220L
private const val HERO_IN_MILLIS = 600
private const val HERO_OUT_MILLIS = 900
private const val HERO_OUT_DELAY = 300
private const val HERO_ALPHA = 0.6f
private const val HERO_SMALL_ALPHA = 0.45f
private const val PANEL_OUT_MILLIS = 120
private const val PANEL_IN_MILLIS = 220
private const val PAGE_GLIDE_MILLIS = 280

/** The art behind (`ActivityScreen.ShowHero`): its background, else its cover softly blurred; a game without either clears it. */
private class HeroArt(val path: String, val small: Boolean)

private fun heroArtOf(game: GameView?): HeroArt? {
    if (game == null) return null
    game.heroArt?.let { return HeroArt(it, small = false) }
    return (game.coverArt ?: game.tileArt)?.let { HeroArt(it, small = true) }
}

/**
 * Selene's hero crossfade: the art showing goes under, the new one fades in over it to 60 % (45 % for a blurred cover)
 * over 600 ms, and the old one melts away over 900 ms after 300. Alphas are read in the layers only.
 */
@Composable
private fun ActivityHero(game: GameView?) {
    val art = heroArtOf(game)
    val reduced = Lumen.motion.reduced
    var front by remember { androidx.compose.runtime.mutableStateOf<HeroArt?>(null) }
    var back by remember { androidx.compose.runtime.mutableStateOf<HeroArt?>(null) }
    val frontAlpha = remember { Animatable(0f) }
    val backAlpha = remember { Animatable(0f) }
    LaunchedEffect(art?.path) {
        if (art?.path == front?.path) return@LaunchedEffect
        if (art == null) {
            launch { frontAlpha.animateTo(0f, tween(400)) }
            backAlpha.animateTo(0f, tween(400))
            return@LaunchedEffect
        }
        back = front
        backAlpha.snapTo(frontAlpha.value)
        front = art
        frontAlpha.snapTo(0f)
        val target = if (art.small) HERO_SMALL_ALPHA else HERO_ALPHA
        if (reduced) {
            frontAlpha.snapTo(target)
            backAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        launch { frontAlpha.animateTo(target, tween(HERO_IN_MILLIS, easing = LumenEasing.CubicOut)) }
        backAlpha.animateTo(0f, tween(HERO_OUT_MILLIS, HERO_OUT_DELAY, LumenEasing.CubicOut))
    }
    back?.let { HeroLayer(it) { backAlpha.value } }
    front?.let { HeroLayer(it) { frontAlpha.value } }
}

@Composable
private fun HeroLayer(art: HeroArt, alpha: () -> Float) {
    val blurPx = Lumen.scale.px(24f)
    androidx.compose.runtime.key(art.path) {
        ArtImage(
            art.path,
            Modifier.fillMaxSize().graphicsLayer {
                this.alpha = alpha()
                if (art.small) renderEffect = androidx.compose.ui.graphics.BlurEffect(blurPx, blurPx, androidx.compose.ui.graphics.TileMode.Clamp)
            },
            decodeWidth = if (art.small) 96 else null,
            decodeHeight = if (art.small) 96 else null,
        )
    }
}

/** Selene's vignette: clear to 55 % out, scrim 60 % at the edge of an ellipse 0.8 wide and 0.9 high. */
private fun Modifier.activityVignette(scrim: Color): Modifier = drawWithCache {
    val radiusY = size.height * 0.9f
    val stretch = (size.width * 0.8f) / radiusY
    val middle = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
    val brush = Brush.radialGradient(0.55f to Color.Transparent, 1f to scrim.copy(alpha = 0.6f), center = middle, radius = radiusY)
    onDrawBehind {
        scale(scaleX = stretch, scaleY = 1f, pivot = center) {
            drawRect(brush, topLeft = androidx.compose.ui.geometry.Offset(center.x - size.width / stretch, 0f), size = androidx.compose.ui.geometry.Size(2f * size.width / stretch, size.height))
        }
    }
}

/** What a touch does on the rows: [onTap] focuses a cover, [onRowStep] steps along a row, [onPageStep] between rows. */
private class ActivityTouch(val onTap: (Int, Int) -> Unit, val onRowStep: (Int, Int) -> Unit, val onPageStep: (Int) -> Unit)

/** The rows, two on screen at a time, the page gliding to the focused row; each row slides to keep its focused cover in view. */
@Composable
private fun ActivityRows(rows: List<ActivityRow>, zone: Int, col: Int, along: Map<Int, Int>, modifier: Modifier, k: Float, headerMaxWidth: Float, touch: ActivityTouch) {
    val page = rememberLazyListState()
    // the focused row leads (with the bigger covers only it fits whole; the next one peeks in below), the last row too:
    // left as the second row it ran under the hint bar (QA 2026-12-05); the page glides 280 ms, easing out
    // (`ActivityScreen.ShowFocus`)
    val firstRow = zone.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    val reduced = Lumen.motion.reduced
    // (also when the rows change: this month's row comes in above the others once the sessions are read, and the list
    // would otherwise keep the row it showed first at the top, leaving the focused one out of sight above)
    LaunchedEffect(firstRow, rows.map { it.title }) {
        val target = page.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstRow }
        if (target == null || reduced) {
            page.scrollToItem(firstRow)
        } else {
            page.animateScrollBy(target.offset.toFloat(), tween(PAGE_GLIDE_MILLIS, easing = LumenEasing.CubicOut))
        }
    }
    // Selene's lane mask: transparent for the top 22 su, solid from 30 su, fading out over the last 50 (rows gliding past
    // its edges fade instead of showing a cut-off caption).
    val scale = Lumen.scale
    LazyColumn(
        modifier
            .swipeSteps(horizontal = false, stepPx = scale.px(ROW_PITCH * k), onStep = touch.onPageStep)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val h = size.height
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        scale.px(22f) / h to Color.Transparent,
                        scale.px(30f) / h to Color.Black,
                        (h - scale.px(50f)) / h to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            },
        state = page,
        userScrollEnabled = false,
        contentPadding = PaddingValues(top = 30.su, bottom = (VISIBLE * ROW_PITCH * k).su),
    ) {
        itemsIndexed(rows, key = { _, row -> row.title }) { r, row ->
            // the strip starts [RING_ROOM] left of the covers so a focused first cover's ring isn't clipped by it (QA 2026-12-05)
            Column(Modifier.padding(start = (SIDE - RING_ROOM).su, bottom = (34f * k).su)) {
                LText(
                    buildAnnotatedString {
                        append(row.title)
                        row.about?.let {
                            withStyle(SpanStyle(fontSize = Lumen.scale.sp(17f), fontWeight = FontWeight.Normal, color = Lumen.colors.ink60)) { append("   $it") }
                        }
                    },
                    Lumen.typography.bodyStrong,
                    Modifier.padding(start = (2f + RING_ROOM).su, bottom = 14.su).widthIn(max = headerMaxWidth.su),
                )
                val strip = rememberLazyListState()
                val focusedHere = if (r == zone) col else -1
                val first = along[r] ?: 0
                LaunchedEffect(first) {
                    val pitchPx = scale.px((TILE_W + 22f) * k)
                    val now = strip.firstVisibleItemIndex * pitchPx + strip.firstVisibleItemScrollOffset
                    strip.animateScrollBy(first * pitchPx - now, tween(240, easing = LumenEasing.CubicOut))
                }
                LazyRow(state = strip, userScrollEnabled = false, modifier = Modifier.testTag("$ACTIVITY_STRIP_TAG:$r").swipeSteps(horizontal = true, stepPx = scale.px((TILE_W + 22f) * k)) { touch.onRowStep(r, it) }, horizontalArrangement = Arrangement.spacedBy((22f * k).su), contentPadding = PaddingValues(start = (2f + RING_ROOM).su, end = SIDE.su)) {
                    itemsIndexed(row.games, key = { _, game -> game.id }) { i, game ->
                        ActivityCover(
                            game,
                            i == focusedHere,
                            row.caption(game),
                            row.bar?.invoke(game),
                            k,
                            delay = if (r < VISIBLE) 40 + r * 40 + minOf(i, 9) * 18 else 0,
                            modifier = Modifier.testTag("$ACTIVITY_COVER_TAG:$r:$i").tapToFocus(i == focusedHere, onFocus = { touch.onTap(r, i) }),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityCover(game: GameView, focused: Boolean, caption: String, bar: Float?, k: Float, delay: Int, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(240, delayMillis = delay, easing = LumenEasing.CubicOut)) }
    Column(
        modifier.width((TILE_W * k).su).graphicsLayer {
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            alpha = rise.value
            translationY = scale.px(12f) * (1f - rise.value)
        },
    ) {
        // Selene's GameFacts.CoverTile: Ui.Tile's ring outside the face (gap 5), as on every other tile
        SeleneTile(TILE_W * k, TILE_H * k, 12f, focused, gapSu = 5f, focusScale = COVER_GROW) {
            dev.odinportal.lumen.home.ui.ArtOrGeneratedCover(
                game,
                game.coverArt ?: game.tileArt,
                Modifier.fillMaxSize(),
                decodePx(scale, TILE_W * k, COVER_GROW),
                decodePx(scale, TILE_H * k, COVER_GROW),
            )
        }
        LText(caption, Lumen.typography.caption.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(start = 2.su, top = 16.su), maxLines = 2, color = colors.inkAt(0.8f))
        if (bar != null) {
            Box(Modifier.padding(start = 2.su, end = 2.su, top = 8.su).fillMaxWidth().height(3.su).background(colors.inkAt(0.15f), RoundedCornerShape(2.su))) {
                Box(Modifier.fillMaxWidth(bar.coerceIn(0.02f, 1f)).height(3.su).background(colors.focus, RoundedCornerShape(2.su)))
            }
        }
    }
}

/** Selene's GameFacts.Ago over millis. */
private fun agoMillis(millis: Long?): String {
    if (millis == null) return "Never"
    val zone = java.time.ZoneId.systemDefault()
    val then = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(then, LocalDate.now(zone)).toInt()
    return when {
        days <= 0 -> "Today"
        days == 1 -> "Yesterday"
        days < 7 -> "$days days ago"
        else -> java.text.SimpleDateFormat("MMM d, yyyy", Locale.US).format(java.util.Date(millis))
    }
}

private const val SIDE = 96f
/** The panel at the right: its width, its distance from the right and top edges, its logo box and the gap left of it. */
private const val PANEL_W = 520f
private const val PANEL_END = SIDE - 30f
/** (Level with the top of the title at the left.) */
private const val PANEL_TOP = 56f
private const val PANEL_GAP = 48f
private const val LOGO_GAP = 8f
private const val LOGO_BOX = 96f
/** The gaps above the numbers and above the lines, and between the lines. */
private const val NUMS_GAP = 12f
private const val LINES_GAP = 12f
private const val LINE_GAP = 4f
private const val MAX_PANEL_LINES = 2
/** The name's sizes in place of a logo, the first that fits (Selene's is 34). */
private val TITLE_SIZES = listOf(34f, 30f, 26f)
/** A trophy and its gap before a panel line. */
private const val TROPHY_ROOM = 24f
private const val TILE_W = 174f
private const val TILE_H = 260f
/** A focused cover's zoom (and so the size its art is decoded at). */
private const val COVER_GROW = 1.06f
/** Room left of a row's first cover for its focus ring (gap, stroke and glow) and zoom, inside the strip's clip. */
internal const val RING_ROOM = 18f
private const val ROW_TOP = 330f
private const val ROW_PITCH = 370f
private const val VISIBLE = 2
private const val PER_ROW = 20
