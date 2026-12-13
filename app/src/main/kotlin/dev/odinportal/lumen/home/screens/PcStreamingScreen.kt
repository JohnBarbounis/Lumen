package dev.odinportal.lumen.home.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.odinportal.lumen.core.pchost.HostAddress
import dev.odinportal.lumen.core.pchost.PcHostState
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ActionPill
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SettingsItem
import dev.odinportal.lumen.home.ui.SettingsScreenFrame
import dev.odinportal.lumen.home.ui.isFocusable
import dev.odinportal.lumen.home.ui.rememberSettingsRowSteps
import dev.odinportal.lumen.home.ui.rememberTextEntry
import kotlinx.coroutines.launch

const val PC_OFFLINE = "PC offline"
const val PC_STREAMING_ABOUT = "Games on your PC through Moonlight, from Sunshine or Apollo."
const val PC_LOGIN_ABOUT = "The username and password of Sunshine or Apollo's web page."
const val PLAYNITE_HELP = "With Vibepollo on the PC, Lumen also links its Playnite library and finds games in its folders, " +
    "emulators' games included. Keep Playnite running on the PC."

object PcStreamingKeys {
    const val HOST = "pc:host"
    const val SEARCHING = "pc:searching"
    const val ENTER = "pc:enter"
    const val SYNC = "pc:sync"
    const val STEAM = "pc:steam"
    const val SET_UP_AGAIN = "pc:again"
    const val HELP = "pc:help"
    const val FORGET = "pc:forget"
    const val ADDRESS = "pc:address"
    const val USER = "pc:user"
    const val PASSWORD = "pc:password"
    const val CONNECT = "pc:connect"
    fun found(address: String) = "pc:found:$address"
}

internal fun pcStreamingItems(
    controller: ShellController,
    state: PcHostState,
    found: List<dev.odinportal.lumen.core.pchost.FoundHost>,
    accent: Color? = null,
    warning: Color? = null,
): List<SettingsItem> {
    val pcHosts = controller.deps.pcHosts
    val host = state.host
    return buildList {
        if (host == null) {
            found.forEach { pc ->
                add(
                    SettingsItem.Action(
                        key = PcStreamingKeys.found(pc.address.text),
                        label = pc.name,
                        about = pc.address.text,
                        onActivate = { controller.navigate(Destination.PcStreamingLogin(pc.address.text, pc.name)) },
                        trailingText = "Set up",
                        trailingColor = accent,
                        chevron = false,
                    ),
                )
            }
            if (found.isEmpty()) add(SettingsItem.Action(PcStreamingKeys.SEARCHING, "Looking for PCs…", onActivate = null))
            add(SettingsItem.Action(PcStreamingKeys.ENTER, "Enter address", onActivate = { controller.navigate(Destination.PcStreamingLogin(null, null)) }))
            add(SettingsItem.Text(PcStreamingKeys.HELP, PLAYNITE_HELP))
            return@buildList
        }
        add(
            SettingsItem.Action(
                key = PcStreamingKeys.HOST,
                label = host.name,
                about = host.address,
                onActivate = null,
                trailingText = when {
                    state.certificateChanged -> "Certificate changed"
                    state.reachable == false -> PC_OFFLINE
                    state.reachable == true -> "Online"
                    else -> null
                },
                trailingColor = if (state.certificateChanged || state.reachable == false) warning else null,
                trailingCheck = state.reachable == true && !state.certificateChanged,
            ),
        )
        if (state.certificateChanged) {
            add(
                SettingsItem.Action(
                    key = PcStreamingKeys.SET_UP_AGAIN,
                    label = "Set up again",
                    about = "Only if you reinstalled Sunshine or Apollo on the PC.",
                    onActivate = { controller.navigate(Destination.PcStreamingLogin(host.address, host.name)) },
                ),
            )
        }
        add(
            SettingsItem.Action(
                key = PcStreamingKeys.SYNC,
                label = "Sync now",
                about = state.error ?: state.games?.let(::gamesLabel),
                onActivate = { if (!state.syncing) pcHosts.syncNow() },
                trailingText = if (state.syncing) "Syncing" else null,
                chevron = false,
            ),
        )
        add(
            SettingsItem.Toggle(
                key = PcStreamingKeys.STEAM,
                label = "Add games from ${host.name}",
                about = "Find games in PC folders and Playnite.",
                checked = host.autoAddSteam,
                onToggle = pcHosts::setAutoAddSteam,
            ),
        )
        add(SettingsItem.Text(PcStreamingKeys.HELP, PLAYNITE_HELP))
        add(SettingsItem.Action(PcStreamingKeys.FORGET, "Forget this PC", onActivate = pcHosts::forget, chevron = false))
    }
}

