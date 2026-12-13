package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.ui.StripFit
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.home.theme.forLogoFallback
import dev.odinportal.lumen.home.ui.clipToMargins
import dev.odinportal.lumen.home.ui.MarginBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.media.SongGame
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ScreenFocus
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenColors
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ActionPill
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.BackgroundStage
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.MediaTile
import dev.odinportal.lumen.home.ui.PlayGlyph
import dev.odinportal.lumen.home.ui.Stat
import dev.odinportal.lumen.home.ui.StatRow
import dev.odinportal.lumen.home.ui.StatusChip
import dev.odinportal.lumen.home.ui.label
import kotlin.math.abs
import kotlin.math.roundToInt

object DetailsKeys {
    const val PLAY = "details:play"
    const val OPTIONS = "details:options"
    val PILLS = listOf(PLAY, OPTIONS)
    const val ACHIEVEMENTS_STAT = "details:achievements"
    const val TITLE = "details:title"
    const val ACTIVITY = "details:activity"
    fun media(index: Int) = "details:media:$index"
    fun capture(index: Int) = "details:capture:$index"
    fun more(index: Int) = "details:more:$index"
}

private const val LOGO_MAX_WIDTH = 680f
private const val TITLE_MAX_WIDTH = 1100f
/** Selene: band 1 at 720 of 1080; the top block (96 + 604) ends 20 above it. */
private const val DETAILS_BAND_FROM_FOOT = 360f
private const val DETAILS_TOP_GAP = 20f
private const val DETAILS_GLIDE_MILLIS = 320
private const val DETAILS_FOOT_HEIGHT = 150f
private const val DESCRIPTION_MAX_HEIGHT = 130f

/** Where the description's edge fades end (fractions of its height), and how fast they come and go. */
private const val DESCRIPTION_TOP_FADE = 0.18f
private const val DESCRIPTION_BOTTOM_FADE = 0.72f
private const val DESCRIPTION_FADE_MILLIS = 180

/** Selene's page entrance (`DetailsStage.Enter`): a 280 ms fade while the content rises 22 su; it closes in 260. */
internal const val DETAILS_ENTER_MILLIS = 280
internal const val DETAILS_CLOSE_MILLIS = 260
private const val DETAILS_ENTER_RISE = 22f

/** Bands below the one in view blur 5 su and fade towards their foot over 118 su, in 260 ms (`DetailsStage.Blur`). */
private const val BAND_VEIL_MILLIS = 260
private const val BAND_VEIL_BLUR = 5f
private const val BAND_VEIL_DEPTH = 118f
private const val BAND_VEIL_TOP_ALPHA = 0xE0 / 255f

/** su a second with the stick all the way (Selene's description `TopSpeed`). */
private const val DESCRIPTION_STICK_TOP_SPEED = 240f

/** RELEASED is omitted without a date, as on Selene's page; COMPATIBILITY (GameNative's list) when it's known. */
internal fun detailsStats(game: GameView, sourcePackage: String?, compat: dev.odinportal.lumen.core.library.GameNativeVerdict? = null): List<Stat> = listOfNotNull(
    Stat("Playtime", formatPlaytime(game.entry.totalPlayMillis)),
    Stat("Last played", formatLastPlayed(game.entry.lastPlayedAtMillis)),
    game.meta?.releaseDate?.takeIf { it.isNotBlank() }?.let { Stat("Released", releaseDay(it)) },
    sourceStat("Platform", game.entry.source, sourcePackage, game.entry.launchExtras[Emulation.EXTRA_SYSTEM], game.entry.id),
    compatibilityStat(compat),
)

