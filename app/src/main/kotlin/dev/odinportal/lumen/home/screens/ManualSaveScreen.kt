package dev.odinportal.lumen.home.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.odinportal.lumen.core.saves.SaveEncryption
import dev.odinportal.lumen.core.saves.SaveFileArchive
import dev.odinportal.lumen.home.ManualSaveFiles
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.rememberScreenFocus
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.ActionPill
import dev.odinportal.lumen.home.ui.FieldFrame
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.rememberTextEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException

private data class PendingSave(val source: Uri, val contents: ByteArray, val suffix: String)

/** Manual single-file export. Recovery writes a new file, never over the game's original. */
@Composable
fun ManualSaveScreen(controller: ShellController, entry: BackStackEntry, recover: Boolean) {
    val context = LocalContext.current
    val files = remember(context) { ManualSaveFiles(context.contentResolver) }
    val scope = rememberCoroutineScope()
    val field = rememberTextEntry(controller.onKeyboardToggled)
    val focus = rememberScreenFocus(entry)
    var text by remember { mutableStateOf("") }
    var firstPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingSecret by remember { mutableStateOf<CharArray?>(null) }
    var pendingSave by remember { mutableStateOf<PendingSave?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { pendingSecret?.fill('\u0000') }
    }

    val destination = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val save = pendingSave
        pendingSave = null
        if (tree == null || save == null) {
            busy = false
            message = "Cancelled."
        } else {
            scope.launch {
                val result = saveOperation { files.writeNew(tree, save.source, save.contents, save.suffix) }
                busy = false
                message = result.fold(
                    onSuccess = { name -> if (recover) "Recovered as $name. Move it to the game's save folder." else "Backup created: $name" },
                    onFailure = { "Couldn't create or verify the new file." },
                )
            }
        }
    }
    val source = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val secret = pendingSecret
        pendingSecret = null
        if (uri == null || secret == null) {
            secret?.fill('\u0000')
            busy = false
            message = "Cancelled."
        } else {
            scope.launch {
                val result = try {
                    saveOperation {
                        if (recover) {
                            val archive = SaveEncryption.decrypt(files.readBackup(uri), secret)
                            val file = SaveFileArchive.decode(archive)
                            PendingSave(uri, file.contents, file.name)
                        } else {
                            val archive = SaveFileArchive.encode(files.readSave(uri))
                            PendingSave(uri, SaveEncryption.encrypt(archive, secret), "save.lumensave")
                        }
                    }
                } finally {
                    secret.fill('\u0000')
                }
                result.fold(
                    onSuccess = { save ->
                        pendingSave = save
                        try {
                            destination.launch(null)
                        } catch (_: ActivityNotFoundException) {
                            pendingSave = null
                            busy = false
                            message = "No folder picker is available."
                        }
                    },
                    onFailure = { error ->
                        busy = false
                        message = if (error is GeneralSecurityException && recover) {
                            "Wrong passphrase or damaged backup."
                        } else {
                            "Couldn't read the file. Check access and the 16 MB limit."
                        }
                    },
                )
            }
        }
    }

    fun proceed() {
        if (busy) return
        if (text.isEmpty()) {
            message = "Enter a passphrase."
            return
        }
        if (!recover && firstPassphrase == null) {
            firstPassphrase = text
            text = ""
            message = null
            field.open()
            return
        }
        if (!recover && text != firstPassphrase) {
            text = ""
            firstPassphrase = null
            message = "Passphrases don't match."
            field.open()
            return
        }
        pendingSecret = text.toCharArray()
        text = ""
        firstPassphrase = null
        busy = true
        message = null
        field.hideKeyboard()
        try {
            source.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            pendingSecret?.fill('\u0000')
            pendingSecret = null
            busy = false
            message = "No file picker is available."
        }
    }

    LaunchedEffect(field) {
        withFrameNanos { }
        field.open()
    }
    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.MENU -> { proceed(); true }
            InputAction.BACK -> field.putKeyboardAway()
            InputAction.DOWN -> {
                field.hideKeyboard()
                focus.focus(CONTINUE)
                true
            }
            InputAction.UP -> { field.open(); true }
            InputAction.CONFIRM -> if (field.focused) { field.open(); true } else focus.activateFocused()
            else -> action.isMove
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, if (field.keyboardUp) "Hide keyboard" else "Back")),
            right = listOf(Hint(InputAction.MENU, "Continue"), Hint(InputAction.CONFIRM, "Select")),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.padding(top = 45.su, start = 35.su, end = 35.su).widthIn(max = 850.su),
            verticalArrangement = Arrangement.spacedBy(14.su),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LText(if (recover) "Recover save" else "Back up save", type.screenTitle)
            if (!field.keyboardUp) {
                LText(
                    if (recover) "Select a backup. Recovery creates a new file; move it to the game's save folder."
                    else "Select one accessible save file under 16 MB, then a folder for the encrypted backup.",
                    type.bodySmall,
                    maxLines = 3,
                    color = colors.ink82,
                )
            }
            LText("A lost passphrase cannot be recovered.", type.bodySmall, color = colors.ink82)
            FieldFrame(k = 1f, active = field.focused, searchIcon = false) {
                if (text.isEmpty()) {
                    LText(if (firstPassphrase == null) "Passphrase" else "Repeat passphrase", type.body, color = colors.ink55)
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(256); controller.deps.idle.onInput() },
                    modifier = Modifier.fillMaxWidth().testTag("save:passphrase")
                        .focusRequester(field.focusRequester).onFocusChanged { field.focused = it.isFocused },
                    singleLine = true,
                    textStyle = type.body.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.focus),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { proceed() }),
                )
            }
            message?.let { LText(it, type.caption, maxLines = 3, color = colors.ink82) }
            if (!field.keyboardUp) {
                ActionPill(if (busy) "Working" else "Continue", focus, CONTINUE, ::proceed)
            }
        }
    }
}

private suspend fun <T> saveOperation(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
    try {
        Result.success(block())
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: SecurityException) {
        Result.failure(e)
    } catch (e: GeneralSecurityException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: UnsupportedOperationException) {
        Result.failure(e)
    } catch (e: IllegalStateException) {
        Result.failure(e)
    }
}

private const val CONTINUE = "save:continue"
