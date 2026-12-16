package dev.odinportal.lumen.home.launch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.odinportal.lumen.home.sound.UiSounds
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.LumenApp
import dev.odinportal.lumen.home.shell.SharedPrefsProfileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.time.ZoneId

/**
 * Tells the launch cover when the game it covers is on screen. Android shows no app another app's screen, so this is an
 * accessibility service the user turns on once. It only looks while a launch is being watched ([GameScreenWatch]);
 * otherwise every event is dropped unread. While enabled, it also handles media volume keys and shows Lumen's volume HUD.
 *
 * It also gives Lumen Selene's Guide button (D-1): while a game Lumen started is in front, Home twice opens Lumen over it
 * and pauses it ([GamePause]); one Home is the system's, sent once the double-press window has passed. The Guide button
 * (BUTTON_MODE) does the same in one press, as Selene's Guide does. While Lumen covers the paused game, Home twice
 * resumes it and Guide resumes it at once. Home held opens the quick panel over the game (ADR-0020), which takes the
 * controller until it closes. Non-volume keys keep their existing routing and otherwise pass through untouched ([GameKeys]).
 */
class GameScreenService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())

    /** Games drawn in one surface (Unity, Unreal) send almost no events, so a watched launch is also looked at often. */
    private val look = object : Runnable {
        override fun run() {
            if (GameScreenWatch.current == null) return
            check()
            main.postDelayed(this, LOOK_EVERY_MS)
        }
    }

    private var frameAskedAt = 0L
    private var frameBusy = false

    private val gamePause: GamePause by lazy { LumenApp.graph(this).gamePause }
    private val homeGuard: HomeButtonGuard by lazy { LumenApp.graph(this).homeGuard }

    /** Whether the game was in front at the last look. */
    private var guardGameInFront = false

    /** What [homeGuard] was last told: the game or Lumen in front. */
    private var guardOn = false

    /** GameNative's screens read for which games it has installed (passively, and the one-time scan). */
    private var eyes: GameNativeEyes? = null
    internal val gameNativeEyes: GameNativeEyes get() = eyes ?: GameNativeEyes(this, main).also { eyes = it }
    private val guideFade by lazy { GuideFade(this) }

    private val keyHost: GameKeys.Host = object : GameKeys.Host {
        override fun hasGame(): Boolean = gamePause.game != null
        override fun isPaused(): Boolean = gamePause.paused.value

        // (only Moonlight is never frozen: an online stream)
        override fun isStream(): Boolean = gamePause.game?.freezable == false

        override fun front(): GameKeys.Front {
            val top = currentTop()
            return when (top) {
                gamePause.game?.packageName -> GameKeys.Front.GAME
                packageName -> GameKeys.Front.LUMEN
                // Lumen's screen showing is Lumen in front even before the windows say so (they lag a Home behind)
                else -> if (lumenStarted) GameKeys.Front.LUMEN else GameKeys.Front.OTHER
            }
        }

        /** Selene's GoHomeFromGuide: Lumen comes forward through a crossfade from the game's picture, then the game pauses. */
        override fun enterLumen() {
            // the guide fade pictures the screen: a quick panel or the Home hint just removed must be off it first
            // (the panel fades out; the hint goes at once, so it is off the screen within a couple of frames)
            val now = SystemClock.uptimeMillis()
            val wait = maxOf(OVERLAY_OFF_SCREEN_MS - (now - quickPanel.removedAt), HINT_OFF_SCREEN_MS - (now - toast.hintRemovedAt))
            if (wait > 0) main.postDelayed({ guideFade.enter() }, wait) else guideFade.enter()
            gamePause.pause()
        }

        override fun requestResume() = gamePause.requestResume()

        override fun swallowsSingleHome(): Boolean = homeGuard.active

        override fun singleHomeSwallowed() {
            toast.show("Press Home twice to go home", ok = true, hint = true)
        }

        override fun pausedGameHomeSwallowed() {
            toast.show("Press Home twice to resume game", ok = true, hint = true)
        }

        override fun dismissHomeHint() = toast.removeHint()

        override fun sendSystemHome() {
            gamePause.homeSentToSystem()
            performGlobalAction(GLOBAL_ACTION_HOME)
        }

        override fun openPanel(): Boolean {
            // a loading screen or closing screen is up: it has the keys
            if (keyHandler != null || GameScreenWatch.current != null) return false
            return quickPanel.show(
                title = gamePause.game?.title,
                art = runCatching { gamePause.runningArt() }.getOrNull(),
                hasRunningGame = gamePause.game != null,
            )
                .also { perfOverlay.refreshVisibility() }
        }

        override fun openPanelOverLumen(): Boolean {
            if (keyHandler != null || GameScreenWatch.current != null) return false
            return quickPanel.show(null).also { perfOverlay.refreshVisibility() }
        }

        override fun lumenHome() {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }

        override fun schedule(delayMillis: Long) {
            main.removeCallbacks(keyTick)
            main.postDelayed(keyTick, delayMillis)
        }

        override fun cancelSchedule() = main.removeCallbacks(keyTick)
    }
    private val keys: GameKeys = GameKeys(SystemClock::uptimeMillis, keyHost)
    private val keyTick: Runnable = Runnable { keys.tick() }
    private var gameKeysEnabled = false

    private val quickRoot: QuickRoot by lazy { LumenApp.graph(this).let { QuickRoot(it.mainScope, it.privilegedGateway) } }

    private val quickPanel: OverlayQuickPanel by lazy {
        val graph = LumenApp.graph(this)
        OverlayQuickPanel(
            service = this,
            scope = graph.mainScope,
            uiSettings = graph.uiSettings,
            swapConfirmBack = { graph.shellPreferences.swapConfirmBack.value },
            controls = AndroidQuickControls(this, root = quickRoot),
            keys = keys,
            playFigures = ::playFigures,
            openGames = { gamePause.openGames() },
            onSwitch = gamePause::requestSwitch,
            onCloseGame = gamePause::requestClose,
            sound = panelSounds::play,
            lumen = AndroidQuickLumen(
                this,
                profiles = gameProfiles,
                graph.mainScope,
                graph.shellPreferences,
                graph.uiSettings,
                { transform -> graph.uiSettingsRepository.update(transform) },
                power = object : AndroidQuickLumen.RootPower {
                    override fun available() = quickRoot.available
                    override fun restart() = quickRoot.reboot()
                    override fun shutdown() = quickRoot.shutdown()
                },
            ),
            discordPresence = graph.discordPresence,
        )
    }

    private val panelSounds: UiSounds by lazy {
        val graph = LumenApp.graph(this)
        UiSounds(
            player = graph.soundPlayer,
            enabled = { graph.shellPreferences.interfaceSounds.value },
            volumePercent = { graph.shellPreferences.soundVolume.value },
            clock = SystemClock::uptimeMillis,
        )
    }

    private val toast: OverlayToast by lazy { OverlayToast(this, LumenApp.graph(this).uiSettings) }
    private var discordNoticeJob: Job? = null
    private var volumeHud: OverlayVolumeHud? = null
    private var volumeKeyRepeater: VolumeKeyRepeater? = null

    /** The quick panel's play time: this session's and today's, and a kids' profile's time left (ADR-0020). */
    private suspend fun playFigures(now: Long): PlayFigures? {
        val game = gamePause.game ?: return null
        val tracker = LumenApp.graph(this).sessionTracker
        val kids = SharedPrefsProfileStore(this).read().active?.kids
        return PlayFigures.of(
            sessionMillis = tracker.openPlayedMillis(game.packageName, now),
            played = tracker.playedSessions(now),
            wallClock = tracker.sessions(now),
            kids = kids,
            now = now,
            zone = ZoneId.systemDefault(),
        )
    }

    private var lumenSeenWhilePaused = false

    /** The app in front at the last window change, while a game Lumen started is open. */
    private var lastTop: String? = null

    override fun onServiceConnected() {
        connected = this
        connectedState.value = true
        gamePause.serviceWatching = true
        ServiceMemory(this).seenOn()
        discordNoticeJob?.cancel()
        discordNoticeJob = LumenApp.graph(this).mainScope.launch {
            LumenApp.graph(this@GameScreenService).discordPresence.notices.collect { notice ->
                val game = gamePause.game
                if (game != null && currentTop() == game.packageName) {
                    toast.show(
                        "${notice.title}: ${notice.body}", ok = true, avatarUrl = notice.avatarUrl,
                        durationMillis = if (notice.isMessage) DISCORD_MESSAGE_NOTICE_MILLIS else null,
                    )
                }
            }
        }
        gamePause.onChanged = { main.post { connected?.updatePauseKeys() } }
        gamePause.isGameInFront = { connected?.let { service -> service.currentTop() == gamePause.game?.packageName } == true }
        updatePauseKeys()
        applyKeyFilter()
        perfOverlay.start()
        gameProfiles.recover(gamePlaying = gamePause.game != null)
    }

    /**
     * Android unbinds the service while Lumen runs only when the player turns it off (a force-stop kills Lumen with no
     * callback): Lumen doesn't ask about it (D-3) until it has been on again. With Shizuku Lumen still turns it back on
     * itself unless the loading screen is off in Lumen's Settings (D-4: the opt-out lives in Lumen).
     */
    override fun onUnbind(intent: Intent?): Boolean {
        android.util.Log.i("LumenLaunch", "loading-screen service turned off by the player")
        ServiceMemory(this).turnedOff()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        discordNoticeJob?.cancel()
        discordNoticeJob = null
        main.removeCallbacks(look)
        eyes?.stop()
        main.removeCallbacks(keyTick)
        quickPanel.removeNow()
        toast.removeNow()
        volumeKeyRepeater?.cancel()
        volumeHud?.removeNow()
        perfOverlay.stop()
        if (connected === this) {
            connected = null
            connectedState.value = false
            gamePause.serviceWatching = false
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        event.packageName?.let { windowPackages[event.windowId] = it.toString() }
        gameNativeEyes.onEvent(event.packageName?.toString())
        val type = event.eventType
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) activityShown(event)
            updatePauseKeys()
            // the game's own screens changing once its launch is over (GameNative going back to its library)
            val game = gamePause.game
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && game != null && GameScreenWatch.current == null &&
                event.packageName?.toString() == game.packageName && lastTop == game.packageName
            ) {
                gamePause.gameWindowChanged()
            }
        }
        check()
    }

    private fun check() {
        forceStop?.let { stop ->
            stop.step(settingsRoots())
            return
        }
        val watch = GameScreenWatch.current ?: return
        // (any app's media sound: Android names no app to an unprivileged one; RevealGate counts only sound that starts)
        watch.sound(audio.isMusicActive)
        val window = topAppWindow(watch.packageName) ?: return
        val root = window.root ?: return
        val screen = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        if (watch.evaluate(window, root, screen, SystemClock.uptimeMillis()) == RevealGate.Next.LOOK_AT_FRAME) lookAtFrame(watch, window.id)
    }

    private val audio: AudioManager by lazy { getSystemService(AudioManager::class.java) }

    /** The game's window is up and ready by its looks; whether it shows a picture (not a black screen) decides. */
    private fun lookAtFrame(watch: GameScreenWatch, windowId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            watch.frame(null as Boolean?)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (frameBusy || now - frameAskedAt < FRAME_EVERY_MS) return
        frameBusy = true
        frameAskedAt = now
        takeFrame(watch, windowId)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun takeFrame(watch: GameScreenWatch, windowId: Int) {
        takeScreenshotOfWindow(
            windowId,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    frameBusy = false
                    var desktop = false
                    val grid = result.hardwareBuffer.use { buffer ->
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { frame ->
                            if (watch.needsMotion) desktop = showsTaskbar(frame)
                            lumaGrid(frame)
                        }
                    }
                    if (GameScreenWatch.current === watch) watch.frame(grid, desktop)
                }

                override fun onFailure(errorCode: Int) {
                    frameBusy = false
                    // A secure window can't be looked at: its being up and ready is all there is to go on. Any other
                    // failure is passing (the window mid-transition while the screen rotates, a request too soon): the
                    // next look asks again, and the rule's ready cap still lifts the cover in the end.
                    if (GameScreenWatch.current === watch && FrameFailure.isSecureWindow(errorCode)) watch.frame(null as Boolean?)
                }
            },
        )
    }

    fun startLooking() {
        main.removeCallbacks(look)
        main.post(look)
    }

    private var forceStop: ForceStop? = null
    private val forceStopLook = object : Runnable {
        override fun run() {
            val stop = forceStop ?: return
            stop.step(settingsRoots())
            if (forceStop != null) main.postDelayed(this, LOOK_EVERY_MS)
        }
    }

    /**
     * Selene's Close game on stock Android, where no app may end another: the game's App info page is open, and this
     * presses its Force stop button and the confirmation, found by view id and Settings' own words in the device's
     * language ([ForceStopMatch]). [onDone] gets whether it worked, and how many Backs leave Settings (App info, plus
     * its confirmation when the button was pressed but the OK never pressed); [FORCE_STOP_GIVE_UP_MS] without the button
     * is a failure. Either way [leaveSettings] then takes Settings off the screen.
     */
    fun forceStop(packageName: String, onDone: (ok: Boolean, backs: Int) -> Unit) {
        forceStop?.finish(false)
        lateinit var stop: ForceStop
        stop = ForceStop(SettingsLabels.read(this)) { ok ->
            forceStop = null
            main.removeCallbacks(forceStopLook)
            onDone(ok, if (!ok && stop.pressedButton) 2 else 1)
        }
        forceStop = stop
        main.postDelayed({ if (forceStop === stop) stop.finish(false) }, FORCE_STOP_GIVE_UP_MS)
        main.post(forceStopLook)
    }

    private fun settingsRoots(): List<UiNode> =
        windows.mapNotNull { it.root }
            .filter { it.packageName?.toString() == SettingsLabels.SETTINGS }
            .map(::AccessibilityUiNode)

    /**
     * Back while Settings is the top window, at most [backs] presses [LEAVE_BACK_MS] apart, then [then]. Nothing is
     * pressed once something else is in front, so Lumen or another app never gets a stray Back.
     */
    fun leaveSettings(backs: Int, then: () -> Unit) {
        var presses = 0
        val next = object : Runnable {
            override fun run() {
                if (presses < backs && topAppPackage() == SettingsLabels.SETTINGS) {
                    presses++
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    main.postDelayed(this, LEAVE_BACK_MS)
                } else {
                    then()
                }
            }
        }
        main.post(next)
    }

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (keys.panelOpen && dev.odinportal.lumen.home.input.ControllerMap.isFromSoftKeyboard(event.flags)) return false
        val code = event.keyCode
        if (gameKeysEnabled && keys.onKey(code, event.action, event.repeatCount)) return true
        CoverVolume.actionFor(code)?.let { action -> return handleVolumeKey(action, event.action, event.repeatCount) }
        if (!gameKeysEnabled) return false
        // Home and Guide are never the cover's: they may pause the game, or are the system's
        if (code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_BUTTON_MODE) return false
        keyHandler?.let { return it(event) }
        return false
    }

    private fun handleVolumeKey(action: VolumeKeyAction, eventAction: Int, repeatCount: Int): Boolean {
        if (eventAction == KeyEvent.ACTION_UP) {
            volumeKeyRepeater?.onKey(action, eventAction, repeatCount)
            return true
        }
        if (eventAction != KeyEvent.ACTION_DOWN) return true
        if (getSystemService(AudioManager::class.java) == null) return false
        val repeater = volumeKeyRepeater ?: VolumeKeyRepeater(
            schedule = { task, delay -> main.postDelayed(task, delay) },
            cancelCallback = { task -> main.removeCallbacks(task) },
            adjust = ::adjustMediaVolume,
        ).also { volumeKeyRepeater = it }
        repeater.onKey(action, eventAction, repeatCount)
        return true
    }

    private fun adjustMediaVolume(action: VolumeKeyAction) {
        val audio = getSystemService(AudioManager::class.java) ?: return
        val stream = AudioManager.STREAM_MUSIC
        val adjustment = when (action) {
            VolumeKeyAction.RAISE -> AudioManager.ADJUST_RAISE
            VolumeKeyAction.LOWER -> AudioManager.ADJUST_LOWER
            VolumeKeyAction.TOGGLE_MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
        }
        audio.adjustStreamVolume(stream, adjustment, 0)
        val volume = audio.getStreamVolume(stream)
        val shown = (volumeHud ?: OverlayVolumeHud(this, LumenApp.graph(this).uiSettings).also { volumeHud = it })
            .show(volume, audio.getStreamMaxVolume(stream), audio.isStreamMute(stream) || volume == 0)
        if (!shown) audio.setStreamVolume(stream, volume, AudioManager.FLAG_SHOW_UI)
    }

    /**
     * Runs on window changes while a game Lumen started is open: Lumen in front ends the guide fade, and the paused game
     * brought back to the front some other way (recents) is unfrozen.
     */
    private fun updatePauseKeys() {
        val game = gamePause.game
        val paused = gamePause.paused.value
        if (!paused) lumenSeenWhilePaused = false
        if (game != null) {
            val top = currentTop()
            // the quick panel is the game's: anything else coming to the front (recents, a notification) removes it
            // (one opened over Lumen belongs with Lumen in front)
            val panelHome = if (keys.panelOverLumen) packageName else game.packageName
            if (quickPanel.isShown && top != panelHome && top != null) quickPanel.removeNow()
            if (top != lastTop) {
                // the game's play time counts only while it is in front, however it got there or left
                if (top == game.packageName) gamePause.frontChanged(true) else if (lastTop == game.packageName) gamePause.frontChanged(false)
                guardFront(top == game.packageName)
                if (top == game.packageName) quickPanel.warm()
                // how the game left the front: straight to Lumen (it may have closed itself) or to another app
                if (top != null && top != game.packageName) gamePause.otherInFront(isLumen = top == packageName)
                lastTop = top
            }
            if (top == packageName) guideFade.lumenInFront()
            if (top == game.packageName) guideFade.gameInFront(top)
            if (paused && top == packageName) lumenSeenWhilePaused = true
            if (paused && lumenSeenWhilePaused && top == game.packageName) {
                // back in the game some other way (recents): a frozen game can't draw, so it is unfrozen at once
                lumenSeenWhilePaused = false
                gamePause.resumeInPlace()
            }
        } else {
            lastTop = null
            guardFront(false)
            // the game ended: its profile, if one was in force, is undone
            if (gameProfiles.gameId != null) gameProfiles.gameEnded()
            // a single Home still waiting out the double-press window is the player's: it is never swallowed
            keys.gameGone()
            if (quickPanel.isShown && !(keys.panelOverLumen && currentTop().let { it == packageName || it == null })) quickPanel.removeNow()
        }
        applyKeyFilter()
    }

    /**
     * Decided when the key comes, not on window changes: those can arrive before the switch to the game has settled,
     * and a stale decision sent the second double-Home to the system home.
     */
    private fun applyKeyFilter() {
        // Filtering stays active globally for volume, but the prior game-key routing remains limited to its old states.
        gameKeysEnabled = keyHandler != null || gamePause.game != null || lumenStarted || currentTop() == packageName
        filterKeys()
    }

    /** Requests hardware key events while enabled so volume keys can be replaced; unhandled keys still pass through. */
    private fun filterKeys() {
        val info = serviceInfo ?: return
        val flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        if (flags == info.flags) return
        info.flags = flags
        serviceInfo = info
    }

    /** The package of the top application window, Lumen's own included. */
    internal fun isLumenInFront(): Boolean = topAppPackage() == packageName

    private fun topAppPackage(): String? {
        refreshWindows()
        val top = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: return null
        return windowPackages[top.id] ?: top.root?.packageName?.toString()
    }

    /**
     * The app in front. Its own activity events say it best, but a game brought back by moving its task (a Quick Resume,
     * Switch to) may send none (Peanuts doesn't), leaving Lumen's own last event standing while the game is up: then Home
     * held opened no panel and double-Home paused nothing. When the events still name Lumen, the window list, asked
     * afresh, has the last word.
     */
    internal fun currentTop(): String? = FrontApp.of(frontPackage, packageName, ::topAppPackage)

    private val perfOverlay: PerfOverlay by lazy { PerfOverlay(this, LumenApp.graph(this).mainScope, LumenApp.graph(this).uiSettings, quickRoot) { quickPanel.isShown } }

    private val gameProfiles: GameProfiles by lazy {
        val graph = LumenApp.graph(this)
        GameProfiles(getSharedPreferences(GameProfiles.PREFS, MODE_PRIVATE), graph.mainScope, graph.privilegedGateway) { profile ->
            profile.performanceMode?.let(quickRoot::setPerformanceMode)
            profile.fanMode?.let(quickRoot::setFanMode)
            profile.refreshRate?.let(quickRoot::setRefreshRate)
        }
    }

    private fun guardFront(inFront: Boolean) {
        perfOverlay.gameInFront(inFront)
        if (inFront) runCatching { gamePause.runningGameId() }.getOrNull()?.let(gameProfiles::gameStarted)
        guardGameInFront = inFront
        refreshGuard()
    }

    /**
     * Lumen does the device's Home protection while the game or Lumen itself is in front: in Lumen the device's own one hid
     * the first Home, so Quick settings took a press, then a hold (user, 2026-12-10).
     */
    private fun refreshGuard() {
        val on = guardGameInFront || lumenStarted
        if (on == guardOn) return
        guardOn = on
        homeGuard.gameInFront(on)
    }

    /** An activity's window coming to the front names its app; a dialog, popup or overlay doesn't. */
    private fun activityShown(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        val isActivity = activityClasses.getOrPut("$pkg/$cls") {
            runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess
        }
        if (isActivity) frontPackage = pkg
    }

    /**
     * The app whose activity came to the front last, from its own window events. Unlike the window list it is never
     * stale, and unlike a window's root it needs no call into the app.
     */
    private var frontPackage: String? = null
    private val activityClasses = HashMap<String, Boolean>()

    /**
     * Android keeps the window list in the service's accessibility cache and refreshes it on a windows-changed event.
     * That event sometimes never comes when a game's window appears: the game then stays missing and the app before it
     * stays on top. Where the list is the fallback, it is asked for afresh.
     */
    private fun refreshWindows() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) clearCache()
    }

    /** The app each window belongs to, from its events: the system sends it with no call into the app. */
    private val windowPackages = object : LinkedHashMap<Int, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?): Boolean = size > 32
    }

    /** The top application window when it belongs to [packageName] (Lumen's own windows are skipped). */
    private fun topAppWindow(packageName: String): AccessibilityWindowInfo? {
        val top = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .firstOrNull { window -> window.root?.packageName?.toString().let { it != null && it != this.packageName } }
            ?: return null
        return top.takeIf { it.root?.packageName?.toString() == packageName }
    }

    companion object {
        @Volatile
        private var connected: GameScreenService? = null

        /** Whether the service is running: Lumen waits on it briefly after turning it back on (D-4). */
        internal val connectedState = MutableStateFlow(false)

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, GameScreenService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        fun isConnected(): Boolean = connected != null

        /**
         * Lumen's window has drawn after coming to the front: the guide fade starts at once. (Waiting for the window
         * change event instead left the fade on its fallback timer, most of a second: user, 2026-12-10, "not instant".)
         */
        internal fun lumenDrawn() {
            connected?.guideFade?.lumenInFront()
        }

        /** Back to the game through the soft dissolve ([GuideFade.leave]); without the service, [start] at once. */
        internal fun dissolveIntoGame(packageName: String, start: (quiet: Boolean) -> Unit) {
            val service = connected ?: return start(false)
            service.main.post { service.guideFade.leave(packageName, start) }
        }

        /**
         * Lumen's screen is visible (started) or not: Home is filtered from then on, so the first Home held in Lumen
         * opens Quick settings. Waiting for the window change left the filter off until a Home press had come and gone
         * (user, 2026-12-10: "i have to press once the home then hold").
         */
        @Volatile
        internal var lumenStarted: Boolean = false
            set(value) {
                field = value
                connected?.let { service ->
                    service.main.post {
                        service.applyKeyFilter()
                        service.refreshGuard()
                    }
                }
            }

        /** The running service, whose window manager may add an accessibility overlay that hides nothing from it. */
        internal fun service(): GameScreenService? = connected

        /** Set while a cover is up: it sees controller keys first. */
        internal var keyHandler: ((KeyEvent) -> Boolean)? = null
            set(value) {
                field = value
                connected?.applyKeyFilter()
            }

        internal fun watchStarted() {
            connected?.startLooking()
        }

        /**
         * Whether a frame shows a picture rather than a black (or nearly black) screen: enough of a grid of samples is
         * clearly lit. A logo or spinner on black stays "black"; the game's own art, menus or world count as a picture,
         * dark-themed ones included. [litShare] is the runner's ([RevealRule.litShare]).
         */
        internal fun showsPicture(frame: Bitmap, litShare: Float = RevealRule.LIT_SHARE): Boolean =
            lumaGrid(frame)?.let { showsPicture(it, litShare) } ?: true

        internal fun showsPicture(grid: IntArray, litShare: Float): Boolean = grid.count { it > LIT_LUMA } >= grid.size * litShare

        /** The frame's brightness at a grid of samples ([GRID_COLUMNS] by [GRID_ROWS]); null when it can't be read. */
        internal fun lumaGrid(frame: Bitmap): IntArray? {
            val soft = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            try {
                val grid = IntArray(GRID_ROWS * GRID_COLUMNS)
                for (gy in 0 until GRID_ROWS) {
                    val y = ((gy + 0.5f) * soft.height / GRID_ROWS).toInt()
                    for (gx in 0 until GRID_COLUMNS) {
                        val x = ((gx + 0.5f) * soft.width / GRID_COLUMNS).toInt()
                        val pixel = soft.getPixel(x, y)
                        grid[gy * GRID_COLUMNS + gx] = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                    }
                }
                return grid
            } finally {
                soft.recycle()
            }
        }

        /**
         * Whether [now] differs from [before]: enough samples changed clearly. A mouse pointer or a clock's digits touch
         * a sample or two; a game's loading animation, a fade or a moving scene many.
         */
        internal fun moved(before: IntArray, now: IntArray): Boolean {
            if (before.size != now.size) return true
            val changed = before.indices.count { kotlin.math.abs(before[it] - now[it]) > MOVED_LUMA }
            return changed >= now.size * MOVED_SHARE
        }

        private const val MOVED_LUMA = 12
        private const val MOVED_SHARE = 0.02f

        /**
         * Whether the frame's bottom edge is a desktop's taskbar (a PC stream showing Windows while Steam starts the
         * game): a flat strip along the very bottom, mostly the same colour where its icons sit with a few icons in it,
         * the clock at its right end, and something else above it. A game's own picture seldom ends in such a strip; the cover's still-picture cap
         * bounds it when one does.
         */
        internal fun showsTaskbar(frame: Bitmap): Boolean {
            val soft = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return false
            try {
                val h = soft.height
                val w = soft.width
                fun row(y: Int) = IntArray(TASKBAR_SAMPLES) { i ->
                    val pixel = soft.getPixel(((i + 0.5f) * w / TASKBAR_SAMPLES).toInt(), y.coerceIn(0, h - 1))
                    (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                }
                return looksLikeTaskbar(row(h - 2), row((h * TASKBAR_ICON_ROW).toInt()), row((h * TASKBAR_ABOVE_ROW).toInt()))
            } finally {
                soft.recycle()
            }
        }

        /** [edge]: the bottom row; [icons]: through the taskbar's icons; [above]: just above the taskbar. */
        internal fun looksLikeTaskbar(edge: IntArray, icons: IntArray, above: IntArray): Boolean {
            val bar = edge.average()
            if (edge.any { kotlin.math.abs(it - bar) > TASKBAR_FLAT }) return false
            val sameAsBar = icons.count { kotlin.math.abs(it - bar) <= TASKBAR_FLAT }
            val iconSamples = icons.count { kotlin.math.abs(it - bar) > TASKBAR_ICON }
            if (sameAsBar < icons.size / 2 || iconSamples < TASKBAR_MIN_ICONS) return false
            // the clock and tray icons at its right end (a game's bottom line of text starts at the left)
            val tray = icons.size * TASKBAR_TRAY_FROM
            if (icons.indices.none { it >= tray && kotlin.math.abs(icons[it] - bar) > TASKBAR_ICON }) return false
            val differentAbove = above.count { kotlin.math.abs(it - bar) > TASKBAR_FLAT }
            return differentAbove >= above.size / 4
        }

        private const val TASKBAR_SAMPLES = 64
        /** Through the middle of a 48 px taskbar at 1080 p (the Windows 10 and 11 default). */
        private const val TASKBAR_ICON_ROW = 0.978f
        private const val TASKBAR_ABOVE_ROW = 0.93f
        private const val TASKBAR_FLAT = 8
        private const val TASKBAR_ICON = 25
        private const val TASKBAR_MIN_ICONS = 3
        private const val TASKBAR_TRAY_FROM = 0.86f

        private const val LOOK_EVERY_MS = 150L

        private const val FORCE_STOP_GIVE_UP_MS = 7_000L
        private const val LEAVE_BACK_MS = 250L

        /** A removed overlay window is off the screen within a few frames. */
        private const val OVERLAY_OFF_SCREEN_MS = 80L
        private const val HINT_OFF_SCREEN_MS = 34L

        /** Android allows a few screenshots a second; one look per [FRAME_EVERY_MS] while the game is loading. */
        private const val FRAME_EVERY_MS = 400L
        private const val GRID_COLUMNS = 32
        private const val GRID_ROWS = 18
        /** A dark-themed app or game (deep brown, navy) still has 8 % of its samples above this; a black screen has none. */
        private const val LIT_LUMA = 24
    }
}

