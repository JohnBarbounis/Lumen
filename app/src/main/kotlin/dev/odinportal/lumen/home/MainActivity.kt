package dev.odinportal.lumen.home

import android.animation.ValueAnimator
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.odinportal.lumen.home.display.DisplayModeSpec
import dev.odinportal.lumen.home.display.RefreshModes
import dev.odinportal.lumen.home.display.RefreshVoter
import dev.odinportal.lumen.home.display.RefreshWindow
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.theme.AmbientRate
import dev.odinportal.lumen.home.theme.LocalDisplayRefreshHz
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.odinportal.lumen.home.display.RefreshPolicy
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private lateinit var graph: AppGraph
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter
    private val controllerDisconnects = dev.odinportal.lumen.home.input.ControllerDisconnects { if (::router.isInitialized) router.reset() }
    private lateinit var folderLauncher: ActivityResultLauncher<Uri?>
    private lateinit var pictureLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var mediaLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var backupCreateLauncher: ActivityResultLauncher<String>
    private lateinit var backupOpenLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var avatarLauncher: ActivityResultLauncher<Array<String>>
    private val systemReducedMotion = mutableStateOf(false)
    /** TalkBack or another screen reader (touch exploration) is on: only then does Lumen build its accessibility tree. */
    private val screenReaderOn = mutableStateOf(false)
    private val screenReaderListener = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { screenReaderOn.value = it }
    private lateinit var refreshVoter: RefreshVoter
    private var votedDisplayId = Display.DEFAULT_DISPLAY
    private val displayRefreshHz = mutableFloatStateOf(AmbientRate.DEFAULT_REFRESH_HZ)
    private val voteOnInput: () -> Unit = { refreshVoter.onActivity() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == display.displayId) displayRefreshHz.floatValue = display.refreshRate
        }

        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        graph = LumenApp.graph(this)
        if (graph.crashGuard.shouldEnterRecovery()) {
            startActivity(RecoveryActivity.intent(this))
            finish()
            return
        }
        graph.crashGuard.markLaunchStarted()
        graph.discordPresence.attachActivity(this)
        getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.let {
            screenReaderOn.value = it.isTouchExplorationEnabled
            it.addTouchExplorationStateChangeListener(screenReaderListener)
        }
        enterImmersive()
        folderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { graph.folderPicker.onResult(it) }
        graph.folderPicker.attach(folderLauncher)
        pictureLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { graph.picturePicker.onResult(it) }
        graph.picturePicker.attach(pictureLauncher)
        mediaLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { graph.captureStore.onResult(it) }
        graph.captureStore.attach(mediaLauncher)
        backupCreateLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { graph.backupFiles.onCreated(it) }
        backupOpenLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { graph.backupFiles.onOpened(it) }
        graph.backupFiles.attach(backupCreateLauncher, backupOpenLauncher)
        avatarLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { graph.avatarPictures.onResult(it) }
        graph.avatarPictures.attach(avatarLauncher)

        val deps = graph.shellDependencies
        controller = ShellController(deps, startWithOnboarding = !deps.preferences.onboardingDone.value)
        router = InputRouter(lifecycleScope, swapConfirmBack = { deps.preferences.swapConfirmBack.value })
        router.sink = controller
        router.onRightStick = controller::onRightStick
        controller.onWake = router::swallowHeld
        controller.onKeyboardToggled = router::swallowHeld
        controllerDisconnects.register(this)
        startRefreshVoting()
        startSecondScreen()
        onBackPressedDispatcher.addCallback(this) { controller.onAction(InputAction.BACK, isRepeat = false) }
        systemReducedMotion.value = !ValueAnimator.areAnimatorsEnabled()
        if (savedInstanceState == null) {
            controller.playBoot()
            if (controller.profiles.askAtStart) controller.navigate(dev.odinportal.lumen.home.shell.Destination.Who(atStart = true))
            deps.updates?.later(allowed = { deps.uiSettingsRepository.settings.first().notifications.updateChecks }) { release -> controller.showNotice("Lumen ${release.version}", "Update available", dev.odinportal.lumen.home.shell.NoticeKind.INFO, open = dev.odinportal.lumen.home.shell.Destination.Update) }
            // square tile art needs the player's own SteamGridDB key (user, 2026-12-07): said at each start until there is one
            lifecycleScope.launch {
                kotlinx.coroutines.delay(SGDB_REMINDER_DELAY_MILLIS)
                val key = deps.artworkKeys.steamGridDbKey.first { it != null }
                if (key != dev.odinportal.lumen.core.metadata.CredentialState.PRESENT && controller.navigator.current.destination != dev.odinportal.lumen.home.shell.Destination.Onboarding) {
                    controller.showNotice("SteamGridDB", "Square art needs a key", dev.odinportal.lumen.home.shell.NoticeKind.INFO, open = dev.odinportal.lumen.home.shell.Destination.SteamGridDbKey)
                }
            }
        }

        setContent {
            CompositionLocalProvider(LocalDisplayRefreshHz provides displayRefreshHz) {
                // the device's GameAssistant keeps an accessibility service on, so Compose would rebuild the whole
                // accessibility tree on every move for nobody; with no screen reader on, Lumen offers none
                val screenReader by screenReaderOn
                Box(if (screenReader) Modifier else Modifier.clearAndSetSemantics { }) {
                    LumenShell(controller, systemReducedMotion.value)
                }
            }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                graph.privilegedGateway.start()
                controller.onFirstFrame()
                delay(HEALTHY_AFTER_FIRST_FRAME_MILLIS)
                graph.crashGuard.markLaunchHealthy()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // counted: a new Lumen screen can start before an old one stops, and that stop must not mark Lumen hidden
        startedScreens++
        dev.odinportal.lumen.home.launch.GameScreenService.lumenStarted = true
        if (::controller.isInitialized) {
            graph.packageChangeMonitor.start()
            graph.secondScreen.setLumenInFront(true)
        }
    }

    override fun onStop() {
        startedScreens = (startedScreens - 1).coerceAtLeast(0)
        dev.odinportal.lumen.home.launch.GameScreenService.lumenStarted = startedScreens > 0
        if (::controller.isInitialized) {
            graph.packageChangeMonitor.stop()
            refreshVoter.pause()
            controller.onLumenStopped()
            graph.secondScreen.setLumenInFront(false)
        }
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::controller.isInitialized) controller.onTrimMemory(level)
    }

    override fun onResume() {
        super.onResume()
        // two frames on, Lumen has drawn: a guide fade over it can start
        window.decorView.postOnAnimation { window.decorView.postOnAnimation { dev.odinportal.lumen.home.launch.GameScreenService.lumenDrawn() } }
        if (!::controller.isInitialized) return
        enterImmersive()
        systemReducedMotion.value = !ValueAnimator.areAnimatorsEnabled()
        refreshVoter.resume()
        graph.idleController.start()
        controller.onLumenResumed()
        // before the refresh, so its import of the PC host's games isn't skipped as Lumen not in front
        graph.pcHosts.onVisible(true)
        controller.refreshLibrary()
        graph.mainScope.launch { graph.gamePause.sweep() }
        lifecycleScope.launch { controller.captures.refresh() }
    }

    override fun onPause() {
        if (::controller.isInitialized) {
            router.reset()
            graph.idleController.pause()
            refreshVoter.pause()
            graph.pcHosts.onVisible(false)
            controller.onLumenPaused()
        }
        super.onPause()
    }

    override fun onDestroy() {
        getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.removeTouchExplorationStateChangeListener(screenReaderListener)
        controllerDisconnects.unregister(this)
        if (::folderLauncher.isInitialized) graph.folderPicker.detach(folderLauncher)
        if (::pictureLauncher.isInitialized) graph.picturePicker.detach(pictureLauncher)
        if (::mediaLauncher.isInitialized) graph.captureStore.detach(mediaLauncher)
        if (::backupCreateLauncher.isInitialized) graph.backupFiles.detach(backupCreateLauncher)
        if (::avatarLauncher.isInitialized) graph.avatarPictures.detach(avatarLauncher)
        if (::refreshVoter.isInitialized) {
            getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
            if (graph.idleController.onAnyInput === voteOnInput) graph.idleController.onAnyInput = {}
        }
        // Lumen going away never leaves a game frozen (a crash is swept on the next start)
        if (::controller.isInitialized) graph.mainScope.launch { graph.gamePause.resume() }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::controller.isInitialized) return
        // only focus taken back from the second screen (SecondScreen.refocusLumen), not a return to Lumen
        if (intent.getBooleanExtra(dev.odinportal.lumen.home.display.SecondScreen.EXTRA_REFOCUS, false)) return
        // delivered before onResume: Lumen's return is the player's doing (Home, its icon, the Guide fade)
        controller.onLumenIntent()
        if (intent.hasCategory(Intent.CATEGORY_HOME)) controller.goHome()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersive()
        } else if (::router.isInitialized) {
            router.reset()
        }
    }

    // the override itself is the supported route (Activity.dispatchKeyEvent); lint flags core's restricted copy of it
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::router.isInitialized && router.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::router.isInitialized && router.onGenericMotionEvent(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    /** ADR-0011: 120 Hz while the UI moves, the 60 Hz mode about 1.5 s after it settles. */
    private fun startRefreshVoting() {
        val currentDisplay = display
        votedDisplayId = currentDisplay.displayId
        graph.lumenDisplay.update(currentDisplay)
        val windowPort = RefreshWindow { modeId ->
            window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
        }
        refreshVoter = RefreshVoter(lifecycleScope, windowPort, refreshModesOf(currentDisplay))
        displayRefreshHz.floatValue = currentDisplay.refreshRate
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        graph.idleController.onAnyInput = voteOnInput
        controller.onGameStarted = refreshVoter::pause
        val preferences = graph.shellDependencies.preferences
        // Battery saver holds 60 Hz; otherwise the Refresh rate setting decides.
        lifecycleScope.launch {
            combine(preferences.refreshPolicy, snapshotFlow { controller.batterySaving }) { policy, saving ->
                if (saving) RefreshPolicy.ALWAYS_LOW else policy
            }.collect { refreshVoter.setPolicy(it) }
        }
        lifecycleScope.launch {
            snapshotFlow { controller.navigator.current.id to controller.notice?.id }.collect { refreshVoter.onActivity() }
        }
    }

    /**
     * The window moved to another display (the AYN Thor's two screens; the activity handles the change itself): the
     * refresh vote and the game display follow it.
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::refreshVoter.isInitialized) return
        val current = display
        graph.lumenDisplay.update(current)
        graph.secondScreen.lumenMoved()
        if (current.displayId == votedDisplayId) return
        votedDisplayId = current.displayId
        refreshVoter.setModes(refreshModesOf(current))
        displayRefreshHz.floatValue = current.refreshRate
    }

    /**
     * A second screen (the AYN Thor's lower panel) shows the selected game, or the running one while Lumen is behind it.
     * Started only while Lumen is in front; it stays up while a game runs.
     */
    private fun startSecondScreen() {
        val second = graph.secondScreen
        second.lumenMoved()
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                second.target.collect { if (it != null) second.showFrom(this@MainActivity) }
            }
        }
        lifecycleScope.launch {
            val deps = graph.shellDependencies
            snapshotFlow { controller.homeGame to controller.runningGameId }.collect { (home, runningId) ->
                val running = runningId?.let { id -> deps.library.game(id)?.let { dev.odinportal.lumen.home.ui.GameView(it, deps.metadata.all.value[id]) } }
                second.update(home, running)
            }
        }
    }

    private fun refreshModesOf(display: Display): RefreshModes? {
        fun Display.Mode.spec() = DisplayModeSpec(modeId, physicalWidth, physicalHeight, refreshRate)
        return RefreshModes.pick(display.mode.spec(), display.supportedModes.map { it.spec() })
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        private const val HEALTHY_AFTER_FIRST_FRAME_MILLIS = 10_000L

        /** Lumen screens started and not yet stopped (main thread). */
        private var startedScreens = 0
    }
}

/** How long after start the SteamGridDB key reminder waits (after the update check's notice). */
private const val SGDB_REMINDER_DELAY_MILLIS = 8_000L
