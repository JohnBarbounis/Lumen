package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.ui.focusGlow
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import dev.odinportal.lumen.home.shell.tapOutside
import dev.odinportal.lumen.home.shell.tapAction
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.odinportal.lumen.core.steam.GameAchievement
import dev.odinportal.lumen.core.steam.GameAchievements
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.retro.RaMatch
import dev.odinportal.lumen.core.retro.RetroAchievementsApi
import dev.odinportal.lumen.core.retro.RomRef
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LumenTabs
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** The Steam app a game stands for (GameNative's and DroidDeck's Steam games), or null. */
fun steamAppIdOf(gameId: String): Int? {
    val parts = gameId.split(':')
    if (parts.size != 3 || parts[1] != "STEAM") return null
    if (parts[0] != "gamenative" && parts[0] != "droiddeck") return null
    return parts[2].toIntOrNull()
}

/** Achievement data must belong to this Steam game, not a title matched for artwork. */
fun achievementAppIdOf(gameId: String): Int? = steamAppIdOf(gameId)

/** Selene's trophy grades: the game's own, else from how rare it is (under 5 %: gold, under 25 %: silver). */
enum class TrophyGrade(val label: String, val color: Color) {
    PLATINUM("Platinum", Color(0xFFB9C8F6)),
    GOLD("Gold", Color(0xFFE8C46A)),
    SILVER("Silver", Color(0xFFB8BBC0)),
    BRONZE("Bronze", Color(0xFFCD8E5E));

    companion object {
        fun of(percent: Double?): TrophyGrade = when {
            percent == null -> BRONZE
            percent < 5 -> GOLD
            percent < 25 -> SILVER
            else -> BRONZE
        }
    }
}

private enum class AchievementSort(val label: String) { DEFAULT("Default order"), NEWEST("Newest unlocked"), RAREST("Rarest first") }

private val TABS = listOf("All", "Unlocked", "Locked")

private sealed interface AchievementsLoad {
    data object Loading : AchievementsLoad
    data class Loaded(val set: GameAchievements) : AchievementsLoad
    data class Failed(val reason: String) : AchievementsLoad
    data object NotSteam : AchievementsLoad

    /** A ROM while not signed in to RetroAchievements. */
    data object RaSignedOut : AchievementsLoad

    /** A ROM RetroAchievements has no game for. */
    data object RaNoMatch : AchievementsLoad
}

/**
 * Selene's achievements screen (`AchievementsScreen`), a console's trophy list: the logo, the share unlocked with its
 * bar and the trophies by grade at the right, the latest unlocks in a row, then the list. L1/R1: all, unlocked,
 * locked. Y: the order. A: one achievement large. X: a hidden one's words. B: back. Steam's own achievement data.
 */