/**
 * One launch being watched. The runner's top window is read on each look, its [RevealRule] says what it is, and a
 * [RevealGate] decides:
 * - READY: the game's window is up; [onShowing] runs with [Reveal.GAME] as soon as sound starts, once it shows a picture
 *   (two looks in a row) rather than a black loading screen, or after the rule's [RevealRule.readyCapMs].
 * - NEEDS_PLAYER: [onShowing] runs at once with [Reveal.PLAYER_NEEDED] (a dialog waits for the player).
 * - LOADING: the cover stays.
 * Events arrive on the main thread.
 */
class GameScreenWatch private constructor(
    val packageName: String,
    private val rule: RevealRule,
    private val onShowing: (Reveal) -> Unit,
) {
    enum class Reveal { GAME, PLAYER_NEEDED }

    /** How much of a frame must be lit to count as a picture, for this runner. */
    val litShare: Float get() = rule.litShare

    private val gate = RevealGate(rule)

    /** Whether media sound plays now, polled with each look. */
    fun sound(playing: Boolean) = gate.sound(playing)

    /** What to do about the window in front now; on [RevealGate.Next.LOOK_AT_FRAME], [frame] then says whether it shows a picture. */
    fun evaluate(window: AccessibilityWindowInfo, root: AccessibilityNodeInfo, screen: Rect, atMillis: Long): RevealGate.Next =
        act(gate.look(rule.look(scan(window, root, screen), atMillis), atMillis))

    private var lastGrid: IntArray? = null

    /** [picture] is null when the frame couldn't be looked at; the window being ready then has to do. */
    fun frame(picture: Boolean?) {
        act(gate.frame(picture))
    }

    /** Whether this runner's picture must move (and show no desktop) before it counts ([RevealRule.needsMotion]). */
    val needsMotion: Boolean get() = rule.needsMotion

    /**
     * A frame's brightness samples ([GameScreenService.lumaGrid]); null when it couldn't be looked at. [desktop]: it shows
     * a desktop's taskbar, which counts as a still picture.
     */
    fun frame(grid: IntArray?, desktop: Boolean = false) {
        if (grid == null) {
            frame(null as Boolean?)
            return
        }
        val before = lastGrid
        lastGrid = grid
        val moved = if (desktop) false else before?.let { GameScreenService.moved(it, grid) }
        act(gate.frame(GameScreenService.showsPicture(grid, rule.litShare), moved))
    }

    private fun act(next: RevealGate.Next): RevealGate.Next {
        when (next) {
            RevealGate.Next.GAME -> {
                stop()
                onShowing(Reveal.GAME)
            }
            RevealGate.Next.PLAYER_NEEDED -> {
                stop()
                onShowing(Reveal.PLAYER_NEEDED)
            }
            RevealGate.Next.WAIT, RevealGate.Next.LOOK_AT_FRAME -> Unit
        }
        return next
    }

    private fun scan(window: AccessibilityWindowInfo, root: AccessibilityNodeInfo, screen: Rect): WindowScan {
        val screenArea = screen.width().toLong() * screen.height()
        val bounds = Rect()
        window.getBoundsInScreen(bounds)
        val fullScreen = bounds.width().toLong() * bounds.height() >= screenArea * FULL_SHARE
        var progressBar = false
        var fullSurface = false
        var texts = 0
        var clickables = 0
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue += root
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser) continue
            val cls = node.className?.toString().orEmpty()
            if (cls == PROGRESS_BAR || node.rangeInfo != null) progressBar = true
            if (cls.endsWith("SurfaceView") || cls.endsWith("TextureView")) {
                node.getBoundsInScreen(bounds)
                if (bounds.width().toLong() * bounds.height() >= screenArea * FULL_SHARE) fullSurface = true
            }
            if (!node.text.isNullOrBlank()) texts++
            if (node.isClickable) clickables++
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
        return WindowScan(fullScreen, progressBar, fullSurface, texts, clickables)
    }

    fun stop() {
        if (current === this) current = null
    }

    companion object {
        /** The launch being watched; null when none (the service then ignores every event). */
        @Volatile
        var current: GameScreenWatch? = null
            private set

        fun start(packageName: String, source: GameSource, onShowing: (Reveal) -> Unit): GameScreenWatch =
            GameScreenWatch(packageName, RevealRules.forRunner(source, packageName), onShowing).also {
                current = it
                GameScreenService.watchStarted()
            }

        private const val MAX_NODES = 600
        private const val FULL_SHARE = 0.8
        private const val PROGRESS_BAR = "android.widget.ProgressBar"
    }
}

/** Why a window screenshot failed, as the launch cover reads it. */
internal object FrameFailure {
    /** Only a secure window can never be looked at; every other failure is worth asking again. */
    fun isSecureWindow(errorCode: Int): Boolean = errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
}

/** Which app is in front, from the apps' own activity events and, when those still name Lumen, the window list. */
internal object FrontApp {
    fun of(fromEvents: String?, lumen: String, fromWindows: () -> String?): String? =
        if (fromEvents != null && fromEvents != lumen) fromEvents else fromWindows() ?: fromEvents
}
