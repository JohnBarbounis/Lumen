package dev.odinportal.lumen.home.launch

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import dev.odinportal.lumen.home.ui.lerpColor
import coil3.compose.AsyncImage
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import dev.odinportal.lumen.home.shell.BatteryInfo
import dev.odinportal.lumen.home.shell.sliderDrag
import dev.odinportal.lumen.home.shell.tapToFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenScaled
import dev.odinportal.lumen.home.ui.SETTINGS_OUTLINE_RADIUS_SU
import dev.odinportal.lumen.home.ui.drawFocusGlow
import dev.odinportal.lumen.home.ui.drawFocusSheen
import dev.odinportal.lumen.home.ui.rememberFocusGlowStyle
import dev.odinportal.lumen.home.ui.rememberFocusSheen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ChevronGlyph
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import kotlin.math.roundToInt

/**
 * Quick settings over the running game (ADR-0020), laid out as the Steam Deck's Quick Access menu: docked full height at
 * the screen's left edge, the pages' icons down its right side, and rows on a dark panel with one highlight that slides
 * from row to row. Focus is [QuickPanelState]'s; touch is secondary (a tap on an item does what A does).
 */
@Composable
fun QuickPanel(
    state: QuickPanelState,
    battery: BatteryInfo?,
    modifier: Modifier = Modifier,
    /** The panel's width in px once laid out, for its window to fit it. */
    onWidthPx: (Int) -> Unit = {},
) {
    // everything a size up (user, 2026-12-10: "make everything bigger"), less where the screen is too narrow for it. The
    // display's width, not the window's: the panel's window is only as wide as the panel
    val screenSu = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.widthPixels / Lumen.scale.pxPerSu
    val factor = (screenSu * MAX_SCREEN_SHARE / PANEL_WIDTH).coerceIn(1f, PANEL_SCALE)
    val conversationId = state.discordPresence?.conversationFriendId?.collectAsState()?.value
    LumenScaled(factor) {
        if (conversationId != null && state.discordPresence != null) {
            DiscordConversationScreen(state.discordPresence, state, conversationId, modifier)
        } else {
            PanelBody(state, battery, modifier.onSizeChanged { onWidthPx(it.width) })
        }
    }
}

@Composable
private fun PanelBody(state: QuickPanelState, battery: BatteryInfo?, modifier: Modifier) {
    Column(
        modifier
            .width(PANEL_WIDTH.su)
            .fillMaxHeight()
            .background(Deck.panel.copy(alpha = SEE_THROUGH))
            // the edge toward the game
            .drawBehind { drawRect(Deck.edge, Offset(size.width - 1.5f, 0f), Size(1.5f, size.height)) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .testTag(PANEL_TAG),
    ) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                PageTitle(state)
                Page(state, battery)
            }
            Rail(state)
        }
    }
}

/** The Steam Deck's Quick Access colours: a near-black slate panel, grey ink and its blue. */
private object Deck {
    val panel = Color(0xFF1A1D23)
    val rail = Color(0xFF0E1014)
    val edge = Color(0xFF2A2F38)
    val divider = Color(0xFF2A2F38)
    val cardTop = Color(0xFF15181E)
    val tabLit = Color(0xFF3D4450)
    val text = Color(0xFFDCDEDF)
    val dim = Color(0xFF8B929A)
    val blue = Color(0xFF1A9FFF)
    val track = Color(0xFF0E1014)
    val knobOff = Color(0xFF8B929A)
}

/** The pages' icons down the panel's right side, the shown one on a lit square. */
@Composable
private fun Rail(state: QuickPanelState) {
    Column(
        Modifier.width((RAIL_ICON_BOX + EDGE_GAP).su).fillMaxHeight().padding(top = PAGE_TOP.su, end = EDGE_GAP.su),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RAIL_GAP.su),
    ) {
        for (page in state.tabs) {
            val shown = state.tab == page
            val ring by animateFloatAsState(if (shown && state.railFocused) 1f else 0f, Lumen.motion.focusSpec(), label = "quickRail")
            val shape = RoundedCornerShape(6.su)
            Box(
                Modifier
                    .size(RAIL_ICON_BOX.su)
                    .background(if (shown) Deck.tabLit else Color.Transparent, shape)
                    .border(Lumen.strokes.focusRing, Color.White.copy(alpha = ring), shape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.tapTab(page) }
                    .semantics { selected = shown }
                    .testTag(tabTagOf(page)),
                contentAlignment = Alignment.Center,
            ) {
                LumenIconImage(iconOf(page), if (shown) Color.White else Deck.dim, Modifier.size(RAIL_ICON.su))
            }
        }
    }
}

/** The page's name in capitals, as Steam heads each page. */
@Composable
private fun PageTitle(state: QuickPanelState) {
    LText(
        when (state.tab) {
            QuickTab.SETTINGS -> "QUICK SETTINGS"
            QuickTab.DISCORD -> "DISCORD"
            QuickTab.PERFORMANCE -> "PERFORMANCE"
            QuickTab.BATTERY -> "BATTERY"
            QuickTab.APPEARANCE -> "APPEARANCE"
            QuickTab.EXTERNAL_DISPLAY -> "EXTERNAL DISPLAY"
            QuickTab.NOTIFICATIONS -> "NOTIFICATIONS"
            QuickTab.POWER -> "POWER"
        },
        Lumen.typography.bodyStrong,
        Modifier.padding(start = 26.su, top = PAGE_TOP.su + 12.su, bottom = 6.su),
        color = Color.White,
    )
}

/** The shown page's rows, scrolling, with the one highlight that slides behind the focused row. */
@Composable
private fun Page(state: QuickPanelState, battery: BatteryInfo?) {
    val bounds = remember(state.tab) { mutableStateMapOf<QuickItem, Pair<Float, Float>>() }
    // each page keeps its own scroll, so going back to a page (L1 / R1) finds it as it was
    val scrolls = remember { mutableMapOf<QuickTab, androidx.compose.foundation.ScrollState>() }
    val scroll = scrolls.getOrPut(state.tab) { androidx.compose.foundation.ScrollState(0) }
    // the first row brings back the page's top too (Now playing, the battery, the figures above it), not just itself:
    // scrolled down and back up, the game's card stayed out of sight (user, 2026-12-10)
    val atFirst = state.tab != QuickTab.DISCORD && !state.railFocused && state.focused != null && state.focused == state.rows.flatten().firstOrNull()
    LaunchedEffect(atFirst, state.tab) {
        if (!atFirst) return@LaunchedEffect
        withFrameNanos { }
        scroll.animateScrollTo(0)
    }
    var viewportTop by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxWidth().onGloballyPositioned { viewportTop = it.positionInRoot().y }.testTag(SCROLL_TAG).verticalScroll(scroll)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = PAGE_PAD_H.su, vertical = PAGE_PAD_V.su)) {
            fun Modifier.tracked(item: QuickItem) = onGloballyPositioned {
                bounds[item] = it.positionInParent().y to it.size.height.toFloat()
            }
            // with another game to switch to, the one playing and Switch to share one card, side by side (user, 2026-12-10)
            val sideBySide = sideBySideShown(state)
            when (state.tab) {
                QuickTab.SETTINGS -> if (sideBySide) PlayingAndSwitch(state, Modifier.tracked(QuickItem.SWITCH_GAME)) else Header(state)
                QuickTab.DISCORD -> Unit
                QuickTab.BATTERY -> BatteryHero(battery, state.batteryMinutesLeft, state.vitals?.batteryTempTenths, state.chargeMinutesLeft, state.batteryMilliwatts)
                QuickTab.PERFORMANCE -> PerfCard(state.perf, state.vitals)
                QuickTab.EXTERNAL_DISPLAY -> state.externalDisplay?.let { DisplayCard(it) }
                QuickTab.NOTIFICATIONS -> if (state.notificationAccess == true) NoticesCard(state.notices)
                else -> Unit
            }
            var section: String? = null
            for (item in state.rows.flatten()) {
                if (item == QuickItem.DISCORD_OVERVIEW) {
                    DiscordOverview(state, scroll, { viewportTop }, Modifier.tracked(item))
                    continue
                }
                if (item == QuickItem.SWITCH_GAME) {
                    if (!sideBySide) SwitchCard(state, Modifier.tracked(item))
                    continue
                }
                if (item == QuickItem.RETURN_TO_GAME || item == QuickItem.CLOSE_GAME) {
                    ControlRow(state, item, Modifier.tracked(item))
                    continue
                }
                val name = sectionOf(item)
                if (name != section && state.tab == QuickTab.SETTINGS) {
                    SectionHeader(name)
                    section = name
                }
                ControlRow(state, item, Modifier.tracked(item))
            }
        }
        // over the rows, so a row's divider can't cut its bottom edge off; with no fill nothing under it is hidden
        // the side-by-side card draws its own outline, on its slanted half
        Highlight(state, bounds[state.focused].takeUnless { state.focused == QuickItem.SWITCH_GAME && sideBySideShown(state) })
    }
}

