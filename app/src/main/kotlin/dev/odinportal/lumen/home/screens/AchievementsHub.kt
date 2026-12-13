package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.home.ui.focusGlow
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import dev.odinportal.lumen.home.shell.tapAction
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.retro.GameAchievement
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.retro.RetroAchievements
import dev.odinportal.lumen.core.retro.RomRef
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
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/** One game's achievements in the hub. */
data class AchievementSet(val gameId: String, val appId: Int, val title: String, val items: List<GameAchievement>) {
    val unlocked: Int get() = items.count { it.unlocked }
    val total: Int get() = items.size
    val platinum: Boolean get() = total > 0 && unlocked == total
    val share: Float get() = if (total == 0) 0f else unlocked.toFloat() / total
    val lastUnlock: Long get() = items.filter { it.unlocked }.maxOfOrNull { it.unlockedAtSeconds } ?: 0L
    fun earned(grade: TrophyGrade): Int = items.count { it.unlocked && TrophyGrade.of(it.info.percent) == grade }
}

/** ROM achievements read for the hub; [checked] of [total] while loading. */
data class AchievementsHubState(
    val sets: List<AchievementSet> = emptyList(),
    val checked: Int = 0,
    val total: Int = 0,
    val loadedAt: Long = 0L,
    val running: Boolean = false,
    val playerError: String? = null,
)

/** The hub's sorts (Selene's AchievementsHub.Sorts): Y goes round them. */
enum class HubSort(val label: String) {
    LAST_UNLOCKED("Last unlocked"),
    MOST_COMPLETE("Most complete"),
    LEAST_COMPLETE("Least complete"),
    NAME("Name A–Z"),
    MOST_TROPHIES("Most trophies"),
    ;

    fun apply(sets: List<AchievementSet>): List<AchievementSet> = when (this) {
        LAST_UNLOCKED -> sets.sortedWith(compareByDescending<AchievementSet> { it.lastUnlock }.thenByDescending { it.share })
        MOST_COMPLETE -> sets.sortedByDescending { it.share }
        LEAST_COMPLETE -> sets.sortedBy { it.share }
        NAME -> sets.sortedBy { it.title.lowercase() }
        MOST_TROPHIES -> sets.sortedByDescending { it.unlocked }
    }
}

/**
 * Reads signed-in RetroAchievements ROMs one after another, keeping results for half an hour.
 */