/** Selene's game page (`GameDetails.xaml`, `DetailsStage.cs`): hero, logo, people, actions, stats, genres, description, media band. */
@Composable
fun DetailsScreen(controller: ShellController, entry: BackStackEntry, gameId: String) {
    val deps = controller.deps
    val games by deps.library.games.collectAsStateWithLifecycle()
    val hiddenGames by deps.libraryActions.hiddenGames.collectAsStateWithLifecycle()
    val metadata by deps.metadata.all.collectAsStateWithLifecycle()
    val game by remember(gameId) {
        derivedStateOf {
            val found = games.firstOrNull { it.id == gameId } ?: hiddenGames.firstOrNull { it.id == gameId }
            found?.let { GameView(it, metadata[gameId]) }
        }
    }
    val focus = rememberScreenFocus(entry)
    val focusManager = LocalFocusManager.current
    val scale = Lumen.scale
    val type = Lumen.typography

    InitialFocus(focus, game == null) { listOf(DetailsKeys.PLAY) }
    val achievements by detailsAchievements(controller, gameId)
    val songGame = game?.let { SongGame(it.id, it.title, listOfNotNull(it.meta?.developer, it.meta?.publisher)) }
    LaunchedEffect(songGame) { controller.music.select(songGame) }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.CONFIRM -> focus.activateFocused() || run { game?.let { controller.launch(it.entry) }; true }
            // Selene's Y: the game's achievements, when there are some to show (the hint says so)
            InputAction.ALT -> achievements != null && game != null && run { controller.navigate(Destination.Achievements(gameId)); true }
            InputAction.UP, InputAction.DOWN, InputAction.LEFT, InputAction.RIGHT ->
                focusManager.moveOrEnsure(action, focus, listOf(DetailsKeys.PLAY))
            else -> false
        }
    }
    val key = focus.focusedKey
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = (if (game != null && achievements != null) listOf(Hint(InputAction.ALT, "Achievements")) else emptyList()) + when {
                game == null -> emptyList()
                key == null || key == DetailsKeys.PLAY ->
                    listOf(Hint(InputAction.CONFIRM, game?.entry?.takeIf { !controller.isRunning(it) }?.let { if (it.hostOffline) PC_OFFLINE else if (it.installState == dev.odinportal.lumen.core.library.InstallState.NOT_INSTALLED) "Install" else null } ?: "Play"))
                key.startsWith("details:media:") -> listOf(Hint(InputAction.CONFIRM, "View"))
                else -> listOf(Hint(InputAction.CONFIRM, "Select"))
            },
        ),
    )

    val dispatch = LocalInputDispatch.current
    // touch: a drag up or down the page is Up / Down (Play, then each band), so the page glides as for the D-pad
    Box(Modifier.fillMaxSize().swipeSteps(horizontal = false, stepPx = scale.px(PAGE_SWIPE_SU)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }) {
        BackgroundStage(game, Lumen.motion.backdrop) {
            val brushes = Lumen.brushes
            Box(Modifier.fillMaxSize().background(brushes.detailsVignetteLeft))
            Box(Modifier.fillMaxSize().background(brushes.detailsVignetteBottom))
            Box(Modifier.fillMaxSize().background(detailsRadialVignette(Lumen.colors.scrim)))
        }
        val shown = game
        if (shown == null) {
            Column(Modifier.padding(start = LumenSpacing.DETAILS_LEFT.su, top = LumenSpacing.DETAILS_TOP.su)) {
                LText("This game is no longer in your library", type.headlineQuiet, maxLines = 2)
            }
            return@Box
        }
        // Selene's page (`GameDetails.xaml`): the top block at (110, 96), 1060 wide; the screenshots band at 720 (360 above
        // the foot), or 20 under the top block when that ends lower (a larger UI size); a foot shade under the hints. Down
        // into a band the page glides up just enough to show it whole above the hints (`DetailsStage.Glide`, 320 ms).
        val logoSlot = if (scale.viewHeightSu >= 1000f) 180f else 140f
        val rise = detailsEntranceRise()
        val bandBottomPx = remember { mutableFloatStateOf(0f) }
        val bandTopPx = remember { mutableFloatStateOf(0f) }
        val mediaHeightPx = remember { mutableFloatStateOf(0f) }
        val capturesHeightPx = remember { mutableFloatStateOf(0f) }
        val inMedia = key?.startsWith("details:media:") == true
        val inCaptures = key?.startsWith("details:capture:") == true
        val inMore = key?.startsWith("details:more:") == true
        val inBand = inMedia || inCaptures || inMore
        // the band in view (Play shows the first one whole, as the screenshots do): the bands under it are veiled
        val zone = when {
            inMore -> 3
            inCaptures -> 2
            else -> 1
        }
        // (each band glides up just enough to show itself whole: the screenshots, the captures under them, then more like it)
        val shownBottom = when {
            inMedia -> bandTopPx.floatValue + mediaHeightPx.floatValue
            inCaptures -> bandTopPx.floatValue + mediaHeightPx.floatValue + capturesHeightPx.floatValue
            else -> bandBottomPx.floatValue
        }
        val visibleBottomPx = scale.px(scale.viewHeightSu - LumenSpacing.HINT_BAR_HEIGHT - LumenSpacing.S14)
        // one animated offset (two animations multiplied together overshot and came back: the page bounced)
        val lift by animateFloatAsState(
            if (inBand) (shownBottom - visibleBottomPx).coerceAtLeast(0f) else 0f,
            Lumen.motion.fade(DETAILS_GLIDE_MILLIS),
            label = "detailsGlide",
        )
        Box(Modifier.fillMaxSize()) {
            Layout(
                content = {
                    Column(
                        Modifier
                            .padding(start = LumenSpacing.DETAILS_LEFT.su)
                            .width(LumenSpacing.DETAILS_WIDTH.su),
                    ) {
                        DetailsHeader(shown, logoSlot)
                        Spacer(Modifier.height(LumenSpacing.S26.su))
                        Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S14.su)) {
                            ActionPill(
                                label = when {
                                    controller.isRunning(shown.entry) -> "Resume"
                                    shown.entry.hostOffline -> PC_OFFLINE
                                    shown.entry.installState == dev.odinportal.lumen.core.library.InstallState.NOT_INSTALLED -> "Install"
                                    else -> "Play"
                                },
                                focus = focus,
                                key = DetailsKeys.PLAY,
                                onActivate = { controller.launch(shown.entry) },
                                minWidthSu = 200f,
                            )
                            // Selene's GameDetails: Play and Game options (favourite and hidden live there)
                            ActionPill(
                                label = "Game options",
                                focus = focus,
                                key = DetailsKeys.OPTIONS,
                                onActivate = { controller.navigate(Destination.GameOptions(shown.id)) },
                                minWidthSu = 200f,
                            )
                        }
                        Spacer(Modifier.height(LumenSpacing.S26.su))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatRow(detailsStats(shown, controller.deps.sourceApps.packageName(shown.entry.source), rememberGameNativeVerdict(controller.deps.gameNativeCompat, shown.id)))
                            achievements?.let { (unlocked, total) -> AchievementsStat(unlocked, total) }
                        }
                        val genres = shown.meta?.genres.orEmpty()
                        if (genres.isNotEmpty()) {
                            Spacer(Modifier.height(LumenSpacing.S22.su))
                            Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S8.su)) {
                                genres.take(4).forEach { StatusChip(it, Lumen.colors.ink85) }
                            }
                        }
                        Spacer(Modifier.height(LumenSpacing.S18.su))
                        DetailsDescription(shown.meta?.description, controller)
                    }
                    Column {
                        Column(Modifier.onSizeChanged { mediaHeightPx.floatValue = it.height.toFloat() }) {
                            MediaBand(shown, focus) { index -> controller.navigate(Destination.Viewer(shown.id, index)) }
                        }
                        // band 2: your captures of it, and beside them (on the right) your activity with it
                        Box(Modifier.fillMaxWidth().bandVeil(below = zone < 2).onSizeChanged { capturesHeightPx.floatValue = it.height.toFloat() }) {
                            Column { CapturesBand(controller, shown, focus) }
                            // beside the captures on the right; with no captures band (no access yet) it starts at the
                            // left margin like the bands above and below it (QA 2026-12-05)
                            val capturesShown = controller.captures.state.collectAsStateWithLifecycle().value is dev.odinportal.lumen.home.media.CaptureState.Loaded
                            ActivityPanel(
                                shown,
                                games,
                                if (capturesShown) {
                                    Modifier.align(Alignment.TopEnd).padding(top = LumenSpacing.S22.su, end = LumenSpacing.DETAILS_LEFT.su)
                                } else {
                                    Modifier.align(Alignment.TopStart).padding(top = LumenSpacing.S22.su, start = LumenSpacing.DETAILS_LEFT.su)
                                },
                            )
                        }
                        Column(Modifier.bandVeil(below = zone < 3)) { MoreLikeThis(controller, shown, games, metadata, focus) }
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    translationY = -lift + scale.px(DETAILS_ENTER_RISE) * rise.value
                },
            ) { measurables, constraints ->
                val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
                val top = measurables[0].measure(loose)
                val band = measurables[1].measure(loose)
                val topY = scale.px(LumenSpacing.DETAILS_TOP).roundToInt()
                val bandY = maxOf(
                    topY + top.height + scale.px(DETAILS_TOP_GAP).roundToInt(),
                    scale.px(scale.viewHeightSu - DETAILS_BAND_FROM_FOOT).roundToInt(),
                )
                bandBottomPx.floatValue = (bandY + band.height).toFloat()
                bandTopPx.floatValue = bandY.toFloat()
                layout(constraints.maxWidth, constraints.maxHeight) {
                    top.place(0, topY)
                    band.place(0, bandY)
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(DETAILS_FOOT_HEIGHT.su)
                    .background(detailsFoot(Lumen.colors)),
            )
        }
    }
}

