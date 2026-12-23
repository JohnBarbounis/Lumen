package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.rememberBatteryInfo
import dev.odinportal.lumen.home.theme.LumenEasing
import dev.odinportal.lumen.home.theme.LumenTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The in-game quick panel's window (ADR-0020): an accessibility overlay of Lumen's service over the running game, shown
 * while Home is held. The game keeps running behind it.
 *
 * The window takes input focus while it is up: controller keys already reach Lumen first through the service's key
 * filter ([GameKeys]), but the D-pad's hat and the sticks are motion events that only the focused window gets, so the
 * panel takes them too and the game sees none of it. Nothing runs while the panel is closed: no window, no receiver.
 * Main thread only.
 */
internal class OverlayQuickPanel(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
    private val uiSettings: StateFlow<UiSettings>,
    private val swapConfirmBack: () -> Boolean,
    private val controls: QuickControls,
    private val keys: GameKeys,
    /** This session's and today's play time at the given wall-clock time; read once a minute while the panel is open. */
    private val playFigures: suspend (Long) -> PlayFigures? = { null },
    /** The other games kept open, for Switch to. */
    private val openGames: () -> List<dev.odinportal.lumen.home.shell.SwitchTarget> = { emptyList() },
    /** Switch to a kept game: the shell brings it back once Lumen is in front. */
    private val onSwitch: (String) -> Unit = {},
    /** Closes the running game through Lumen's established flow. */
    private val onCloseGame: () -> Unit = {},
    /** Lumen's interface sounds (the player's sound setting and volume). */
    private val sound: (dev.odinportal.lumen.home.sound.UiSound) -> Unit = {},
    /** Lumen's settings and the system actions on Appearance, External display, Notifications and Power. */
    private val lumen: QuickLumen = object : QuickLumen {},
    private val discordPresence: DiscordPresenceController? = null,
) : GameKeys.Panel {
    private val main = Handler(Looper.getMainLooper())
    private var shown: Shown? = null

    /** The control focused when the panel last closed, so the next opening starts there (this run of Lumen only). */
    private var lastFocus: QuickItem? = null

    /** Registered only while the panel is up: the screen going off, and the status its rows show changing elsewhere. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                // asleep with the panel up: the game, not the panel, is what the player wakes to
                removeNow()
                return
            }
            val current = shown ?: return
            if (!current.leaving) current.state.refresh()
        }
    }

    val isShown: Boolean get() = shown != null

    private var warmed = false

    /**
     * Reads the device's tuning ahead of the first opening (a game came to the front), so the panel opens with all its
     * pages: read only as it opened, the device's pages came in a moment after the rest (user, 2026-12-10).
     */
    fun warm() {
        if (warmed) return
        warmed = true
        (controls as? AndroidQuickControls)?.prepareRoot {}
    }

    /** Shows the panel over the game; false when it couldn't be added. */
    fun show(title: String?, art: String? = null, hasRunningGame: Boolean = title != null): Boolean {
        removeNow()
        val settings = uiSettings.value
        val owner = OverlayOwner()
        val router = InputRouter(scope, swapConfirmBack)
        lateinit var current: Shown
        val actions = object : QuickActions {
            override fun close() = this@OverlayQuickPanel.close()

            override fun closeGame() {
                removeNow()
                onCloseGame()
            }

            override fun sleep() {
                removeNow()
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            }

            override fun openGames() = this@OverlayQuickPanel.openGames()

            override fun switchTo(gameId: String) {
                // Lumen first, as the panel's Home: the game left is frozen only once it is behind Lumen
                keys.goToLumen()
                onSwitch(gameId)
            }
        }
        val state = QuickPanelState(
            controls,
            actions,
            title,
            lastFocus,
            art,
            lumen,
            hasRunningGame = hasRunningGame,
            sound = sound,
            discordPresence = discordPresence,
        )
        router.sink = dev.odinportal.lumen.home.input.InputSink { action, isRepeat ->
            if (shown === current && !current.leaving) state.onAction(action, isRepeat)
        }
        val windowManager = service.getSystemService(WindowManager::class.java)
        val compose = ComposeView(service)
        val root = PanelRoot(service, router) { if (shown === current && !current.leaving) close() }.withContent(owner, compose)
        val visual = PanelVisual()
        var params: WindowManager.LayoutParams? = null
        compose.setContent {
            val alpha = androidx.compose.runtime.remember { Animatable(0f) }
            LaunchedEffect(visual.leaving) {
                if (!visual.leaving) {
                    alpha.animateTo(1f, androidx.compose.animation.core.tween(if (settings.reducedMotion) 0 else ENTER_MS, easing = LumenEasing.CubicOut))
                } else {
                    // fades out in place, as every modal ([dev.odinportal.lumen.home.ui.ModalMotion])
                    alpha.animateTo(0f, androidx.compose.animation.core.tween(if (settings.reducedMotion) 0 else EXIT_MS, easing = dev.odinportal.lumen.home.ui.ModalMotion.ExitEasing))
                    main.post { if (shown === current) removeNow() }
                }
            }
            LumenTheme(settings = settings, reducedMotion = settings.reducedMotion) {
                val battery by rememberBatteryInfo()
                val conversationId = discordPresence?.conversationFriendId?.collectAsState()?.value
                var wasChat by androidx.compose.runtime.remember { mutableStateOf(false) }
                LaunchedEffect(conversationId) {
                    if (conversationId == null && !wasChat) return@LaunchedEffect
                    wasChat = conversationId != null
                    main.post {
                        val p = params
                        if (p != null && shown === current && discordPresence?.conversationFriendId?.value == conversationId) {
                            if (conversationId != null) {
                                p.width = WindowManager.LayoutParams.MATCH_PARENT
                                p.flags = p.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
                                p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                            } else {
                                p.width = (service.resources.displayMetrics.widthPixels * MAX_SCREEN_SHARE).toInt()
                                p.flags = p.flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED
                            }
                            runCatching { windowManager.updateViewLayout(root, p) }
                                .onFailure { LumenLog.w(TAG, "quick panel: resize failed", error = it) }
                        }
                    }
                }
                val slide = if (settings.reducedMotion) 0f else SLIDE_PX_FRACTION
                QuickPanel(
                    state = state,
                    battery = battery,
                    onWidthPx = { width ->
                        // the window fits the panel: a wrap-size window is first tried at Android's dialog width
                        // (320 dp), which cut the panel to that width whatever its size (user, 2026-12-10: "bigger")
                        main.post {
                            val p = params
                            if (p != null && discordPresence?.conversationFriendId?.value == null && p.width != width && shown === current) {
                                p.width = width
                                runCatching { windowManager.updateViewLayout(root, p) }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxHeight().graphicsLayer {
                        this.alpha = alpha.value
                        // only coming in from its edge: leaving, it doesn't move
                        translationX = if (visual.leaving) 0f else -(1f - alpha.value) * size.width * slide
                    },
                )
            }
        }
        val windowParams = WindowManager.LayoutParams(
            // only as wide as the panel, at the screen's left edge, so the blur behind it is the panel's alone: as wide
            // as it can be at first, then fitted to the panel once it is laid out
            (service.resources.displayMetrics.widthPixels * MAX_SCREEN_SHARE).toInt(),
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // focusable on purpose (see the class comment); the game's own window is untouched. A touch beside the panel
            // reaches the game and closes the panel
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = android.view.Gravity.START or android.view.Gravity.TOP
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setTitle("LumenQuickPanel")
        }
        params = windowParams
        if (runCatching { windowManager.addView(root, windowParams) }.onFailure { LumenLog.w(TAG, "quick panel: add failed", error = it) }.isFailure) {
            owner.destroy()
            return false
        }
        current = Shown(root, windowManager, owner, router, state, visual)
        shown = current
        service.registerReceiver(receiver, STATUS_FILTER, Context.RECEIVER_NOT_EXPORTED)
        // root's answer (the device's tuning, Lumen allowed its own brightness and Do Not Disturb) fills the rows in
        (controls as? AndroidQuickControls)?.prepareRoot { if (shown === current && !current.leaving) state.refresh() }
        current.ticker = scope.launch {
            launch {
                uiSettings.map { it.discordRichPresence }.distinctUntilChanged().collect {
                    if (shown === current && !current.leaving) state.syncDiscordSharing(it)
                }
            }
            // a Power row's "Press A again" only while a second A would still do it
            launch {
                while (isActive) {
                    state.expireArm()
                    delay(ARM_CHECK_MS)
                }
            }
            // the frame rate and loads every second, only while Performance is shown
            launch {
                while (isActive) {
                    if (state.showsPerf) controls.readPerf { if (shown === current && !current.leaving) state.refreshPerf() }
                    delay(PERF_EVERY_MS)
                }
            }
            // the temperatures and draw every few seconds, only while Performance or Battery is shown
            launch {
                while (isActive) {
                    if (state.showsVitals) controls.readVitals { if (shown === current && !current.leaving) state.refreshVitals() }
                    delay(VITALS_EVERY_MS)
                }
            }
            // the play time, once a minute, only while this panel is up (cancelled as it closes)
            while (isActive) {
                val figures = try {
                    playFigures(System.currentTimeMillis())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LumenLog.w(TAG, "quick panel: no play time", error = e)
                    null
                }
                if (shown === current && !current.leaving) state.play = figures
                delay(PlayFigures.nextChangeMillis(figures))
            }
        }
        keys.panelOpened(this)
        return true
    }

    override fun onKey(keyCode: Int, action: Int, repeatCount: Int) {
        val current = shown ?: return
        if (current.leaving) return
        if (action == KeyEvent.ACTION_DOWN) current.router.onKeyDown(keyCode, repeatCount) else current.router.onKeyUp(keyCode)
    }

    override fun passKeyToInput(keyCode: Int): Boolean {
        val current = shown ?: return false
        if (current.state.discordPresence?.conversationFriendId?.value == null ||
            current.root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != true
        ) return false
        return keyCode != KeyEvent.KEYCODE_HOME && keyCode != KeyEvent.KEYCODE_BUTTON_MODE
    }

    override fun systemKeyPassed() {
        val current = shown ?: return
        // the system applies the volume key after the filter lets it go
        main.postDelayed({ if (shown === current) current.state.refresh() }, VOLUME_SETTLE_MS)
    }

    /** Fades the panel out ([immediately]: no fade); it stops taking keys at once. */
    override fun close(immediately: Boolean) {
        if (immediately) {
            removeNow()
            return
        }
        val current = shown ?: return
        if (current.leaving) return
        current.leaving = true
        keepFocus(current.state.focused)
        stopTakingInput(current)
        current.visual.leaving = true
        // the fade's end removes the window; this is the safety net if no frame comes (screen off)
        main.postDelayed({ if (shown === current) removeNow() }, EXIT_MS + REMOVE_GRACE_MS)
    }

    /** When the panel's window was last removed ([android.os.SystemClock.uptimeMillis]), 0 if never. */
    var removedAt = 0L
        private set

    /** Gone at once, with no fade (the game left the front, the screen went off, a new panel). */
    fun removeNow() {
        val current = shown ?: return
        shown = null
        removedAt = android.os.SystemClock.uptimeMillis()
        if (!current.leaving) keepFocus(current.state.focused)
        current.leaving = true
        stopTakingInput(current)
        current.owner.destroy()
        runCatching { current.windowManager.removeView(current.root) }.onFailure { LumenLog.w(TAG, "quick panel: remove failed", error = it) }
    }

    /** A control row is kept for the next opening; one-off actions (Home, Screenshot, Close game) are never where it reopens. */
    private fun keepFocus(item: QuickItem) {
        lastFocus = item.takeIf { it !in QuickPanelState.ONE_OFF }
    }

    private fun stopTakingInput(current: Shown) {
        current.router.reset()
        current.router.sink = null
        keys.panelClosed(this)
        current.ticker?.cancel()
        current.ticker = null
        if (!current.receiverGone) {
            current.receiverGone = true
            runCatching { service.unregisterReceiver(receiver) }
        }
    }

    private class PanelVisual {
        var leaving by mutableStateOf(false)
    }

    private class Shown(
        val root: PanelRoot,
        val windowManager: WindowManager,
        val owner: OverlayOwner,
        val router: InputRouter,
        val state: QuickPanelState,
        val visual: PanelVisual,
    ) {
        var leaving = false
        var receiverGone = false
        var ticker: Job? = null
    }

    /**
     * The panel's root: controller keys and joystick motion that reach the window (the hat and sticks, or keys the filter
     * didn't see) go to the panel's router, and the system bars stay hidden as the game had them.
     */
    @SuppressLint("ViewConstructor")
    private class PanelRoot(context: Context, private val router: InputRouter, private val onOutside: () -> Unit) : FrameLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                onOutside()
                return true
            }
            return super.onTouchEvent(event)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            windowInsetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.systemBars())
            }
        }

        /**
         * Holds [content], with the owners on this root: Compose looks for them from the window's root view, so set only
         * on a child ComposeView it finds none and the panel crashes as it opens.
         */
        fun withContent(owner: OverlayOwner, content: View): PanelRoot = apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            addView(content)
        }

        /** Controller keys are the panel's; the rest (volume) goes on to the system's fallback handling. */
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = router.onKeyEvent(event) || super.dispatchKeyEvent(event)

        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
            router.onGenericMotionEvent(event)
            return true
        }
    }

    private companion object {
        const val TAG = "LumenQuickPanel"
        const val PERF_EVERY_MS = 1_000L
        const val ARM_CHECK_MS = 500L
        const val ENTER_MS = dev.odinportal.lumen.home.ui.ModalMotion.ENTER_MILLIS
        const val EXIT_MS = dev.odinportal.lumen.home.ui.ModalMotion.EXIT_MILLIS
        const val REMOVE_GRACE_MS = 200L
        const val VOLUME_SETTLE_MS = 120L

        /** The screen going off, and Do Not Disturb, Wi-Fi and Bluetooth changing while the panel is up. */
        val STATUS_FILTER = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(android.app.NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
            addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(android.net.wifi.WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }

        /** How often the Performance and Battery pages read the temperatures and draw. */
        const val VITALS_EVERY_MS = 2_000L

        /** The panel slides in from the left by this share of its window's width as it fades in. */
        const val SLIDE_PX_FRACTION = 0.02f
    }
}
