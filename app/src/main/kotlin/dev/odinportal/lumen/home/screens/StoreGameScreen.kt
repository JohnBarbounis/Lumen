package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.tapAction
import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import dev.odinportal.lumen.home.shell.tapOutside
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.store.StoreElsewhere
import dev.odinportal.lumen.core.store.StoreFeeds
import dev.odinportal.lumen.core.store.StoreItem
import dev.odinportal.lumen.core.store.StoreLookup
import dev.odinportal.lumen.core.store.storeKey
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
import dev.odinportal.lumen.home.ui.decodePx
import dev.odinportal.lumen.home.ui.ButtonGlyph
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SeleneActionPill
import dev.odinportal.lumen.home.ui.SeleneTile
import dev.odinportal.lumen.home.ui.StoreMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MORE_W = 380f
private const val MORE_H = 214f
private const val MORE_PITCH = MORE_W + 24f
private const val MORE_LIFT = 300f
private const val SLIDE_MILLIS = 6000L

/** The game in the library this store game is (its Steam app, else its name). */
fun ownedGame(item: StoreItem, games: List<GameEntry>): GameEntry? {
    val key = storeKey(item.title)
    return games.firstOrNull { item.steamAppId != null && steamAppIdOf(it.id)?.toString() == item.steamAppId }
        ?: games.firstOrNull { key.isNotEmpty() && storeKey(it.title) == key }
}

/** Selene's main button: Play / Install when it's in your library, Get it free, See it (coming soon) or Buy on its store. */
fun storeMainLabel(item: StoreItem, owned: GameEntry?): String = when {
    owned != null -> if (owned.installState == InstallState.NOT_INSTALLED) "Install" else "Play"
    item.free -> "Get it free on ${item.storeName}"
    item.price == null -> "See it on ${item.storeName}"
    else -> "Buy on ${item.storeName}"
}

/**
 * Selene's StoreGameScreen: one game from the Store. Its screenshots fill the screen behind (dimmed on the left), with
 * the store, name, facts, price and description on the left and the main button.
 * Down: its screenshots (A shows one on the whole screen), Down again: more games from the same store. Y opens the
 * cheapest price in another store when there is one.
 */
