package dev.odinportal.lumen.home.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.ui.modalFade
import dev.odinportal.lumen.home.ui.modalPanel
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.home.shell.sliderDrag
import dev.odinportal.lumen.home.shell.tapOutside
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.odinportal.lumen.home.ui.LumenIconImage
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.lumenGlassPanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One icon in Selene's menu: its mark, its name (and a quieter second line), what A does. */
class MenuItem(
    val key: String,
    val label: String,
    val sub: String?,
    val icon: LumenIcon,
    val badge: Boolean = false,
    val avatar: dev.odinportal.lumen.home.shell.Profile? = null,
    val run: () -> Unit,
)

/** The line under Restart? and Shut down? (Android's own power menu still asks once more). */
internal const val POWER_BODY = "Unsaved progress is lost."

/** One row of Selene's Power list: Sleep, Restart, Shut down; each asks first. */
class PowerItem(val icon: LumenIcon, val label: String, val question: String, val body: String, val warning: Boolean, val run: () -> Boolean)

/**
 * Selene's menu (`MenuScreen`), like a console's control center: one row of icons along the bottom over the lightly
 * shaded home. The focused icon gets a ring and its name above it; Settings opens in the middle. B or Menu closes it.
 */
@Stable
class ControlCenter(
    private val controller: ShellController,
    /** Opens the signed-in profile's menu (Profile, Trophies, Switch user, Log out); the profile item does with one. */
    private val openProfileMenu: (() -> Unit)? = null,
    /** Switches the home to a layout keeping its game in focus; without one, the layout is just set. */
    private val switchLayout: ((dev.odinportal.lumen.home.shell.HomeMode) -> Unit)? = null,
) {
    var open by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    var card by mutableStateOf<String?>(null)
        private set
    var powerIndex by mutableIntStateOf(0)
        private set
    var status by mutableStateOf("")
        private set
    var openedAt by mutableIntStateOf(0)
        private set

    /** The order Sort set while the menu is up (its second line shows it at once); null reads the stored one. */
    private var sortedTo by mutableStateOf<dev.odinportal.lumen.home.shell.CollectionOrder?>(null)

    /** The layout Layout set while the menu is up; null reads the stored one. */
    private var layoutTo by mutableStateOf<dev.odinportal.lumen.home.shell.HomeMode?>(null)

    fun items(): List<MenuItem> = buildList {
        val kids = controller.profiles.activeKids != null
        if (!kids) {
            add(MenuItem("apps", "Apps", null, LumenIcon.APPS) {
                close()
                controller.navigate(Destination.Apps)
            })
        }
        // Settings opens in the middle of the menu.
        add(MenuItem("settings", "Settings", null, LumenIcon.SETTINGS) {
            close()
            controller.navigate(Destination.Settings)
        })
        add(MenuItem("achievements", "Achievements", null, LumenIcon.ACHIEVEMENTS) {
            close()
            controller.navigate(Destination.AchievementsHub)
        })
        val prefs = controller.deps.preferences
        // the home's layout is chosen in Settings > Home Screen > Layout only (user, 2026-12-07: not in the menu)
        val layout = layoutTo ?: prefs.homeMode.value
        // (sorting lives with the layouts themselves: the Library's sort button, Settings; not in this menu, user 2026-12-07)
        // no Power item (user, 2026-12-05): the device's own power button sleeps it
    }

    /**
     * Only what Android lets Lumen do, through its accessibility service (none without it, and then no Power item): Sleep
     * locks the screen; an app can't restart or shut the device down, so those open Android's own power menu.
     */
    fun powerItems(): List<PowerItem> = buildList {
        val controls = controller.deps.deviceControls
        if (controls.canSleep()) add(PowerItem(LumenIcon.SLEEP, "Sleep", "Sleep?", "", warning = false, run = controls::sleep))
        if (controls.canOpenPowerMenu()) {
            add(PowerItem(LumenIcon.RESTART, "Restart", "Restart?", POWER_BODY, warning = true, run = controls::openPowerMenu))
            add(PowerItem(LumenIcon.POWER, "Shut down", "Shut down?", POWER_BODY, warning = true, run = controls::openPowerMenu))
        }
    }

    fun show() {
        val items = items()
        // Keep Settings focused at the center of the menu.
        index = openIndex(items)
        card = null
        status = ""
        sortedTo = null
        layoutTo = null
        open = true
        openedAt++
        controller.sounds.play(UiSound.OPEN_PANEL)
    }

    fun close() {
        open = false
        card = null
    }

    private fun askPower(item: PowerItem) {
        controller.openDialog(
            dev.odinportal.lumen.home.shell.ShellDialog(
                icon = item.icon,
                title = item.question,
                body = item.body,
                yesLabel = item.label,
                noLabel = "Cancel",
                warning = item.warning,
                widthSu = dev.odinportal.lumen.home.shell.ShellDialog.WIDTH,
                onYes = {
                    // the menu closes first, or waking finds it still open (Selene #156)
                    close()
                    if (!item.run()) controller.showNotice(item.label, "Needs accessibility service")
                },
                onNo = { controller.sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** Input while the menu is up; it takes every press. */
    fun handle(action: InputAction): Boolean {
        val items = items()
        when (card) {
            "power" -> {
                val power = powerItems()
                when (action) {
                    InputAction.BACK -> {
                        controller.sounds.play(UiSound.BACK)
                        card = null
                    }
                    InputAction.MENU -> {
                        controller.sounds.play(UiSound.BACK)
                        close()
                    }
                    InputAction.UP, InputAction.DOWN -> {
                        val next = powerIndex + if (action == InputAction.DOWN) 1 else -1
                        if (next in power.indices) {
                            powerIndex = next
                            controller.sounds.play(UiSound.MOVE)
                        }
                    }
                    InputAction.CONFIRM -> power.getOrNull(powerIndex)?.let {
                        controller.sounds.play(UiSound.CONFIRM)
                        askPower(it)
                    }
                    else -> Unit
                }
            }
            else -> when (action) {
                InputAction.BACK, InputAction.MENU -> {
                    controller.sounds.play(UiSound.BACK)
                    close()
                }
                InputAction.LEFT, InputAction.RIGHT -> {
                    val next = index + if (action == InputAction.RIGHT) 1 else -1
                    if (next in items.indices) {
                        index = next
                        status = ""
                        controller.sounds.play(UiSound.MOVE)
                    }
                }
                // Each item plays its own sound when it opens; the menu adds no duplicate Confirm.
                InputAction.CONFIRM -> items.getOrNull(index)?.run?.invoke()
                else -> Unit
            }
        }
        return true
    }

    /** A tap on an item: it is chosen and runs at once, as a console's control center does. */
    fun tapItem(i: Int) {
        val items = items()
        val item = items.getOrNull(i) ?: return
        if (i != index) {
            index = i
            status = ""
            card = null
        }
        item.run()
    }

    /** A tap on a Power row: chosen, then A on it (it asks first). */
    fun tapPower(i: Int) {
        if (i !in powerItems().indices) return
        powerIndex = i
        handle(InputAction.CONFIRM)
    }

    fun hints(): HintSet = HintSet(
        left = listOf(Hint(InputAction.BACK, if (card != null) "Back" else "Close")),
        right = listOf(Hint(InputAction.CONFIRM, "Select")),
    )

    internal fun openIndex(items: List<MenuItem>): Int =
        items.indexOfFirst { it.key == OPEN_ON }.takeIf { it >= 0 } ?: ((items.size - 1) / 2).coerceAtLeast(0)
}

private const val CELL = 96f

internal fun menuItemTag(key: String) = "menu:$key"
private const val OPEN_ON = "settings"
internal const val SORT_ITEM = "sort"
internal const val LAYOUT_ITEM = "layout"
private const val RING = 70f

@Composable
fun ControlCenterOverlay(menu: ControlCenter) {
    // [ModalMotion], as every modal: the shade fades in (the items rise in after it) and the whole menu fades out in place
    val modal = dev.odinportal.lumen.home.ui.rememberModalState(menu.open)
    if (!modal.visible) return
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.viewHeightSu / 1080f
    val items = menu.items()
    Box(
        Modifier.fillMaxSize().modalFade(modal)
            // A tap on the shade closes the menu.
            .then(if (menu.open) Modifier.tapOutside() else Modifier)
            .background(
            Brush.verticalGradient(
                0f to colors.scrimAt(0x66 / 255f),
                0.55f to colors.scrimAt(0x99 / 255f),
                1f to colors.scrimAt(0xEE / 255f),
            ),
        ),
    ) {
        if (menu.status.isNotEmpty()) {
            LText(
                menu.status,
                type.label.copy(fontSize = scale.sp(16f * k)),
                Modifier.align(Alignment.BottomCenter).padding(bottom = (30f * k).su),
                color = colors.inkAt(0.75f),
            )
        }
        // Center the item opened by default (Settings) in the row.
        val shift = ((items.size - 1) / 2f - menu.openIndex(items)) * CELL * k
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = (70f * k).su).offset(x = shift.su), verticalAlignment = Alignment.Bottom) {
            items.forEachIndexed { i, item ->
                androidx.compose.runtime.key(menu.openedAt, item.key) {
                    Rising(delayMillis = 40 + i * 25, fromSu = 24f * k, millis = 260) {
                        MenuCell(item, i == menu.index, k, Modifier.testTag(menuItemTag(item.key)).pointerInput(i) { detectTapGestures { menu.tapItem(i) } })
                    }
                }
            }
        }
        // the card comes and goes with [ModalMotion] too: it stays while it fades out, in place, then goes
        val openCard = menu.card
        val lastCard = remember { mutableStateOf<Pair<String, Int>?>(null) }
        if (openCard != null) lastCard.value = openCard to menu.index
        val cardModal = dev.odinportal.lumen.home.ui.rememberModalState(openCard != null)
        lastCard.value?.takeIf { cardModal.visible }?.let { (card, at) ->
            val center = (at - (items.size - 1) / 2f) * CELL * k + shift
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ((70f + RING + 74f + 16f) * k).su)
                    .offset(x = center.su)
                    .modalPanel(cardModal, fade = true),
            ) {
                androidx.compose.runtime.key(menu.openedAt, card) {
                    if (card == "power") PowerCard(menu.powerItems(), menu.powerIndex, k, menu::tapPower)
                }
            }
        }
    }
}