@Composable
private fun DiscordOverview(
    state: QuickPanelState,
    scroll: androidx.compose.foundation.ScrollState,
    viewportTop: () -> Float,
    modifier: Modifier,
) {
    val controller = state.discordPresence
    val account = controller?.state?.collectAsState()?.value ?: DiscordAccountState()
    val friends = controller?.friends?.collectAsState()?.value.orEmpty()
    val friendBounds = remember { mutableMapOf<Int, Pair<Float, Float>>() }
    val selectedIndex = state.discordFriendIndex
    LaunchedEffect(selectedIndex, friends.map { it.id }, state.railFocused, account.status, account.communicationEnabled) {
        if (state.railFocused || account.status != DiscordLoginStatus.SIGNED_IN) return@LaunchedEffect
        if (selectedIndex < 0) {
            scroll.animateScrollTo(0)
            return@LaunchedEffect
        }
        withFrameNanos { }
        val selected = friendBounds[selectedIndex] ?: return@LaunchedEffect
        val ahead = friendBounds[(selectedIndex + 2).coerceAtMost(friends.lastIndex)] ?: selected
        val top = viewportTop()
        val bottom = top + scroll.viewportSize
        val offset = when {
            selected.first < top -> selected.first - top
            ahead.second > bottom -> minOf(ahead.second - bottom, selected.first - top)
            else -> 0f
        }
        if (offset != 0f) scroll.animateScrollTo((scroll.value + offset).roundToInt().coerceIn(0, scroll.maxValue))
    }
    val shape = RoundedCornerShape(8.su)
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 8.su)
            .background(Deck.cardTop, shape)
            .border(1.su, Deck.divider, shape)
            .padding(16.su)
            .testTag(DISCORD_CARD_TAG),
        verticalArrangement = Arrangement.spacedBy(10.su),
    ) {
        val profile = account.profile
        val selfSelected = account.status == DiscordLoginStatus.SIGNED_IN &&
            !state.railFocused && selectedIndex == -1
        val selfFocus = if (account.status == DiscordLoginStatus.SIGNED_IN) {
            Modifier.tapToFocus(selfSelected, onFocus = state::focusDiscordSelf, onActivate = {})
        } else Modifier
        Row(
            Modifier.fillMaxWidth()
                .testTag("discordSelf")
                .semantics { selected = selfSelected }
                .clip(RoundedCornerShape(6.su))
                .background(if (selfSelected) Deck.rail else Color.Transparent)
                .then(selfFocus)
                .padding(8.su),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.su),
        ) {
            DiscordAvatar(profile?.avatarUrl, account.username ?: "D", sizeSu = 48f)
            Column(verticalArrangement = Arrangement.spacedBy(2.su)) {
                LText(
                    account.username ?: when (account.status) {
                        DiscordLoginStatus.SIGNED_OUT -> "Sign in to Discord in Settings."
                        DiscordLoginStatus.AUTHORIZING -> "Finish signing in in your browser."
                        DiscordLoginStatus.CONNECTING -> "Connecting to Discord."
                        DiscordLoginStatus.SIGNED_IN -> "Discord"
                        DiscordLoginStatus.OFFLINE -> "No internet connection"
                        DiscordLoginStatus.ERROR -> account.message ?: "Discord connection failed."
                    },
                    Lumen.typography.bodyStrong,
                    color = Deck.text,
                )
                if (profile != null && profile.username != account.username) {
                    LText("@${profile.username}", Lumen.typography.body, color = Deck.dim)
                }
            }
        }
        if (account.status == DiscordLoginStatus.SIGNED_IN) {
            state.discordRichPresence?.let { enabled ->
                val selected = !state.railFocused && selectedIndex == -2
                Row(
                    Modifier.fillMaxWidth()
                        .testTag("discordShareActivity")
                        .semantics {
                            this.selected = selected
                            toggleableState = ToggleableState(enabled)
                        }
                        .clip(RoundedCornerShape(6.su))
                        .background(if (selected) Deck.rail else Color.Transparent)
                        .clickable {
                            state.focusDiscordSharing()
                            state.toggleDiscordSharing()
                        }
                        .padding(8.su),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LText("Share activity", Lumen.typography.body, Modifier.weight(1f), color = Deck.text)
                    DeckSwitch(enabled)
                }
            }
            if (!account.communicationEnabled) {
                LText(
                    "Discord messaging needs permission. Continue to sign in again.",
                    Lumen.typography.body,
                    color = Deck.dim,
                )
                DiscordActionButton("Enable messages", onClick = { controller?.enableMessaging() })
            }
            SectionHeader("FRIENDS · ${friends.size}")
            if (friends.isEmpty()) {
                LText("No Discord friends.", Lumen.typography.body, color = Deck.dim)
            } else {
                friends.forEachIndexed { index, friend ->
                    val selected = state.discordFriendIndex == index
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned {
                                val top = it.positionInRoot().y
                                friendBounds[index] = top to top + it.size.height
                            }
                            .testTag("discordFriend:$index")
                            .clip(RoundedCornerShape(6.su))
                            .background(if (selected && !state.railFocused) Deck.rail else Color.Transparent)
                            .clickable(enabled = account.communicationEnabled) { state.openDiscordFriend(index) }
                            .padding(horizontal = 8.su, vertical = 7.su),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.su),
                    ) {
                        DiscordAvatar(friend.avatarUrl, friend.displayName, sizeSu = 42f)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.su)) {
                            LText(friend.displayName, Lumen.typography.bodyStrong, color = Deck.text)
                            val accountLine = buildList {
                                friend.username.takeIf { it.isNotBlank() && it != "null" }?.let { add("@$it") }
                                friend.status.takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                            }.joinToString(" · ")
                            if (accountLine.isNotBlank()) LText(accountLine, Lumen.typography.body, color = Deck.dim)
                            val activityLine = listOfNotNull(
                                friend.activityName?.takeIf(String::isNotBlank)?.let { "Playing $it" },
                                friend.activityDetails,
                                friend.activityState,
                            ).map(String::trim).filter { it.isNotBlank() && it != "null" }.distinct().joinToString(" · ")
                            if (activityLine.isNotBlank()) {
                                LText(activityLine, Lumen.typography.body, color = Deck.text, maxLines = 2)
                            }
                        }
                    }
                }
            }
        } else if (account.status == DiscordLoginStatus.SIGNED_OUT || account.status == DiscordLoginStatus.ERROR) {
            DiscordActionButton("Sign in", onClick = { controller?.enableMessaging() })
        }
    }
}

@Composable
private fun DiscordConversationScreen(
    controller: DiscordPresenceController,
    state: QuickPanelState,
    friendId: String,
    modifier: Modifier,
) {
    val friends by controller.friends.collectAsState()
    val account by controller.state.collectAsState()
    val messages by controller.messages.collectAsState()
    val error by controller.messageError.collectAsState()
    val friendName = friends.firstOrNull { it.id == friendId }?.displayName ?: "Discord friend"
    val ownUserId = account.profile?.id
    val scroll = remember(friendId) { androidx.compose.foundation.ScrollState(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val imeBottom = with(LocalDensity.current) { dev.odinportal.lumen.home.ui.imeHeightPx().toDp() }
    DisposableEffect(controller) {
        onDispose { controller.closeConversation() }
    }
    DisposableEffect(state, scroll) {
        state.onDiscordScroll = { direction -> scope.launch { scroll.scrollBy(direction * scroll.viewportSize * 0.7f) } }
        onDispose { state.onDiscordScroll = null }
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(state, focusRequester, keyboard) {
        state.onDiscordEdit = {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        onDispose { state.onDiscordEdit = null }
    }
    LaunchedEffect(friendId) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    LaunchedEffect(friendId, messages.lastOrNull()?.id) {
        withFrameNanos { }
        scroll.scrollTo(scroll.maxValue)
    }
    Column(
        modifier.fillMaxSize().testTag(DISCORD_CONVERSATION_TAG).background(Deck.panel).padding(bottom = imeBottom)
            .padding(horizontal = 24.su, vertical = 16.su),
        verticalArrangement = Arrangement.spacedBy(8.su),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DiscordActionButton("Back") { state.closeDiscordConversation() }
            LText(friendName, Lumen.typography.bodyStrong, Modifier.padding(start = 16.su), color = Deck.text)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).testTag(DISCORD_MESSAGES_TAG),
            verticalArrangement = Arrangement.spacedBy(6.su),
        ) {
            if (messages.isEmpty()) LText("No recent messages.", Lumen.typography.body, color = Deck.dim)
            messages.forEach { message ->
                val isMine = ownUserId != null && message.authorId == ownUserId
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start) {
                    LText(
                        message.content.ifBlank { "Shared content (open Discord to view)." },
                        Lumen.typography.body,
                        Modifier
                            .widthIn(max = 800.su)
                            .background(if (isMine) Deck.blue.copy(alpha = 0.22f) else Deck.rail, RoundedCornerShape(8.su))
                            .padding(horizontal = 10.su, vertical = 7.su),
                        color = Deck.text,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
        }
        error?.let { LText(it, Lumen.typography.body, color = Deck.dim, maxLines = 3) }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.su),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.su),
        ) {
            BasicTextField(
                value = state.discordDraft,
                onValueChange = { state.updateDiscordDraft(it.take(DISCORD_MESSAGE_LIMIT)) },
                modifier = Modifier
                    .weight(1f)
                    .background(Deck.rail, RoundedCornerShape(6.su))
                    .padding(horizontal = 10.su, vertical = 9.su)
                    .focusRequester(focusRequester)
                    .testTag(DISCORD_MESSAGE_INPUT_TAG),
                textStyle = Lumen.typography.body.copy(color = Deck.text),
                singleLine = false,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { state.sendDiscordDraft() }),
                decorationBox = { inner ->
                    if (state.discordDraft.isEmpty()) LText("Message", Lumen.typography.body, color = Deck.dim)
                    inner()
                },
            )
            DiscordActionButton("Send", enabled = state.discordDraft.isNotBlank()) {
                state.sendDiscordDraft()
                keyboard?.show()
            }
        }
    }
}