@Composable
fun AchievementsScreen(controller: ShellController, entry: BackStackEntry, gameId: String) {
    val deps = controller.deps
    val games by deps.library.games.collectAsStateWithLifecycle()
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val account by deps.steam.state.collectAsStateWithLifecycle()
    val game = games.firstOrNull { it.id == gameId }?.let { GameView(it, metadata[it.id]) }
    val appId = achievementAppIdOf(gameId)
    // a ROM: RetroAchievements' achievements instead of Steam's
    val rom = remember(games, gameId) { games.firstOrNull { it.id == gameId }?.let(RomRef::of) }
    val raAccount by deps.retro.state.collectAsStateWithLifecycle()
    val raSignedIn = raAccount is RaAccountState.SignedIn
    var raMatch by remember { mutableStateOf<RaMatch?>(null) }

    val seen = deps.achievementsSeen
    var load by remember { mutableStateOf<AchievementsLoad>(if (appId == null && rom == null) AchievementsLoad.NotSteam else AchievementsLoad.Loading) }
    LaunchedEffect(rom, raSignedIn, raAccount is RaAccountState.Loading) {
        if (rom == null) return@LaunchedEffect
        if (!raSignedIn) {
            load = if (raAccount is RaAccountState.Loading) AchievementsLoad.Loading else AchievementsLoad.RaSignedOut
            return@LaunchedEffect
        }
        deps.retro.cached(rom.libraryId)?.let {
            raMatch = it.match
            load = AchievementsLoad.Loaded(it.achievements)
        }
        load = try {
            val result = deps.retro.progress(rom)
            raMatch = result?.match
            if (result == null) AchievementsLoad.RaNoMatch else AchievementsLoad.Loaded(result.achievements)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            (load as? AchievementsLoad.Loaded) ?: AchievementsLoad.Failed(e.message ?: RetroAchievementsApi.UNREACHABLE)
        }
    }
    LaunchedEffect(appId, account is SteamAccountState.SignedIn) {
        if (appId == null) return@LaunchedEffect
        load = try {
            val fetched = deps.steam.achievements(appId)
            AchievementsLoad.Loaded(
                if (fetched.playerKnown) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { seen.stamp(appId, fetched, System.currentTimeMillis() / 1000) }
                } else {
                    fetched
                },
            )
        } catch (e: IOException) {
            AchievementsLoad.Failed(e.message ?: "Steam couldn't be reached.")
        }
    }

    var tab by remember { mutableIntStateOf(0) }
    var sort by remember { mutableStateOf(AchievementSort.DEFAULT) }
    var index by remember { mutableIntStateOf(0) }
    var inRecent by remember { mutableStateOf(false) }
    var recentIndex by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<GameAchievement?>(null) }
    val revealed = remember { mutableStateListOf<String>() }

    val set = (load as? AchievementsLoad.Loaded)?.set
    val items = set?.items.orEmpty()
    // Steam's token API doesn't say when: "Recently unlocked" follows what Lumen noticed; before that, the rarest ones.
    val timed = remember(set) { items.filter { it.unlocked && it.unlockedAtSeconds > 0 } }
    val recentByRarity = timed.isEmpty()
    val recent = remember(set) {
        if (timed.isNotEmpty()) {
            timed.sortedByDescending { it.unlockedAtSeconds }.take(RECENT_MAX)
        } else {
            items.filter { it.unlocked }.sortedBy { it.info.percent ?: 101.0 }.take(RECENT_MAX)
        }
    }
    val shown = remember(set, tab, sort) {
        val filtered = when (tab) {
            1 -> items.filter { it.unlocked }
            2 -> items.filterNot { it.unlocked }
            else -> items
        }
        when (sort) {
            AchievementSort.DEFAULT -> filtered
            AchievementSort.NEWEST -> filtered.sortedWith(compareByDescending<GameAchievement> { it.unlocked }.thenByDescending { it.unlockedAtSeconds })
            AchievementSort.RAREST -> filtered.sortedBy { it.info.percent ?: 101.0 }
        }
    }
    index = index.coerceIn(0, (shown.size - 1).coerceAtLeast(0))

    ScreenInput(controller, entry) { action, _ ->
        val opened = detail
        if (opened != null) {
            if (action == InputAction.BACK || action == InputAction.CONFIRM) {
                controller.sounds.play(UiSound.BACK)
                detail = null
            }
            return@ScreenInput true
        }
        if (set == null || items.isEmpty()) return@ScreenInput action != InputAction.BACK
        when (action) {
            InputAction.PREV_TAB, InputAction.NEXT_TAB -> {
                tab = Math.floorMod(tab + if (action == InputAction.NEXT_TAB) 1 else -1, TABS.size)
                index = 0
                inRecent = false
                controller.sounds.play(UiSound.MOVE)
                true
            }
            InputAction.ALT -> {
                sort = AchievementSort.entries[(sort.ordinal + 1) % AchievementSort.entries.size]
                index = 0
                controller.sounds.play(UiSound.KEY)
                true
            }
            InputAction.UP, InputAction.DOWN -> {
                val down = action == InputAction.DOWN
                when {
                    inRecent && down && shown.isNotEmpty() -> inRecent = false
                    !inRecent && !down && index == 0 && recent.isNotEmpty() -> inRecent = true
                    !inRecent -> {
                        val next = index + if (down) 1 else -1
                        if (next !in shown.indices) return@ScreenInput true
                        index = next
                    }
                    else -> return@ScreenInput true
                }
                controller.sounds.play(UiSound.MOVE)
                true
            }
            InputAction.LEFT, InputAction.RIGHT -> {
                if (!inRecent) return@ScreenInput true
                val next = recentIndex + if (action == InputAction.RIGHT) 1 else -1
                if (next in recent.indices) {
                    recentIndex = next
                    controller.sounds.play(UiSound.MOVE)
                }
                true
            }
            InputAction.CONFIRM -> {
                val target = if (inRecent) recent.getOrNull(recentIndex) else shown.getOrNull(index)
                if (target != null) {
                    controller.sounds.play(UiSound.CONFIRM)
                    detail = target
                }
                true
            }
            InputAction.INFO -> {
                val target = shown.getOrNull(index)
                if (!inRecent && target != null && target.info.hidden && !target.unlocked && target.info.apiName !in revealed) {
                    revealed += target.info.apiName
                    controller.sounds.play(UiSound.KEY)
                }
                true
            }
            else -> action != InputAction.BACK
        }
    }
    val focusedHidden = shown.getOrNull(index)?.let { !inRecent && it.info.hidden && !it.unlocked && it.info.apiName !in revealed } == true
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (detail != null) "Close" else "Back")),
            right = when {
                detail != null -> emptyList()
                items.isEmpty() -> emptyList()
                else -> buildList {
                    if (focusedHidden) add(Hint(InputAction.INFO, "Show"))
                    add(Hint(InputAction.ALT, "Order"))
                    add(Hint(InputAction.CONFIRM, "Open"))
                }
            },
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val fit = scale.seleneFit
    val listTop = LIST_TOP * fit
    val stripTop = STRIP_TOP * fit
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.96f))) {
        // The game's art faint behind, dark at the left and the bottom (as Selene's Activity).
        val hero = game?.heroArt
        if (hero != null) {
            val heroAlpha = remember { Animatable(0f) }
            LaunchedEffect(hero) { heroAlpha.animateTo(0.5f, tween(600)) }
            ArtImage(hero, Modifier.fillMaxSize().graphicsLayer { alpha = heroAlpha.value })
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to colors.scrimAt(0.96f),
                    0.55f to colors.scrimAt(0.75f),
                    1f to colors.scrimAt(0.45f),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color.Transparent, 0.75f to colors.scrimAt(0.92f))))

        val hasList = set != null && items.isNotEmpty()
        // a line at the foot, under the list (never over its last row)
        val footNote = when {
            set == null || items.isEmpty() -> null
            set.playerError != null -> set.playerError?.let(dev.odinportal.lumen.core.steam.SteamPlayerErrors::line)
            !set.playerKnown -> "Sign in with Steam to see which ones you've unlocked."
            rom != null && raMatch == RaMatch.TITLE -> "Matched by title. Unlocks count only with a version RetroAchievements supports."
            else -> null
        }
        AchievementsPage(
            stripTop = stripTop,
            tabsTop = listTop - 70 * fit,
            listTop = listTop,
            bottomRoom = LIST_BOTTOM_ROOM,
            header = {
                Rising(delayMillis = 40, fromSu = 14f, millis = 320) {
                    AchievementsHeader(game, set, Modifier.padding(start = SIDE.su, end = SIDE.su))
                }
            },
            strip = {
                if (hasList) {
                    RecentStrip(recent, recentByRarity, inRecent, recentIndex, Modifier.padding(start = (SIDE + 2).su, end = SIDE.su)) { i ->
                        inRecent = true
                        recentIndex = i
                    }
                }
            },
            tabs = {
                if (set != null && hasList) {
                    TabsRow(set, tab, sort, Modifier.fillMaxWidth().padding(start = SIDE.su, end = SIDE.su)) { t ->
                        if (t != tab) {
                            tab = t
                            index = 0
                            inRecent = false
                            controller.sounds.play(UiSound.MOVE)
                        }
                    }
                }
            },
            body = {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        if (hasList) {
                            AchievementList(
                                shown = shown,
                                index = if (inRecent) -1 else index,
                                revealed = revealed,
                                modifier = Modifier.fillMaxSize().padding(start = SIDE.su, end = SIDE.su),
                                onTap = { i ->
                                    inRecent = false
                                    index = i
                                },
                            )
                            if (shown.isEmpty()) {
                                if (tab == 2) {
                                    Celebration(Modifier.align(Alignment.TopCenter).padding(top = 10.su))
                                } else {
                                    Note("Nothing unlocked yet.", Modifier.padding(start = (SIDE + 4).su, top = 10.su))
                                }
                            }
                        } else if (load == AchievementsLoad.Loading) {
                            // the same loading card as the Store and News (Selene's breathing mark), not a line of text
                            dev.odinportal.lumen.home.ui.LoadingCard("Loading achievements…", Modifier.align(Alignment.Center))
                        } else {
                            val text = when (val state = load) {
                                AchievementsLoad.Loading -> "Loading achievements…"
                                AchievementsLoad.NotSteam -> "Only Steam games and ROMs have achievements."
                                AchievementsLoad.RaSignedOut -> "Sign in to RetroAchievements in Settings > Users and Accounts to see them."
                                AchievementsLoad.RaNoMatch -> "RetroAchievements has no achievements for this game."
                                is AchievementsLoad.Failed -> if (rom != null) state.reason else "Steam couldn't be reached: ${state.reason}"
                                is AchievementsLoad.Loaded -> "No achievements for this game."
                            }
                            Note(text, Modifier.padding(start = (SIDE + 4).su, top = 10.su))
                        }
                    }
                    if (footNote != null) Note(footNote, Modifier.padding(start = (SIDE + 4).su, top = 8.su), small = true)
                }
            },
        )
        detail?.let { AchievementDetail(it, revealed) }
    }
}