@Composable
fun StoreGameScreen(controller: ShellController, entry: BackStackEntry, store: String, id: String) {
    val catalog = controller.deps.store ?: return
    val state by catalog.state.collectAsStateWithLifecycle()
    val library by controller.deps.library.games.collectAsStateWithLifecycle()
    val item = remember(store, id, state.lists.isEmpty()) { findStoreItem(state, store, id) } ?: return
    val owned = remember(item, library) { ownedGame(item, library) }
    val more = remember(item) { catalog.moreFrom(item) }

    val shots = remember(item) { mutableStateListOf<String>().apply { item.backdrop?.let(::add) } }
    // what the Store page already found for it, so the page opens complete instead of filling in a frame later
    var lookup by remember(item) { mutableStateOf(catalog.knownDetails(item)) }
    val details = lookup?.details
    var elsewhere by remember(item) { mutableStateOf<StoreElsewhere?>(null) }
    LaunchedEffect(item) {
        catalog.bigArt(item)?.let { if (it !in shots) shots.add(0, it) }
        val found = catalog.details(item)
        lookup = StoreLookup(found)
        found?.shots?.forEach { if (it !in shots) shots.add(it) }
    }
    LaunchedEffect(item) { elsewhere = catalog.elsewhere(item) }

    // a second button, Web page: the game's page in the browser, when the main button doesn't open it there (its store's
    // app takes the link, or the game is yours and the main button plays it). Focus it (Right) and press A; no letter
    // shortcut (user, 2026-12-07)
    val systemActions = controller.deps.systemActions
    val webPage by produceState(owned != null, item.link, owned != null) {
        value = owned != null || withContext(Dispatchers.IO) { runCatching { systemActions.opensInApp(item.link) }.getOrDefault(false) }
    }
    // the pill in focus on the top row: 0 the main one, 1 Web page
    var pill by remember(item) { mutableIntStateOf(0) }
    LaunchedEffect(webPage) { if (!webPage) pill = 0 }
    var shot by remember(item) { mutableIntStateOf(0) }
    var zone by remember(item) { mutableIntStateOf(-1) }
    var moreIndex by remember(item) { mutableIntStateOf(0) }
    var viewing by remember(item) { mutableStateOf(false) }
    var slideKick by remember(item) { mutableIntStateOf(0) }
    val strip = shots.take(6)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(shots.size, slideKick, viewing, lifecycle) {
        if (shots.size < 2 || viewing) return@LaunchedEffect
        // only while Lumen is in view: no timer runs behind a game
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(SLIDE_MILLIS)
                if (zone != 1) shot = nextSlide(shot, shots.size, strip.size, stripFocused = zone == 0)
            }
        }
    }

    fun runMain() {
        controller.sounds.play(UiSound.CONFIRM)
        if (owned != null) {
            controller.navigator.popToRoot()
            if (owned.installState == InstallState.NOT_INSTALLED) controller.installInProvider(owned) else controller.launch(owned)
            return
        }
        controller.deps.systemActions.openUrl(item.link)
    }

    fun openWebPage() {
        controller.sounds.play(UiSound.CONFIRM)
        if (!controller.deps.systemActions.openInBrowser(item.link)) {
            controller.showNotice("No browser installed", "")
        }
    }

    // touch: the pill, a shot or a "More from" game: the first tap focuses, the next is A; the open viewer swipes
    val dispatch = LocalInputDispatch.current

    ScreenInput(controller, entry) { action, isRepeat ->
        if (viewing) {
            when (action) {
                InputAction.BACK -> {
                    controller.sounds.play(UiSound.BACK)
                    viewing = false
                    // Selene's CloseViewer: the viewer goes through every screenshot, the strip shows six; back on the
                    // strip, the focus lands on one of its own
                    if (strip.isNotEmpty()) shot = shot.coerceAtMost(strip.size - 1)
                }
                InputAction.LEFT, InputAction.RIGHT -> {
                    val next = shot + if (action == InputAction.RIGHT) 1 else -1
                    if (next in shots.indices && !isRepeat) {
                        shot = next
                        controller.sounds.play(UiSound.MOVE)
                    }
                }
                else -> Unit
            }
            return@ScreenInput true
        }
        when (action) {
            InputAction.ALT -> elsewhere?.let {
                controller.sounds.play(UiSound.CONFIRM)
                controller.deps.systemActions.openUrl(it.link)
            }
            InputAction.DOWN -> {
                val next = when {
                    zone == -1 && strip.isNotEmpty() -> 0
                    zone <= 0 && more.isNotEmpty() -> 1
                    else -> zone
                }
                if (next != zone) {
                    zone = next
                    if (zone == 0) shot = shot.coerceIn(0, strip.size - 1)
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.UP -> {
                val next = when {
                    zone == 1 && strip.isNotEmpty() -> 0
                    zone >= 0 -> -1
                    else -> zone
                }
                if (next != zone) {
                    zone = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.LEFT, InputAction.RIGHT -> {
                val dir = if (action == InputAction.RIGHT) 1 else -1
                when (zone) {
                    -1 -> (pill + dir).takeIf { webPage && it in 0..1 }?.let {
                        pill = it
                        controller.sounds.play(UiSound.MOVE)
                    }
                    0 -> (shot + dir).takeIf { it in strip.indices }?.let {
                        shot = it
                        slideKick++
                        controller.sounds.play(UiSound.MOVE)
                    }
                    1 -> (moreIndex + dir).takeIf { it in more.indices }?.let {
                        moreIndex = it
                        controller.sounds.play(UiSound.MOVE)
                    }
                }
            }
            InputAction.CONFIRM -> when (zone) {
                -1 -> if (pill == 1) openWebPage() else runMain()
                0 -> if (strip.isNotEmpty()) {
                    controller.sounds.play(UiSound.CONFIRM)
                    viewing = true
                }
                1 -> more.getOrNull(moreIndex)?.let {
                    controller.sounds.play(UiSound.OPEN_PANEL)
                    controller.navigator.replace(Destination.StoreGame(it.store, it.id))
                }
            }
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        if (viewing) {
            HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.LEFT, "Previous / next")))
        } else {
            HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, "Select")))
        },
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    val viewW = scale.viewWidthSu / k
    val shotW = minOf(272f, kotlin.math.floor((viewW - 80f - 5 * 20f) / 6f))
    val side = maxOf(40f, (viewW - (6 * shotW + 5 * 20f)) / 2f)
    val lift by animateFloatAsState(if (zone == 1) 1f else 0f, tween(320, easing = LumenEasing.CubicOut), label = "storeLift")
    // Selene: the header dims to 0.12 over 260 ms while the page lifts for "More from"
    val headerAlpha by animateFloatAsState(if (zone == 1) 0.12f else 1f, tween(260, easing = LumenEasing.CubicOut), label = "storeHeader")
    Box(Modifier.fillMaxSize().background(colors.scrim)) {
        Crossfade(shots.getOrNull(shot), animationSpec = tween(700, easing = LumenEasing.CubicOut), label = "storeShot") { url ->
            if (url != null) ArtImage(url, Modifier.fillMaxSize(), decodeWidth = scale.px(scale.viewWidthSu).roundToInt(), decodeHeight = scale.px(scale.viewHeightSu).roundToInt())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to colors.scrimAt(0.92f), 0.45f to colors.scrimAt(0.6f), 0.85f to colors.scrimAt(0.1f)),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to colors.scrimAt(0f), 1f to colors.scrimAt(0.9f))))

        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -MORE_LIFT * k * lift * scale.pxPerSu }) {
            Column(
                Modifier.padding(start = (side * k).su, top = (120f * k).su).widthIn(max = (860f * k).su)
                    .graphicsLayer { alpha = headerAlpha },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StoreMark(item.storeName, colors.accentInk, Modifier.padding(end = (10f * k).su).size((20f * k).su))
                    LText(item.storeName.uppercase(), type.microCaps.copy(fontSize = scale.sp(16f * k), fontWeight = FontWeight.SemiBold), color = colors.accentInk)
                }
                LText(item.title, type.displayLarge.copy(fontSize = scale.sp(60f * k), fontWeight = FontWeight.SemiBold), Modifier.padding(top = (8f * k).su), maxLines = 2)
                val facts = storeFacts(item, details)
                if (facts.isNotEmpty() || storeFactsRoom(item, lookup)) {
                    LText(facts.ifEmpty { " " }, type.label.copy(fontSize = scale.sp(18f * k)), Modifier.padding(top = (10f * k).su), color = colors.inkAt(0.65f))
                }
                StorePriceLine(item.copy(owned = owned != null), k, Modifier.padding(top = (20f * k).su), big = true)
                val note = item.note
                if (note != null && item.price != null && note != item.price) {
                    LText(note, type.label.copy(fontSize = scale.sp(18f * k)), Modifier.padding(top = (10f * k).su), color = colors.ink70)
                }
                val elsewhereAlpha by animateFloatAsState(if (elsewhere != null) 1f else 0f, tween(260), label = "storeElsewhere")
                Row(Modifier.padding(top = (12f * k).su).graphicsLayer { alpha = elsewhereAlpha }.then(if (elsewhere != null) Modifier.tapAction(InputAction.ALT) else Modifier), verticalAlignment = Alignment.CenterVertically) {
                    ButtonGlyph(InputAction.ALT, swapConfirmBack = false)
                    LText(
                        elsewhere?.let { "${it.price} on ${it.store}" } ?: " ",
                        type.label.copy(fontSize = scale.sp(18f * k)),
                        Modifier.padding(start = (10f * k).su),
                        color = colors.ink85,
                    )
                }
                val about = details?.about.orEmpty()
                val aboutAlpha by animateFloatAsState(if (about.isNotEmpty()) 1f else 0f, tween(260), label = "storeAboutGame")
                if (storeAboutRoom(lookup)) {
                    LText(
                        about,
                        type.body.copy(fontSize = scale.sp(20f * k), lineHeight = scale.sp(30f * k)),
                        Modifier.padding(top = (22f * k).su).graphicsLayer { alpha = aboutAlpha },
                        maxLines = 4,
                        color = colors.ink85,
                    )
                }
                val pillGrow by animateFloatAsState(if (zone == -1) 1.06f else 1f, tween(160, easing = LumenEasing.CubicOut), label = "storePill")
                Row(Modifier.padding(top = (30f * k).su)) {
                    SeleneActionPill(
                        InputAction.CONFIRM,
                        storeMainLabel(item, owned),
                        main = zone == -1 && pill == 0,
                        modifier = Modifier.testTag(STORE_GAME_MAIN_TAG).graphicsLayer {
                            val grow = if (pill == 0) pillGrow else 1f
                            scaleX = grow
                            scaleY = grow
                        },
                        onTap = { zone = -1; pill = 0; dispatch(InputAction.CONFIRM) },
                    )
                    if (webPage) {
                        SeleneActionPill(
                            InputAction.CONFIRM,
                            "Web page",
                            main = zone == -1 && pill == 1,
                            modifier = Modifier.padding(start = (14f * k).su).testTag(STORE_GAME_WEB_TAG).graphicsLayer {
                                val grow = if (pill == 1) pillGrow else 1f
                                scaleX = grow
                                scaleY = grow
                            },
                            onTap = { zone = -1; pill = 1; dispatch(InputAction.CONFIRM) },
                        )
                    }
                }
            }

            Column(Modifier.padding(start = (side * k).su, top = (750f * k).su).wrapContentHeight(Alignment.Top, unbounded = true)) {
                Row {
                    strip.forEachIndexed { i, url ->
                        key(url) {
                            Box(Modifier.padding(end = (20f * k).su).tapToFocus(zone == 0 && i == shot, onFocus = { zone = 0; shot = i })) {
                                SeleneTile(shotW * k, Math.round(shotW * 153f / 272f) * k, 13f * k, zone == 0 && i == shot, gapSu = 5f * k, strokeSu = 3f * k, focusScale = 1.06f) {
                                    ArtImage(url, Modifier.fillMaxSize(), decodePx(scale, shotW * k, 1.06f), decodePx(scale, shotW * 153f / 272f * k, 1.06f), fadeInMillis = 260)
                                }
                            }
                        }
                    }
                }
                if (more.isNotEmpty()) {
                    val peek = 1f - lift
                    Column(
                        Modifier
                            .graphicsLayer {
                                // (offscreen only while it peeks: an offscreen layer clips the focused tile's ring)
                                compositingStrategy = if (peek > 0.01f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                            }
                            .drawWithContent {
                                drawContent()
                                if (peek > 0.01f) {
                                    val endY = size.height * (1f + 5f * (1f - peek)).coerceAtMost(6f)
                                    drawRect(
                                        Brush.verticalGradient(
                                            0f to Color.Black,
                                            0.4f to Color.Black,
                                            0.55f to Color.Black.copy(alpha = 0x60 / 255f),
                                            0.72f to Color.Transparent,
                                            endY = endY,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            },
                    ) {
                        LText("More from ${item.storeName}", type.bodyStrong.copy(fontSize = scale.sp(21f * k)), Modifier.padding(start = (2f * k).su, top = (64f * k).su, bottom = (14f * k).su))
                        StoreMoreRow(more, moreIndex, zone == 1, k, Modifier.then(if (peek > 0.05f) Modifier.blur((5f * peek * k).dp) else Modifier)) { i ->
                            zone = 1
                            moreIndex = i
                        }
                    }
                }
            }
        }
        if (more.isNotEmpty() && lift < 1f) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((150f * k).su).graphicsLayer { alpha = 1f - lift }.background(
                    Brush.verticalGradient(
                        0f to colors.scrimAt(0f),
                        0.35f to colors.scrimAt(0.6f),
                        0.6f to colors.scrimAt(0.92f),
                        1f to colors.scrimAt(0.97f),
                    ),
                ),
            )
        }

        val viewer by animateFloatAsState(if (viewing) 1f else 0f, tween(if (viewing) 220 else 200, easing = LumenEasing.CubicOut), label = "storeShotViewer")
        if (viewer > 0f) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = viewer }.background(colors.scrim)
                    // touch: a swipe is Left / Right, a tap closes it (B)
                    .then(
                        if (viewing) {
                            Modifier.testTag(STORE_GAME_VIEWER_TAG)
                                .swipeSteps(horizontal = true, stepPx = scale.px(VIEWER_SWIPE_SU), fling = false) { dispatch(if (it > 0) InputAction.RIGHT else InputAction.LEFT) }
                                .tapOutside()
                        } else {
                            Modifier
                        },
                    ),
            ) {
                shots.getOrNull(shot)?.let { url ->
                    ArtImage(
                        url,
                        Modifier.fillMaxSize().padding(start = (40f * k).su, top = (40f * k).su, end = (40f * k).su, bottom = (90f * k).su),
                        decodeWidth = scale.px(scale.viewWidthSu).roundToInt(),
                        decodeHeight = scale.px(scale.viewHeightSu).roundToInt(),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreMoreRow(more: List<StoreItem>, index: Int, focused: Boolean, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    val pxPerSu = Lumen.scale.pxPerSu
    val scale = Lumen.scale
    val target = -maxOf(0, index - 1) * MORE_PITCH
    val shift = remember { Animatable(target) }
    LaunchedEffect(target) { shift.animateTo(target, tween(220, easing = LumenEasing.CubicOut)) }
    val dispatch = LocalInputDispatch.current
    Box(
        modifier.padding(top = (12f * k).su).height(((MORE_H + 24f) * k).su).fillMaxWidth()
            .swipeSteps(horizontal = true, stepPx = scale.px(MORE_PITCH * k)) { step ->
                if (focused) dispatch(if (step > 0) InputAction.RIGHT else InputAction.LEFT) else onTap(index)
            },
    ) {
        for (i in maxOf(0, index - 3) until minOf(more.size, index + 6)) {
            val item = more[i]
            key(item.store + ":" + item.id) {
                Box(Modifier.offset(x = (i * MORE_PITCH * k).su).graphicsLayer { translationX = shift.value * k * pxPerSu }.tapToFocus(focused && i == index, onFocus = { onTap(i) })) {
                    SeleneTile(MORE_W * k, MORE_H * k, 15f * k, focused && i == index, gapSu = 5f * k, strokeSu = 3f * k, focusScale = 1.05f) {
                        StoreFeeds.sharp(item)?.let {
                            ArtImage(it, Modifier.fillMaxSize(), decodePx(scale, MORE_W * k, 1.05f), decodePx(scale, MORE_H * k, 1.05f), fadeInMillis = 260)
                        }
                    }
                }
            }
        }
    }
}

internal const val STORE_GAME_MAIN_TAG = "storeGame:main"
internal const val STORE_GAME_WEB_TAG = "storeGame:web"
internal const val STORE_GAME_VIEWER_TAG = "storeGame:viewer"

/** How far a swipe goes for the next screenshot in a viewer. */
internal const val VIEWER_SWIPE_SU = 120f

/**
 * The slideshow's next shot: every shot in turn, but only the strip's while the strip has focus, so the highlight never
 * leaves the six tiles shown (past them nothing would be highlighted and Left / Right would do nothing).
 */
internal fun nextSlide(shot: Int, shots: Int, strip: Int, stripFocused: Boolean): Int {
    val count = if (stripFocused) strip else shots
    return if (count <= 0) shot else (shot + 1) % count
}
