package dev.odinportal.lumen.home.screens

import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.odinportal.lumen.core.metadata.SteamGridDb
import dev.odinportal.lumen.home.ui.focusGlow
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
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
import dev.odinportal.lumen.home.ui.rememberTextEntry

object SteamGridDbKeyKeys {
    const val FIELD = "sgdb:field"
    const val OPEN = "sgdb:open"
    const val PASTE = "sgdb:paste"
    const val SAVE = "sgdb:save"
    const val QR = "sgdb:qr"
    val PILLS = listOf(OPEN, PASTE, SAVE)
}

const val STEAMGRIDDB_ABOUT = "Square tile art, logos and missing covers."

/** SteamGridDB's own page for making and copying a personal API key (sign-in with Steam). */
const val STEAMGRIDDB_KEY_URL = "https://www.steamgriddb.com/profile/preferences/api"

private const val QR_SU = 380f
private const val QR_NARROW_SU = 260f
private const val GAP_SU = 72f
private const val GAP_NARROW_SU = 40f
private const val WORDS_SU = 860f
private const val MARGIN_SU = 112f
private const val MARGIN_NARROW_SU = 40f
private const val PILL_PAD_SU = 36f
private const val PILL_PAD_NARROW_SU = 22f
private const val PILL_MIN_NARROW_SU = 110f
private const val QR_PADDING_SU = 28f

private const val KEY_LENGTH = 32
private const val MAX_TYPED_CHARS = 64

/** One key-entry page: its words, where the key is made, how a key looks, the tags of its parts and how it is saved. */
internal class KeyEntrySpec(
    val title: String,
    val about: String,
    val url: String,
    val urlLabel: String,
    val qrDescription: String,
    val steps: List<String>,
    val isValid: (String) -> Boolean,
    val invalidMessage: String,
    val emptyClipboardMessage: String,
    val field: String,
    val open: String,
    val paste: String,
    val saveTag: String,
    val qr: String,
    val save: (key: String, onResult: (Boolean) -> Unit) -> Unit,
) {
    val pills = listOf(open, paste, saveTag)
}

/**
 * Entering the SteamGridDB key: the page that makes the key as a QR code (and Open page to open it on this device), three
 * short steps, then a single-line field with the system keyboard. Focus starts on Open page; Paste fills the field from
 * the clipboard and moves to Save when the key is complete; Up reaches the field. The key is kept only in memory here.
 */
@Composable
fun SteamGridDbKeyScreen(controller: ShellController, entry: BackStackEntry) {
    KeyEntryScreen(
        controller,
        entry,
        KeyEntrySpec(
            title = "SteamGridDB key",
            about = STEAMGRIDDB_ABOUT,
            url = STEAMGRIDDB_KEY_URL,
            urlLabel = STEAMGRIDDB_KEY_URL.removePrefix("https://www."),
            qrDescription = "QR code for the SteamGridDB API page",
            steps = listOf(
                "Choose Open page, or scan the code with your phone.",
                "Sign in with Steam, then generate an API key.",
                "Copy the key and choose Paste, or type it below.",
            ),
            isValid = SteamGridDb::isValidKey,
            invalidMessage = "A SteamGridDB key is $KEY_LENGTH characters: digits 0-9 and letters a-f.",
            emptyClipboardMessage = "The clipboard is empty. Copy the key on steamgriddb.com first.",
            field = SteamGridDbKeyKeys.FIELD,
            open = SteamGridDbKeyKeys.OPEN,
            paste = SteamGridDbKeyKeys.PASTE,
            saveTag = SteamGridDbKeyKeys.SAVE,
            qr = SteamGridDbKeyKeys.QR,
            save = controller::setSteamGridDbKey,
        ),
    )
}

