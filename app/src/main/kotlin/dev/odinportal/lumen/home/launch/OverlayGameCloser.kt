package dev.odinportal.lumen.home.launch

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.shell.GameCloserPort
import dev.odinportal.lumen.home.shell.LaunchOrigin
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenTheme
import dev.odinportal.lumen.home.ui.CLOSING_COLLAPSE_MS
import dev.odinportal.lumen.home.ui.CLOSING_FADE_OUT_MS
import dev.odinportal.lumen.home.ui.ClosingScreen
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.flow.StateFlow

internal fun gameAppInfoIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )

/**
 * Selene's Close game on stock Android. No app may end another, so Lumen's loading-screen service does what a player
 * would: the game's App info page opens under Selene's closing screen (an accessibility overlay over everything), the
 * service presses Force stop and confirms, goes back to Lumen, and the screen fades away. Main thread only.
 */
class OverlayGameCloser(
    private val context: Context,
    private val uiSettings: StateFlow<UiSettings>,
) : GameCloserPort {
    private val main = Handler(Looper.getMainLooper())
    private var closing = false

    override fun canClose(): Boolean = GameScreenService.isConnected()

    override fun close(game: GameView, packageName: String, onDone: (Boolean) -> Unit) =
        close(game, packageName, origin = null, onDone = onDone)

    override fun close(game: GameView, packageName: String, origin: (() -> LaunchOrigin?)?, onDone: (Boolean) -> Unit) {
        val service = GameScreenService.service()
        if (service == null || closing) {
            onDone(false)
            return
        }
        closing = true
        val settings = uiSettings.value
        val owner = OverlayOwner()
        var leaving by mutableStateOf(false)
        val windowManager = service.getSystemService(WindowManager::class.java)
        lateinit var remove: () -> Unit
        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                val alpha = remember { Animatable(0f) }
                val collapse = remember { Animatable(0f) }
                var collapseOrigin by remember { mutableStateOf<LaunchOrigin?>(null) }
                LaunchedEffect(leaving) {
                    if (!leaving) {
                        alpha.animateTo(1f, tween(FADE_IN_MS, easing = LumenEasing.CubicOut))
                    } else {
                        val resolved = if (!settings.reducedMotion) origin?.invoke() else null
                        if (resolved != null) {
                            collapseOrigin = resolved
                            collapse.animateTo(1f, tween(CLOSING_COLLAPSE_MS, easing = OverlayLaunchCover.SineInOut))
                        } else {
                            alpha.animateTo(0f, tween(CLOSING_FADE_OUT_MS, easing = OverlayLaunchCover.SineInOut))
                        }
                        main.post { remove() }
                    }
                }
                LumenTheme(settings = settings, reducedMotion = settings.reducedMotion) {
                    ClosingScreen(
                        game,
                        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
                        collapseProgress = collapse.value,
                        collapseOrigin = collapseOrigin,
                    )
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "LumenClosingScreen"
        }
        windowManager.addView(view, params)
        remove = {
            owner.destroy()
            runCatching { windowManager.removeView(view) }
            closing = false
        }

        main.postDelayed({
            val appInfo = gameAppInfoIntent(packageName)
            if (runCatching { context.startActivity(appInfo, dev.odinportal.lumen.home.display.MainDisplayLaunch.options()) }.isFailure) {
                leaving = true
                onDone(false)
                return@postDelayed
            }

            service.forceStop(packageName) { ok, backs ->
                // App info (and its confirmation, when the button was found but not the OK) closes, and Lumen is in
                // front again before the screen lifts: a failure never leaves Settings open on the player.
                service.leaveSettings(backs) {
                    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { home ->
                        val options = ActivityOptions.makeCustomAnimation(context, 0, 0).apply {
                            if (dev.odinportal.lumen.home.display.MainDisplayLaunch.pinned) {
                                setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                            }
                        }.toBundle()
                        runCatching {
                            context.startActivity(
                                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                                options,
                            )
                        }
                    }
                    awaitLumenAndLeave(service, System.currentTimeMillis()) {
                        leaving = true
                        onDone(ok)
                    }
                }
            }
        }, FADE_IN_MS.toLong())
    }

    private fun awaitLumenAndLeave(
        service: GameScreenService,
        startedAtMs: Long,
        seenAtMs: Long = 0L,
        onReady: () -> Unit,
    ) {
        val now = System.currentTimeMillis()
        val elapsed = now - startedAtMs
        val inFront = service.isLumenInFront()
        val frontSince = when {
            !inFront -> 0L
            seenAtMs > 0L -> seenAtMs
            else -> now
        }
        val settled = inFront && elapsed >= SETTLE_MS && (now - frontSince) >= FRONT_SETTLE_MS
        if (settled || elapsed >= MAX_SETTLE_MS) {
            onReady()
            return
        }
        main.postDelayed({ awaitLumenAndLeave(service, startedAtMs, frontSince, onReady) }, SETTLE_POLL_MS)
    }

    private companion object {
        /** Selene's closing screen: in over 320 ms; once the game is gone the home catches up (650 ms), then 450 ms out. */
        const val FADE_IN_MS = 320
        const val SETTLE_MS = 650L
        const val FRONT_SETTLE_MS = 160L
        const val MAX_SETTLE_MS = 1_500L
        const val SETTLE_POLL_MS = 50L
    }
}
