package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.theme.LumenTheme
import kotlinx.coroutines.flow.StateFlow

/** A short, non-touchable volume display over the foreground app. Main thread only. */
internal class OverlayVolumeHud(
    private val service: AccessibilityService,
    private val uiSettings: StateFlow<UiSettings>,
) {
    private val main = Handler(Looper.getMainLooper())
    private val volume = CoverVolume()
    private var shown: Pair<ComposeView, OverlayOwner>? = null
    private val removal = Runnable { removeNow() }

    /** Returns false if Android would not allow the accessibility overlay to be added. */
    fun show(level: Int, max: Int, muted: Boolean): Boolean {
        volume.show(level, max, muted)
        if (shown == null) {
            val settings = uiSettings.value
            val owner = OverlayOwner()
            val view = ComposeView(service).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setContent {
                    LumenTheme(settings = settings, reducedMotion = settings.reducedMotion) {
                        CoverVolumeIndicator(volume, Modifier.fillMaxSize())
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
                title = "LumenVolumeHud"
            }
            val added = runCatching { service.getSystemService(WindowManager::class.java).addView(view, params) }
                .onFailure { LumenLog.w(TAG, "volume HUD: add failed", error = it) }
                .isSuccess
            if (!added) {
                owner.destroy()
                return false
            }
            shown = view to owner
        }
        main.removeCallbacks(removal)
        main.postDelayed(removal, CoverVolume.SHOWN_MS + CoverVolume.FADE_OUT_MS + REMOVE_GRACE_MS)
        return true
    }

    fun removeNow() {
        main.removeCallbacks(removal)
        val (view, owner) = shown ?: return
        shown = null
        owner.destroy()
        runCatching { service.getSystemService(WindowManager::class.java).removeView(view) }
            .onFailure { LumenLog.w(TAG, "volume HUD: remove failed", error = it) }
    }

    private companion object {
        const val TAG = "LumenVolumeHud"
        const val REMOVE_GRACE_MS = 100L
    }
}