/**
 * PC streaming (Settings > Game sources > PC streaming): before set-up, the Sunshine and Apollo PCs found on the network and
 * Enter address; after it, the PC (online or offline), Sync now, adding Steam games to it, and Forget. Up / Down move, A
 * acts, B goes back.
 */
@Composable
fun PcStreamingScreen(controller: ShellController, entry: BackStackEntry) {
    val pcHosts = controller.deps.pcHosts
    val state by pcHosts.state.collectAsStateWithLifecycle()
    val found by pcHosts.found.collectAsStateWithLifecycle()
    val focus = rememberScreenFocus(entry)
    val setUp = state.host != null
    // the network is searched only while this screen shows the PCs to choose from (and is the screen shown: the empty
    // Moonlight tab searches too, and the screen being left must not stop the search of the one coming in)
    val searching = !setUp && controller.navigator.current == entry
    DisposableEffect(searching) {
        if (searching) pcHosts.startDiscovery()
        onDispose { if (searching) pcHosts.stopDiscovery() }
    }
    var lastFocusedIndex by remember { mutableIntStateOf(0) }
    val items = pcStreamingItems(controller, state, found, Lumen.colors.accentInk, Lumen.colors.warning)
    val keys = items.filter { it.isFocusable }.map { it.key }
    LaunchedEffect(focus.focusedKey) {
        val index = keys.indexOf(focus.focusedKey)
        if (index >= 0) lastFocusedIndex = index
    }
    InitialFocus(focus, setUp, keys.size) {
        listOfNotNull(keys.getOrNull(lastFocusedIndex), keys.getOrNull(lastFocusedIndex - 1)) + keys.take(1)
    }
    val listState = rememberLazyListState()
    val rowSteps = rememberSettingsRowSteps(items, focus, listState)
    ScreenInput(controller, entry) { action, isRepeat ->
        when (action) {
            InputAction.UP, InputAction.DOWN -> rowSteps.move(action, keys.take(1))
            InputAction.CONFIRM -> if (isRepeat) true else focus.activateFocused()
            InputAction.LEFT, InputAction.RIGHT -> true
            else -> false
        }
    }
    val focusedItem = items.firstOrNull { it.key == focus.focusedKey }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = when (focusedItem) {
                is SettingsItem.Toggle -> listOf(Hint(InputAction.CONFIRM, if (focusedItem.checked) "Turn off" else "Turn on"))
                is SettingsItem.Action -> if (focusedItem.onActivate != null) listOf(Hint(InputAction.CONFIRM, "Select")) else emptyList()
                else -> emptyList()
            },
        ),
    )
    SettingsScreenFrame(title = "PC streaming", items = items, focus = focus, listState = listState)
}

/**
 * Setting up a PC: the address (when entered by hand), then the username and password of its Sunshine or Apollo web page.
 * Connect checks them with the PC, trusts its certificate and imports its games. The D-pad moves between the fields and
 * Connect; A on a field brings up the keyboard; B puts it away, then goes back.
 */