@Composable
private fun DiscordActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    LText(
        label,
        Lumen.typography.bodyStrong,
        Modifier
            .clip(RoundedCornerShape(6.su))
            .background(if (enabled) Deck.blue.copy(alpha = 0.25f) else Deck.rail)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.su, vertical = 8.su),
        color = if (enabled) Deck.text else Deck.dim,
    )
}

@Composable
private fun DiscordAvatar(url: String?, name: String, sizeSu: Float) {
    Box(
        Modifier.size(sizeSu.su).clip(CircleShape).background(Deck.rail),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                contentScale = ContentScale.Crop,
            )
        } else {
            LText(name.firstOrNull()?.uppercase() ?: "D", Lumen.typography.bodyStrong, color = Deck.dim)
        }
    }
}

/** The game playing and Switch to share one card: on Quick settings, with a game playing and one to switch to. */
private fun sideBySideShown(state: QuickPanelState): Boolean = state.tab == QuickTab.SETTINGS && state.title != null &&
    QuickItem.SWITCH_GAME in state.rows.flatten() && state.switchTargets.getOrNull(state.switchIndex) != null

/**
 * The focus: Settings' outline and sheen on one box that slides and resizes to the focused row (as Steam's Quick Access),
 * with no fill (user, 2026-12-10: "the outer highlight is enough"), out of sight while the icon column has the focus.
 * The sheen sweeps again each time it lands on a row.
 */
@Composable
private fun Highlight(state: QuickPanelState, box: Pair<Float, Float>?) {
    val motion: androidx.compose.animation.core.AnimationSpec<Float> = Lumen.motion.focusSpec()
    val visible = box != null && !state.railFocused
    val topAnim = remember { androidx.compose.animation.core.Animatable(box?.first ?: 0f) }
    val heightAnim = remember { androidx.compose.animation.core.Animatable(box?.second ?: 0f) }
    val shownAnim = remember { androidx.compose.animation.core.Animatable(if (visible) 1f else 0f) }
    // with no box (none yet, or the side-by-side card drawing its own outline) the next one is landed on in place: it
    // slid out of the whole card's rectangle before (user, 2026-12-10)
    var placed by remember { mutableStateOf(box != null) }
    LaunchedEffect(box, visible) {
        if (box == null) {
            placed = false
            shownAnim.snapTo(0f)
            return@LaunchedEffect
        }
        if (!placed) {
            topAnim.snapTo(box.first)
            heightAnim.snapTo(box.second)
            placed = true
        }
        launch { topAnim.animateTo(box.first, motion) }
        launch { heightAnim.animateTo(box.second, motion) }
        launch { shownAnim.animateTo(if (visible) 1f else 0f, motion) }
    }
    if (box == null) return
    val top = topAnim.value
    val height = heightAnim.value
    val shown = shownAnim.value
    val style = rememberFocusGlowStyle(SETTINGS_OUTLINE_RADIUS_SU)
    val sheen = key(state.focused) { rememberFocusSheen(!state.railFocused) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pad = Lumen.scale.px(PAGE_PAD_V)
    Box(
        Modifier
            .padding(horizontal = EDGE_GAP.su)
            .offset { IntOffset(0, (top + pad).roundToInt()) }
            .fillMaxWidth()
            .height(with(density) { height.toDp() })
            .drawBehind {
                val rect = Rect(Offset.Zero, size)
                drawFocusSheen(rect, style.cornerPx, sheen.phase, alpha = shown)
                drawFocusGlow(rect, style, alpha = shown, fill = false)
            }
            .testTag(HIGHLIGHT_TAG),
    )
}

/**
 * The game's name, this session's and today's play time, and a kids' profile's time left today, on a card with the
 * game's art behind (darkened toward the text so it always reads).
 */
@Composable
private fun Header(state: QuickPanelState) {
    val type = Lumen.typography
    val title = state.title ?: return
    val shape = RoundedCornerShape(CARD_RADIUS.su)
    Box(
        Modifier
            .padding(top = 8.su, bottom = 4.su)
            .fillMaxWidth()
            .height(HEADER_HEIGHT.su)
            .clip(shape)
            .card()
            .testTag(HEADER_TAG),
    ) {
        state.art?.let { art ->
            dev.odinportal.lumen.home.ui.ArtImage(art, Modifier.matchParentSize(), decodeWidth = Lumen.scale.px(PANEL_WIDTH).toInt())
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.1f), 0.45f to Color.Black.copy(alpha = 0.35f), 1f to Color.Black.copy(alpha = 0.88f)),
                ),
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.su, vertical = 16.su)) {
            LText(title, type.bodyStrong, maxLines = 1, color = Color.White)
            state.play?.let { play ->
                LText(play.line, type.bodySmall, Modifier.padding(top = 2.su).testTag(PLAY_TAG), maxLines = 2, color = Color.White.copy(alpha = 0.78f))
                play.leftLine?.let {
                    LText(it, type.captionStrong, Modifier.padding(top = 4.su).testTag(LEFT_TAG), color = if (play.lowOnTime) Lumen.colors.warning else Deck.blue)
                }
            }
        }
    }
}

/**
 * Battery's top: the battery drawn large in green at its level, the level big beside it, and the time left at the
 * present draw (or that it is charging) with the battery's temperature on the right.
 */
@Composable
private fun BatteryHero(battery: BatteryInfo?, minutesLeft: Int?, tempTenths: Int? = null, chargeMinutes: Int? = null, milliwatts: Int? = null) {
    val type = Lumen.typography
    val scale = Lumen.scale
    battery ?: return
    val charging = battery.charging || battery.plugged
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.su, bottom = 6.su)
            .card()
            .padding(horizontal = 24.su, vertical = 22.su)
            .testTag(BATTERY_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BatteryGlyph(battery, Modifier.size(84.su, 42.su), sideways = true)
        Column(Modifier.padding(start = 20.su).weight(1f)) {
            LText("${battery.levelPercent}%", type.panelTitle.copy(fontSize = scale.sp(40f)), color = Color.White, maxLines = 1)
            LText(
                when {
                    battery.passthrough -> "BYPASS CHARGING"
                    charging -> "CHARGING"
                    else -> "ON BATTERY"
                },
                type.captionStrong,
                Modifier.padding(top = 2.su),
                color = batteryFill(battery),
                maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (!charging && minutesLeft != null) {
                LText(timeLeft(minutesLeft), type.panelTitle, color = Color.White, maxLines = 1)
                LText("LEFT", type.captionStrong, Modifier.padding(top = 2.su), color = Deck.dim)
            }
            if (charging && chargeMinutes != null) {
                LText(timeLeft(chargeMinutes), type.panelTitle, color = Color.White, maxLines = 1)
                LText("TO FULL", type.captionStrong, Modifier.padding(top = 2.su), color = Deck.dim)
            }
            if (milliwatts != null && milliwatts != 0) {
                LText(
                    "%s%.1f W".format(java.util.Locale.ROOT, if (milliwatts > 0) "+" else "−", kotlin.math.abs(milliwatts) / 1000f),
                    type.captionStrong,
                    Modifier.padding(top = 6.su).testTag(BATTERY_POWER_TAG),
                    color = Deck.dim,
                )
            }
            if (tempTenths != null) {
                LText(celsius(tempTenths / 10f), type.captionStrong, Modifier.padding(top = 6.su).testTag(BATTERY_TEMP_TAG), color = Deck.dim)
            }
        }
    }
}