/** Where the page's blocks start, top to bottom (px). */
internal data class AchievementsPageTops(val strip: Int, val tabs: Int, val list: Int)

/**
 * The page's blocks at Selene's places (strip 196, tabs 382, list 452 on her 1080 canvas) unless the one above reaches
 * further: then each starts [gap] under the one before, so a larger UI or text size, a tall logo or a long caption can push
 * them down but never under each other.
 */
internal fun achievementsPageTops(
    headerBottom: Int,
    stripHeight: Int,
    tabsHeight: Int,
    preferredStrip: Int,
    preferredTabs: Int,
    preferredList: Int,
    gap: Int,
): AchievementsPageTops {
    val strip = maxOf(preferredStrip, headerBottom + gap)
    val tabs = maxOf(preferredTabs, if (stripHeight > 0) strip + stripHeight + gap else 0)
    val list = maxOf(preferredList, if (tabsHeight > 0) tabs + tabsHeight + gap else 0)
    return AchievementsPageTops(strip, tabs, list)
}

/**
 * The header at 56, then the latest unlocks, the tabs and the list stacked by [achievementsPageTops]; the list (with the
 * notes) fills down to [bottomRoom] above the foot. Tops are canvas units.
 */
@Composable
private fun AchievementsPage(
    stripTop: Float,
    tabsTop: Float,
    listTop: Float,
    bottomRoom: Float,
    header: @Composable () -> Unit,
    strip: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val scale = Lumen.scale
    val headerTop = 56f * scale.seleneFit
    Layout(contents = listOf(header, strip, tabs, body), modifier = Modifier.fillMaxSize()) { (headerSlot, stripSlot, tabsSlot, bodySlot), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val headerPlaced = headerSlot.map { it.measure(loose) }
        val stripPlaced = stripSlot.map { it.measure(loose) }
        val tabsPlaced = tabsSlot.map { it.measure(loose) }
        val headerY = scale.px(headerTop).roundToInt()
        val tops = achievementsPageTops(
            headerBottom = headerY + (headerPlaced.maxOfOrNull { it.height } ?: 0),
            stripHeight = stripPlaced.maxOfOrNull { it.height } ?: 0,
            tabsHeight = tabsPlaced.maxOfOrNull { it.height } ?: 0,
            preferredStrip = scale.px(stripTop).roundToInt(),
            preferredTabs = scale.px(tabsTop).roundToInt(),
            preferredList = scale.px(listTop).roundToInt(),
            gap = scale.px(PAGE_GAP).roundToInt(),
        )
        val bodyHeight = (constraints.maxHeight - tops.list - scale.px(bottomRoom).roundToInt()).coerceAtLeast(0)
        val bodyPlaced = bodySlot.map { it.measure(Constraints.fixed(constraints.maxWidth, bodyHeight)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            headerPlaced.forEach { it.place(0, headerY) }
            stripPlaced.forEach { it.place(0, tops.strip) }
            tabsPlaced.forEach { it.place(0, tops.tabs) }
            bodyPlaced.forEach { it.place(0, tops.list) }
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier, small: Boolean = false) {
    LText(
        text,
        if (small) Lumen.typography.caption else Lumen.typography.body,
        modifier.widthIn(max = 900.su),
        maxLines = 3,
        color = Lumen.colors.ink60,
    )
}

/** Selene's header: logo (or name) at the left; at the right the share, its bar, the trophies by grade and a line. */
@Composable
private fun AchievementsHeader(game: GameView?, set: GameAchievements?, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    // the name (or logo) has the room the share and trophies leave it, never running under them; on a narrow panel
    // (4:3, near-square) the figures go under the name instead of squeezing it to a few letters
    val logo = game?.logoArt
    val stacked = scale.viewWidthSu < ACHIEVEMENTS_STACK_BELOW_SU
    val name = @Composable { nameModifier: Modifier ->
        Box(nameModifier) {
            val title = @Composable {
                LText(game?.title.orEmpty(), type.title.copy(fontWeight = FontWeight.SemiBold), Modifier.align(Alignment.TopStart).widthIn(max = 1100.su), maxLines = 1)
            }
            if (logo != null) {
                // the logo's whole slot kept (120), so the blocks under it don't move when it loads
                Box(Modifier.align(Alignment.TopStart).height(120.su)) {
                    dev.odinportal.lumen.home.ui.GameLogo(logo, Modifier.height(120.su).width(520.su), fallback = title)
                }
            } else {
                title()
            }
        }
    }
    val items = set?.items.orEmpty()
    val figures = @Composable figures@{
        if (items.isEmpty()) return@figures
        val unlocked = items.count { it.unlocked }
        val total = items.size
        val platinum = unlocked == total
        Column(horizontalAlignment = if (stacked) Alignment.Start else Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(190.su).padding(end = 18.su), horizontalAlignment = Alignment.End) {
                    LText("${unlocked * 100 / total}%", type.display.copy(fontSize = scale.sp(56f)))
                    Box(Modifier.padding(start = 30.su, top = 2.su).width(160.su).height(4.su).background(colors.inkAt(0.2f), RoundedCornerShape(2.su))) {
                        Box(
                            Modifier
                                .width((160f * unlocked / total).coerceAtLeast(3f).su)
                                .height(4.su)
                                .background(if (platinum) colors.accent else colors.ink, RoundedCornerShape(2.su)),
                        )
                    }
                }
                TrophyGrade.entries.forEach { grade ->
                    val (earned, count) = if (grade == TrophyGrade.PLATINUM) {
                        (if (platinum) 1 else 0) to 1
                    } else {
                        items.count { it.unlocked && TrophyGrade.of(it.info.percent) == grade } to items.count { TrophyGrade.of(it.info.percent) == grade }
                    }
                    Column(Modifier.padding(start = 22.su).widthIn(min = 64.su), horizontalAlignment = Alignment.CenterHorizontally) {
                        TrophyIcon(grade, 40f, Modifier.graphicsLayer { alpha = if (grade == TrophyGrade.PLATINUM && !platinum) 0.3f else 1f })
                        LText(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.ink)) { append("$earned") }
                                withStyle(SpanStyle(color = colors.inkAt(0.5f))) { append(" / $count") }
                            },
                            type.bodySmall,
                            Modifier.padding(top = 4.su),
                        )
                    }
                }
            }
            val last = items.filter { it.unlocked }.maxOfOrNull { it.unlockedAtSeconds }?.takeIf { it > 0 }
            val points = if (items.any { it.info.points != null }) {
                "  ·  ${items.filter { it.unlocked }.sumOf { it.info.points ?: 0 }} / ${items.sumOf { it.info.points ?: 0 }} points"
            } else {
                ""
            }
            val line = "$unlocked of $total unlocked" + points + (last?.let { "  ·  last one ${ago(it).lowercase()}" } ?: "")
            LText(line, type.meta.copy(color = colors.inkAt(0.55f)), Modifier.padding(top = 12.su))
        }
    }
    if (stacked) {
        Column(modifier.fillMaxWidth()) {
            name(Modifier)
            Spacer(Modifier.height(LumenSpacing.S14.su))
            figures()
        }
    } else {
        Row(modifier.fillMaxWidth()) {
            name(Modifier.weight(1f))
            figures()
        }
    }
}