@Composable
fun PcStreamingLoginScreen(controller: ShellController, entry: BackStackEntry, address: String?, name: String?) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val focus = rememberScreenFocus(entry)
    val addressField = rememberTextEntry(controller.onKeyboardToggled)
    val userField = rememberTextEntry(controller.onKeyboardToggled)
    val passwordField = rememberTextEntry(controller.onKeyboardToggled)
    val fields = listOfNotNull(addressField.takeIf { address == null }, userField, passwordField)
    var addressText by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    val keyboardUp = fields.any { it.keyboardUp }

    fun connect() {
        if (connecting) return
        val target = HostAddress.parse(address ?: addressText)
        error = when {
            target == null -> "Enter the PC's address, such as 192.168.1.20."
            user.isBlank() || password.isEmpty() -> "Enter the username and password."
            else -> null
        }
        if (error != null || target == null) {
            controller.sounds.play(UiSound.ALERT)
            return
        }
        connecting = true
        fields.forEach { it.hideKeyboard() }
        controller.deps.scope.launch {
            val failure = controller.deps.pcHosts.connect(target, user.trim(), password)
            connecting = false
            if (failure == null) {
                controller.sounds.play(UiSound.SUCCESS)
                if (controller.navigator.current == entry) controller.navigator.back()
            } else {
                error = failure
                controller.sounds.play(UiSound.ALERT)
            }
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (focus.focusedKey == null) fields.first().select()
    }

    ScreenInput(controller, entry) { action, _ ->
        val selected = fields.indexOfFirst { it.selected }
        when {
            selected >= 0 -> {
                val field = fields[selected]
                when (action) {
                    InputAction.CONFIRM -> {
                        if (field === passwordField && password.isNotEmpty()) connect() else field.open()
                        true
                    }
                    InputAction.MENU -> {
                        connect()
                        true
                    }
                    InputAction.UP -> {
                        fields.getOrNull(selected - 1)?.select()
                        true
                    }
                    InputAction.DOWN -> {
                        val next = fields.getOrNull(selected + 1)
                        if (next != null) next.select() else {
                            field.hideKeyboard()
                            focus.focus(PcStreamingKeys.CONNECT)
                        }
                        true
                    }
                    InputAction.BACK -> field.putKeyboardAway().also { if (it) field.select() }
                    else -> action.isMove
                }
            }
            focus.focusedKey == PcStreamingKeys.CONNECT -> when (action) {
                InputAction.UP -> {
                    fields.last().select()
                    true
                }
                InputAction.CONFIRM -> focus.activateFocused()
                else -> action.isMove
            }
            action.isMove || action == InputAction.CONFIRM -> {
                fields.first().select()
                true
            }
            else -> false
        }
    }
    val onField = fields.any { it.selected }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (keyboardUp) "Hide keyboard" else "Back")),
            right = listOf(Hint(InputAction.CONFIRM, if (passwordField.selected && password.isNotEmpty()) "Connect" else if (onField) "Keyboard" else "Select")),
        ),
    )

    // the system keyboard covers the lower half: the page rises so the fields stay clear of it
    val lift by animateFloatAsState(if (keyboardUp) 1f else 0f, Lumen.motion.tween(220), label = "pcLoginLift")
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.35f)), contentAlignment = BiasAlignment(0f, -lift)) {
        Column(Modifier.padding(top = (IME_TOP * lift).su).width(860.su)) {
            LText(name ?: "PC streaming", type.screenTitle, maxLines = 1)
            Spacer(Modifier.height(LumenSpacing.S10.su))
            LText(PC_LOGIN_ABOUT, type.bodySmall, maxLines = 2, color = colors.ink82)
            Spacer(Modifier.height(LumenSpacing.S26.su))
            if (address == null) {
                EntryField(controller, addressField, addressText, "Address, such as 192.168.1.20", PcStreamingKeys.ADDRESS, onBottom = {}, secret = false, imeAction = ImeAction.Next, onDone = { userField.open() }) {
                    addressText = it.filterNot(Char::isWhitespace).take(MAX_ADDRESS_CHARS)
                    error = null
                }
                Spacer(Modifier.height(LumenSpacing.S14.su))
            }
            EntryField(controller, userField, user, "Username", PcStreamingKeys.USER, onBottom = {}, secret = false, imeAction = ImeAction.Next, onDone = { passwordField.open() }) {
                user = it.take(MAX_LOGIN_CHARS)
                error = null
            }
            Spacer(Modifier.height(LumenSpacing.S14.su))
            EntryField(controller, passwordField, password, "Password", PcStreamingKeys.PASSWORD, onBottom = {}, secret = true, imeAction = ImeAction.Done, onDone = ::connect) {
                password = it.take(MAX_LOGIN_CHARS)
                error = null
            }
            val status = error
            if (status != null) {
                Spacer(Modifier.height(LumenSpacing.S10.su))
                LText(status, type.caption, Modifier.padding(start = LumenSpacing.S6.su), maxLines = 2, color = colors.warning)
            }
            Spacer(Modifier.height(LumenSpacing.S26.su))
            Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S14.su)) {
                ActionPill(if (connecting) "Connecting" else "Connect", focus, PcStreamingKeys.CONNECT, ::connect)
            }
        }
    }
}

private const val MAX_ADDRESS_CHARS = 120
private const val MAX_LOGIN_CHARS = 128