/**
 * 1 to 0 while the page first comes up (Selene's 22 su rise with the 280 ms fade), read only in a graphics layer. Once per
 * visit: coming back from Game options or the viewer it is already in place.
 */
@Composable
private fun detailsEntranceRise(): State<Float> {
    val reduced = Lumen.motion.reduced
    var risen by rememberSaveable { mutableStateOf(false) }
    val rise = remember { Animatable(if (risen || reduced) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (risen) return@LaunchedEffect
        risen = true
        rise.animateTo(0f, androidx.compose.animation.core.tween(DETAILS_ENTER_MILLIS, easing = dev.odinportal.lumen.home.theme.LumenEasing.CubicOut))
    }
    return rise.asState()
}

/**
 * A band below the one in view (`DetailsStage.Blur`/`Fade`): blurred 5 su and fading from 88 % at its top to nothing
 * 118 su down; the band in view has no effect at all. Animated in the layer only (no recomposition per frame).
 */
@Composable
private fun Modifier.bandVeil(below: Boolean): Modifier {
    val veil = animateFloatAsState(if (below) 1f else 0f, Lumen.motion.fade(BAND_VEIL_MILLIS), label = "bandVeil")
    val scale = Lumen.scale
    val blurPx = scale.px(BAND_VEIL_BLUR)
    val depthPx = scale.px(BAND_VEIL_DEPTH)
    return graphicsLayer {
        val v = veil.value
        val radius = blurPx * v
        renderEffect = if (radius >= 0.5f) BlurEffect(radius, radius, TileMode.Decal) else null
        compositingStrategy = if (v > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val v = veil.value
        if (v > 0f) {
            val top = Color.Black.copy(alpha = 1f - v * (1f - BAND_VEIL_TOP_ALPHA))
            val foot = Color.Black.copy(alpha = 1f - v)
            drawRect(Brush.verticalGradient(0f to top, 1f to foot, startY = 0f, endY = depthPx), blendMode = BlendMode.DstIn)
        }
    }
}

/**
 * This game's unlocked and total achievements (Steam's, as on its achievements screen), or null while unknown: not a
 * Steam game, signed out, Steam unreachable, the player's unlocks private, or a game without any. From the hub when it
 * has read them already.
 */
@Composable
internal fun detailsAchievements(controller: ShellController, gameId: String): State<Pair<Int, Int>?> {
    val library by controller.deps.library.games.collectAsStateWithLifecycle()
    val rom = remember(library, gameId) { library.firstOrNull { it.id == gameId }?.let(dev.odinportal.lumen.core.retro.RomRef::of) }
    if (rom != null) return romAchievements(controller, rom)
    val appId = achievementAppIdOf(gameId)
    val account by controller.deps.steam.state.collectAsStateWithLifecycle()
    val signedIn = account is dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn
    return produceState<Pair<Int, Int>?>(null, appId, signedIn) {
        if (appId == null || !signedIn) {
            value = null
            return@produceState
        }
        val known = controller.achievementsHub.state.value.sets.firstOrNull { it.gameId == gameId }
        value = if (known != null) {
            known.unlocked to known.total
        } else {
            try {
                val fetched = controller.deps.steam.achievements(appId)
                if (fetched.playerKnown && fetched.items.isNotEmpty()) fetched.items.count { it.unlocked } to fetched.items.size else null
            } catch (e: java.io.IOException) {
                null
            }
        }
    }
}

/**
 * A ROM's RetroAchievements progress (unlocked, total) when signed in and RetroAchievements has the game, else null; the
 * last read shows at once while it is read again.
 */
@Composable
private fun romAchievements(controller: ShellController, rom: dev.odinportal.lumen.core.retro.RomRef): State<Pair<Int, Int>?> {
    val retro = controller.deps.retro
    val account by retro.state.collectAsStateWithLifecycle()
    val signedIn = account is dev.odinportal.lumen.core.retro.RaAccountState.SignedIn
    return produceState(retro.cached(rom.libraryId)?.takeIf { signedIn && it.total > 0 }?.let { it.unlocked to it.total }, rom, signedIn) {
        if (!signedIn) {
            value = null
            return@produceState
        }
        value = try {
            retro.progress(rom)?.takeIf { it.total > 0 }?.let { it.unlocked to it.total }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            // an unreadable ROM or an odd answer is "no progress", never a crash (issue 3)
            value
        }
    }
}

/**
 * Selene's Achievements stat (`GameDetails.xaml` SeleneAchievementsStat), after the platform: a divider, the caption, a
 * trophy (gold once all are unlocked), "n / total" and a 150 x 4 bar.
 */
@Composable
private fun AchievementsStat(unlocked: Int, total: Int) {
    val colors = Lumen.colors
    val type = Lumen.typography
    Box(
        Modifier
            .padding(horizontal = LumenSpacing.S26.su)
            .width(Lumen.strokes.divider)
            .height(40.su)
            .background(colors.ink25),
    )
    Column(Modifier.testTag(DetailsKeys.ACHIEVEMENTS_STAT)) {
        LText("ACHIEVEMENTS", type.microCaps)
        Spacer(Modifier.height(LumenSpacing.S2.su))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val complete = total > 0 && unlocked >= total
            LumenIconImage(LumenIcon.ACHIEVEMENTS, if (complete) colors.fixed.gold else colors.accent, Modifier.size(21.su))
            Spacer(Modifier.width(8.su))
            LText("$unlocked", type.bodyStrong)
            LText(" / $total", type.bodyStrong, color = colors.ink60)
        }
        Spacer(Modifier.height(6.su))
        val share = if (total == 0) 0f else (unlocked.toFloat() / total).coerceIn(0f, 1f)
        Box(Modifier.width(150.su).height(4.su).background(colors.ink25, Lumen.shapes.circle)) {
            if (share > 0f) Box(Modifier.fillMaxWidth(share).height(4.su).background(colors.accent, Lumen.shapes.circle))
        }
    }
}

@Composable
private fun DetailsHeader(game: GameView, logoSlot: Float) {
    val scale = Lumen.scale
    val type = Lumen.typography
    val logo = game.logoArt
    // the logo up to 680 wide; the name in its place two lines up to Selene's 1100 (GameDetails.xaml), its foot where the
    // logo's is and a second line rising above the slot rather than cut to one
    Box(Modifier.height(logoSlot.su).widthIn(max = TITLE_MAX_WIDTH.su), contentAlignment = Alignment.BottomStart) {
        val title = @Composable {
            LText(
                game.title,
                type.detailsTitle.forLogoFallback(game.entry.source),
                Modifier.testTag(DetailsKeys.TITLE).wrapContentHeight(Alignment.Bottom, unbounded = true),
                maxLines = 2,
            )
        }
        if (logo != null) {
            dev.odinportal.lumen.home.ui.GameLogo(
                logo,
                Modifier.height(logoSlot.su).width(LOGO_MAX_WIDTH.su),
                alignment = Alignment.BottomStart,
                fallback = title,
            )
        } else {
            title()
        }
    }
    // Selene: the developers, then the Critics and Players scores, 16 under the logo (GameDetails.xaml:193-221)
    val developer = game.meta?.developer?.takeIf { it.isNotBlank() }
    val scores = scoreChips(game.meta?.criticScore, game.meta?.communityScore)
    if (developer != null || scores.isNotEmpty()) {
        Spacer(Modifier.height(16.su))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (developer != null) {
                LText(developer, type.bodySmall, Modifier.padding(end = 18.su), color = Lumen.colors.inkAt(0.9f))
            }
            scores.forEach { (label, score) -> ScoreChip(label, score) }
        }
    }
}

