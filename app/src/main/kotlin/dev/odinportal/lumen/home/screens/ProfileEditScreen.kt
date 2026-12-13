package dev.odinportal.lumen.home.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import dev.odinportal.lumen.home.ui.TextEntryField
import dev.odinportal.lumen.home.ui.rememberTextEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.layout
import dev.odinportal.lumen.home.shell.ProfileManager
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText

private const val MAX_NAME = 16

/** Profile setup steps: name and avatar. */
internal const val PROFILE_STEPS = 2

/**
 * A profile's name, Selene's first profile step (`ProfileSteps.NameStep`): the name on the system keyboard, which comes up
 * with the step. The keyboard's Next or Start goes on to the avatar; A brings the keyboard back. B hides the keyboard, then
 * leaves. Someone new is only created at the last step; B out of here drops them.
 */
@Composable
fun ProfileEditScreen(controller: ShellController, entry: BackStackEntry, profileId: String?) {
    val manager = controller.profiles
    val editing = manager.book.profiles.firstOrNull { it.id == profileId }
    // (kept when B comes back here from the avatar; a fresh start drops someone left half set up)
    var name by rememberSaveable {
        if (editing == null) manager.dropDraft()
        mutableStateOf(editing?.name.orEmpty())
    }
    val field = rememberTextEntry(controller.onKeyboardToggled)

    LaunchedEffect(field) {
        withFrameNanos { }
        field.open()
    }

    fun next() {
        field.hideKeyboard()
        val chosen = name.trim()
        if (editing != null) {
            manager.rename(editing.id, chosen)
            controller.navigate(Destination.AvatarPicker(editing.id))
        } else {
            manager.startDraft(chosen)
            controller.navigate(Destination.AvatarPicker(ProfileManager.DRAFT_ID))
        }
    }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.MENU -> next()
            InputAction.CONFIRM -> field.open()
            InputAction.BACK -> {
                if (field.putKeyboardAway()) return@ScreenInput true
                if (editing == null) manager.dropDraft()
                return@ScreenInput false
            }
            else -> Unit
        }
        true
    }
    val keyboardUp = field.keyboardUp
    ScreenHints(
        controller,
        entry,
        if (keyboardUp) {
            HintSet(left = listOf(Hint(InputAction.BACK, "Hide keyboard")), right = listOf(Hint(InputAction.MENU, "Next")))
        } else {
            HintSet(left = listOf(Hint(InputAction.BACK, "Back")), right = listOf(Hint(InputAction.MENU, "Next"), Hint(InputAction.CONFIRM, "Keyboard")))
        },
    )

    val type = Lumen.typography
    val scale = Lumen.scale
    val k = minOf(1f, (scale.viewHeightSu - 104f) / (1080f - 140f))
    // their own picture (as on Who's playing?), the name as it is typed (QA 2026-12-05: editing showed the initial)
    val preview = (editing ?: manager.draft.takeIf { profileId == null })?.copy(name = name.ifEmpty { "?" })
        ?: Profile(profileId ?: "new", name.ifEmpty { "?" }, emptySet(), HomeMode.SPOTLIGHT)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).padding(top = (60f * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
            LText("What should we call you?", type.screenTitle.copy(fontSize = scale.sp(40f * k)), Modifier.padding(bottom = (20f * k).su))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(preview, 96f * k)
                Column(Modifier.padding(start = (28f * k).su)) {
                    TextEntryField(
                        value = name,
                        onValueChange = { typed ->
                            name = typed.take(MAX_NAME)
                            // typing on the system keyboard reaches Lumen only here: it counts as input
                            controller.deps.idle.onInput()
                        },
                        entry = field,
                        k = k,
                        placeholder = "Name",
                        keyboardOptions = NAME_KEYBOARD,
                        keyboardActions = KeyboardActions(onNext = { next() }),
                        searchIcon = false,
                        tag = PROFILE_NAME_FIELD,
                    )
                }
            }
        }
        ProfileStepDots(0, Modifier.align(Alignment.BottomCenter))
    }
}

internal const val PROFILE_NAME_FIELD = "profile:name"

/** The system keyboard's settings for a name: each word capitalised, no autocorrect, its action key goes on. */
internal val NAME_KEYBOARD = KeyboardOptions(
    capitalization = KeyboardCapitalization.Words,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Text,
    imeAction = ImeAction.Next,
)

/**
 * Selene's step dots under the profile steps: 8 su dots 10 apart, the current one 24 wide and full ink (the others 30 %),
 * widening over 220 ms; 58 su above the foot.
 */
@Composable
internal fun ProfileStepDots(step: Int, modifier: Modifier = Modifier) {
    val colors = Lumen.colors
    val pxPerSu = Lumen.scale.pxPerSu
    Row(modifier.padding(bottom = 58.su)) {
        repeat(PROFILE_STEPS) { i ->
            val on = i == step
            // each step is its own screen: the current dot widens as it comes in
            val width = remember { androidx.compose.animation.core.Animatable(8f) }
            val spec = Lumen.motion.fade<Float>(220)
            androidx.compose.runtime.LaunchedEffect(on) {
                width.animateTo(if (on) 24f else 8f, spec)
            }
            Box(
                Modifier
                    .padding(horizontal = 5.su)
                    .height(8.su)
                    .layout { measurable, constraints ->
                        val w = (width.value * pxPerSu).toInt()
                        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                        layout(w, placeable.height) { placeable.place(0, 0) }
                    }
                    .background(colors.inkAt(if (on) 1f else 0.3f), Lumen.shapes.chip),
            )
        }
    }
}

/** The profile steps are done (saved, or left from their first): back to where they were opened from. */
internal fun ShellController.leaveProfileSteps() {
    while (navigator.current.destination.let { it is Destination.ProfileEdit || it is Destination.AvatarPicker }) {
        if (!navigator.back()) break
    }
}