@Stable
class AchievementsHubData(
    private val scope: CoroutineScope,
    private val retro: RetroAchievements,
    private val roms: () -> List<RomRef>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(AchievementsHubState())
    val state: StateFlow<AchievementsHubState> = mutableState
    private var job: Job? = null
    private var account: RaAccountState? = null

    fun load(force: Boolean = false) {
        val current = retro.state.value
        if (current != account) {
            forget()
            account = current
        }
        if (current !is RaAccountState.SignedIn) return
        if (job?.isActive == true) return
        val now = state.value
        if (!force && now.loadedAt > 0 && clock() - now.loadedAt < FRESH_MILLIS) return
        job = scope.launch {
            val romList = roms()
            mutableState.update { it.copy(checked = 0, total = romList.size, running = true, playerError = null) }
            val sets = ArrayList<AchievementSet>()
            var playerError: String? = null
            romList.forEachIndexed { i, rom ->
                try {
                    val result = retro.progress(rom, force = force)
                    if (result != null && result.achievements.items.isNotEmpty()) {
                        sets += AchievementSet(rom.libraryId, result.raGameId, rom.title, result.achievements.items)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    LumenLog.w("LumenAchievements", "RetroAchievements couldn't be read", e.message)
                    if (playerError == null) playerError = "RetroAchievements couldn't be reached."
                }
                mutableState.update { it.copy(sets = sets.toList(), checked = i + 1, playerError = playerError) }
            }
            // A refusal isn't kept as read: the next visit asks again.
            mutableState.update { it.copy(sets = sets.toList(), loadedAt = if (playerError == null) clock() else 0L, running = false, playerError = playerError) }
        }
    }

    /** Drops what was read (e.g. after the Web API key changed): the next [load] reads every game again. */
    fun forget() {
        job?.cancel()
        mutableState.value = AchievementsHubState()
    }

    companion object {
        private const val FRESH_MILLIS = 30 * 60_000L
    }
}

private object HubMemory {
    var sort = HubSort.LAST_UNLOCKED
}

// Selene's hub on its 1080 canvas (`AchievementsHub`): rows 124 tall, 8 apart; "Your games" at 200, the list from 244 down to
// 110 above the foot.
internal const val HUB_ROW_PITCH = 132f
internal const val HUB_ROW_HEIGHT = 124f
private const val HUB_GAMES_TOP = 200f
private const val HUB_LIST_TOP = 244f
internal const val HUB_LIST_HEIGHT = 1080f - HUB_LIST_TOP - 110f

/** Selene's `PeekScroller.Band`: how far a list's edge fade reaches, and the room the focused row keeps from it. */
internal const val PEEK_BAND = 110f

// Selene's hero: the art follows the focus once it has rested 220 ms; the new picture fades in to 0.6 over 600 ms while the
// one going melts away over 900 ms, 300 ms in.
internal const val HUB_HERO_SETTLE_MILLIS = 220L
private const val HUB_HERO_ALPHA = 0.6f

/** The line under the hub's title: progress, a sign-in prompt or why the unlocks couldn't be read. */
internal const val HUB_STATUS_TAG = "hubStatus"

/** Each hub row's test tag, followed by its game's id. */
internal const val HUB_ROW_TAG = "hubRow:"

/**
 * Where Selene's hub list scrolls to (`AchievementsHub.ShowFocus`): it moves only when the focused row would reach into a
 * fade band, 0.6 band from the top or a whole band from the foot, and never past either end. In canvas units.
 */
internal fun hubListOffset(
    current: Float,
    focused: Int,
    count: Int,
    viewport: Float = HUB_LIST_HEIGHT,
    pitch: Float = HUB_ROW_PITCH,
    rowHeight: Float = HUB_ROW_HEIGHT,
    band: Float = PEEK_BAND,
): Float {
    if (count <= 0 || focused !in 0 until count) return 0f
    val most = (count * pitch - viewport).coerceAtLeast(0f)
    val top = focused * pitch
    var want = current.coerceIn(0f, most)
    if (top - band * 0.6f < want) {
        want = top - band * 0.6f
    } else if (top + rowHeight > want + viewport - band) {
        want = top + rowHeight - (viewport - band)
    }
    return want.coerceIn(0f, most)
}

/**
 * Selene's `PeekScroller` mask as (offset, opacity) stops down a list [height] tall: where more rows are hidden above or
 * below, the edge fades out over [band] (0.6 band at the top), eased through 0x70 so there's no hard line; a list at its end
 * is solid to that edge.
 */
internal fun peekFadeStops(height: Float, band: Float, above: Boolean, below: Boolean): List<Pair<Float, Float>> {
    if (height < 1f) return listOf(0f to 1f, 1f to 1f)
    val bottom = minOf(0.45f, band / height)
    val top = minOf(0.3f, band * 0.6f / height)
    val soft = 0x70 / 255f
    return listOf(
        0f to (if (above) 0f else 1f),
        (if (above) top * 0.45f else 0f) to (if (above) soft else 1f),
        (if (above) top else 0f) to 1f,
        (if (below) 1f - bottom else 1f) to 1f,
        (if (below) 1f - bottom * 0.45f else 1f) to (if (below) soft else 1f),
        1f to (if (below) 0f else 1f),
    )
}

/** [peekFadeStops] drawn over a list; [above] and [below] are read while drawing, so scrolling only redraws. */
internal fun Modifier.peekFade(bandPx: Float, above: () -> Boolean, below: () -> Boolean): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val stops = peekFadeStops(size.height, bandPx, above(), below())
            drawRect(Brush.verticalGradient(*stops.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray()), blendMode = BlendMode.DstIn)
        }

/**
 * Selene's AchievementsHub: every game's achievements together, like a console's trophy screen. The trophies earned and
 * by grade at the top right, then every game as a row (its picture, name and store, its share and trophies); the focused
 * game's art large behind, dark at the left and toward the foot. The latest unlocks are on each game's own screen, as in
 * Selene. A opens that game's list, Y changes the order, B goes back.
 */