/** Selene's score chips, in order, each only when its score is known: "Critics" then "Players". */
internal fun scoreChips(critics: Int?, players: Int?): List<Pair<String, Int>> =
    listOfNotNull(critics?.let { "Critics" to it }, players?.let { "Players" to it })

/** `SeleneScoreBadge`: glass, a hairline, radius 10, padding 10/3/12/4; the label quiet, the score semibold, 15 su. */
@Composable
private fun ScoreChip(label: String, score: Int) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shape = Lumen.shapes.chip
    Row(
        Modifier
            .padding(end = 10.su)
            .background(colors.glassAt(0.86f), shape)
            .border(Lumen.strokes.hairline, colors.ink15, shape)
            .padding(start = 10.su, top = 3.su, end = 12.su, bottom = 4.su)
            .testTag("details:score:$label"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LText(label, type.caption.copy(color = colors.ink60))
        LText(" $score", type.caption.copy(color = colors.ink, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
    }
}

/**
 * At most 130 su (five lines), the last fading out (`GameDetails.xaml:340-352`, mask 72 % to 100 %). The right stick
 * scrolls it from anywhere on the page, smoothly and faster the further it's pushed (Selene's `StickScroll`).
 */
@Composable
private fun DetailsDescription(description: String?, controller: ShellController) {
    val type = Lumen.typography
    val text = description?.let(::plainDescription)?.takeIf { it.isNotBlank() }
    if (text == null) {
        LText("No description for this game yet.", type.bodySmall, color = Lumen.colors.ink60)
        return
    }
    val scroll = rememberScrollState()
    // the edges fade only where there is more to read (user, 2026-12-07: a short description, all shown, faded its last
    // line and looked cut off): the bottom while more is below, the top once scrolled
    val motion = Lumen.motion
    val fadeBottom by androidx.compose.animation.core.animateFloatAsState(if (scroll.canScrollForward) 1f else 0f, motion.tween(DESCRIPTION_FADE_MILLIS), label = "descFadeBottom")
    val fadeTop by androidx.compose.animation.core.animateFloatAsState(if (scroll.canScrollBackward) 1f else 0f, motion.tween(DESCRIPTION_FADE_MILLIS), label = "descFadeTop")
    val topSpeedPx = Lumen.scale.px(DESCRIPTION_STICK_TOP_SPEED)
    LaunchedEffect(text) { scroll.scrollTo(0) }
    LaunchedEffect(scroll, topSpeedPx) {
        snapshotFlow { controller.rightStickY != 0f }.collect { pushed ->
            if (!pushed) return@collect
            var velocity = 0f
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                val dt = if (last == 0L) 0f else minOf(0.05f, (now - last) / 1e9f)
                last = now
                val y = controller.rightStickY
                val want = y * abs(y) * topSpeedPx
                velocity += (want - velocity) * minOf(1f, dt * 12f)
                if (abs(velocity) < 2f && abs(want) < 1f) break
                scroll.dispatchRawDelta(velocity * dt)
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = DESCRIPTION_MAX_HEIGHT.su)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (fadeTop > 0f || fadeBottom > 0f) {
                    val fade = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 1f - fadeTop),
                        DESCRIPTION_TOP_FADE to Color.Black,
                        DESCRIPTION_BOTTOM_FADE to Color.Black,
                        1f to Color.Black.copy(alpha = 1f - fadeBottom),
                    )
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            }
            // touch: the text follows a drag (as the right stick scrolls it)
            .draggable(rememberDraggableState { scroll.dispatchRawDelta(-it) }, Orientation.Vertical)
            .verticalScroll(scroll, enabled = false),
    ) {
        LText(text, type.bodySmall, Modifier.fillMaxWidth().padding(end = 26.su), maxLines = Int.MAX_VALUE, color = Lumen.colors.ink82)
    }
}