/** The cards at a page's top (battery, temperatures): a rounded dark slate with a faint edge. */
@Composable
private fun Modifier.card(): Modifier {
    val shape = RoundedCornerShape(CARD_RADIUS.su)
    return background(Brush.verticalGradient(listOf(Deck.cardTop, Deck.rail)), shape).border(Lumen.strokes.hairline, Deck.edge, shape)
}

/** External display's top: the display's name, its resolution and refresh rate. */
@Composable
private fun DisplayCard(display: ExternalDisplayInfo) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.su, bottom = 10.su)
            .card()
            .padding(horizontal = 24.su, vertical = 20.su)
            .testTag(DISPLAY_CARD_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LumenIconImage(LumenIcon.TV, Color.White, Modifier.size(40.su))
        Column(Modifier.padding(start = 18.su)) {
            LText(display.name, Lumen.typography.bodyStrong, color = Color.White, maxLines = 1)
            LText(displayLine(display), Lumen.typography.bodySmall, Modifier.padding(top = 2.su), color = Deck.dim, maxLines = 1)
        }
    }
}

/** "1920 × 1080 · 60 Hz". */
internal fun displayLine(display: ExternalDisplayInfo): String = "${display.width} × ${display.height} · ${display.refreshHz.roundToInt()} Hz"

/** Notifications' top: the latest notifications, newest first, or that there are none. */
@Composable
private fun NoticesCard(notices: List<NoticeLine>) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.su, bottom = 10.su)
            .card()
            .padding(horizontal = 22.su, vertical = 16.su)
            .testTag(NOTICES_TAG),
    ) {
        if (notices.isEmpty()) {
            LText("No notifications", Lumen.typography.body, color = Deck.dim)
            return@Column
        }
        notices.take(MAX_NOTICES).forEachIndexed { i, notice ->
            Column(Modifier.padding(top = if (i == 0) 0.su else 14.su)) {
                LText(notice.app.uppercase(), Lumen.typography.captionStrong, color = Deck.dim, maxLines = 1)
                LText(notice.title, Lumen.typography.bodyStrong, Modifier.padding(top = 2.su), color = Color.White, maxLines = 1)
                notice.text?.let { LText(it, Lumen.typography.bodySmall, Modifier.padding(top = 2.su), color = Deck.text, maxLines = 2) }
            }
        }
    }
}

/**
 * Performance's top: the live figures in rows of three (frame rate, frame time, loads, temperatures, memory, power),
 * each left out when it didn't read. Without root only the temperatures card's figures would show, and there are none.
 */
@Composable
private fun PerfCard(perf: PerfStats?, vitals: DeviceVitals?) {
    val stats = perfStats(perf, vitals)
    if (stats.isEmpty()) return
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.su, bottom = 10.su)
            .card()
            .padding(horizontal = 16.su, vertical = 18.su)
            .testTag(VITALS_TAG),
        verticalArrangement = Arrangement.spacedBy(16.su),
    ) {
        for (row in stats.chunked(PERF_COLUMNS)) {
            Row(Modifier.fillMaxWidth()) {
                // a short last row keeps the columns' width and sits in the middle, so the card stays symmetrical
                val gap = (PERF_COLUMNS - row.size) / 2f
                if (gap > 0f) Box(Modifier.weight(gap))
                for ((label, value) in row) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        LText(value, Lumen.typography.panelTitle, color = Color.White, maxLines = 1)
                        LText(label, Lumen.typography.captionStrong, Modifier.padding(top = 2.su), color = Deck.dim, maxLines = 1)
                    }
                }
                if (gap > 0f) Box(Modifier.weight(gap))
            }
        }
    }
}

/** The Performance card's figures as (label, value), in order; one that didn't read is left out. */
internal fun perfStats(perf: PerfStats?, vitals: DeviceVitals?): List<Pair<String, String>> = buildList {
    perf?.fps?.let { fps ->
        add("FPS" to fps.roundToInt().toString())
        if (fps > 0f) add("FRAME" to "%.1f ms".format(java.util.Locale.ROOT, 1000f / fps))
    }
    perf?.cpuPercent?.let { add("CPU" to "$it%") }
    perf?.gpuPercent?.let { add("GPU" to "$it%") }
    vitals?.cpuTempC?.let { add("CPU TEMP" to celsius(it.toFloat())) }
    vitals?.gpuTempC?.let { add("GPU TEMP" to celsius(it.toFloat())) }
    perf?.gpuMhz?.let { add("GPU CLOCK" to "$it MHz") }
    perf?.ramUsedMb?.let { add("RAM" to "%.1f GB".format(java.util.Locale.ROOT, it / 1024f)) }
    vitals?.drawMilliwatts?.takeIf { it > 0 }?.let { add("POWER" to "%.1f W".format(java.util.Locale.ROOT, it / 1000f)) }
}

/** The readout's figures as (label, value), in order; a figure that didn't read is left out. */
internal fun vitalsStats(vitals: DeviceVitals?): List<Pair<String, String>> = buildList {
    vitals ?: return@buildList
    vitals.cpuTempC?.let { add("CPU" to celsius(it.toFloat())) }
    vitals.gpuTempC?.let { add("GPU" to celsius(it.toFloat())) }
    // charging, the battery takes power instead: no draw to show
    vitals.drawMilliwatts?.takeIf { it > 0 }?.let { add("POWER" to "%.1f W".format(java.util.Locale.ROOT, it / 1000f)) }
}

private fun celsius(degrees: Float): String = "${degrees.roundToInt()}°C"

/** "3h 57m", or "45m" under an hour. */
internal fun timeLeft(minutes: Int): String = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

/** The battery's colour: green (user, 2026-12-10), the warning colour when low, blue on bypass charging. */
@Composable
private fun batteryFill(battery: BatteryInfo): Color = when {
    battery.passthrough -> dev.odinportal.lumen.home.ui.PASSTHROUGH_BLUE
    battery.levelPercent <= LOW_BATTERY && !(battery.charging || battery.plugged) -> Lumen.colors.warning
    else -> Lumen.colors.success
}

/**
 * A battery drawn at its level (an icon that always looks full would say the wrong thing), in [batteryFill]'s colour.
 * [sideways]: lying down, as in a status bar.
 */
@Composable
private fun BatteryGlyph(battery: BatteryInfo, modifier: Modifier, sideways: Boolean = false) {
    val colors = Lumen.colors
    val scale = Lumen.scale
    val level = battery.levelPercent.coerceIn(0, 100) / 100f
    val fill = batteryFill(battery)
    Canvas(modifier) {
        val stroke = scale.px(2f)
        val capDepth = scale.px(3f)
        if (sideways) {
            val body = Size(size.width - capDepth - stroke, size.height - stroke)
            drawRoundRect(colors.ink82, Offset(stroke / 2f, stroke / 2f), body, CornerRadius(scale.px(3f)), style = Stroke(stroke))
            drawRoundRect(colors.ink82, Offset(body.width + stroke, size.height * 0.3f), Size(capDepth, size.height * 0.4f), CornerRadius(scale.px(1f)))
            val inset = stroke * 1.8f
            drawRoundRect(fill, Offset(inset, inset), Size((body.width - inset * 2f + stroke) * level, body.height - inset * 2f + stroke), CornerRadius(scale.px(1.5f)))
        } else {
            val cap = Size(size.width * 0.44f, scale.px(5f))
            drawRoundRect(colors.ink82, Offset((size.width - cap.width) / 2f, 0f), cap, CornerRadius(scale.px(1.5f)))
            val body = Size(size.width - stroke, size.height - cap.height - stroke)
            val top = cap.height + stroke / 2f
            drawRoundRect(colors.ink82, Offset(stroke / 2f, top), body, CornerRadius(scale.px(5f)), style = Stroke(stroke))
            val inset = stroke * 2f
            val inner = Size(body.width - inset * 2f + stroke, (body.height - inset * 2f + stroke) * level)
            drawRoundRect(fill, Offset(inset, top + body.height - inset + stroke / 2f - inner.height), inner, CornerRadius(scale.px(2.5f)))
        }
    }
}