@Composable
fun AchievementsHubScreen(controller: ShellController, entry: BackStackEntry) {
    val hub = controller.achievementsHub
    val state by hub.state.collectAsStateWithLifecycle()
    val retroAccount by controller.deps.retro.state.collectAsStateWithLifecycle()
    LaunchedEffect(hub, retroAccount) { hub.load() }
    val library by controller.deps.library.games.collectAsStateWithLifecycle()
    val metadata by controller.deps.metadata.all.collectAsStateWithLifecycle()
    var sort by remember { mutableStateOf(HubMemory.sort) }
    val sets = remember(state.sets, sort) { sort.apply(state.sets) }
    // kept for Back from a game's achievements
    var row by rememberSaveable { mutableIntStateOf(0) }
    val focusedSet = sets.getOrNull(row.coerceIn(0, (sets.size - 1).coerceAtLeast(0)))
    val gamesById = remember(library, metadata) { library.associate { it.id to GameView(it, metadata[it.id]) } }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> {
                (row + if (action == InputAction.DOWN) 1 else -1).takeIf { it in sets.indices }?.let {
                    row = it
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            // (Selene's NextOrder: nothing to order with one game)
            InputAction.ALT -> if (sets.size > 1) {
                sort = HubSort.entries[(sort.ordinal + 1) % HubSort.entries.size]
                HubMemory.sort = sort
                row = 0
                controller.sounds.play(UiSound.MOVE)
            }
            InputAction.CONFIRM -> focusedSet?.let {
                controller.sounds.play(UiSound.CONFIRM)
                controller.navigate(Destination.Achievements(it.gameId))
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = buildList {
                if (sets.size > 1) add(Hint(InputAction.ALT, "Order"))
                if (focusedSet != null) add(Hint(InputAction.CONFIRM, "Open"))
            },
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.96f))) {
        HubHero(focusedSet?.let { gamesById[it.gameId]?.heroArt })
        // Selene's veils over it: dark at the left easing off to the right, and fading into the scrim toward the foot
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to colors.scrimAt(0.94f), 0.5f to colors.scrimAt(0.72f), 1f to colors.scrimAt(0.35f)),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to colors.scrimAt(0f), 1f to colors.scrimAt(0.9f))))

        Column(Modifier.padding(start = (96f * k).su, top = (56f * k).su)) {
            LText("Achievements", type.title.copy(fontSize = scale.sp(44f * k), fontWeight = FontWeight.SemiBold))
            val refused = state.playerError
            val line = when {
                retroAccount !is RaAccountState.SignedIn -> "Sign in to RetroAchievements in Settings."
                state.running -> "Checking your games… ${state.checked} of ${state.total}"
                refused != null -> refused
                sets.isEmpty() -> "No achievements found for your games."
                // the totals are at the top right
                else -> null
            }
            if (line != null) {
                LText(
                    line,
                    type.bodyLarge.copy(fontSize = scale.sp(20f * k)),
                    Modifier.padding(start = 2.su, top = (6f * k).su).widthIn(max = (1100f * k).su).testTag(HUB_STATUS_TAG),
                    maxLines = 3,
                    color = colors.inkAt(0.65f),
                    wholeWords = true,
                )
            }
            if (state.running && state.total > 0) {
                Box(Modifier.padding(top = (10f * k).su).width((420f * k).su).height((4f * k).su).background(colors.inkAt(0.15f), RoundedCornerShape(2.su))) {
                    val fill by animateFloatAsState(state.checked.toFloat() / state.total, tween(300), label = "hubCheck")
                    Box(Modifier.width((420f * k * fill).su).height((4f * k).su).background(colors.focus, RoundedCornerShape(2.su)))
                }
            }
        }
        if (sets.isNotEmpty()) {
            HubTotals(sets, k, Modifier.align(Alignment.TopEnd).padding(top = (62f * k).su, end = (96f * k).su))
            LText("Your games", type.bodyStrong.copy(fontSize = scale.sp(21f * k)), Modifier.padding(start = (98f * k).su, top = (HUB_GAMES_TOP * k).su))
            // the order at the right above the list (Y goes round them)
            if (sets.size > 1) {
                LText(
                    sort.label,
                    type.bodySmall.copy(fontSize = scale.sp(17f * k)),
                    Modifier.align(Alignment.TopEnd).padding(top = ((HUB_GAMES_TOP + 3f) * k).su, end = (100f * k).su).tapAction(InputAction.ALT),
                    color = colors.inkAt(0.75f),
                )
            }
            HubGameList(sets, gamesById, row, k, Modifier.padding(start = (96f * k).su, top = (HUB_LIST_TOP * k).su)) { row = it }
        }
    }
}

