package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.home.shell.tapToFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.BackStackEntry
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.Hint
import dev.odinportal.lumen.home.shell.HintSet
import dev.odinportal.lumen.home.shell.Profile
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.SeleneTile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The fixed Vantablack accent used for profile tiles. */
@Composable
fun profileAccent(profile: Profile): Color = Lumen.colors.accent

/** Selene's avatar without a picture: the first letter on the profile's accent. */
@Composable
fun ProfileAvatar(profile: Profile, sizeSu: Float, modifier: Modifier = Modifier) {
    val scale = Lumen.scale
    Box(modifier.size(sizeSu.su).clip(CircleShape).background(profileAccent(profile), CircleShape), contentAlignment = Alignment.Center) {
        val avatar = profile.avatar
        if (avatar != null) {
            dev.odinportal.lumen.home.ui.ArtImage(avatarModel(avatar), Modifier.fillMaxSize(), decodeWidth = 256, decodeHeight = 256)
        } else {
            LText(
                profile.name.take(1).uppercase().ifEmpty { "?" },
                Lumen.typography.title.copy(fontSize = scale.sp(sizeSu * 0.42f), fontWeight = FontWeight.Normal),
                color = Color.White,
            )
        }
    }
}

/** Coil model for an avatar: a built-in `avatars/<file>` from the app's assets, else a kept picture's path. */
fun avatarModel(avatar: String): String =
    if (avatar.startsWith("avatars/")) "file:///android_asset/third_party/$avatar" else "file://$avatar"

/**
 * Selene's Who's playing?: the profiles as round tiles, each ringed in its own accent, and Add. A signs one in, Y edits
 * it, X removes it (pressed twice), B goes back (at start there is nowhere to go back to).
 */
