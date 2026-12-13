package dev.odinportal.lumen.home.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import dev.odinportal.lumen.home.theme.LumenEasing
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Path
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import dev.odinportal.lumen.home.ui.lumenDropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.core.steam.SteamQrState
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
import kotlinx.coroutines.delay

object SteamSignInKeys {
    const val RETRY = "steam:retry"
    const val QR = "steam:qr"
    const val SUCCESS = "steam:success"
}

val STEAM_SIGN_IN_STEPS = listOf(
    "Open the Steam app on your phone",
    "Tap the shield (Steam Guard)",
    "Tap Scan a QR code and point it here",
)

/** The code's white card on the sign-in screen (400 px on the device) and on an empty tab (330 px). */
private const val QR_CARD_SU = 380f // the RetroAchievements and SteamGridDB codes' size (user, 2026-12-07: Steam's looked small)
internal const val INLINE_QR_CARD_SU = 264f
private const val QR_PADDING_SU = 24f

/** The white margin around the code, in modules, at least (QR's quiet zone is 4). */
private const val QR_QUIET_MODULES = 2

/** How long "N games added" stays before the screen goes back by itself. */
private const val DONE_HOLD_MILLIS = 1_600L

/** Encodes [text] as a QR code without a quiet zone (the card's padding is the quiet zone); true is a dark module. */
fun encodeQr(text: String): BitMatrix =
    QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )

/** One pixel per module; drawn scaled up with [FilterQuality.None] so the edges stay sharp. */
fun qrImageBitmap(matrix: BitMatrix, dark: Color, light: Color): ImageBitmap {
    val darkArgb = dark.toArgb()
    val lightArgb = light.toArgb()
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) darkArgb else lightArgb
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Steam's QR sign-in: the code on a white card at the left, the three steps on the phone and a status line at the
 * right. Polling runs only while the screen is started; B goes back, A asks for a new code after an error or expiry.
 * Once the phone scans the code the card says to approve there; once approved, the card pops into Selene's success
 * badge, the right side names the account and follows the games coming in, and the screen goes back by itself.
 */
