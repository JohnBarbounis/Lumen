package dev.odinportal.lumen.home.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenSpacing
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText

fun encodeQr(text: String): BitMatrix =
    QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )

fun qrImageBitmap(matrix: BitMatrix, dark: Color, light: Color): ImageBitmap {
    val darkArgb = dark.toArgb()
    val lightArgb = light.toArgb()
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) darkArgb else lightArgb
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

internal fun qrCodePx(cardPx: Float, modules: Int): Int =
    (cardPx / (modules + 4)).toInt().coerceAtLeast(1) * modules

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

internal const val INLINE_QR_CARD_SU = 264f
internal const val QR_PANEL_PAD_SU = 56f
internal const val QR_PANEL_PAD_NARROW_SU = 32f

internal class SignInFit(val qr: Float, val gap: Float, val words: Float)

internal fun signInFit(scale: dev.odinportal.lumen.home.theme.LumenScale, inline: Boolean = false): SignInFit {
    val qr = if (inline) scale.byWidth(232f, INLINE_QR_CARD_SU) else scale.byWidth(260f, 380f)
    val gap = scale.byWidth(40f, if (inline) 72f else LumenSpacing.S80)
    val words = if (inline) 600f else 680f
    val room = scale.viewWidthSu - qr - gap - 2 * scale.byWidth(40f, 98f) - 2 * scale.byWidth(QR_PANEL_PAD_NARROW_SU, QR_PANEL_PAD_SU)
    return SignInFit(qr, gap, minOf(words, room))
}

@Composable
internal fun QrPanel(modifier: Modifier = Modifier, lift: Float = 0f, content: @Composable () -> Unit) {
    val colors = Lumen.colors
    val shapes = Lumen.shapes
    val pad = Lumen.scale.byWidth(QR_PANEL_PAD_NARROW_SU, QR_PANEL_PAD_SU)
    Box(
        modifier
            .background(colors.glass70, shapes.dialog)
            .border(Lumen.strokes.hairline, colors.ink15, shapes.dialog)
            .padding(start = pad.su, end = pad.su, bottom = pad.su, top = (pad * (1f - lift)).su),
    ) { content() }
}

@Composable
internal fun PanelRule() {
    Box(Modifier.fillMaxWidth().height(Lumen.strokes.hairline).background(Lumen.colors.ink15))
}

@Composable
internal fun LiveStatus(text: String, color: Color, pulsing: Boolean) {
    if (text.isEmpty()) return
    val pulse = if (pulsing) {
        val breath by rememberInfiniteTransition(label = "liveStatus").animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(900, easing = LumenEasing.CubicOut), RepeatMode.Reverse),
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