/** Keeps [item]'s box in view of the scrolling page while it has the focus. */
@Composable
private fun Modifier.keptInView(state: QuickPanelState, item: QuickItem): Modifier {
    val requester = remember { BringIntoViewRequester() }
    // the first row is the page's: it scrolls to the very top (Page)
    val focused = state.focused == item && !state.railFocused && item != state.rows.flatten().firstOrNull()
    LaunchedEffect(focused, state.tab) {
        if (!focused) return@LaunchedEffect
        // after the frame's layout: on opening, the scrolling area and the row have their sizes only then
        withFrameNanos { }
        requester.bringIntoView()
    }
    return this.bringIntoViewRequester(requester)
}

/**
 * The game playing on the left and Switch to on the right of one card, parted by a slanted gap. Only Switch to takes the
 * focus: its outline follows its slanted half, so it sits exactly on the art.
 */
@Composable
private fun PlayingAndSwitch(state: QuickPanelState, modifier: Modifier) {
    val type = Lumen.typography
    val scale = Lumen.scale
    val item = QuickItem.SWITCH_GAME
    val title = state.title ?: return
    val target = state.switchTargets.getOrNull(state.switchIndex) ?: return
    val several = state.switchTargets.size > 1
    val focused = state.focused == item && !state.railFocused
    val ring by animateFloatAsState(if (focused) 1f else 0f, Lumen.motion.focusSpec(), label = "quickSwitchRing")
    val glow = rememberFocusGlowStyle(SETTINGS_OUTLINE_RADIUS_SU)
    val corner = scale.px(CARD_RADIUS)
    val slant = scale.px(SPLIT_SLANT)
    val gap = scale.px(SPLIT_GAP)
    val inset = scale.px(SPLIT_TEXT_INSET)
    val shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.1f), 0.45f to Color.Black.copy(alpha = 0.35f), 1f to Color.Black.copy(alpha = 0.88f))
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .padding(top = 8.su, bottom = 4.su)
            .then(modifier)
            .fillMaxWidth()
            .height(SPLIT_CARD_HEIGHT.su)
            .keptInView(state, item),
    ) {
        val split = SlantSplit(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), slant, gap)
        val leftShape = remember(split) { split.shape(left = true) }
        val rightShape = remember(split) { split.shape(left = false) }
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(CARD_RADIUS.su))) {
            // the game playing
            Box(Modifier.matchParentSize().clip(leftShape).background(Deck.rail).testTag(HEADER_TAG)) {
                // each game's art centred in its own half, so its subject shows, not the edge of a wide picture
                state.art?.let { art ->
                    dev.odinportal.lumen.home.ui.ArtImage(
                        art,
                        Modifier.align(Alignment.CenterStart).fillMaxHeight().width(with(density) { split.topLeftEnd.toDp() }),
                        decodeWidth = scale.px(PANEL_WIDTH).toInt(),
                    )
                    Box(Modifier.matchParentSize().background(shade))
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = SPLIT_TEXT_INSET.su, bottom = 16.su)
                        .width(with(density) { (split.bottomLeftEnd - inset * 2f).coerceAtLeast(0f).toDp() }),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.su).background(Lumen.colors.success, CircleShape))
                        LText("Playing", type.captionStrong, Modifier.padding(start = 8.su), color = Lumen.colors.ink82)
                    }
                    LText(title, type.bodyStrong, Modifier.padding(top = 4.su), maxLines = 2, color = Color.White)
                    state.play?.let { play ->
                        LText(play.line, type.captionStrong, Modifier.padding(top = 2.su).testTag(PLAY_TAG), maxLines = 2, color = Color.White.copy(alpha = 0.78f))
                        play.leftLine?.let {
                            LText(it, type.captionStrong, Modifier.padding(top = 4.su).testTag(LEFT_TAG), color = if (play.lowOnTime) Lumen.colors.warning else Deck.blue)
                        }
                    }
                }
            }
            // Switch to: the kept game, Left / Right through several
            Box(
                Modifier
                    .matchParentSize()
                    .clip(rightShape)
                    .background(Deck.rail)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.tap(item) }
                    .semantics { selected = state.focused == item }
                    .testTag(tagOf(item)),
            ) {
                target.art?.let { art ->
                    dev.odinportal.lumen.home.ui.ArtImage(
                        art,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(with(density) { (split.width - split.bottomRightStart).toDp() }),
                        decodeWidth = scale.px(PANEL_WIDTH).toInt(),
                    )
                    Box(Modifier.matchParentSize().background(shade))
                }
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = SPLIT_TEXT_INSET.su, bottom = 16.su)
                        // clear of the slant all the way up the text, not just at the bottom
                        .width(with(density) { (split.width - split.bottomRightStart - slant * 0.5f - inset * 2f).coerceAtLeast(0f).toDp() }),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LumenIconImage(LumenIcon.HISTORY, Lumen.colors.ink82, Modifier.size(20.su))
                        LText("Switch to", type.captionStrong, Modifier.padding(start = 8.su), color = Lumen.colors.ink82)
                    }
                    LText(
                        if (several) "‹  ${target.title}  ›" else target.title,
                        type.bodyStrong,
                        Modifier.padding(top = 4.su).testTag(SWITCH_TITLE_TAG),
                        maxLines = 2,
                        color = Color.White,
                    )
                }
                if (several) {
                    LText(
                        "${state.switchIndex + 1} / ${state.switchTargets.size}",
                        type.captionStrong,
                        Modifier.align(Alignment.TopEnd).padding(12.su).background(Lumen.colors.scrimAt(0.6f), Lumen.shapes.pill).padding(horizontal = 12.su, vertical = 4.su),
                        color = Lumen.colors.ink,
                    )
                }
            }
        }
        // the focus outline on Switch to's slanted half, outside the clip so its line isn't cut
        Box(
            Modifier.matchParentSize().drawBehind {
                if (ring <= 0f) return@drawBehind
                drawPath(split.outline(corner, glow.linePx / 2f), glow.line.copy(alpha = glow.line.alpha * ring), style = Stroke(glow.linePx))
            },
        )
    }
}

/**
 * The side-by-side card's split: a gap leaning like "/", centred. The left half ends at [bottomLeftEnd] at the bottom and
 * [slant] further right at the top; the right half starts [gap] after it.
 */
internal data class SlantSplit(val width: Float, val height: Float, val slant: Float, val gap: Float) {
    val bottomLeftEnd: Float get() = (width - gap - slant) / 2f
    val topLeftEnd: Float get() = bottomLeftEnd + slant
    val bottomRightStart: Float get() = bottomLeftEnd + gap
    val topRightStart: Float get() = topLeftEnd + gap

    fun shape(left: Boolean): androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.GenericShape { _, _ ->
        if (left) {
            moveTo(0f, 0f)
            lineTo(topLeftEnd, 0f)
            lineTo(bottomLeftEnd, height)
            lineTo(0f, height)
        } else {
            moveTo(topRightStart, 0f)
            lineTo(width, 0f)
            lineTo(width, height)
            lineTo(bottomRightStart, height)
        }
        close()
    }

    /** The right half's edge, its outer corners rounded by [corner], drawn [inset] inside so a stroke stays whole. */
    fun outline(corner: Float, inset: Float): androidx.compose.ui.graphics.Path = androidx.compose.ui.graphics.Path().apply {
        val r = (corner - inset).coerceAtLeast(0f)
        val right = width - inset
        val bottom = height - inset
        // the slanted edge moved in by the inset, measured square to it
        val lean = inset * kotlin.math.hypot(slant, height) / height
        moveTo(topRightStart + lean, inset)
        lineTo(right - r, inset)
        quadraticTo(right, inset, right, inset + r)
        lineTo(right, bottom - r)
        quadraticTo(right, bottom, right - r, bottom)
        lineTo(bottomRightStart + lean, bottom)
        close()
    }
}

/**
 * Switch to as a Quick Resume card: the kept game's wide art under a shade, its name, and with more than one kept game
 * Left / Right going through them (the count in the corner).
 */