@Composable
private fun MenuCell(item: MenuItem, focused: Boolean, k: Float, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val on by animateFloatAsState(if (focused) 1f else 0f, tween(180, easing = LumenEasing.CubicOut), label = "menuCell")
    Box(modifier.width((CELL * k).su).height(((RING + 74f) * k).su), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = ((RING + 12f) * k).su)
                .graphicsLayer {
                    // per-draw alpha: an offscreen layer would clip the name to the 96-unit cell while it fades in
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                    alpha = on
                    translationY = (1f - on) * 6f * k * scale.pxPerSu
                }
                .widthIn(max = (300f * k).su)
                .wrapUnbounded(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LText(item.label, type.bodyStrong.copy(fontSize = scale.sp(18f * k)), textAlign = TextAlign.Center)
            item.sub?.let { LText(it, type.label.copy(fontSize = scale.sp(14f * k)), Modifier.padding(top = 1.su), color = colors.ink60) }
        }
        Box(
            Modifier
                .size((RING * k).su)
                .graphicsLayer {
                    val grow = 1f + 0.1f * on
                    scaleX = grow
                    scaleY = grow
                }
                .background(colors.inkAt(0.12f * on), CircleShape)
                .border(scale.strokeDp(3f * k), colors.inkAt(on), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val avatar = item.avatar
            if (avatar != null) ProfileAvatar(avatar, (RING - 12f) * k) else LumenIconImage(item.icon, colors.ink, Modifier.size((40f * k).su))
            if (item.badge) {
                // the red of a console's notice dot, ringed in the dark so it reads over any backdrop
                Box(
                    Modifier.align(Alignment.TopEnd).padding(top = (4f * k).su, end = (4f * k).su).size((16f * k).su)
                        .background(Color(0xFFFF453A), CircleShape)
                        .border(scale.strokeDp(2.5f * k), colors.scrim, CircleShape),
                )
            }
        }
    }
}