private class HeroLayer(val id: Int, val url: String) {
    val alpha = Animatable(0f)
    var started = false
}

/**
 * The focused game's art over the whole screen, sharp (Selene's hero): once the focus has rested, the new picture fades in
 * over the one showing when it has loaded, and the old one melts away under it; no art fades out.
 */
@Composable
private fun HubHero(url: String?) {
    val layers = remember { mutableStateListOf<HeroLayer>() }
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf<String?>(null) }
    var nextId by remember { mutableIntStateOf(0) }
    LaunchedEffect(url) {
        delay(HUB_HERO_SETTLE_MILLIS)
        if (url == shown) return@LaunchedEffect
        shown = url
        if (url == null) {
            layers.toList().forEach { layer ->
                scope.launch {
                    layer.alpha.animateTo(0f, tween(400, easing = LumenEasing.CubicOut))
                    layers.remove(layer)
                }
            }
        } else {
            layers += HeroLayer(nextId++, url)
        }
    }
    layers.forEach { layer ->
        key(layer.id) {
            ArtImage(
                layer.url,
                Modifier.fillMaxSize().graphicsLayer { alpha = layer.alpha.value },
                onLoaded = { _, _ ->
                    if (!layer.started && layers.lastOrNull() === layer) {
                        layer.started = true
                        scope.launch { layer.alpha.animateTo(HUB_HERO_ALPHA, tween(600, easing = LumenEasing.CubicOut)) }
                        layers.filter { it !== layer }.forEach { old ->
                            scope.launch {
                                old.alpha.animateTo(0f, tween(900, delayMillis = 300, easing = LumenEasing.CubicOut))
                                layers.remove(old)
                            }
                        }
                    }
                },
            )
        }
    }
}

/** Selene's totals at the top right: the trophies earned, then platinum, gold, silver and bronze. */
@Composable
private fun HubTotals(sets: List<AchievementSet>, k: Float, modifier: Modifier) {
    Row(modifier) {
        HubCount(null, sets.sumOf { it.unlocked }, "EARNED", k)
        TrophyGrade.entries.forEach { grade ->
            val count = if (grade == TrophyGrade.PLATINUM) sets.count { it.platinum } else sets.sumOf { it.earned(grade) }
            HubCount(grade, count, grade.label.uppercase(Locale.ROOT), k)
        }
    }
}

/** Selene's `Count`: the trophy (30) at the left of its number (30), the grade's name in small caps centred under them. */
@Composable
private fun HubCount(grade: TrophyGrade?, value: Int, label: String, k: Float) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    Column(Modifier.padding(start = (26f * k).su).widthIn(min = (70f * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (grade != null) TrophyIcon(grade, 30f * k, Modifier.padding(end = (8f * k).su))
            LText(value.toString(), type.figure.copy(fontSize = scale.sp(30f * k), fontWeight = FontWeight.SemiBold))
        }
        LText(label, type.microCaps.copy(fontSize = scale.sp(11f * k)), Modifier.padding(top = (4f * k).su), color = colors.inkAt(0.55f))
    }
}

/**
 * Selene's hub list: the rows glide only as far as keeps the focused one clear of the edges (220 ms), and where more rows
 * are hidden the edge fades out, the next row peeking through it.
 */