/** Narrower than this (a 4:3 or near-square panel) the header's figures go under the game's name. */
private const val ACHIEVEMENTS_STACK_BELOW_SU = 1150f

/** "Recently unlocked": the latest 14 unlocks as 96-su tiles; the focused one's name, grade and when under them. */
@Composable
private fun RecentStrip(recent: List<GameAchievement>, byRarity: Boolean, focused: Boolean, focusIndex: Int, modifier: Modifier, onTap: (Int) -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    // Selene's 96-su tiles, a little smaller where the screen is shorter than Selene's 1080 so the tabs keep their room.
    val tile = 96f * minOf(1f, Lumen.scale.seleneFit + 0.1f)
    Column(modifier) {
        LText(if (byRarity && recent.isNotEmpty()) "Rarest unlocked" else "Recently unlocked", type.bodyStrong, Modifier.padding(bottom = 12.su))
        if (recent.isEmpty()) {
            LText("Nothing unlocked yet.", type.bodySmall, color = colors.inkAt(0.55f))
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.su)) {
            recent.forEachIndexed { i, item ->
                val on = focused && i == focusIndex
                val grow by animateFloatAsState(if (on) 1.06f else 1f, tween(180, easing = LumenEasing.CubicOut), label = "recentTile")
                val shape = Lumen.shapes.tileClip
                Rising(delayMillis = 120 + i * 40, fromSu = 12f, millis = 280) {
                    Box(
                        Modifier
                            .tapToFocus(on, onFocus = { onTap(i) })
                            .graphicsLayer {
                                scaleX = grow
                                scaleY = grow
                            }
                            .size(tile.su)
                            .focusGlow(on, fill = false)
                            .clip(shape)
                            .background(colors.glassAt(0.72f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        TrophyIcon(TrophyGrade.of(item.info.percent), tile * 0.36f)
                        item.info.iconUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                }
            }
        }
        val current = recent.getOrNull(focusIndex)
        val lineAlpha by animateFloatAsState(if (focused && current != null) 1f else 0f, tween(180), label = "recentLine")
        if (current != null) {
            LText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.ink)) { append(current.info.name) }
                    withStyle(SpanStyle(color = colors.inkAt(0.6f))) {
                        val grade = TrophyGrade.of(current.info.percent).label
                        val tail = if (current.unlockedAtSeconds > 0) ago(current.unlockedAtSeconds) else current.info.percent?.let { "${rarity(it)}% of players" } ?: "Unlocked"
                        append("  ·  $grade  ·  $tail")
                    }
                },
                type.caption,
                Modifier.padding(top = 14.su).graphicsLayer { alpha = lineAlpha },
            )
        }
    }
}