@Composable
fun SteamSignInScreen(controller: ShellController, entry: BackStackEntry, forProfile: Boolean = false) {
    val steam = controller.deps.steam
    val qr by steam.qrState.collectAsStateWithLifecycle()
    val account by steam.state.collectAsStateWithLifecycle()
    val focus = rememberScreenFocus(entry)
    val colors = Lumen.colors
    val type = Lumen.typography
    val retryShown = qr is SteamQrState.Error || qr is SteamQrState.Expired
    val approved = qr == SteamQrState.Approved
    val signedIn = account as? SteamAccountState.SignedIn
    val gamesIn = approved && signedIn != null && !signedIn.syncing && signedIn.gameCount != null && signedIn.syncError == null

    LifecycleStartEffect(steam) {
        steam.startQrSignIn(forProfile)
        onStopOrDispose { steam.cancelQrSignIn() }
    }

    fun retry() {
        controller.sounds.play(UiSound.CONFIRM)
        steam.startQrSignIn(forProfile)
    }

    fun done() {
        if (controller.navigator.current == entry) controller.navigator.back()
    }

    LaunchedEffect(retryShown) {
        if (!retryShown) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        focus.focus(SteamSignInKeys.RETRY)
    }

    LaunchedEffect(qr) {
        when (qr) {
            SteamQrState.Approved -> controller.sounds.play(UiSound.SUCCESS)
            SteamQrState.Scanned -> controller.sounds.play(UiSound.MOVE)
            is SteamQrState.Error -> controller.sounds.play(UiSound.ALERT)
            else -> Unit
        }
    }

    LaunchedEffect(gamesIn) {
        if (!gamesIn) return@LaunchedEffect
        delay(DONE_HOLD_MILLIS)
        done()
    }

    ScreenInput(controller, entry) { action, _ ->
        when (action) {
            InputAction.CONFIRM -> {
                if (retryShown) retry() else if (approved) done()
                true
            }
            else -> action.isMove
        }
    }
    ScreenHints(
        controller,
        entry,
        HintSet(
            left = listOf(Hint(InputAction.BACK, "Back")),
            right = when {
                retryShown -> listOf(Hint(InputAction.CONFIRM, "New code"))
                approved -> listOf(Hint(InputAction.CONFIRM, "Done"))
                else -> emptyList()
            },
        ),
    )

    Box(Modifier.fillMaxSize().background(colors.scrimAt(0.35f))) {
        val fit = signInFit(Lumen.scale)
        QrPanel(Modifier.align(Alignment.Center)) { Row(
            horizontalArrangement = Arrangement.spacedBy(fit.gap.su),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (approved) {
                SuccessCard(fit.qr)
            } else {
                val placeholder = when (qr) {
                    is SteamQrState.Error -> "No code"
                    SteamQrState.Expired -> "Code expired"
                    else -> "Loading the code"
                }
                QrCard((qr as? SteamQrState.ShowingQr)?.challengeUrl ?: lastUrl(qr), placeholder, scanned = qr == SteamQrState.Scanned, sizeSu = fit.qr)
            }
            Column(Modifier.width(fit.words.su)) {
                if (approved) {
                    SignedInSide(signedIn)
                } else {
                    val (status, statusColor) = when (val state = qr) {
                        SteamQrState.Idle -> "Asking Steam for a code" to colors.ink70
                        is SteamQrState.ShowingQr -> "Waiting for your phone" to colors.ink70
                        SteamQrState.Scanned -> "Scanned. Approve the sign-in on your phone." to colors.accentInk
                        SteamQrState.Approved -> "" to colors.ink70
                        is SteamQrState.Error -> state.message to colors.warning
                        SteamQrState.Expired -> "The code expired." to colors.warning
                    }
                    LText("Sign in with Steam", type.screenTitle)
                    Spacer(Modifier.height(LumenSpacing.S22.su))
                    PanelRule()
                    Spacer(Modifier.height(LumenSpacing.S26.su))
                    STEAM_SIGN_IN_STEPS.forEachIndexed { index, step ->
                        StepRow(index + 1, step, done = qr == SteamQrState.Scanned)
                        Spacer(Modifier.height(LumenSpacing.S18.su))
                    }
                    Spacer(Modifier.height(LumenSpacing.S16.su))
                    LiveStatus(status, statusColor, pulsing = qr is SteamQrState.ShowingQr || qr == SteamQrState.Scanned || qr == SteamQrState.Idle)
                    if (retryShown) {
                        Spacer(Modifier.height(LumenSpacing.S26.su))
                        ActionPill("New code", focus, SteamSignInKeys.RETRY, ::retry)
                    }
                    Spacer(Modifier.height(LumenSpacing.S34.su))
                    LText(
                        if (forProfile) STEAM_PROFILE_SIGN_IN_NOTE else "The sign-in stays encrypted on this device and is used only to list your games.",
                        type.caption,
                        maxLines = 3,
                    )
                }
            }
        } }
    }
}

/** The note under a profile's own sign-in: who uses it. */
const val STEAM_PROFILE_SIGN_IN_NOTE = "Only this profile uses this sign-in. It stays encrypted on this device."

/** The code the card showed last, kept behind the "approve on your phone" veil after the scan. */
@Composable
private fun lastUrl(qr: SteamQrState): String? {
    val last = remember { mutableStateOf<String?>(null) }
    if (qr is SteamQrState.ShowingQr) last.value = qr.challengeUrl
    if (qr is SteamQrState.Error || qr == SteamQrState.Expired || qr == SteamQrState.Idle) last.value = null
    return if (qr == SteamQrState.Scanned) last.value else null
}