/** Store descriptions arrive as HTML: tags dropped, breaks and paragraphs kept as line breaks, entities decoded. */
internal fun plainDescription(html: String): String {
    val withBreaks = html.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</h\\d>"), "\n")
    val stripped = withBreaks.replace(Regex("<[^>]+>"), "")
    val decoded = stripped
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
    return decoded.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

/**
 * Selene's first band (`DetailsStage.FillShots`): up to six of the game's screenshots, 272 x 153, 20 apart, rising in one
 * after another; A opens the viewer at that picture.
 */
@Composable
private fun MediaBand(game: GameView, focus: ScreenFocus, onOpen: (Int) -> Unit) {
    val shots = game.screenshots.take(DETAILS_MAX_SHOTS)
    if (shots.isEmpty()) return
    val type = Lumen.typography
    LText("Screenshots", type.panelTitle, Modifier.padding(start = LumenSpacing.DETAILS_LEFT.su))
    Spacer(Modifier.height(LumenSpacing.S14.su))
    val shotWidth = detailsBandWidth(DETAILS_SHOT_WIDTH, DETAILS_SHOT_GAP)
    SymmetricBand {
    LazyRow(
        modifier = Modifier.fillMaxWidth().detailsBandClip().bandSwipe(focus, "details:media:", shotWidth + DETAILS_SHOT_GAP),
        userScrollEnabled = false,
        contentPadding = PaddingValues(horizontal = LumenSpacing.DETAILS_LEFT.su, vertical = LumenSpacing.S8.su),
        horizontalArrangement = Arrangement.spacedBy(DETAILS_SHOT_GAP.su),
    ) {
        itemsIndexed(shots, key = { index, uri -> "$index:$uri" }) { index, uri ->
            Rising(delayMillis = index * 40, fromSu = 10f, millis = 240) {
                MediaTile(
                    model = uri,
                    widthSu = shotWidth,
                    heightSu = DETAILS_SHOT_HEIGHT,
                    focus = focus,
                    focusKey = DetailsKeys.media(index),
                    onActivate = { onOpen(index) },
                    focusScale = 1.05f,
                )
            }
        }
    }
    }
}

/** A Details band's item width: whole items between the page's equal left and right margins (see [StripFit]). */
@Composable
private fun detailsBandWidth(preferredSu: Float, gapSu: Float): Float =
    StripFit.itemWidth(Lumen.scale.viewWidthSu - 2f * LumenSpacing.DETAILS_LEFT, preferredSu, gapSu)

/** Draws a band only between the page's margins (and its focus rings). */
@Composable
private fun Modifier.detailsBandClip(): Modifier =
    clipToMargins(Lumen.scale.px(LumenSpacing.DETAILS_LEFT), Lumen.scale.px(STRIP_RING_SU))

/** A focused item in a band scrolls in only to the page margin, never under the clipped edge. */
@Composable
private fun SymmetricBand(content: @Composable () -> Unit) {
    val edgePx = Lumen.scale.px(LumenSpacing.DETAILS_LEFT)
    val spec = remember(edgePx) { MarginBringIntoViewSpec(edgePx) }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

private const val DETAILS_MAX_SHOTS = 6
private const val DETAILS_SHOT_WIDTH = 272f
private const val DETAILS_SHOT_HEIGHT = 153f
private const val DETAILS_SHOT_GAP = 20f

/**
 * Selene's Captures band on a game's page (`DetailsStage.FillCaptures`): this game's newest captures, or one quiet tile
 * that says there are none yet and opens Captures. A capture opens full screen; B comes back here.
 */
@Composable
private fun CapturesBand(controller: ShellController, game: GameView, focus: ScreenFocus) {
    val state by controller.captures.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { controller.captures.refresh() }
    val loaded = state as? dev.odinportal.lumen.home.media.CaptureState.Loaded ?: return
    val mine = remember(loaded, game.id) { loaded.captures.filter { it.gameId == game.id }.take(4) }
    val type = Lumen.typography
    val colors = Lumen.colors
    val shotWidth = detailsBandWidth(DETAILS_SHOT_WIDTH, DETAILS_SHOT_GAP)
    val shotHeight = DETAILS_SHOT_HEIGHT
    Spacer(Modifier.height(LumenSpacing.S22.su))
    LText("Your captures", type.panelTitle, Modifier.padding(start = LumenSpacing.DETAILS_LEFT.su))
    Spacer(Modifier.height(LumenSpacing.S14.su))
    SymmetricBand {
    LazyRow(
        modifier = Modifier.fillMaxWidth().detailsBandClip().bandSwipe(focus, "details:capture:", shotWidth + DETAILS_SHOT_GAP),
        userScrollEnabled = false,
        contentPadding = PaddingValues(horizontal = LumenSpacing.DETAILS_LEFT.su, vertical = LumenSpacing.S8.su),
        horizontalArrangement = Arrangement.spacedBy(DETAILS_SHOT_GAP.su),
    ) {
        if (mine.isEmpty()) {
            item(key = "none") {
                MediaTile(
                    model = null,
                    widthSu = shotWidth,
                    heightSu = shotHeight,
                    focus = focus,
                    focusKey = DetailsKeys.capture(0),
                    onActivate = { controller.navigate(Destination.Captures) },
                    focusScale = 1.05f,
                ) {
                    LText(
                        "No captures of this game yet",
                        type.label,
                        Modifier.align(Alignment.Center),
                        color = colors.ink60,
                    )
                }
            }
        } else {
            itemsIndexed(mine, key = { _, capture -> capture.uri }) { index, capture ->
                MediaTile(
                    model = null,
                    widthSu = shotWidth,
                    heightSu = shotHeight,
                    focus = focus,
                    focusKey = DetailsKeys.capture(index),
                    onActivate = { controller.navigate(Destination.CaptureView(capture.uri)) },
                    focusScale = 1.05f,
                ) {
                    val scale = Lumen.scale
                    val still by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, capture.uri) {
                        value = controller.captures.store.still(capture.uri, scale.px(shotWidth).roundToInt(), scale.px(shotHeight).roundToInt())
                    }
                    still?.let {
                        androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    }
                    if (capture.isVideo) {
                        Box(
                            Modifier.align(Alignment.Center).size(56.su).background(colors.scrimAt(0.6f), Lumen.shapes.circle),
                            contentAlignment = Alignment.Center,
                        ) { PlayGlyph(colors.ink) }
                    }
                }
            }
        }
    }
    }
}

/**
 * Selene's "Your activity" (`GameDetails.xaml` SeleneDetailsBand2b, `DetailsStage.FillActivity`): 510 wide on the right
 * of the captures, two by two: play time, last played, played this week, and where it stands among your most played.
 */
@Composable
private fun ActivityPanel(game: GameView, library: List<dev.odinportal.lumen.core.library.GameEntry>, modifier: Modifier) {
    val type = Lumen.typography
    val millis = game.entry.totalPlayMillis
    val last = game.entry.lastPlayedAtMillis
    val rank = remember(library, game.id) {
        if (millis == 0L) {
            "—"
        } else {
            // a Steam game once (its copies share their play time)
            fun key(id: String) = dev.odinportal.lumen.core.library.steamCopyKey(id) ?: id
            val order = library.filter { it.totalPlayMillis > 0 }.distinctBy { key(it.id) }.sortedByDescending { it.totalPlayMillis }
            val n = order.indexOfFirst { key(it.id) == key(game.id) } + 1
            if (n > 0) "#$n of ${order.size}" else "—"
        }
    }
    val week = if (last != null && last > System.currentTimeMillis() - 7L * 86_400_000) "Yes" else "Not yet"
    Column(modifier.width(510.su).testTag(DetailsKeys.ACTIVITY)) {
        LText("Your activity", type.panelTitle, Modifier.padding(bottom = 12.su))
        Row {
            ActivityFact("Playtime", playHours(millis), Modifier.weight(1f))
            ActivityFact("Last played", formatLastPlayed(last), Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.su))
        Row {
            ActivityFact("Played this week", week, Modifier.weight(1f))
            ActivityFact("Among your most played", rank, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ActivityFact(caption: String, value: String, modifier: Modifier) {
    Column(modifier) {
        LText(caption.uppercase(), Lumen.typography.microCaps)
        Spacer(Modifier.height(LumenSpacing.S2.su))
        LText(value, Lumen.typography.bodyStrong)
    }
}

/**
 * Selene's "More like this" (`DetailsStage.FillMore`): up to eight of your own games, the same developer counting 3, each
 * shared genre 1 and being installed 1; close matches (2 or more) first, then one shared thing, then the games you play
 * most. Big covers, no names; A shows that game on Spotlight.
 */
@Composable
private fun MoreLikeThis(
    controller: ShellController,
    game: GameView,
    library: List<dev.odinportal.lumen.core.library.GameEntry>,
    metadata: Map<String, dev.odinportal.lumen.core.metadata.GameMetadata>,
    focus: ScreenFocus,
) {
    val like = remember(library, metadata, game.id) { moreLikeThis(game, oneCopyPerGame(library.map { GameView(it, metadata[it.id]) })) }
    if (like.isEmpty()) return
    val type = Lumen.typography
    Spacer(Modifier.height(LumenSpacing.S22.su))
    LText("More like this", type.panelTitle, Modifier.padding(start = LumenSpacing.DETAILS_LEFT.su))
    Spacer(Modifier.height(LumenSpacing.S14.su))
    // a row that runs on past the right edge, so it's clear there is more (only screenshot bands sit between equal margins)
    val coverWidth = MORE_WIDTH_SU
    LazyRow(
        modifier = Modifier.fillMaxWidth().bandSwipe(focus, "details:more:", coverWidth + MORE_GAP_SU),
        userScrollEnabled = false,
        contentPadding = PaddingValues(horizontal = LumenSpacing.DETAILS_LEFT.su, vertical = LumenSpacing.S8.su),
        horizontalArrangement = Arrangement.spacedBy(MORE_GAP_SU.su),
    ) {
        itemsIndexed(like, key = { _, other -> other.id }) { index, other ->
            Rising(delayMillis = index * 35, fromSu = 10f, millis = 240) {
                MediaTile(
                    model = other.coverArt ?: other.tileArt,
                    widthSu = coverWidth,
                    heightSu = 280f,
                    focus = focus,
                    focusKey = DetailsKeys.more(index),
                    onActivate = {
                        controller.sounds.play(dev.odinportal.lumen.home.sound.UiSound.CONFIRM)
                        controller.showGameOnHome(other.id)
                    },
                    focusScale = 1.05f,
                ) {
                    if (other.coverArt == null && other.tileArt == null) {
                        dev.odinportal.lumen.home.ui.GeneratedCover(other.entry, Modifier.fillMaxSize(), other.meta?.dominantColor)
                    }
                }
            }
        }
    }
}

internal fun moreLikeThis(game: GameView, library: List<GameView>): List<GameView> {
    val all = library.filter { it.id != game.id && !it.title.equals(game.title, ignoreCase = true) }
    fun developers(view: GameView) = view.meta?.developer?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    val devs = developers(game)
    val genres = game.meta?.genres.orEmpty().map { it.lowercase() }.toSet()
    fun score(other: GameView): Int {
        var s = 0
        if (devs.isNotEmpty() && developers(other).any { it in devs }) s += 3
        s += other.meta?.genres.orEmpty().count { it.lowercase() in genres }
        if (other.entry.installState == dev.odinportal.lumen.core.library.InstallState.INSTALLED) s += 1
        return s
    }
    val scored = all.map { it to score(it) }
    val byScore = compareByDescending<Pair<GameView, Int>> { it.second }.thenByDescending { it.first.entry.totalPlayMillis }
    val like = scored.filter { it.second >= 2 }.sortedWith(byScore).take(MORE_LIKE_THIS).map { it.first }.toMutableList()
    if (like.size < MORE_LIKE_THIS) {
        for ((other, _) in scored.filter { it.second >= 1 && it.first !in like }.sortedWith(byScore)) {
            if (like.size >= MORE_LIKE_THIS) break
            like += other
        }
        for (other in all.filter { it !in like }.sortedByDescending { it.entry.totalPlayMillis }) {
            if (like.size >= MORE_LIKE_THIS) break
            if (other.entry.totalPlayMillis > 0) like += other
        }
    }
    return like
}

private const val MORE_LIKE_THIS = 8

/** The foot under the hints (`GameDetails.xaml` foot border): scrim 0 to 60 % at 35 %, 92 % at 60 %, 97 % at the bottom. */
private fun detailsFoot(colors: LumenColors): Brush = Brush.verticalGradient(
    0f to colors.scrimAt(0f),
    0.35f to colors.scrimAt(0x99 / 255f),
    0.6f to colors.scrimAt(0xEB / 255f),
    1f to colors.scrimAt(0xF7 / 255f),
)

/** The page's radial vignette: clear in the middle, #8C scrim at the edges (`GameDetails.xaml:143-150`). */
private fun detailsRadialVignette(scrim: Color): Brush =
    Brush.radialGradient(0.5f to Color.Transparent, 1f to scrim.copy(alpha = 0x8C / 255f))

/** A drag this long up or down the page is one step between Play and the bands. */
private const val PAGE_SWIPE_SU = 200f

/** A drag this long along a band steps one picture (a screenshot or capture and its gap; a cover in More like this). */
private const val MORE_WIDTH_SU = 200f
private const val MORE_GAP_SU = 22f

/**
 * Touch on a band: a drag along it is Left / Right from its focused picture, or focuses its first picture when the focus
 * is elsewhere. The band itself never scrolls under the finger: it follows the focus.
 */
@Composable
private fun Modifier.bandSwipe(focus: ScreenFocus, prefix: String, pitchSu: Float): Modifier {
    val dispatch = LocalInputDispatch.current
    return swipeSteps(horizontal = true, stepPx = Lumen.scale.px(pitchSu)) { step ->
        if (focus.focusedKey?.startsWith(prefix) == true) dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT) else focus.focus(prefix + "0")
    }
}