@Composable
private fun SwitchCard(state: QuickPanelState, modifier: Modifier) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val item = QuickItem.SWITCH_GAME
    val shape = RoundedCornerShape(6.su)
    val target = state.switchTargets.getOrNull(state.switchIndex) ?: return
    val several = state.switchTargets.size > 1
    Box(
        Modifier
            .padding(vertical = 8.su)
            .then(modifier)
            .fillMaxWidth()
            .height(SWITCH_CARD_HEIGHT.su)
            .keptInView(state, item)
            .clip(shape)
            .background(Deck.rail, shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.tap(item) }
            .semantics { selected = state.focused == item }
            .testTag(tagOf(item)),
    ) {
        target.art?.let { art ->
            dev.odinportal.lumen.home.ui.ArtImage(art, Modifier.matchParentSize(), decodeWidth = Lumen.scale.px(PANEL_WIDTH).toInt())
        }
        // the name stays readable over any picture
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Transparent, 1f to colors.scrimAt(0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.su, vertical = 16.su)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LumenIconImage(LumenIcon.HISTORY, colors.ink82, Modifier.size(22.su))
                LText("Switch to", type.captionStrong, Modifier.padding(start = 8.su), color = colors.ink82)
            }
            LText(
                if (several) "‹  ${target.title}  ›" else target.title,
                type.bodyStrong,
                Modifier.padding(top = 4.su).testTag(SWITCH_TITLE_TAG),
                maxLines = 1,
            )
        }
        if (several) {
            LText(
                "${state.switchIndex + 1} / ${state.switchTargets.size}",
                type.captionStrong,
                Modifier.align(Alignment.TopEnd).padding(14.su).background(colors.scrimAt(0.6f), Lumen.shapes.pill).padding(horizontal = 12.su, vertical = 4.su),
                color = colors.ink,
            )
        }
    }
}

/** A control row: icon, name and a Steam switch or value; sliders and notched choices under it; a line between rows. */
@Composable
private fun ControlRow(state: QuickPanelState, item: QuickItem, modifier: Modifier) {
    val type = Lumen.typography
    val focused = state.focused == item && !state.railFocused
    val look = rowLook(state, item)
    val level = when (item) {
        QuickItem.BRIGHTNESS -> state.brightness?.takeIf { state.canSetBrightness }?.let { it / 100f }
        QuickItem.VOLUME -> if (state.muted) 0f else state.volumePercent / 100f
        QuickItem.VIBRATION -> state.tuning?.vibration?.let { it / QuickPanelState.VIBRATION_MAX.toFloat() }
        QuickItem.LIGHT_BRIGHTNESS -> state.tuning?.lightBrightness?.let { it / QuickPanelState.LIGHT_MAX.toFloat() }
        else -> null
    }
    val choices = when (item) {
        QuickItem.PERFORMANCE_MODE -> PERFORMANCE_MODES to state.tuning?.performanceMode
        QuickItem.REFRESH_RATE -> REFRESH_RATES to state.tuning?.refreshRate
        QuickItem.FAN -> FAN_MODES to state.tuning?.fanMode
        QuickItem.CONTROLLER_LAYOUT -> CONTROLLER_LAYOUTS to state.tuning?.controllerLayout
        QuickItem.TRIGGERS -> TRIGGER_MODES to state.tuning?.triggerMode
        QuickItem.CHARGING_SPEED -> CHARGING_SPEEDS to state.tuning?.chargingSpeed
        QuickItem.SCREEN_TIMEOUT -> SCREEN_TIMEOUTS to state.screenTimeoutMs?.let(::nearestTimeout)
        QuickItem.HOME_BACKGROUND -> HOME_BACKGROUNDS to state.homeBackground?.ordinal
        QuickItem.UI_SIZE -> UI_SIZES to state.uiSize?.ordinal
        QuickItem.PERF_OVERLAY -> PERF_OVERLAYS to state.perfOverlay
        else -> null
    }
    Column(
        modifier
            .fillMaxWidth()
            .keptInView(state, item)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.tap(item) }
            .semantics { selected = focused }
            .testTag(tagOf(item))
            .drawBehind { drawRect(Deck.divider, Offset(0f, size.height - 1.5f), Size(size.width, 1.5f)) }
            .padding(horizontal = 10.su, vertical = 14.su),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (level == null) LumenIconImage(look.icon, Deck.text, Modifier.padding(end = 14.su).size(24.su))
            LText(look.label, type.body, Modifier.weight(1f), color = Deck.text)
            when {
                look.switchOn != null -> DeckSwitch(look.switchOn, Modifier.padding(start = 12.su))
                look.value != null -> LText(
                    look.value,
                    type.body,
                    Modifier.padding(start = 12.su).widthIn(max = VALUE_MAX_WIDTH.su),
                    maxLines = 1,
                    color = if (look.value == ALLOW) Deck.blue else Deck.text,
                )
            }
            if (item == QuickItem.WIFI || item == QuickItem.BLUETOOTH) {
                Box(
                    Modifier.padding(start = 8.su)
                        .size(44.su)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = if (item == QuickItem.WIFI) "Open Wi-Fi networks" else "Open Bluetooth devices",
                        ) { state.openConnectionSettings(item) }
                        .testTag(connectionSettingsTagOf(item)),
                    contentAlignment = Alignment.Center,
                ) {
                    ChevronGlyph(Deck.text)
                }
            }
        }
        if (level != null) {
            val fill by animateFloatAsState(level, Lumen.motion.tween(Lumen.motion.micro), label = "quickLevel")
            Row(Modifier.padding(top = 10.su), verticalAlignment = Alignment.CenterVertically) {
                LumenIconImage(look.icon, Deck.text, Modifier.size(24.su))
                // touch: the line follows the finger
                DeckSlider(fill, focused, Modifier.padding(start = 14.su).weight(1f).testTag(sliderTagOf(item)).sliderDrag { state.setLevel(item, it) })
            }
        }
        if (choices != null) Notches(state, item, choices.first, choices.second)
        if (item == QuickItem.LIGHT_COLOR) Swatches(state)
        if (look.why != null) {
            LText(look.why, type.bodySmall, Modifier.padding(top = 8.su), maxLines = 3, color = Deck.dim)
        }
    }
}

/** A tuning row as Steam's notched slider: a tick per setting, the one in force at the knob, its names under the line. */
@Composable
private fun Notches(state: QuickPanelState, item: QuickItem, choices: List<TuningChoice>, current: Int?) {
    val index = choices.indexOfFirst { it.value == current }
    val at = if (choices.size > 1) index.coerceAtLeast(0) / (choices.size - 1).toFloat() else 0f
    val fill by animateFloatAsState(at, Lumen.motion.focusSpec(), label = "quickNotch")
    val focused = state.focused == item && !state.railFocused
    Column(Modifier.fillMaxWidth().padding(top = 10.su)) {
        DeckSlider(fill, focused, Modifier.fillMaxWidth(), ticks = choices.size, known = index >= 0)
        Row(Modifier.fillMaxWidth().padding(top = 4.su)) {
            choices.forEachIndexed { i, choice ->
                val on = i == index
                LText(
                    choice.label,
                    Lumen.typography.captionStrong,
                    Modifier
                        .weight(1f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.choose(item, choice.value) }
                        .semantics { selected = on }
                        .testTag(choiceTagOf(item, choice.value))
                        .padding(vertical = 4.su),
                    color = if (on) Color.White else Deck.dim,
                    textAlign = when (i) {
                        0 -> TextAlign.Start
                        choices.lastIndex -> TextAlign.End
                        else -> TextAlign.Center
                    },
                )
            }
        }
    }
}

/** The sticks' light colours as dots, the one lit ringed; Left / Right or a tap pick one. */
@Composable
private fun Swatches(state: QuickPanelState) {
    val current = state.tuning?.lightColor
    Row(Modifier.fillMaxWidth().padding(top = 12.su), horizontalArrangement = Arrangement.SpaceBetween) {
        LIGHT_COLORS.forEachIndexed { i, choice ->
            val on = choice.value == current
            val ring by animateFloatAsState(if (on) 1f else 0f, Lumen.motion.focusSpec(), label = "quickSwatch")
            Box(
                Modifier
                    .size(38.su)
                    .border(Lumen.strokes.focusRing, Color.White.copy(alpha = ring), CircleShape)
                    .padding(5.su)
                    .background(SWATCHES[i], CircleShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        state.choose(QuickItem.LIGHT_COLOR, choice.value)
                    }
                    .semantics { selected = on }
                    .testTag(choiceTagOf(QuickItem.LIGHT_COLOR, choice.value)),
            )
        }
    }
}

/** [LIGHT_COLORS] as drawn. */
private val SWATCHES = listOf(
    Color(0xFF2BE0D8),
    Color(0xFF00FFFF),
    Color(0xFFFF2020),
    Color(0xFF20FF40),
    Color(0xFF2060FF),
    Color(0xFFA040FF),
    Color(0xFFFFFFFF),
)

/** Steam's switch: a rounded track, blue with the knob right when on, dark with a grey knob when off. */
@Composable
private fun DeckSwitch(on: Boolean, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(if (on) 1f else 0f, Lumen.motion.tween(Lumen.motion.press), label = "deckSwitch")
    val scale = Lumen.scale
    Canvas(modifier.size(48.su, 24.su)) {
        val r = size.height / 2f
        drawRoundRect(lerpColor(Deck.track, Deck.blue, progress), cornerRadius = CornerRadius(r))
        drawRoundRect(lerpColor(Deck.edge, Deck.blue, progress), cornerRadius = CornerRadius(r), style = Stroke(scale.px(1.5f)))
        val knob = r - scale.px(4f)
        val x = r + (size.width - 2f * r) * progress
        drawCircle(lerpColor(Deck.knobOff, Color.White, progress), knob, Offset(x, r))
    }
}