/** All N, Unlocked N, Locked N as tabs at the left (L1 / R1), the order at the right. */
@Composable
private fun TabsRow(set: GameAchievements, tab: Int, sort: AchievementSort, modifier: Modifier, onTab: (Int) -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val unlocked = set.items.count { it.unlocked }
    val counts = listOf(set.items.size, unlocked, set.items.size - unlocked)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LumenTabs(TABS.mapIndexed { i, name -> "$name  ${counts[i]}" }, tab, style = type.chip, onTap = onTab)
        Spacer(Modifier.weight(1f))
        // a tap on the order is Y (the next order)
        LText(sort.label, type.meta.copy(color = colors.inkAt(0.6f)), Modifier.tapAction(InputAction.ALT))
    }
}

@Composable
private fun AchievementList(shown: List<GameAchievement>, index: Int, revealed: List<String>, modifier: Modifier, onTap: (Int) -> Unit) {
    val dispatch = LocalInputDispatch.current
    val listState = rememberLazyListState()
    LaunchedEffect(index, shown) {
        if (index < 0) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val first = visible.firstOrNull()?.index ?: 0
        val last = visible.lastOrNull()?.index ?: 0
        when {
            index <= first -> listState.animateScrollToItem((index - 1).coerceAtLeast(0))
            index >= last -> listState.animateScrollToItem((index - (visible.size - 2).coerceAtLeast(1)).coerceAtLeast(0))
        }
    }
    // Selene's PeekScroller: an edge fades out where more achievements are hidden past it
    LazyColumn(
        modifier
            // touch: a drag steps the focus a row at a time (the list follows it as for Up / Down)
            .swipeSteps(horizontal = false, stepPx = Lumen.scale.px(ROW_STEP_SU)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
            .peekFade(Lumen.scale.px(PEEK_BAND), above = { listState.canScrollBackward }, below = { listState.canScrollForward }),
        state = listState,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(8.su),
        contentPadding = PaddingValues(bottom = 24.su),
    ) {
        itemsIndexed(shown, key = { _, item -> item.info.apiName }) { i, item ->
            if (i < 8) {
                Rising(delayMillis = 60 + i * 40, fromSu = 12f, millis = 280) { AchievementRow(item, i == index, item.info.apiName in revealed) { onTap(i) } }
            } else {
                AchievementRow(item, i == index, item.info.apiName in revealed) { onTap(i) }
            }
        }
    }
}

@Composable
private fun AchievementRow(item: GameAchievement, focused: Boolean, revealed: Boolean, onTap: () -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shape = Lumen.shapes.settingsRow
    val secret = item.info.hidden && !item.unlocked && !revealed
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("$ACHIEVEMENT_ROW_TAG:${item.info.apiName}")
            .tapToFocus(focused, onFocus = onTap)
            .background(colors.glassAt(if (focused) 0.95f else 0.72f), shape)
            .focusGlow(focused, fill = false)
            .padding(start = 16.su, end = 24.su, top = 12.su, bottom = 12.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AchievementIcon(item, secret = false, sizeSu = 64f)
        Spacer(Modifier.width(20.su))
        Column(Modifier.weight(1f)) {
            LText(
                if (secret) "Hidden achievement" else item.info.name,
                type.bodyStrong,
                maxLines = 1,
                color = colors.inkAt(if (item.unlocked) 1f else 0.8f),
            )
            LText(
                if (secret) " " else item.info.description.ifBlank { " " },
                type.caption,
                Modifier.padding(top = 3.su),
                maxLines = 1,
            )
        }
        Column(Modifier.padding(start = 24.su).widthIn(min = 180.su), horizontalAlignment = Alignment.End) {
            GradeLine(item, 15f)
            LText(status(item), type.caption.copy(color = colors.inkAt(0.55f)), Modifier.padding(top = 3.su))
        }
    }
}

/** The achievement's icon: Steam's colour one when unlocked, greyed when locked (as a console shows the ones to get). */
@Composable
internal fun AchievementIcon(item: GameAchievement, secret: Boolean, sizeSu: Float) {
    val colors = Lumen.colors
    val shape = Lumen.shapes.iconTile
    Box(
        Modifier
            .size(sizeSu.su)
            .clip(shape)
            .background(colors.inkAt(0.08f))
            .graphicsLayer { alpha = if (item.unlocked) 1f else 0.55f },
        contentAlignment = Alignment.Center,
    ) {
        TrophyIcon(TrophyGrade.of(item.info.percent), sizeSu * 0.46f, tint = colors.inkAt(0.5f))
        val url = if (secret) null else item.info.iconUrl
        if (url != null) {
            AsyncImage(
                url,
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = if (item.unlocked) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
            )
        }
    }
}

/** A trophy in its metal's colour, its grade, and how rare it is. */
@Composable
private fun GradeLine(item: GameAchievement, sizeSu: Float) {
    val grade = TrophyGrade.of(item.info.percent)
    val type = Lumen.typography
    val scale = Lumen.scale
    val dim = if (item.unlocked) 1f else 0.6f
    Row(verticalAlignment = Alignment.CenterVertically) {
        TrophyIcon(grade, sizeSu + 2f, Modifier.padding(end = 5.su).graphicsLayer { alpha = dim }, tint = grade.color)
        LText(grade.label, type.chip.copy(fontSize = scale.sp(sizeSu)), color = grade.color.copy(alpha = if (item.unlocked) 1f else 0.7f))
        item.info.percent?.let { percent ->
            LText("  ·  ${rarity(percent)}%", type.caption.copy(fontSize = scale.sp(sizeSu)), color = Lumen.colors.inkAt(0.55f))
        }
        item.info.points?.let { points ->
            LText("  ·  ${pointsLabel(points)}", type.caption.copy(fontSize = scale.sp(sizeSu)), color = Lumen.colors.inkAt(0.55f))
        }
    }
}

/** One achievement large over a dimmed list: icon 168, name, words, grade, when, how rare. */
@Composable
private fun AchievementDetail(item: GameAchievement, revealed: List<String>) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val secret = item.info.hidden && !item.unlocked && item.info.apiName !in revealed
    val fade = remember { Animatable(0f) }
    LaunchedEffect(item) { fade.animateTo(1f, tween(200)) }
    // a tap anywhere closes it (B)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(colors.scrimAt(0.85f)).tapOutside(), contentAlignment = Alignment.Center) {
        Rising(delayMillis = 0, fromSu = 16f, millis = 280) {
            Column(Modifier.width(760.su), horizontalAlignment = Alignment.CenterHorizontally) {
                AchievementIcon(item, secret, sizeSu = 168f)
                LText(
                    if (secret) "Hidden achievement" else item.info.name,
                    type.headline,
                    Modifier.padding(top = 26.su),
                    maxLines = 3,
                    textAlign = TextAlign.Center,
                )
                if (!secret) LText(
                    item.info.description,
                    type.bodyLarge.copy(fontSize = Lumen.scale.sp(20f)),
                    Modifier.padding(top = 10.su),
                    maxLines = 4,
                    color = colors.inkAt(0.75f),
                    textAlign = TextAlign.Center,
                )
                Box(Modifier.padding(top = 18.su)) { GradeLine(item, 20f) }
                val unlockedLine = if (item.unlocked) {
                    val lead = if (item.hardcore) "Unlocked in hardcore " else "Unlocked "
                    if (item.unlockedAtSeconds > 0) lead + SimpleDateFormat("MMMM d, yyyy  ·  HH:mm", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(item.unlockedAtSeconds * 1000)) else lead.trim()
                } else {
                    "Locked"
                }
                LText(unlockedLine, type.bodySmall.copy(color = colors.inkAt(0.55f)), Modifier.padding(top = 14.su))
                item.info.percent?.let {
                    LText("${rarity(it)}% of players have it", type.bodySmall.copy(color = colors.inkAt(0.55f)), Modifier.padding(top = 14.su))
                }
            }
        }
    }
}