/** Lets the name above an icon be wider than its 96-unit cell, centred on it. */
private fun Modifier.wrapUnbounded(): Modifier = this.then(Modifier.layoutCentredUnbounded())

private fun Modifier.layoutCentredUnbounded(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
    val width = constraints.maxWidth
    layout(width, placeable.height) { placeable.place((width - placeable.width) / 2, 0) }
}

@Composable
private fun CardFrame(k: Float, content: @Composable () -> Unit) {
    Box(
        Modifier
            // taps on the card stay on it (the shade around closes it)
            .pointerInput(Unit) { detectTapGestures { } }
            // the PS5's translucent menu glass (user, 2026-12-06)
            .lumenGlassPanel(RoundedCornerShape((18f * k).su))
            .padding((8f * k).su),
    ) { content() }
}

/** Selene's Power list: rows of a 24 su icon and an 18 su name, the focused one filled with the focus colour. */
@Composable
private fun PowerCard(items: List<PowerItem>, focused: Int, k: Float, onTap: (Int) -> Unit) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    CardFrame(k) {
        Column(Modifier.widthIn(min = (224f * k).su).width(IntrinsicSize.Max)) {
            items.forEachIndexed { i, item ->
                val on = i == focused
                val ink = if (on) colors.onFocus else colors.ink
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(i) { detectTapGestures { onTap(i) } }
                        .padding(vertical = (2f * k).su)
                        .background(if (on) colors.focus else Color.Transparent, RoundedCornerShape((12f * k).su))
                        .padding(start = (16f * k).su, end = (24f * k).su, top = (10f * k).su, bottom = (10f * k).su),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LumenIconImage(item.icon, ink, Modifier.size((24f * k).su))
                    LText(item.label, type.label.copy(fontSize = scale.sp(18f * k)), Modifier.padding(start = (14f * k).su), color = ink)
                }
            }
        }
    }
}

// ---- the icons (Selene's Material Symbols, drawn) ----