/** Selene's success badge (`DetailPanel`, `Tone.Success`) in the QR card's place: it pops in (0.86 → 1, 220 ms) and the check draws. */
@Composable
private fun SuccessCard(sizeSu: Float = QR_CARD_SU) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val scale = Lumen.scale
    val pop = remember { Animatable(0.86f) }
    val tick = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { pop.animateTo(1f, tween(220, easing = LumenEasing.CubicOut)) }
        tick.animateTo(1f, tween(360, delayMillis = 120, easing = LumenEasing.CubicOut))
    }
    Box(
        Modifier
            .size(sizeSu.su)
            .lumenDropShadow(shapes.dialog, Shadow(radius = scale.dp(60f), color = Color.Black, alpha = 0.55f))
            .background(colors.glass86, shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink15, shapes.dialog),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .size((sizeSu * 0.42f).su)
                .background(colors.success.copy(alpha = 0.16f), Lumen.shapes.circle)
                .border(scale.strokeDp(2f), colors.success.copy(alpha = 0.45f), Lumen.shapes.circle)
                .testTag(SteamSignInKeys.SUCCESS),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size((sizeSu * 0.2f).su)) {
                val w = size.width
                val h = size.height
                val check = Path().apply {
                    moveTo(w * 0.14f, h * 0.53f)
                    lineTo(w * 0.40f, h * 0.78f)
                    lineTo(w * 0.88f, h * 0.24f)
                }
                val drawn = Path()
                PathMeasure().apply {
                    setPath(check, false)
                    getSegment(0f, length * tick.value, drawn, true)
                }
                drawPath(drawn, colors.success, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** The right side once approved: "Signed in", the account, and the games as they come in (each line rises in). */
@Composable
private fun SignedInSide(account: SteamAccountState.SignedIn?) {
    val colors = Lumen.colors
    val type = Lumen.typography
    Rising(delayMillis = 45, fromSu = 18f, millis = 320) {
        LText("Signed in", type.screenTitle)
    }
    Spacer(Modifier.height(LumenSpacing.S10.su))
    Rising(delayMillis = 90, fromSu = 18f, millis = 320) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LText("as ", type.bodyLarge, color = colors.ink70)
            LText(account?.displayName ?: "your Steam account", type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
    Spacer(Modifier.height(LumenSpacing.S34.su))
    Rising(delayMillis = 135, fromSu = 18f, millis = 320) {
        val (line, color) = when {
            account == null -> "Saving the sign-in" to colors.ink70
            account.syncError != null -> "${account.syncError} A in Settings > Users and Accounts tries again." to colors.warning
            account.syncing || account.gameCount == null -> "Finding your games…" to colors.ink70
            else -> "${account.gameCount} games added to your library" to colors.success
        }
        LText(line, type.bodyStrong, maxLines = 3, color = color)
    }
    Spacer(Modifier.height(LumenSpacing.S34.su))
    Rising(delayMillis = 180, fromSu = 18f, millis = 320) {
        LText(
            "Your Steam games show in the GameNative tab.",
            type.caption,
            maxLines = 3,
        )
    }
}

@Composable
internal fun QrCard(url: String?, placeholder: String, scanned: Boolean = false, sizeSu: Float = QR_CARD_SU) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val scale = Lumen.scale
    val bitmap = remember(url) { url?.let { qrImageBitmap(encodeQr(it), dark = colors.onFocus, light = Color.White) } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(
        Modifier
            .size(sizeSu.su)
            .background(if (bitmap != null) Color.White else colors.glass86, shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink15, shapes.dialog)
            .padding(if (bitmap != null) 0.su else QR_PADDING_SU.su),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            val veil by animateFloatAsState(if (scanned) 1f else 0f, tween(260, easing = LumenEasing.CubicOut), label = "scanVeil")
            // whole pixels per module, so every module is drawn the same size and its edges stay crisp
            val codePx = qrCodePx(scale.px(sizeSu), bitmap.width)
            Image(
                bitmap = bitmap,
                contentDescription = "Steam sign-in QR code",
                modifier = Modifier
                    .size(with(density) { codePx.toDp() })
                    .graphicsLayer { alpha = 1f - 0.88f * veil }
                    .testTag(SteamSignInKeys.QR),
                filterQuality = FilterQuality.None,
            )
            if (veil > 0f) {
                Column(Modifier.graphicsLayer { alpha = veil }, horizontalAlignment = Alignment.CenterHorizontally) {
                    PhoneGlyph(colors.onFocus)
                    Spacer(Modifier.height(LumenSpacing.S18.su))
                    LText("Approve on your phone", Lumen.typography.bodyStrong, color = colors.onFocus, textAlign = TextAlign.Center)
                }
            }
        } else {
            LText(placeholder, Lumen.typography.label, maxLines = 4, color = colors.ink60)
        }
    }
}

/** The code's side in px on a card [cardPx] wide: whole pixels per module, a quiet zone of at least 4 modules. */
internal fun qrCodePx(cardPx: Float, modules: Int): Int {
    val perModule = (cardPx / (modules + 2 * QR_QUIET_MODULES)).toInt().coerceAtLeast(1)
    return perModule * modules
}

@Composable
internal fun StepRow(number: Int, text: String, done: Boolean = false) {
    val colors = Lumen.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(44.su)
                .background(if (done) colors.success.copy(alpha = 0.16f) else colors.glass86, Lumen.shapes.circle)
                .border(Lumen.strokes.hairline, if (done) colors.success.copy(alpha = 0.45f) else colors.ink25, Lumen.shapes.circle),
            contentAlignment = Alignment.Center,
        ) {
            LText(number.toString(), Lumen.typography.labelStrong, color = if (done) colors.success else Color.Unspecified)
        }
        Spacer(Modifier.width(LumenSpacing.S18.su))
        LText(text, Lumen.typography.bodyLarge, maxLines = 2, color = colors.ink90)
    }
}