/** Steam's slider: a thin dark line, blue up to a round knob that grows on the focused row; [ticks] notches if set. */
@Composable
private fun DeckSlider(fill: Float, focused: Boolean, modifier: Modifier, ticks: Int = 0, known: Boolean = true) {
    val scale = Lumen.scale
    val grow by animateFloatAsState(if (focused) 1.25f else 1f, Lumen.motion.focusSpec(), label = "deckKnob")
    Canvas(modifier.fillMaxWidth().height(26.su)) {
        val knob = scale.px(10f)
        val h = scale.px(4f)
        val y = (size.height - h) / 2f
        val width = size.width - knob * 2f
        val at = fill.coerceIn(0f, 1f)
        drawRoundRect(Deck.track, Offset(knob, y), Size(width, h), CornerRadius(h / 2f))
        if (known) drawRoundRect(Deck.blue, Offset(knob, y), Size(width * at, h), CornerRadius(h / 2f))
        if (ticks > 1) {
            for (i in 0 until ticks) {
                val x = knob + width * i / (ticks - 1f)
                drawCircle(if (known && i / (ticks - 1f) <= at) Deck.blue else Deck.dim, scale.px(3.5f), Offset(x, size.height / 2f))
            }
        }
        if (known) drawCircle(Color.White, knob * grow, Offset(knob + width * at, size.height / 2f))
    }
}

/** What a control row shows: its icon and name, a value or a switch, and why "Allow" is asked for. */
internal data class RowLook(val icon: LumenIcon, val label: String, val value: String? = null, val switchOn: Boolean? = null, val why: String? = null)

internal fun rowLook(state: QuickPanelState, item: QuickItem): RowLook = when (item) {
    QuickItem.RETURN_TO_GAME -> RowLook(LumenIcon.PLAY, "Return to game")
    QuickItem.CLOSE_GAME -> RowLook(LumenIcon.CLOSE, "Close game")
    QuickItem.DISCORD_OVERVIEW -> RowLook(LumenIcon.ACCOUNT, "Discord")
    QuickItem.BRIGHTNESS -> if (state.canSetBrightness) {
        RowLook(LumenIcon.BRIGHTNESS, "Brightness", "${state.brightness}%")
    } else {
        RowLook(LumenIcon.BRIGHTNESS, "Brightness", ALLOW, why = WHY_BRIGHTNESS)
    }
    QuickItem.AUTO_BRIGHTNESS -> if (state.canSetBrightness) {
        RowLook(LumenIcon.BRIGHTNESS, "Auto-brightness", switchOn = state.autoBrightness)
    } else {
        RowLook(LumenIcon.BRIGHTNESS, "Auto-brightness", ALLOW, why = WHY_BRIGHTNESS)
    }
    QuickItem.VOLUME -> RowLook(if (state.muted) LumenIcon.MUTED else LumenIcon.SOUND, "Volume", if (state.muted) "Muted" else "${state.volumePercent}%")
    QuickItem.DO_NOT_DISTURB -> if (state.canSetDoNotDisturb) {
        RowLook(LumenIcon.DO_NOT_DISTURB, "Do Not Disturb", switchOn = state.doNotDisturb)
    } else {
        RowLook(LumenIcon.DO_NOT_DISTURB, "Do Not Disturb", ALLOW, why = "Lets Lumen turn Do Not Disturb on and off.")
    }
    QuickItem.WIFI -> RowLook(
        if (state.wifi == WifiStatus.CONNECTED) LumenIcon.WIFI else LumenIcon.WIFI_OFF,
        when {
            state.wifi != WifiStatus.CONNECTED -> "Wi-Fi"
            state.wifiName != null -> "Wi-Fi · ${state.wifiName}"
            else -> "Wi-Fi · Connected"
        },
        switchOn = if (state.hasRoot) state.wifi != WifiStatus.OFF else null,
        why = if (state.connectionSettingsError == item) "Couldn't open Wi-Fi settings." else null,
    )
    QuickItem.BLUETOOTH -> {
        val bluetooth = state.bluetooth
        RowLook(
            LumenIcon.BLUETOOTH, bluetooth?.audioDevice?.let { "Bluetooth · $it" } ?: "Bluetooth",
            switchOn = if (state.hasRoot) bluetooth?.on == true else null,
            why = if (state.connectionSettingsError == item) "Couldn't open Bluetooth settings." else null,
        )
    }
    QuickItem.AUTO_ROTATE -> if (state.canSetBrightness) {
        RowLook(LumenIcon.REFRESH, "Auto-rotate", switchOn = state.autoRotate)
    } else {
        RowLook(LumenIcon.REFRESH, "Auto-rotate", ALLOW, why = "Lets Lumen turn auto-rotate on and off.")
    }
    QuickItem.SLEEP -> RowLook(LumenIcon.SLEEP, "Sleep")
    QuickItem.SWITCH_GAME -> RowLook(LumenIcon.HISTORY, "Switch to", state.switchTargets.getOrNull(state.switchIndex)?.title.orEmpty())
    QuickItem.PERFORMANCE_MODE -> RowLook(LumenIcon.PERFORMANCE, "Performance mode", PERFORMANCE_MODES.labelOf(state.tuning?.performanceMode))
    QuickItem.REFRESH_RATE -> RowLook(LumenIcon.BRIGHTNESS, "Refresh rate", REFRESH_RATES.labelOf(state.tuning?.refreshRate))
    QuickItem.FAN -> RowLook(LumenIcon.REFRESH, "Fan", FAN_MODES.labelOf(state.tuning?.fanMode) ?: fanOther(state.tuning?.fanMode))
    QuickItem.VIBRATION -> RowLook(LumenIcon.VIBRATION, "Vibration", state.tuning?.vibration?.let { "${it * 10}%" })
    QuickItem.NIGHT_LIGHT -> RowLook(LumenIcon.SLEEP, "Night Light", switchOn = state.tuning?.nightLight == true)
    QuickItem.STICK_LIGHTS -> RowLook(LumenIcon.BRIGHTNESS, "Stick lights", switchOn = state.tuning?.stickLights == true)
    QuickItem.LIGHT_BRIGHTNESS -> RowLook(LumenIcon.BRIGHTNESS, "Light brightness", state.tuning?.lightBrightness?.let { "${it * 10}%" })
    QuickItem.BYPASS_CHARGING -> RowLook(
        LumenIcon.PERFORMANCE,
        "Bypass charging",
        switchOn = state.tuning?.bypassCharging == true,
        why = "Plugged in, it runs from the charger and leaves the battery alone.",
    )
    QuickItem.CONTROLLER_LAYOUT -> RowLook(LumenIcon.EMULATION, "Button layout", CONTROLLER_LAYOUTS.labelOf(state.tuning?.controllerLayout))
    QuickItem.TRIGGERS -> RowLook(LumenIcon.EMULATION, "Triggers", TRIGGER_MODES.labelOf(state.tuning?.triggerMode))
    QuickItem.GAMEPAD_MOUSE -> RowLook(LumenIcon.EMULATION, "Controller as mouse", switchOn = state.tuning?.gamepadMouse == true)
    QuickItem.LIGHT_COLOR -> RowLook(LumenIcon.BRIGHTNESS, "Light colour", LIGHT_COLORS.labelOf(state.tuning?.lightColor) ?: "Custom")
    QuickItem.CHARGE_LIMIT -> RowLook(LumenIcon.PERFORMANCE, "Stop charging at 80%", switchOn = state.tuning?.chargeLimit == true)
    QuickItem.CHARGING_SPEED -> RowLook(
        LumenIcon.PERFORMANCE,
        "Charging speed",
        CHARGING_SPEEDS.labelOf(state.tuning?.chargingSpeed),
        why = "Slow charging is gentler on the battery.",
    )
    QuickItem.MONO_AUDIO -> RowLook(LumenIcon.SOUND, "Mono audio", switchOn = state.tuning?.monoAudio == true)
    QuickItem.KEEP_SCREEN_ON -> RowLook(LumenIcon.BRIGHTNESS, "Keep screen on", switchOn = state.tuning?.keepScreenOn == true)
    QuickItem.SCREENSHOT -> RowLook(LumenIcon.SCREENSHOT, "Screenshot")
    QuickItem.GAME_PROFILE -> RowLook(LumenIcon.FAVOURITE, "This game only", switchOn = state.gameProfile == true, why = "Its performance mode, fan and refresh rate. Yours come back when it closes.")
    QuickItem.PERF_OVERLAY -> RowLook(LumenIcon.ACTIVITY, "Overlay", PERF_OVERLAYS.labelOf(state.perfOverlay))
    QuickItem.AIRPLANE_MODE -> RowLook(LumenIcon.AIRPLANE, "Airplane mode", switchOn = state.airplane == true)
    QuickItem.BATTERY_SAVER -> RowLook(LumenIcon.BATTERY, "Battery saver", switchOn = state.batterySaver == true)
    QuickItem.SCREEN_TIMEOUT -> RowLook(LumenIcon.TIMER, "Screen timeout", SCREEN_TIMEOUTS.labelOf(state.screenTimeoutMs?.let(::nearestTimeout)))
    QuickItem.HAPTICS -> RowLook(LumenIcon.VIBRATION, "Touch vibration", switchOn = state.haptics == true)
    QuickItem.OPEN_PULSE -> RowLook(LumenIcon.PERFORMANCE, "CPU and GPU", "PULSE")
    QuickItem.HOME_BACKGROUND -> RowLook(LumenIcon.CAPTURES, "Background", HOME_BACKGROUNDS.labelOf(state.homeBackground?.ordinal))
    QuickItem.UI_SIZE -> RowLook(LumenIcon.ACCESSIBILITY, "Interface size", UI_SIZES.labelOf(state.uiSize?.ordinal))
    QuickItem.REDUCED_MOTION -> RowLook(LumenIcon.ACCESSIBILITY, "Reduce motion", switchOn = state.reducedMotion == true)
    QuickItem.SECOND_SCREEN -> RowLook(LumenIcon.TV, "Second screen", switchOn = state.secondScreen == true)
    QuickItem.NOTIFICATION_ACCESS -> RowLook(LumenIcon.NOTIFICATIONS, "Notifications", ALLOW, why = "Lets Lumen show and clear your notifications here.")
    QuickItem.CLEAR_NOTIFICATIONS -> RowLook(LumenIcon.DELETE, "Clear all")
    QuickItem.RESTART -> RowLook(LumenIcon.RESTART, if (state.armed == item) "Press A again to restart" else "Restart")
    QuickItem.SHUT_DOWN -> RowLook(LumenIcon.POWER, if (state.armed == item) "Press A again to shut down" else "Shut down")
    QuickItem.RETURN_TO_ANDROID -> RowLook(LumenIcon.HOME, "Return to Android")
    QuickItem.RESTART_LUMEN -> RowLook(LumenIcon.REFRESH, if (state.armed == item) "Press A again to restart Lumen" else "Restart Lumen")
}

