package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.theme.Lumen
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.theme.su
import dev.odinportal.lumen.home.ui.LText
import dev.odinportal.lumen.home.ui.ArtImage
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.LumenIconImage
import kotlinx.coroutines.flow.StateFlow

/**
 * A short message over the game ("Screenshot saved"): Lumen's glass pill at the top of the screen for [SHOW_MS], drawn in an
 * accessibility overlay that takes no touch and no focus, so the game keeps playing under it. Gone at once when the next
 * screenshot is taken. Main thread.
 */
internal class OverlayToast(private val service: AccessibilityService, private val uiSettings: StateFlow<UiSettings>) {
    private val main = Handler(Looper.getMainLooper())
    private var shown: Pair<ComposeView, OverlayOwner>? = null
    private var shownIsHint = false
    private val removal = Runnable { removeNow() }

    /** [hint]: a plain line (no tick), e.g. how to go home. */
    fun show(message: String, ok: Boolean, hint: Boolean = false, avatarUrl: String? = null, durationMillis: Long? = null) {
        removeNow()
        val settings = uiSettings.value
        // a hint stays as long as its second press is still taken (DoubleHomeDetector.GUARDED_WINDOW_MILLIS)
        val showMs = if (hint) DoubleHomeDetector.GUARDED_WINDOW_MILLIS
        else durationMillis?.let(settings.notifications.time::of) ?: SHOW_MS
        val owner = OverlayOwner()
        val topPx = service.resources.displayMetrics.heightPixels * TOP_SHARE
        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                val alpha = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    val motion = if (settings.reducedMotion) 0 else FADE_MS
                    alpha.animateTo(1f, tween(motion, easing = LumenEasing.CubicOut))
                    kotlinx.coroutines.delay(showMs - 2L * motion)
                    alpha.animateTo(0f, tween(motion, easing = LumenEasing.CubicOut))
                }
                LumenTheme(settings = settings, reducedMotion = settings.reducedMotion) {
                    // the window covers the screen and Compose places the pill: a wrap-size overlay window was laid out
                    // larger than the pill on the device, which left it off centre (user, 2026-12-10)
                    Box(Modifier.fillMaxSize().padding(top = with(androidx.compose.ui.platform.LocalDensity.current) { topPx.toDp() }), contentAlignment = Alignment.TopCenter) {
                        QuickToast(message, ok, hint = hint, avatarUrl = avatarUrl, modifier = Modifier.graphicsLayer { this.alpha = alpha.value })
                    }
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "LumenToast"
        }
        val added = runCatching { service.getSystemService(WindowManager::class.java).addView(view, params) }
            .onFailure { LumenLog.w(TAG, "toast: add failed", error = it) }
            .isSuccess
        if (!added) {
            owner.destroy()
            return
        }
        shown = view to owner
        shownIsHint = hint
        main.postDelayed(removal, showMs + REMOVE_GRACE_MS)
    }

    /** When a hint was last removed ([android.os.SystemClock.uptimeMillis]), 0 if never. */
    var hintRemovedAt = 0L
        private set

    /** Removes the message only if it is a hint (a "Screenshot saved" stays). */
    fun removeHint() {
        if (!shownIsHint || shown == null) return
        removeNow()
        hintRemovedAt = android.os.SystemClock.uptimeMillis()
    }

    fun removeNow() {
        main.removeCallbacks(removal)
        val (view, owner) = shown ?: return
        shown = null
        owner.destroy()
        runCatching { service.getSystemService(WindowManager::class.java).removeView(view) }
    }

    private companion object {
        const val TAG = "LumenToast"
        const val SHOW_MS = 1_600L
        const val FADE_MS = 160
        const val REMOVE_GRACE_MS = 100L

        /** The pill's top, as a share of the screen's height. */
        const val TOP_SHARE = 0.05f
    }
}

/** The toast's pill: a tick or an error sign and one short line, on Lumen's glass. */
@Composable
internal fun QuickToast(message: String, ok: Boolean, modifier: Modifier = Modifier, hint: Boolean = false, avatarUrl: String? = null) {
    val colors = Lumen.colors
    Row(
        modifier
            .padding(12.su)
            .background(colors.glass97, Lumen.shapes.chip)
            .border(Lumen.strokes.hairline, colors.ink15, Lumen.shapes.chip)
            .testTag(TOAST_TAG)
            .padding(horizontal = 26.su, vertical = 14.su),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hint) {
            LText(message, Lumen.typography.bodyStrong, maxLines = 1)
        } else {
            Box(Modifier.size(28.su), contentAlignment = Alignment.Center) {
                LumenIconImage(if (ok) LumenIcon.DONE else LumenIcon.ERROR, if (ok) colors.success else colors.warning, Modifier.size(28.su))
                if (avatarUrl != null) {
                    ArtImage(avatarUrl, Modifier.size(28.su).clip(CircleShape).testTag(TOAST_AVATAR_TAG))
                }
            }
            LText(message, Lumen.typography.bodyStrong, Modifier.padding(start = 12.su), maxLines = 1)
        }
    }
}

internal const val TOAST_TAG = "quick:toast"
internal const val TOAST_AVATAR_TAG = "quick:toast:avatar"