@Composable
private fun KeyEntryScreen(controller: ShellController, entry: BackStackEntry, spec: KeyEntrySpec) {
    val colors = Lumen.colors
    val type = Lumen.typography
    val shapes = Lumen.shapes
    val context = LocalContext.current
    val focus = rememberScreenFocus(entry)
    val field = rememberTextEntry(controller.onKeyboardToggled)
    val fieldFocused = field.focused
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val complete = spec.isValid(text)

    fun save() {
        if (saving) return
        if (!spec.isValid(text)) {
            error = spec.invalidMessage
            controller.sounds.play(UiSound.ALERT)
            return
        }
        saving = true
        field.hideKeyboard()
        spec.save(text.trim()) { saved ->
            saving = false
            if (saved) controller.navigator.back()
        }
    }

    fun paste() {
        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
        val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (pasted.isNullOrBlank()) {
            error = spec.emptyClipboardMessage
            return
        }
        text = pasted.filterNot(Char::isWhitespace).take(MAX_TYPED_CHARS)
        error = null
        controller.sounds.play(UiSound.KEY)
        if (spec.isValid(text)) save()
    }

    fun openPage() {
        controller.sounds.play(UiSound.CONFIRM)
        if (!controller.deps.systemActions.openUrl(spec.url)) {
            error = "No browser to open the page. Scan the code with your phone."
        }
    }

    LaunchedEffect(field) {
        withFrameNanos { }
        if (focus.focusedKey == null) focus.focus(spec.open)
    }

    ScreenInput(controller, entry) { action, _ ->
        val key = focus.focusedKey
        when {
            fieldFocused -> when (action) {
                InputAction.CONFIRM -> {
                    if (spec.isValid(text)) save() else field.open()
                    true
                }
                InputAction.MENU -> {
                    save()
                    true
                }
                InputAction.DOWN -> {
                    field.hideKeyboard()
                    focus.focus(if (complete) spec.saveTag else spec.open)
                }
                // B hides the keyboard first; the next B leaves
                InputAction.BACK -> field.putKeyboardAway()
                else -> action.isMove
            }
            key != null && key in spec.pills -> when (action) {
                InputAction.LEFT, InputAction.RIGHT -> {
                    val index = spec.pills.indexOf(key) + if (action == InputAction.RIGHT) 1 else -1
                    spec.pills.getOrNull(index)?.let(focus::focus)
                    true
                }
                InputAction.UP -> {
                    field.open()
                    true
                }
                InputAction.CONFIRM -> focus.activateFocused()
                else -> action.isMove
            }
            action.isMove || action == InputAction.CONFIRM -> {
                focus.focus(spec.open)
                true
            }
            else -> false
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (field.keyboardUp) "Hide keyboard" else "Back")),
            right = listOf(Hint(InputAction.CONFIRM, if (fieldFocused && !complete) "Keyboard" else if (fieldFocused) "Save" else "Select")),
        ),
    )

    // the system keyboard covers the lower half: the page rises to the top so the field stays clear of it
    val lift by animateFloatAsState(if (field.keyboardUp) 1f else 0f, Lumen.motion.tween(220), label = "sgdbLift")
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.35f)), contentAlignment = BiasAlignment(0f, -lift)) {
        // the code, the gap and the words narrow on a 4:3 or near-square panel so all of it stays on screen
        val scale = Lumen.scale
        val qr = scale.byWidth(QR_NARROW_SU, QR_SU)
        val gap = scale.byWidth(GAP_NARROW_SU, GAP_SU)
        val words = minOf(WORDS_SU, scale.viewWidthSu - qr - gap - 2 * scale.byWidth(MARGIN_NARROW_SU, MARGIN_SU) - 2 * scale.byWidth(QR_PANEL_PAD_NARROW_SU, QR_PANEL_PAD_SU))
        QrPanel(Modifier.padding(top = (IME_TOP * lift).su), lift = lift) { Row(horizontalArrangement = Arrangement.spacedBy(gap.su), verticalAlignment = Alignment.Top) {
            Column(Modifier.width(qr.su), horizontalAlignment = Alignment.CenterHorizontally) {
                LinkQrCard(spec.url, qr, spec.qrDescription, spec.qr)
                Spacer(Modifier.height(LumenSpacing.S18.su))
                LText(
                    spec.urlLabel,
                    type.caption,
                    maxLines = 2,
                    color = colors.ink70,
                    textAlign = TextAlign.Center,
                )
            }
            Column(Modifier.width(words.su)) {
                LText(spec.title, type.screenTitle)
                Spacer(Modifier.height((LumenSpacing.S22 * (1f - lift)).su))
                PanelRule()
                Spacer(Modifier.height(LumenSpacing.S10.su))
                LText(spec.about, type.bodySmall, maxLines = 2, color = colors.ink82)
                Spacer(Modifier.height(LumenSpacing.S26.su))
                Column(verticalArrangement = Arrangement.spacedBy(LumenSpacing.S14.su)) {
                    spec.steps.forEachIndexed { i, step -> StepRow(i + 1, step) }
                }
                Spacer(Modifier.height(LumenSpacing.S26.su))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.glass70, shapes.settingsRow)
                        .border(Lumen.strokes.focusBorder, if (fieldFocused) Color.Transparent else colors.ink15, shapes.settingsRow)
                        .focusGlow(fieldFocused, fill = false)
                        .padding(horizontal = LumenSpacing.S26.su, vertical = LumenSpacing.S22.su),
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { typed ->
                            val wasValid = spec.isValid(text)
                            text = typed.filterNot(Char::isWhitespace).take(MAX_TYPED_CHARS)
                            error = null
                            // a whole key pasted (or typed) on the keyboard saves at once: with the keyboard up, Save was
                            // easy to miss and the key was never kept (user 2026-12-07)
                            if (!wasValid && spec.isValid(text)) save()
                            // typing on the system keyboard reaches Lumen only here: it counts as input
                            controller.deps.idle.onInput()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(spec.field)
                            .focusRequester(field.focusRequester)
                            .onFocusChanged { field.focused = it.isFocused },
                        singleLine = true,
                        textStyle = type.body.copy(color = colors.ink, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(colors.focus),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                        decorationBox = { field ->
                            Box {
                                if (text.isEmpty()) LText("API key", type.body, color = colors.ink55)
                                field()
                            }
                        },
                    )
                }
                Spacer(Modifier.height(LumenSpacing.S10.su))
                val status = error
                LText(
                    status ?: "${text.length} / $KEY_LENGTH",
                    type.caption,
                    Modifier.padding(start = LumenSpacing.S6.su),
                    maxLines = 2,
                    color = if (status != null) colors.warning else if (complete) colors.success else colors.ink60,
                )
                Spacer(Modifier.height(LumenSpacing.S26.su))
                // (narrower pills on a narrow panel, so the three keep their words)
                val pillMin = scale.byWidth(PILL_MIN_NARROW_SU, LumenSpacing.PILL_MIN_WIDTH)
                val pillPad = scale.byWidth(PILL_PAD_NARROW_SU, PILL_PAD_SU)
                Row(horizontalArrangement = Arrangement.spacedBy(LumenSpacing.S14.su)) {
                    ActionPill("Open page", focus, spec.open, ::openPage, minWidthSu = pillMin, paddingSu = pillPad)
                    ActionPill("Paste", focus, spec.paste, ::paste, minWidthSu = pillMin, paddingSu = pillPad)
                    ActionPill(if (saving) "Saving" else "Save", focus, spec.saveTag, ::save, minWidthSu = pillMin, paddingSu = pillPad)
                }
            }
        } }
    }
}

/** A web address as a QR code on a white card, to open it on a phone. */
@Composable
internal fun LinkQrCard(
    url: String,
    sizeSu: Float,
    description: String = "QR code for the SteamGridDB API page",
    tag: String = SteamGridDbKeyKeys.QR,
) {
    val colors = Lumen.colors
    val bitmap = remember(url) { qrImageBitmap(encodeQr(url), dark = colors.onFocus, light = Color.White) }
    Box(
        Modifier
            .size(sizeSu.su)
            .background(Color.White, Lumen.shapes.dialog)
            .padding((QR_PADDING_SU * sizeSu / QR_SU).su),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = description,
            modifier = Modifier.fillMaxSize().testTag(tag),
            filterQuality = FilterQuality.None,
        )
    }
}