private fun List<TuningChoice>.labelOf(value: Int?): String? = firstOrNull { it.value == value }?.label

/** A fan mode set in the device's own settings that the panel doesn't offer. */
private fun fanOther(mode: Int?): String? = when (mode) {
    0 -> "Off"
    6 -> "Custom"
    else -> null
}

private fun iconOf(page: QuickTab): LumenIcon = when (page) {
    QuickTab.SETTINGS -> LumenIcon.SETTINGS
    QuickTab.DISCORD -> LumenIcon.ACCOUNT
    QuickTab.PERFORMANCE -> LumenIcon.PERFORMANCE
    QuickTab.BATTERY -> LumenIcon.BATTERY
    QuickTab.APPEARANCE -> LumenIcon.THEME
    QuickTab.EXTERNAL_DISPLAY -> LumenIcon.TV
    QuickTab.NOTIFICATIONS -> LumenIcon.NOTIFICATIONS
    QuickTab.POWER -> LumenIcon.POWER
}

internal fun tagOf(item: QuickItem): String = "quick:${item.name}"

internal fun sliderTagOf(item: QuickItem): String = "quick:slider:${item.name}"

internal fun connectionSettingsTagOf(item: QuickItem): String = "quick:connection:${item.name}"

internal fun tabTagOf(page: QuickTab): String = "quick:tab:${page.name}"

internal fun choiceTagOf(item: QuickItem, value: Int): String = "quick:choice:${item.name}:$value"

internal const val PANEL_TAG = "quick:panel"
internal const val SCROLL_TAG = "quick:scroll"
internal const val BATTERY_TAG = "quick:battery"
internal const val BATTERY_TEMP_TAG = "quick:battery-temp"
internal const val BATTERY_POWER_TAG = "quick:battery-power"
internal const val VITALS_TAG = "quick:vitals"
internal const val HIGHLIGHT_TAG = "quick:highlight"
internal const val PLAY_TAG = "quick:play"
internal const val DISPLAY_CARD_TAG = "quick:display"
internal const val NOTICES_TAG = "quick:notices"
internal const val DISCORD_CARD_TAG = "quick:discord"
internal const val DISCORD_MESSAGE_INPUT_TAG = "quick:discord-message-input"
internal const val DISCORD_CONVERSATION_TAG = "quick:discord-conversation"
internal const val DISCORD_MESSAGES_TAG = "quick:discord-messages"
private const val DISCORD_MESSAGE_LIMIT = 2_000
private const val MAX_NOTICES = 8
// three across: the nine figures make a square, and "1050 MHz" fits whole (four cut it to "1050 M…", user 2026-12-10)
private const val PERF_COLUMNS = 3
internal const val HEADER_TAG = "quick:header"
internal const val LEFT_TAG = "quick:left"
internal const val SWITCH_TITLE_TAG = "quick:switch-title"

private const val ALLOW = "Allow"
private const val WHY_BRIGHTNESS = "Lets Lumen change the screen brightness."

private const val SWITCH_CARD_HEIGHT = 170f
private const val HEADER_HEIGHT = 150f

/**
 * The side-by-side card (the game playing and Switch to): its height, how far its split leans, the gap (none: the halves
 * touch, user 2026-12-10), the text inset.
 */
private const val SPLIT_CARD_HEIGHT = 180f
private const val SPLIT_SLANT = 46f
private const val SPLIT_GAP = 0f
private const val SPLIT_TEXT_INSET = 18f

/** The section a control row is listed under. */
internal fun sectionOf(item: QuickItem): String = when (item) {
    QuickItem.VOLUME, QuickItem.MONO_AUDIO -> "SOUND"
    QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.AUTO_ROTATE, QuickItem.NIGHT_LIGHT, QuickItem.KEEP_SCREEN_ON,
    QuickItem.REFRESH_RATE, QuickItem.SCREEN_TIMEOUT,
    -> "DISPLAY"
    QuickItem.WIFI, QuickItem.BLUETOOTH, QuickItem.AIRPLANE_MODE -> "CONNECTIONS"
    QuickItem.PERFORMANCE_MODE, QuickItem.FAN -> "PERFORMANCE"
    QuickItem.VIBRATION, QuickItem.HAPTICS, QuickItem.CONTROLLER_LAYOUT, QuickItem.TRIGGERS, QuickItem.GAMEPAD_MOUSE -> "CONTROLLER"
    QuickItem.STICK_LIGHTS, QuickItem.LIGHT_COLOR, QuickItem.LIGHT_BRIGHTNESS -> "LIGHTS"
    QuickItem.BYPASS_CHARGING, QuickItem.CHARGE_LIMIT, QuickItem.CHARGING_SPEED -> "BATTERY"
    else -> "SYSTEM"
}

@Composable
private fun SectionHeader(name: String) {
    LText(
        name,
        Lumen.typography.captionStrong,
        Modifier.padding(start = 10.su, top = 20.su, bottom = 4.su),
        color = Deck.dim,
    )
}

/** A long Bluetooth device name ends in an ellipsis before it pushes the row's name out. */
private const val VALUE_MAX_WIDTH = 240f

/** Full height at the screen's left edge (DESIGN_SYSTEM su; the 1080-su canvas). */
private const val PANEL_WIDTH = 640f
/** The highlight's and the icons' gap to the panel's edges and to each other, so both sides match. */
private const val EDGE_GAP = 14f

/** The first icon lines up with the page's title. */
private const val PAGE_TOP = 18f
private const val RAIL_ICON_BOX = 62f
private const val RAIL_ICON = 36f
private const val RAIL_GAP = 18f
private const val PAGE_PAD_H = 22f
private const val PAGE_PAD_V = 6f

/** How much larger than its base size the panel is drawn, and the most of the screen's width it may take. */
private const val PANEL_SCALE = 1.3f
internal const val MAX_SCREEN_SHARE = 0.45f
private const val CARD_RADIUS = 10f

/** The game shows faintly through the panel. */
private const val SEE_THROUGH = 0.82f
private const val LOW_BATTERY = 15