/** Everything unlocked: Selene's gold medal with its glow and twinkling sparkles, and a line to be proud of. */
@Composable
private fun Celebration(modifier: Modifier) {
    val type = Lumen.typography
    val gold = Color(0xFFF2C24B)
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(420, easing = LumenEasing.CubicOut)) }
    val breathe = rememberInfiniteTransition(label = "celebrate")
    val glow by breathe.animateFloat(0.55f, 1f, infiniteRepeatable(tween(1_800), RepeatMode.Reverse), label = "glow")
    val lumenScale = Lumen.scale
    Column(
        modifier.graphicsLayer {
            alpha = enter.value
            val grow = 0.82f + 0.18f * enter.value
            scaleX = grow
            scaleY = grow
            translationY = lumenScale.px(24f) * (1f - enter.value)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(260.su, 200.su), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(220.su).graphicsLayer { alpha = glow }
                    .background(Brush.radialGradient(0f to gold.copy(alpha = 0x70 / 255f), 1f to gold.copy(alpha = 0f))),
            )
            Box(
                Modifier.size(128.su).background(gold.copy(alpha = 0x30 / 255f), Lumen.shapes.circle)
                    .border(Lumen.scale.strokeDp(3f), gold.copy(alpha = 0xCC / 255f), Lumen.shapes.circle),
            )
            TrophyIcon(TrophyGrade.GOLD, 68f, tint = gold)
            SPARKLES.forEachIndexed { i, (x, y) ->
                val twinkle by breathe.animateFloat(
                    0.15f,
                    1f,
                    infiniteRepeatable(tween(900 + (i * 97) % 700, delayMillis = 300 + i * 140), RepeatMode.Reverse),
                    label = "sparkle$i",
                )
                LText(
                    "✦",
                    type.body.copy(fontSize = Lumen.scale.sp(14f + (i * 5) % 12)),
                    Modifier.offset(x.su, y.su).graphicsLayer { alpha = twinkle },
                    color = if (i % 2 == 0) gold else Color.White,
                )
            }
        }
        LText("100% complete", type.screenTitle.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(top = 10.su))
    }
}