@Composable
fun WhoScreen(controller: ShellController, entry: BackStackEntry, atStart: Boolean) {
    val manager = controller.profiles
    LaunchedEffect(manager) { manager.ensureFirst() }
    val profiles = manager.book.profiles
    // kept for Back from a profile's steps
    var index by rememberSaveable { mutableIntStateOf(profiles.indexOfFirst { it.id == manager.book.activeId }.coerceAtLeast(0)) }
    val scope = rememberCoroutineScope()
    // signed in as a kids' profile: no Add, Edit or Remove, and signing someone else in needs the parent's PIN
    val kidsSignedIn = manager.activeKids != null
    val count = profiles.size + if (kidsSignedIn) 0 else 1
    val focused = index.coerceIn(0, count - 1)
    // Selene's SignIn: the others fade (220 ms) while the picked tile grows to 1.22 (380 ms); home follows at 260 ms
    var signingIn by remember { mutableStateOf<Int?>(null) }

    ScreenInput(controller, entry) { action, _ ->
        if (signingIn != null) return@ScreenInput true
        when (action) {
            InputAction.LEFT, InputAction.RIGHT -> {
                val next = focused + if (action == InputAction.RIGHT) 1 else -1
                if (next in 0 until count) {
                    index = next
                    controller.sounds.play(UiSound.MOVE)
                }
            }
            InputAction.CONFIRM -> {
                val profile = profiles.getOrNull(focused)
                if (profile == null) {
                    // opening the steps plays its own sound (one, not Confirm over it)
                    controller.navigate(Destination.ProfileEdit(null))
                } else {
                    val index = focused
                    val signIn = {
                        controller.sounds.play(UiSound.LOGIN_SELECT)
                        signingIn = index
                        scope.launch {
                            val started = System.currentTimeMillis()
                            manager.switchTo(profile.id)
                            delay((SIGN_IN_LEAVE_MILLIS - (System.currentTimeMillis() - started)).coerceAtLeast(0L))
                            controller.navigator.popToRoot()
                        }
                    }
                    if (kidsSignedIn && profile.id != manager.book.activeId) controller.withParentalPin("Switch profile") { signIn() } else signIn()
                }
            }
            // the profile's kids' settings, behind the parent's PIN once there is one
            InputAction.MENU -> profiles.getOrNull(focused)?.let { profile ->
                controller.withParentalPin("Kids' profile") { controller.navigate(Destination.KidsProfile(profile.id)) }
            }
            InputAction.ALT -> profiles.getOrNull(focused)?.takeIf { !kidsSignedIn }?.let {
                controller.navigate(Destination.ProfileEdit(it.id))
            }
            // Selene's LoginScene: X asks first ("Remove <name>?"), Keep is the safe answer
            InputAction.INFO -> profiles.getOrNull(focused)?.takeIf { !kidsSignedIn }?.let { profile ->
                controller.openDialog(
                    dev.odinportal.lumen.home.shell.ShellDialog(
                        icon = dev.odinportal.lumen.home.ui.LumenIcon.PERSON,
                        title = "Remove ${profile.name}?",
                        body = "Their favourites and playtime are deleted.",
                        yesLabel = "Remove",
                        noLabel = "Keep",
                        warning = true,
                        widthSu = dev.odinportal.lumen.home.shell.ShellDialog.WIDTH,
                        onYes = {
                            scope.launch { manager.remove(profile.id) }
                            index = (focused - 1).coerceAtLeast(0)
                        },
                        onNo = { controller.sounds.play(UiSound.BACK) },
                    ),
                )
            }
            InputAction.BACK -> return@ScreenInput atStart
            else -> return@ScreenInput false
        }
        true
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = (if (atStart) emptyList() else listOf(Hint(InputAction.BACK, "Back"))) +
                when {
                    focused >= profiles.size -> emptyList()
                    kidsSignedIn -> listOf(Hint(InputAction.MENU, "Kids' profile"))
                    else -> listOf(Hint(InputAction.ALT, "Edit profile"), Hint(InputAction.INFO, "Remove"), Hint(InputAction.MENU, "Kids' profile"))
                },
            right = listOf(Hint(InputAction.CONFIRM, "Select")),
        ),
    )

    val colors = Lumen.colors
    val type = Lumen.typography
    val scale = Lumen.scale
    val k = scale.seleneFit
    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.6f)), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(bottom = (60f * k).su), horizontalAlignment = Alignment.CenterHorizontally) {
            LText("Who's playing?", type.title.copy(fontSize = scale.sp(44f * k)))
            Row(Modifier.padding(top = (70f * k).su)) {
                profiles.forEachIndexed { i, profile ->
                    Rising(delayMillis = 160 + i * 55, fromSu = 14f * k, millis = 300) {
                        WhoTile(profile.name, i == focused, profileAccent(profile), k, signingIn, Modifier.tapToFocus(i == focused, onFocus = { if (signingIn == null) index = i })) { ProfileAvatar(profile, 168f * k) }
                    }
                }
                if (!kidsSignedIn) Rising(delayMillis = 160 + profiles.size * 55, fromSu = 14f * k, millis = 300) {
                    WhoTile("Add", focused == profiles.size, null, k, signingIn, Modifier.testTag(WHO_ADD_TAG).tapToFocus(focused == profiles.size, onFocus = { if (signingIn == null) index = profiles.size })) {
                        Canvas(Modifier.size((60f * k).su)) {
                            val w = size.width
                            val c = colors.inkAt(0.85f)
                            drawLine(c, Offset(w / 2, w * 0.15f), Offset(w / 2, w * 0.85f), w * 0.07f, StrokeCap.Round)
                            drawLine(c, Offset(w * 0.15f, w / 2), Offset(w * 0.85f, w / 2), w * 0.07f, StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WhoTile(name: String, focused: Boolean, accent: Color?, k: Float, signingIn: Int?, modifier: Modifier, face: @Composable () -> Unit) {
    val type = Lumen.typography
    val scale = Lumen.scale
    val leaving = signingIn != null
    val alpha by animateFloatAsState(if (leaving && !focused) 0f else 1f, tween(220, easing = LumenEasing.CubicOut), label = "whoFade")
    // the tile's own focus scale is 1.1: this takes the picked one on to Selene's 1.22
    val grow by animateFloatAsState(if (leaving && focused) WHO_SIGN_IN_SCALE / WHO_FOCUS_SCALE else 1f, tween(380, easing = LumenEasing.CubicOut), label = "whoGrow")
    Column(Modifier.padding(horizontal = (28f * k).su).graphicsLayer { this.alpha = alpha }.then(modifier), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.graphicsLayer { scaleX = grow; scaleY = grow }) {
            SeleneTile(170f * k, 170f * k, 85f * k, focused, gapSu = 9f * k, strokeSu = 3f * k, focusScale = WHO_FOCUS_SCALE, ringColor = accent) { face() }
        }
        LText(name, type.bodyLarge.copy(fontSize = scale.sp(24f * k)), Modifier.padding(top = (22f * k).su))
    }
}

private const val WHO_FOCUS_SCALE = 1.1f
internal const val WHO_ADD_TAG = "who:add"
private const val WHO_SIGN_IN_SCALE = 1.22f
private const val SIGN_IN_LEAVE_MILLIS = 260L