@Composable
private fun HubGameList(sets: List<AchievementSet>, games: Map<String, GameView>, focused: Int, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    val scale = Lumen.scale
    val dispatch = LocalInputDispatch.current
    var settled by remember { mutableFloatStateOf(0f) }
    val target = hubListOffset(settled, focused, sets.size)
    val shift = remember { Animatable(target) }
    LaunchedEffect(target) {
        settled = target
        shift.animateTo(target, tween(220, easing = LumenEasing.CubicOut))
    }
    val most = (sets.size * HUB_ROW_PITCH - HUB_LIST_HEIGHT).coerceAtLeast(0f)
    // the rows drawn: those in sight (recomposed only when the list crosses a row, not every frame of a glide)
    val firstInSight by remember { derivedStateOf { (shift.value / HUB_ROW_PITCH).toInt() } }
    val rowsInSight = (HUB_LIST_HEIGHT / HUB_ROW_PITCH).toInt() + 1
    Box(
        modifier
            .width(((scale.viewWidthSu / k - 192f) * k).su)
            .height((HUB_LIST_HEIGHT * k).su)
            // touch: a drag steps the focus a game at a time (the list glides to it as for Up / Down)
            .swipeSteps(horizontal = false, stepPx = scale.px(HUB_ROW_PITCH * k)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
            .clipToBounds()
            .peekFade(scale.px(PEEK_BAND * k), above = { shift.value > 2f }, below = { most - shift.value > 2f }),
    ) {
        sets.forEachIndexed { i, set ->
            if (i < firstInSight - 1 || i > firstInSight + rowsInSight) return@forEachIndexed
            key(set.gameId) {
                HubGameRow(set, games[set.gameId], i == focused, k, Modifier.graphicsLayer { translationY = (i * HUB_ROW_PITCH - shift.value) * k * scale.pxPerSu }.tapToFocus(i == focused, onFocus = { onTap(i) }))
            }
        }
    }
}

/**
 * Selene's hub rows: the game's square art (else its cover) at the left, its name and store, then the share with a short
 * line under it and the trophies by grade; glass at rest, deeper glass with a focus-coloured edge when focused.
 */
@Composable
private fun HubGameRow(set: AchievementSet, game: GameView?, on: Boolean, k: Float, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val shape = Lumen.shapes.settingsRow
    Row(
        modifier
            .testTag("$HUB_ROW_TAG${set.gameId}")
            .fillMaxWidth()
            .height((HUB_ROW_HEIGHT * k).su)
            .background(colors.glassAt(if (on) 0.9f else 0.55f), shape)
            .focusGlow(on, fill = false)
            // Selene's padding, inside its 2-wide edge
            .padding(start = (16f * k).su, end = (28f * k).su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size((96f * k).su).clip(Lumen.shapes.iconTile).background(colors.inkAt(0.08f))) {
            (game?.tileArt)?.let { ArtImage(it, Modifier.fillMaxSize(), decodeWidth = scale.px(192f * k).toInt(), decodeHeight = scale.px(192f * k).toInt()) }
        }
        Column(Modifier.weight(1f).padding(start = (20f * k).su)) {
            LText(game?.title ?: set.title, type.bodyStrong.copy(fontSize = scale.sp(25f * k), fontWeight = FontWeight.SemiBold), maxLines = 1)
            game?.entry?.source?.label()?.let { store ->
                Box(
                    Modifier.padding(top = (6f * k).su)
                        .border(scale.strokeDp(1f), colors.inkAt(0.35f), Lumen.shapes.chip)
                        .padding(start = (7f * k).su, end = (7f * k).su, top = (1f * k).su, bottom = (2f * k).su),
                ) {
                    LText(store, type.microCaps.copy(fontSize = scale.sp(14f * k), fontWeight = FontWeight.SemiBold), color = colors.ink70)
                }
            }
        }
        // the share: 150 wide and 26 before the trophies, its line 130 wide under it (filled up to 126)
        Column(Modifier.padding(end = (26f * k).su).width((150f * k).su), horizontalAlignment = Alignment.End) {
            LText("${(set.share * 100).toInt()}%", type.headline.copy(fontSize = scale.sp(34f * k), fontWeight = FontWeight.Normal))
            Box(Modifier.padding(start = (20f * k).su, top = (4f * k).su).fillMaxWidth().height((3f * k).su).background(colors.inkAt(0.2f), RoundedCornerShape(2.su))) {
                Box(Modifier.width((126f * k * set.share).coerceAtLeast(2f).su).height((3f * k).su).background(if (set.platinum) colors.accent else colors.ink, RoundedCornerShape(2.su)))
            }
        }
        TrophyGrade.entries.forEach { grade ->
            val platinum = grade == TrophyGrade.PLATINUM
            Row(Modifier.width(((if (platinum) 70f else 96f) * k).su), verticalAlignment = Alignment.CenterVertically) {
                TrophyIcon(grade, 32f * k, Modifier.graphicsLayer { alpha = if (platinum && !set.platinum) 0.25f else 1f })
                if (!platinum) {
                    LText(set.earned(grade).toString(), type.label.copy(fontSize = scale.sp(21f * k)), Modifier.padding(start = (6f * k).su), color = colors.inkAt(0.85f))
                }
            }
        }
    }
}