/**
 * A trophy drawn in its metal: light at the top shading to the colour and darker at the foot (Selene's TrophyIcon);
 * [tint] draws it flat in one colour instead.
 */
@Composable
fun TrophyIcon(grade: TrophyGrade, sizeSu: Float, modifier: Modifier = Modifier, tint: Color? = null) {
    Canvas(modifier.size(sizeSu.su)) { drawTrophy(grade, tint) }
}

private fun DrawScope.drawTrophy(grade: TrophyGrade, tint: Color?) {
    val w = size.width
    val h = size.height
    val c = grade.color
    val brush = when {
        tint != null -> Brush.verticalGradient(listOf(tint, tint))
        grade == TrophyGrade.PLATINUM -> Brush.linearGradient(
            0f to Color(0xFFFFFFFF),
            0.35f to Color(0xFFD8EAFF),
            0.62f to Color(0xFFC4B8F4),
            1f to Color(0xFF8CA8E0),
        )
        else -> Brush.verticalGradient(
            0f to Color((c.red + 55 / 255f).coerceAtMost(1f), (c.green + 55 / 255f).coerceAtMost(1f), (c.blue + 55 / 255f).coerceAtMost(1f)),
            0.5f to c,
            1f to Color(c.red * 0.72f, c.green * 0.72f, c.blue * 0.72f),
        )
    }
    val cup = Path().apply {
        moveTo(w * 0.24f, h * 0.12f)
        lineTo(w * 0.76f, h * 0.12f)
        lineTo(w * 0.76f, h * 0.36f)
        cubicTo(w * 0.76f, h * 0.56f, w * 0.62f, h * 0.64f, w * 0.5f, h * 0.64f)
        cubicTo(w * 0.38f, h * 0.64f, w * 0.24f, h * 0.56f, w * 0.24f, h * 0.36f)
        close()
    }
    drawPath(cup, brush)
    val handle = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.07f)
    drawArc(brush, 90f, 180f, false, topLeft = Offset(w * 0.1f, h * 0.18f), size = Size(w * 0.24f, h * 0.24f), style = handle)
    drawArc(brush, -90f, 180f, false, topLeft = Offset(w * 0.66f, h * 0.18f), size = Size(w * 0.24f, h * 0.24f), style = handle)
    drawRect(brush, topLeft = Offset(w * 0.45f, h * 0.62f), size = Size(w * 0.1f, h * 0.14f))
    drawRoundRect(brush, topLeft = Offset(w * 0.3f, h * 0.76f), size = Size(w * 0.4f, h * 0.1f), cornerRadius = CornerRadius(w * 0.03f))
}

