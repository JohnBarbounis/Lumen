package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.LocalInputDispatch
import dev.odinportal.lumen.home.shell.ProfileManager
import dev.odinportal.lumen.home.shell.swipeSteps
import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.FramingPicture
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellDialog
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.SeleneTile
import kotlinx.coroutines.launch
import java.io.File

/** One tile of the avatar grid: null [avatar] is "use your own picture"; [kept] pictures can be removed with X. */
private data class AvatarChoice(val avatar: String?, val kept: Boolean = false, val steam: Boolean = false)

/**
 * Selene's avatar step (`ProfileSteps.AvatarStep`): "+" for your own picture first, then pictures added before, the Steam
 * avatar (the moving one when the account has it), then the built-in ones, ten to a row in a window that glides. A on a
 * picture uses it and goes on to the look; A on "+" opens the picker: a GIF is kept whole (it keeps moving), a still is
 * framed first. X removes a picture someone added (asked first; not while a profile uses it).
 */
@Composable
fun AvatarPickerScreen(controller: ShellController, entry: BackStackEntry, profileId: String) {
    val avatars = controller.deps.avatars
    val manager = controller.profiles
    val profile = manager.profile(profileId)
    val steamAccount by controller.deps.steam.state.collectAsStateWithLifecycle()
    val steamId = (steamAccount as? SteamAccountState.SignedIn)?.steamId
    val choices = remember { mutableStateListOf<AvatarChoice>() }
    var index by remember { mutableIntStateOf(0) }
    // the player has moved: a Steam avatar arriving late keeps the focus on their picture
    var moved by remember { mutableStateOf(false) }
    var framing by remember { mutableStateOf<FramingPicture?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(steamId) {
        // what's on the device first; the Steam avatar (read from the web) joins when it comes
        val (kept, builtIn) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { avatars.kept() to avatars.builtIn() }
        val list = buildList {
            add(AvatarChoice(null))
            kept.forEach { add(AvatarChoice(it, kept = true)) }
            builtIn.forEach { add(AvatarChoice(it)) }
        }
        choices.clear()
        choices.addAll(list)
        val current = list.indexOfFirst { it.avatar != null && it.avatar == profile?.avatar }
        index = if (current >= 0) current else minOf(1, list.lastIndex)
        val steam = steamId?.let {
            try {
                avatars.steam(it)
            } catch (e: java.io.IOException) {
                null
            }
        } ?: return@LaunchedEffect
        val at = 1 + kept.size
        choices.add(at, AvatarChoice(steam, steam = true))
        // the Steam one leads when nothing was picked before (Selene's start), else the focus stays on the same picture
        if (current < 0 && !moved) index = at else if (index >= at) index++
    }

    fun use(avatar: String) {
        manager.setAvatar(profileId, avatar)
        if (profileId == ProfileManager.DRAFT_ID) {
            controller.deps.scope.launch {
                manager.createFromDraft()
                controller.leaveProfileSteps()
            }
        } else {
            controller.leaveProfileSteps()
        }
    }

    fun addPicture(path: String) {
        choices.add(1, AvatarChoice(path, kept = true))
        index = 1
        controller.sounds.play(UiSound.SUCCESS)
    }

    /** Runs [work] for a picture; a picture that can't be read or saved says so instead of taking Lumen down. */
    fun withPicture(work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                controller.showNotice("Couldn't read the picture", "")
            } catch (e: SecurityException) {
                controller.showNotice("Couldn't read the picture", "")
            }
        }
    }

    fun pickOwn() {
        val opened = avatars.pick { uri ->
            withPicture {
                if (avatars.isGif(uri)) {
                    addPicture(avatars.keep(uri))
                } else {
                    val picture = avatars.prepareFraming(uri)
                    if (picture == null) controller.showNotice("Couldn't read the picture", "") else framing = picture
                }
            }
        }
        if (!opened) controller.showNotice("No picture picker", "")
    }

    fun askRemove(at: Int) {
        val path = choices.getOrNull(at)?.avatar ?: return
        if (manager.usesAvatar(path)) {
            controller.showNotice("Picture in use", "")
            return
        }
        controller.openDialog(
            ShellDialog(
                icon = LumenIcon.DELETE,
                title = "Remove this picture?",
                body = "",
                yesLabel = "Remove",
                noLabel = "Keep",
                warning = true,
                widthSu = ShellDialog.WIDTH,
                onYes = {
                    scope.launch {
                        if (avatars.remove(path)) {
                            choices.removeAt(at)
                            index = minOf(at, choices.lastIndex)
                        } else {
                            controller.showNotice("Couldn't remove the picture", "")
                        }
                    }
                },
                onNo = { controller.sounds.play(UiSound.BACK) },
            ),
        )
    }

    val crop = remember(framing) { framing?.let(::CropFrame) }
    ScreenInput(controller, entry) { action, _ ->
        if (crop != null) {
            when (action) {
                InputAction.CONFIRM, InputAction.MENU -> {
                    controller.sounds.play(UiSound.CONFIRM)
                    framing = null
                    val (left, top, size) = crop.chosen()
                    withPicture { addPicture(avatars.keepFramed(crop.picture, left, top, size)) }
                }
                InputAction.BACK -> {
                    framing = null
                    controller.sounds.play(UiSound.BACK)
                }
                else -> crop.handle(action)
            }
            return@ScreenInput true
        }
        when (action) {
            InputAction.LEFT, InputAction.RIGHT, InputAction.UP, InputAction.DOWN -> {
                avatarGridMove(index, choices.size, AVATAR_COLUMNS, action)?.let {
                    moved = true
                    index = it
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> {
                val choice = choices.getOrNull(index) ?: return@ScreenInput true
                controller.sounds.play(UiSound.CONFIRM)
                val avatar = choice.avatar
                when {
                    avatar == null -> pickOwn()
                    // a Steam avatar is copied, so it stays the same when the account changes it
                    choice.steam -> withPicture { use(avatars.keep(avatar)) }
                    else -> use(avatar)
                }
            }
            InputAction.INFO -> if (choices.getOrNull(index)?.kept == true) askRemove(index)
            else -> return@ScreenInput action != InputAction.BACK
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        when {
            crop != null -> HintSet(
                left = listOf(Hint(InputAction.BACK, "Cancel")),
                right = listOf(Hint(InputAction.PREV_FILTER, "Zoom out"), Hint(InputAction.NEXT_FILTER, "Zoom in"), Hint(InputAction.CONFIRM, "Use it")),
            )
            choices.getOrNull(index)?.kept == true -> HintSet(
                left = listOf(Hint(InputAction.BACK, "Back"), Hint(InputAction.INFO, "Remove picture")),
                right = listOf(Hint(InputAction.CONFIRM, "Next")),
            )
            else -> HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.CONFIRM, if (choices.getOrNull(index)?.avatar == null) "Choose" else "Next")))
        },
    )

    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).padding(top = (110f * k).su)) {
            LText(
                "Choose your avatar",
                Lumen.typography.screenTitle.copy(fontSize = scale.sp(40f * k)),
            )
            AvatarGrid(choices, index, k, Modifier.padding(top = (60f * k).su)) {
                moved = true
                index = it
            }
        }
        if (crop == null) ProfileStepDots(1, Modifier.align(Alignment.BottomCenter))
        if (crop != null) AvatarCrop(crop)
    }
}