/** A phone with a check on its screen: what the veil over a scanned code asks for. */
@Composable
private fun PhoneGlyph(color: Color) {
    Canvas(Modifier.size(64.su, 96.su)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.08f
        drawRoundRect(
            color,
            topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
            size = androidx.compose.ui.geometry.Size(w - stroke, h - stroke),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.18f),
            style = Stroke(width = stroke),
        )
        val tick = Path().apply {
            moveTo(w * 0.3f, h * 0.5f)
            lineTo(w * 0.45f, h * 0.6f)
            lineTo(w * 0.72f, h * 0.4f)
        }
        drawPath(tick, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * The Steam sign-in right on an empty tab ([HeroWithCard]): the live code on a compact white card at the left, at the
 * right (no logo, user 2026-12-06) the title, the two steps on the phone, the state once there is one to tell, and [actions]. Polls only
 * while it is on screen; signed in, the tab fills.
 */
@Composable
fun SteamQrInline(
    controller: ShellController,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
    hasActions: Boolean = true,
) {
    val steam = controller.deps.steam
    val qr by steam.qrState.collectAsStateWithLifecycle()
    val account by steam.state.collectAsStateWithLifecycle()
    val colors = Lumen.colors
    LifecycleStartEffect(steam) {
        steam.startQrSignIn()
        onStopOrDispose { steam.cancelQrSignIn() }
    }
    LaunchedEffect(qr) {
        when (qr) {
            SteamQrState.Approved -> controller.sounds.play(UiSound.SUCCESS)
            SteamQrState.Scanned -> controller.sounds.play(UiSound.MOVE)
            else -> Unit
        }
    }
    val signedIn = account as? SteamAccountState.SignedIn
    val placeholder = when (qr) {
        is SteamQrState.Error -> "No code"
        SteamQrState.Expired -> "Code expired"
        SteamQrState.Approved -> "Signed in"
        else -> "Loading the code"
    }
    val url = (qr as? SteamQrState.ShowingQr)?.challengeUrl ?: lastUrl(qr)
    // the state only once it says something the code card doesn't (its veil already asks to approve on the phone)
    val status = when (val state = qr) {
        SteamQrState.Approved -> when {
            signedIn == null -> Triple("Signed in", colors.success, false)
            signedIn.syncError != null -> Triple("${signedIn.syncError}", colors.warning, false)
            signedIn.syncing || signedIn.gameCount == null -> Triple("Signed in as ${signedIn.displayName}. Finding your games…", colors.success, true)
            else -> Triple("${signedIn.gameCount} games added", colors.success, false)
        }
        is SteamQrState.ShowingQr -> Triple("Waiting for your phone", colors.ink70, true)
        SteamQrState.Scanned -> Triple("Approve the sign-in on your phone", colors.accentInk, true)
        is SteamQrState.Error -> Triple(state.message, colors.warning, false)
        SteamQrState.Expired -> Triple("The code expired. Switch tabs and back for a new one.", colors.warning, false)
        else -> null
    }
    HeroWithCard(
        modifier = modifier,
        card = { sizeSu -> QrCard(url, placeholder, scanned = qr == SteamQrState.Scanned, sizeSu = sizeSu) },
        badge = null,
        title = "Add your Steam games",
        lines = {
            INLINE_SIGN_IN_STEPS.forEachIndexed { index, step ->
                if (index > 0) Spacer(Modifier.height(LumenSpacing.S14.su))
                StepRow(index + 1, step, done = qr == SteamQrState.Scanned || qr == SteamQrState.Approved)
            }
        },
        status = status,
        actions = actions,
        hasActions = hasActions,
    )
}

/** The two steps beside the code on an empty tab. */
internal val INLINE_SIGN_IN_STEPS = listOf("Open Steam on your phone", "Steam Guard > Scan a QR code")

/** The code card, the gap and the words beside it: Lumen's sizes on the device, narrower on a 4:3 or near-square panel. */
internal class SignInFit(val qr: Float, val gap: Float, val words: Float)

/** The sign-in screen's fit, or with [inline] an empty tab's (a smaller code, a narrower text column). */
internal fun signInFit(scale: dev.odinportal.lumen.home.theme.LumenScale, inline: Boolean = false): SignInFit {
    val qr = if (inline) scale.byWidth(INLINE_QR_CARD_NARROW_SU, INLINE_QR_CARD_SU) else scale.byWidth(QR_CARD_NARROW_SU, QR_CARD_SU)
    val gap = scale.byWidth(GAP_NARROW_SU, if (inline) INLINE_GAP_SU else LumenSpacing.S80)
    val words = if (inline) INLINE_WORDS_SU else WORDS_SU
    val room = scale.viewWidthSu - qr - gap - 2 * scale.byWidth(MARGIN_NARROW_SU, MARGIN_SU) - 2 * scale.byWidth(QR_PANEL_PAD_NARROW_SU, QR_PANEL_PAD_SU)
    return SignInFit(qr, gap, minOf(words, room))
}

/** The text column beside the code (the sign-in screen's and the empty tab's). */
private const val WORDS_SU = 680f
private const val INLINE_WORDS_SU = 600f
private const val INLINE_GAP_SU = 72f
private const val QR_CARD_NARROW_SU = 260f
private const val INLINE_QR_CARD_NARROW_SU = 232f
private const val GAP_NARROW_SU = 40f
private const val MARGIN_SU = 98f
private const val MARGIN_NARROW_SU = 40f


/**
 * The QR pages' frame (user, 2026-12-07: "improve the design"): the code and its words in one sharp glass panel with
 * a hairline edge, PS5's sign-in card, instead of a bare white square floating on the backdrop.
 */
@Composable
internal fun QrPanel(modifier: Modifier = Modifier, lift: Float = 0f, content: @Composable () -> Unit) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val pad = Lumen.scale.byWidth(QR_PANEL_PAD_NARROW_SU, QR_PANEL_PAD_SU)
    Box(
        modifier
            .background(colors.glass70, shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink15, shapes.dialog)
            // with the keyboard up ([lift] 1) the top edge hugs the content so the field stays above the keyboard
            .padding(start = pad.su, end = pad.su, bottom = pad.su, top = (pad * (1f - lift)).su),
    ) { content() }
}

/** The hairline under a QR panel's title. */
@Composable
internal fun PanelRule() {
    Box(Modifier.fillMaxWidth().height(Lumen.strokes.hairline).background(Lumen.colors.ink15))
}

/** A QR panel's state: a dot (breathing while it waits on the phone) and one short line. */
@Composable
internal fun LiveStatus(text: String, color: Color, pulsing: Boolean) {
    if (text.isEmpty()) return
    val pulse = if (pulsing) {
        val breath by rememberInfiniteTransition(label = "liveStatus").animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(LIVE_PULSE_MILLIS, easing = LumenEasing.CubicOut), RepeatMode.Reverse),
            label = "liveDot",
        )
        breath
    } else {
        1f
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.su).graphicsLayer { alpha = pulse }.background(color, Lumen.shapes.circle))
        Spacer(Modifier.width(LumenSpacing.S14.su))
        LText(text, Lumen.typography.bodyStrong, maxLines = 3, color = color)
    }
}

internal const val QR_PANEL_PAD_SU = 56f
internal const val QR_PANEL_PAD_NARROW_SU = 32f
private const val LIVE_PULSE_MILLIS = 900