internal fun status(item: GameAchievement): String = when {
    item.unlocked && item.unlockedAtSeconds > 0 ->
        (if (item.hardcore) "Hardcore  ·  " else "Unlocked ") + SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(item.unlockedAtSeconds * 1000))
    item.unlocked -> if (item.hardcore) "Hardcore" else "Unlocked"
    else -> "Locked"
}

/** RetroAchievements' points: "1 point", "10 points". */
internal fun pointsLabel(points: Int): String = if (points == 1) "1 point" else "$points points"

private fun rarity(percent: Double): String = if (percent < 1) String.format(Locale.US, "%.1f", percent) else percent.roundToInt().toString()

/** Selene's GameFacts.Ago: Today, Yesterday, N days ago (calendar days, under a week), then the date. */
internal fun ago(seconds: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val then = java.time.Instant.ofEpochSecond(seconds).atZone(zone).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(then, java.time.LocalDate.now(zone)).toInt()
    return when {
        days <= 0 -> "Today"
        days == 1 -> "Yesterday"
        days < 7 -> "$days days ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(seconds * 1000))
    }
}

private val SPARKLES = listOf(-96f to -58f, 100f to -66f, -118f to 22f, 116f to 30f, -62f to 74f, 70f to 80f, 4f to -96f)

private const val SIDE = 96f
private const val LIST_TOP = 452f
private const val STRIP_TOP = 196f
private const val LIST_BOTTOM_ROOM = 104f
/** The least room between the page's blocks when one pushes the next down. */
private const val PAGE_GAP = 16f
private const val RECENT_MAX = 14

/**
 * When Lumen first saw each achievement unlocked, per game: Steam's token-friendly API lists unlocks without times (with
 * the player's Web API key Steam's own time is kept instead).
 * The first look at a game records its unlocks as "time unknown" (0); unlocks that appear later get the time noticed.
 */
class AchievementSeenStore(private val file: java.io.File) {
    @Synchronized
    fun stamp(appId: Int, set: GameAchievements, nowSeconds: Long): GameAchievements {
        val json = if (file.exists()) runCatching { org.json.JSONObject(file.readText()) }.getOrNull() ?: org.json.JSONObject() else org.json.JSONObject()
        val known = json.optJSONObject(appId.toString())
        val game = known ?: org.json.JSONObject()
        var changed = known == null
        val stamped = set.items.map { item ->
            if (!item.unlocked) return@map item
            val key = item.info.apiName
            if (!game.has(key)) {
                // Steam's own time when the Web API key gave it, else now (0 for what was already there the first time)
                game.put(key, if (item.unlockedAtSeconds > 0L) item.unlockedAtSeconds else if (known == null) 0L else nowSeconds)
                changed = true
            }
            item.copy(unlockedAtSeconds = item.unlockedAtSeconds.takeIf { it > 0L } ?: game.optLong(key, 0L))
        }
        if (changed) {
            json.put(appId.toString(), game)
            file.parentFile?.mkdirs()
            val temp = java.io.File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(file)) throw java.io.IOException("Couldn't save ${file.name}")
        }
        return set.copy(items = stamped)
    }
}

internal const val ACHIEVEMENT_ROW_TAG = "achievement"

/** A drag this long steps one achievement (a row and its gap). */
private const val ROW_STEP_SU = 96f