/** Selene's `ScrollingGrid(10, 118, 560)`: round 96 tiles, a 560 window gliding (220 ms) to keep the focus in view. */
@Composable
private fun AvatarGrid(choices: List<AvatarChoice>, focused: Int, k: Float, modifier: Modifier, onTap: (Int) -> Unit) {
    val scale = Lumen.scale
    val dispatch = LocalInputDispatch.current
    val colors = Lumen.colors
    val pitch = 118f * k
    val windowH = 560f * k
    val visibleRows = (windowH / pitch).toInt()
    val rows = (choices.size + AVATAR_COLUMNS - 1) / AVATAR_COLUMNS
    val focusedRow = focused / AVATAR_COLUMNS
    val firstRow = (focusedRow - visibleRows / 2).coerceIn(0, (rows - visibleRows).coerceAtLeast(0))
    val shift = remember { Animatable(0f) }
    LaunchedEffect(firstRow) { shift.animateTo(firstRow.toFloat(), tween(220, easing = LumenEasing.CubicOut)) }
    // room inside the clip for the focused tile's grow and ring, which reach past its cell: without it the top row's ring
    // was cut off (user, 2026-12-06). The window grows by it on every side and is pulled back, so nothing moves.
    val edge = AVATAR_RING_ROOM * k
    val topFade = scale.px(if (firstRow > 0) 90f * k else 0f)
    val bottomFade = scale.px(if (firstRow + visibleRows < rows) 110f * k else 0f)
    Box(
        modifier
            .offset(x = (-edge).su, y = (-edge).su)
            .width((AVATAR_COLUMNS * pitch + 2f * edge).su)
            .height((windowH + 2f * edge).su)
            .swipeSteps(horizontal = false, stepPx = scale.px(pitch)) { dispatch(if (it > 0) InputAction.DOWN else InputAction.UP) }
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val h = size.height
                drawRect(
                    Brush.verticalGradient(
                        0f to (if (topFade > 0f) Color.Transparent else Color.Black),
                        (topFade / h).coerceIn(0f, 0.5f) to Color.Black,
                        ((h - bottomFade) / h).coerceIn(0.5f, 1f) to Color.Black,
                        1f to (if (bottomFade > 0f) Color.Transparent else Color.Black),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        choices.forEachIndexed { i, choice ->
            val r = i / AVATAR_COLUMNS
            if (r < firstRow - 1 || r > firstRow + visibleRows + 1) return@forEachIndexed
            val c = i % AVATAR_COLUMNS
            Box(
                Modifier
                    .offset(x = (c * pitch + edge).su)
                    .size(pitch.su)
                    .graphicsLayer { translationY = ((r - shift.value) * pitch + edge) * scale.pxPerSu }
                    .testTag("$AVATAR_TAG:$i")
                    .tapToFocus(i == focused, onFocus = { onTap(i) }),
                contentAlignment = Alignment.Center,
            ) {
                SeleneTile(96f * k, 96f * k, 48f * k, i == focused, gapSu = 5f * k, focusScale = 1.12f) {
                    val avatar = choice.avatar
                    if (avatar == null) {
                        Box(Modifier.fillMaxSize().background(colors.glass), contentAlignment = Alignment.Center) {
                            LText("+", Lumen.typography.title.copy(fontSize = scale.sp(40f * k)), color = colors.inkAt(0.85f))
                        }
                    } else {
                        ArtImage(avatarModel(avatar), Modifier.fillMaxSize(), decodeWidth = 192, decodeHeight = 192)
                    }
                }
                if (choice.steam) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(end = (10f * k).su, bottom = (10f * k).su)
                            .size((26f * k).su).background(colors.scrimAt(0.85f), androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        LumenIconImage(LumenIcon.PERSON, colors.ink, Modifier.size((16f * k).su))
                    }
                }
            }
        }
    }
}

/**
 * Selene's `AvatarCrop` framing: your picture under a circle in a 440 square. The d-pad moves it, L2 / R2 (or L1 / R1,
 * X / Y) zoom around the circle's centre; the picture always covers the square. [chosen] is what's in the circle, in
 * the picture's pixels.
 */
@androidx.compose.runtime.Stable
private class CropFrame(val picture: FramingPicture) {
    private val square = CROP_SQUARE
    private val minScale = square / minOf(picture.width, picture.height).toFloat()
    // where the picture is going: size factor and top-left inside the square, in square units
    var zoom by mutableStateOf(minScale)
        private set
    var x by mutableStateOf((square - picture.width * minScale) / 2f)
        private set
    var y by mutableStateOf((square - picture.height * minScale) / 2f)
        private set

    private fun place() {
        x = x.coerceIn(square - picture.width * zoom, 0f)
        y = y.coerceIn(square - picture.height * zoom, 0f)
    }

    private fun zoomBy(factor: Float) {
        val next = (zoom * factor).coerceIn(minScale, minScale * MAX_ZOOM)
        val centre = square / 2f
        x = centre - (centre - x) * next / zoom
        y = centre - (centre - y) * next / zoom
        zoom = next
        place()
    }

    fun handle(action: InputAction) {
        when (action) {
            InputAction.LEFT -> x += CROP_STEP
            InputAction.RIGHT -> x -= CROP_STEP
            InputAction.UP -> y += CROP_STEP
            InputAction.DOWN -> y -= CROP_STEP
            InputAction.PREV_FILTER, InputAction.PREV_TAB, InputAction.INFO -> return zoomBy(1f / 1.15f)
            InputAction.NEXT_FILTER, InputAction.NEXT_TAB, InputAction.ALT -> return zoomBy(1.15f)
            else -> return
        }
        place()
    }

    /** A drag on the picture (touch): it follows the finger by [dx], [dy] square units. */
    fun panBy(dx: Float, dy: Float) {
        x += dx
        y += dy
        place()
    }

    fun chosen(): Triple<Int, Int, Int> = Triple((-x / zoom).toInt(), (-y / zoom).toInt(), (square / zoom).toInt())
}

/** The framing: the rest dimmed, a ring on the circle; the picture glides toward where it's going. */
@Composable
private fun AvatarCrop(frame: CropFrame) {
    val picture = frame.picture
    val square = CROP_SQUARE
    val shownZoom = remember { Animatable(frame.zoom) }
    val shownX = remember { Animatable(frame.x) }
    val shownY = remember { Animatable(frame.y) }
    LaunchedEffect(frame.zoom) { shownZoom.animateTo(frame.zoom, tween(140, easing = LumenEasing.CubicOut)) }
    LaunchedEffect(frame.x) { shownX.animateTo(frame.x, tween(140, easing = LumenEasing.CubicOut)) }
    LaunchedEffect(frame.y) { shownY.animateTo(frame.y, tween(140, easing = LumenEasing.CubicOut)) }

    val scale = Lumen.scale
    val colors = Lumen.colors
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.92f)), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size((square * k).su).clipToBounds()
                .pointerInput(frame) { detectDragGestures { change, drag -> change.consume(); frame.panBy(drag.x / (k * scale.pxPerSu), drag.y / (k * scale.pxPerSu)) } },
        ) {
            ArtImage(
                "file://${File(picture.path).absolutePath}",
                Modifier
                    .requiredSize((picture.width * shownZoom.value * k).su, (picture.height * shownZoom.value * k).su)
                    .align(Alignment.TopStart)
                    .graphicsLayer {
                        val w = picture.width * shownZoom.value * k * scale.pxPerSu
                        val h = picture.height * shownZoom.value * k * scale.pxPerSu
                        val box = square * k * scale.pxPerSu
                        // requiredSize centres an oversized child: undo that, then place its top-left
                        translationX = (w - box) / 2f + shownX.value * k * scale.pxPerSu
                        translationY = (h - box) / 2f + shownY.value * k * scale.pxPerSu
                    },
                contentScale = ContentScale.FillBounds,
            )
            // everything outside the circle dimmed, and a ring on it
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawRect(Color.Black.copy(alpha = 0.6f))
                drawCircle(Color.Black, radius = size.minDimension / 2f, center = Offset(size.width / 2f, size.height / 2f), blendMode = BlendMode.Clear)
                drawCircle(colors.inkAt(0.9f), radius = size.minDimension / 2f - 1.5.dp.toPx(), style = Stroke(width = 3.dp.toPx()))
            }
        }
    }
}

/** Selene's `Ui.GridMove`: edges stop; Down from a row above a short last row lands on the last item. */
private fun avatarGridMove(index: Int, count: Int, columns: Int, action: InputAction): Int? {
    val next = when (action) {
        InputAction.LEFT -> if (index % columns == 0) null else index - 1
        InputAction.RIGHT -> if (index % columns == columns - 1 || index + 1 >= count) null else index + 1
        InputAction.UP -> (index - columns).takeIf { it >= 0 }
        InputAction.DOWN -> when {
            index + columns < count -> index + columns
            index / columns < (count - 1) / columns -> count - 1
            else -> null
        }
        else -> null
    }
    return next?.takeIf { it in 0 until count }
}

private const val AVATAR_COLUMNS = 10
/** How far (su) the focused avatar's grow and ring reach past its 118 su cell, kept inside the grid's clip. */
private const val AVATAR_RING_ROOM = 16f
private const val CROP_SQUARE = 440f
private const val CROP_STEP = 24f
private const val MAX_ZOOM = 6f

internal const val AVATAR_TAG = "avatar"
