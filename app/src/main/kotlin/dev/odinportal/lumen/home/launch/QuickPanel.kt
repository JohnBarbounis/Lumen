package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.privileged.DeviceChoice
import dev.odinportal.lumen.privileged.DeviceSwitch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.sound.UiSound
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Wi-Fi as an app without location access may know it: on or off, and whether it carries the connection (no network name). */
enum class WifiStatus { OFF, ON, CONNECTED }

/** Bluetooth on or off, and the audio device playing through it when Android names one with no permission ([audioDevice]). */
data class BluetoothStatus(val on: Boolean, val audioDevice: String? = null)

/** One of a tuning row's settings: the value the device stores and its name on screen. */
data class TuningChoice(val value: Int, val label: String)

/** The device's own performance settings (its Game Assistant's), read through root; a null field is one Lumen can't set. */
data class DeviceTuning(
    val performanceMode: Int? = null,
    val fanMode: Int? = null,
    /** Controller vibration strength in tenths (0 to 10). */
    val vibration: Int? = null,
    /** The screen's refresh rate in Hz (60 or 120), which caps games' frame rate. */
    val refreshRate: Int? = null,
    /** The sticks' lights on. */
    val stickLights: Boolean? = null,
    /** The sticks' light brightness in tenths (1 to 10). */
    val lightBrightness: Int? = null,
    /** Plugged in, it runs from the charger and leaves the battery alone. */
    val bypassCharging: Boolean? = null,
    /** Charging stops at 80 %. */
    val chargeLimit: Boolean? = null,
    val nightLight: Boolean? = null,
    /** 1 Xbox, 0 Retro (A / B and X / Y swapped). */
    val controllerLayout: Int? = null,
    /** 0 Analog, 1 Digital, 2 Both. */
    val triggerMode: Int? = null,
    /** The controller drives a mouse pointer. */
    val gamepadMouse: Boolean? = null,
    /** The sticks' light colour, a place in [LIGHT_COLORS]; null for one not among them. */
    val lightColor: Int? = null,
    val keepScreenOn: Boolean? = null,
    val monoAudio: Boolean? = null,
    /** 1 for 1 kHz, 0 for 3.3 kHz. */
    val screenPwm: Int? = null,
    /** 0 Fast, 1 Slow. */
    val chargingSpeed: Int? = null,
)

/** The device's temperatures and power draw (root); a null field that didn't read. */
data class DeviceVitals(
    val cpuTempC: Int? = null,
    val gpuTempC: Int? = null,
    /** What the battery gives (positive) or takes while charging (negative), in milliwatts. */
    val drawMilliwatts: Int? = null,
    /** Tenths of a degree C. */
    val batteryTempTenths: Int? = null,
)

/**
 * The device controls Quick settings reaches (ADR-0020). Volume and permitted system settings are changed directly;
 * Wi-Fi and Bluetooth switches and device tuning need root. Android's connection controls are available without root.
 */
/** Live performance figures (root): each null when it didn't read. FPS is frames the screen composed per second. */
data class PerfStats(
    val fps: Float? = null,
    val cpuPercent: Int? = null,
    val gpuPercent: Int? = null,
    val gpuMhz: Int? = null,
    val ramUsedMb: Int? = null,
    val ramTotalMb: Int? = null,
)

interface QuickControls {
    /** Airplane mode (root); null without root. [onDone] once the device reads it back. */
    fun airplaneMode(): Boolean? = null
    fun setAirplaneMode(on: Boolean, onDone: () -> Unit) = Unit

    /** Android's battery saver (root); null without root. */
    fun batterySaver(): Boolean? = null
    fun setBatterySaver(on: Boolean, onDone: () -> Unit) = Unit

    /** The Wi-Fi network connected to (root); null when not connected or unknown. */
    fun wifiName(): String? = null

    /** The last performance figures and a fresh read (root). */
    fun perf(): PerfStats? = null
    fun readPerf(onRead: () -> Unit) = Unit

    /** Android's screen timeout in ms; null when Lumen can't set it (no system settings access). */
    fun screenTimeoutMs(): Int? = null
    fun setScreenTimeoutMs(ms: Int) = Unit

    /** Touch vibration (Android's "Vibration & haptics" touch feedback); null when Lumen can't set it. */
    fun hapticFeedback(): Boolean? = null
    fun setHapticFeedback(on: Boolean) = Unit

    /** Minutes until full while charging (Android's own estimate); null when not charging or unknown. */
    fun chargeMinutesLeft(): Int? = null

    /** Power into (positive) or out of (negative) the battery, mW; null when it doesn't read. */
    fun batteryMilliwatts(): Int? = null

    /** The brightness as the system slider shows it, 0 to 100; null when it can't be set by hand (automatic brightness). */
    fun brightnessPercent(): Int?

    /** Lumen may change the brightness and its mode (Android's "Modify system settings"). */
    fun canSetBrightness(): Boolean
    fun setBrightnessPercent(percent: Int)

    /** Android's page where the player allows Lumen to change system settings (only without root). */
    fun openBrightnessAccess(): Boolean

    /** The device can set the brightness by itself (it has a light sensor): only then is there an Auto-brightness row. */
    fun hasAutoBrightness(): Boolean = false
    fun isAutoBrightness(): Boolean = false
    fun setAutoBrightness(on: Boolean) = Unit

    /** The media volume in the device's own steps; [volumeSteps] is 0 when the volume is fixed (no row). */
    fun volumeSteps(): Int
    fun volumeStep(): Int
    fun setVolumeStep(step: Int)
    fun isMuted(): Boolean
    fun setMuted(muted: Boolean)

    /** Lumen may turn Do Not Disturb on and off (Android's "Do Not Disturb access"). */
    fun canSetDoNotDisturb(): Boolean = false

    /** Do Not Disturb is on, however it was turned on. */
    fun isDoNotDisturb(): Boolean = false
    fun setDoNotDisturb(on: Boolean) = Unit

    /** Android's page where the player allows Lumen to change Do Not Disturb (only without root). */
    fun openDoNotDisturbAccess(): Boolean = false

    /** Auto-rotate (the screen follows how the device is held); set with the same "Modify system settings" as brightness. */
    fun isAutoRotate(): Boolean = false
    fun setAutoRotate(on: Boolean) = Unit

    /** Wi-Fi now; null when the device has none. */
    fun wifi(): WifiStatus? = null

    /** Bluetooth now; null when the device has none. */
    fun bluetooth(): BluetoothStatus? = null

    /** Root is there: Wi-Fi and Bluetooth can be switched, and the device's tuning set. */
    fun hasRoot(): Boolean = false
    fun setWifiOn(on: Boolean) = Unit
    fun setBluetoothOn(on: Boolean) = Unit

    /** Android's connection controls. */
    fun openWifiSettings(): Boolean = false
    fun openBluetoothSettings(): Boolean = false

    /** The device's tuning as last read (root); null until read or without root. */
    fun tuning(): DeviceTuning? = null
    fun setPerformanceMode(mode: Int) = Unit
    fun setRefreshRate(hz: Int) = Unit
    fun setFanMode(mode: Int) = Unit
    fun setVibration(tenths: Int) = Unit
    fun setDeviceSwitch(switch: DeviceSwitch, on: Boolean) = Unit
    fun setLightBrightness(tenths: Int) = Unit
    fun setDeviceChoice(choice: DeviceChoice, value: Int) = Unit

    /** The temperatures and draw as last read (root); null until read or without root. */
    fun vitals(): DeviceVitals? = null

    /** Reads them again; [onRead] once root has answered. */
    fun readVitals(onRead: () -> Unit) = Unit

    /** A screenshot, a moment after the panel has gone (root). */
    fun takeScreenshot() = Unit

    /** Minutes of battery left at the present draw; null while charging or not known yet. */
    fun batteryMinutesLeft(): Int? = null
}

/** What the panel's buttons do outside it. */
/**
 * Lumen's own settings and the device's system actions the panel offers: Appearance, External display,
 * Notifications and Power. A null value hides its row (not there on this device, or not allowed).
 */
interface QuickLumen {
    fun homeBackground(): dev.odinportal.lumen.core.settings.HomeBackground? = null
    fun setHomeBackground(background: dev.odinportal.lumen.core.settings.HomeBackground) = Unit

    fun uiSize(): dev.odinportal.lumen.core.settings.UiSize? = null
    fun setUiSize(size: dev.odinportal.lumen.core.settings.UiSize) = Unit
    fun reducedMotion(): Boolean? = null
    fun setReducedMotion(on: Boolean) = Unit
    fun discordRichPresence(): Boolean? = null
    fun setDiscordRichPresence(on: Boolean) = Unit

    /** The connected external display, null when there is none. */
    fun externalDisplay(): ExternalDisplayInfo? = null
    fun secondScreen(): Boolean? = null
    fun setSecondScreen(on: Boolean) = Unit

    /** Whether Lumen may read notifications; null where it can't ask. */
    fun notificationAccess(): Boolean? = null
    fun notifications(): List<NoticeLine> = emptyList()
    fun clearNotifications() = Unit

    /** Android's page to allow notification access; true when it opened (the panel then goes). */
    fun openNotificationAccess(): Boolean = false

    /** Restart and shut down need root. */
    fun canRestart(): Boolean = false
    fun restart() = Unit
    fun shutdown() = Unit

    /** The device's own home screen; true when it opened. */
    fun returnToAndroid(): Boolean = false
    fun restartLumen() = Unit

    /** Whether the running game has its own performance profile; null when there can't be one (no game, no root). */
    fun gameProfile(): Boolean? = null
    fun setGameProfile(on: Boolean, current: TuningProfile) = Unit

    /** A tuning row changed: a profile in force follows it. */
    fun tuningChanged(current: TuningProfile) = Unit

    /** The performance overlay's level, 0 (off) to 4; null hides the row. */
    fun perfOverlay(): Int? = null
    fun setPerfOverlay(level: Int) = Unit

    /** PULSE (the device's performance app) is installed: its CPU and GPU controls are one row away. */
    fun hasPulse(): Boolean = false
    fun openPulse(): Boolean = false
}

/** A connected external display as Android describes it. */
data class ExternalDisplayInfo(val name: String, val width: Int, val height: Int, val refreshHz: Float)

/** One notification as the panel lists it. */
data class NoticeLine(val app: String, val title: String, val text: String?)

interface QuickActions {
    fun close()

    /** Closes Quick Settings and returns input to the running game. */
    fun returnToGame() = close()

    /** Closes Quick Settings and the running game, returning to Lumen. */
    fun closeGame() = Unit

    /** The panel goes and the screen turns off (the game stays as it is). */
    fun sleep() = Unit

    /** The other games kept open (suspended) that the panel can switch to; empty hides the card. */
    fun openGames(): List<dev.odinportal.lumen.home.shell.SwitchTarget> = emptyList()

    /** Switch to [gameId]: Lumen comes forward, the game left is kept suspended and [gameId] comes back. */
    fun switchTo(gameId: String) = Unit
}

/** The pages of the icon column, top to bottom. */
enum class QuickTab { SETTINGS, DISCORD, PERFORMANCE, BATTERY, APPEARANCE, EXTERNAL_DISPLAY, NOTIFICATIONS, POWER }

/** The panel's items, in their order on screen. */
enum class QuickItem {
    // Game
    RETURN_TO_GAME, CLOSE_GAME,

    // Discord
    DISCORD_OVERVIEW,

    // Settings
    SWITCH_GAME, VOLUME, MONO_AUDIO, WIFI, BLUETOOTH, DO_NOT_DISTURB, SCREENSHOT, SLEEP,

    // Display
    BRIGHTNESS, AUTO_BRIGHTNESS, AUTO_ROTATE, NIGHT_LIGHT, REFRESH_RATE, KEEP_SCREEN_ON,

    // The device's pages
    PERFORMANCE_MODE, FAN, VIBRATION, CONTROLLER_LAYOUT, TRIGGERS, GAMEPAD_MOUSE, STICK_LIGHTS, LIGHT_COLOR,
    LIGHT_BRIGHTNESS, BYPASS_CHARGING, CHARGE_LIMIT, CHARGING_SPEED,

    // Quick additions
    SCREEN_TIMEOUT, HAPTICS, OPEN_PULSE, AIRPLANE_MODE, BATTERY_SAVER, PERF_OVERLAY, GAME_PROFILE,

    // Appearance
    HOME_BACKGROUND, UI_SIZE, REDUCED_MOTION,

    // External display, Notifications, Power
    SECOND_SCREEN, NOTIFICATION_ACCESS, CLEAR_NOTIFICATIONS, RESTART, SHUT_DOWN, RETURN_TO_ANDROID, RESTART_LUMEN,
}

/**
 * Quick settings' state: the page, its rows, the focused item and the values shown. Rows without a real control on this
 * device are left out (no disabled placeholders). Focus is Lumen's own, moved by [onAction] from the controller (the
 * panel's window never takes a key from the game). As Steam's Quick Access menu: it opens on the icon column at the
 * panel's right edge, where Up / Down change the page; Left or A go into the page, B comes back out and B again closes.
 * In a page Up / Down go through the rows; L1 / R1 change the page from anywhere. Main thread.
 */
class QuickPanelState(
    private val controls: QuickControls,
    private val actions: QuickActions,
    val title: String?,
    initialFocus: QuickItem? = null,
    /** The running game's wide art, behind the header. */
    val art: String? = null,
    private val lumen: QuickLumen = object : QuickLumen {},
    private val clock: () -> Long = android.os.SystemClock::uptimeMillis,
    val hasRunningGame: Boolean = title != null,
    val discordPresence: DiscordPresenceController? = null,
    private val sound: (UiSound) -> Unit = {},
) {
    var tab: QuickTab by mutableStateOf(QuickTab.SETTINGS)
        private set

    /** The icon column has the focus (Up / Down change the page, Left or A go into its rows). The panel opens there. */
    var railFocused: Boolean by mutableStateOf(true)
        private set

    /** The row focused when the panel last closed: entering its page starts there. */
    private val remembered: QuickItem? = initialFocus

    /** Each page's focused row, so coming back to a page (L1 / R1, the icons) lands where it was. */
    private val tabFocus = mutableMapOf<QuickTab, QuickItem>()

    /** A Power row asking for a second A, and when: it does nothing on the first press. */
    var armed: QuickItem? by mutableStateOf(null)
        private set
    private var armedAt = 0L

    var screenTimeoutMs: Int? by mutableStateOf(null)
        private set
    var airplane: Boolean? by mutableStateOf(null)
        private set
    var batterySaver: Boolean? by mutableStateOf(null)
        private set
    var wifiName: String? by mutableStateOf(null)
        private set
    var connectionSettingsError: QuickItem? by mutableStateOf(null)
        private set
    var perf: PerfStats? by mutableStateOf(null)
        private set
    var haptics: Boolean? by mutableStateOf(null)
        private set
    var chargeMinutesLeft: Int? by mutableStateOf(null)
        private set
    private var discordFocusedFriendId: String? by mutableStateOf(null)
    private var discordFallbackIndex: Int by mutableIntStateOf(0)
    val discordFriendIndex: Int
        get() {
            val friends = discordPresence?.friends?.value.orEmpty()
            if (discordFallbackIndex < 0) return discordFallbackIndex
            if (friends.isEmpty() || discordPresence?.state?.value?.communicationEnabled != true) return -1
            val focusedIndex = friends.indexOfFirst { it.id.isNotBlank() && it.id == discordFocusedFriendId }
            return if (focusedIndex >= 0) focusedIndex else discordFallbackIndex.coerceIn(0, friends.lastIndex)
        }
    var discordDraft: String by mutableStateOf("")
        private set
    internal var onDiscordScroll: ((Int) -> Unit)? = null
    internal var onDiscordEdit: (() -> Unit)? = null
    var batteryMilliwatts: Int? by mutableStateOf(null)
        private set
    var homeBackground: dev.odinportal.lumen.core.settings.HomeBackground? by mutableStateOf(null)
        private set
    var uiSize: dev.odinportal.lumen.core.settings.UiSize? by mutableStateOf(null)
        private set
    var reducedMotion: Boolean? by mutableStateOf(null)
        private set
    var discordRichPresence: Boolean? by mutableStateOf(null)
        private set
    var externalDisplay: ExternalDisplayInfo? by mutableStateOf(null)
        private set
    var secondScreen: Boolean? by mutableStateOf(null)
        private set
    var notificationAccess: Boolean? by mutableStateOf(null)
        private set
    var notices: List<NoticeLine> by mutableStateOf(emptyList())
        private set
    var canRestart: Boolean by mutableStateOf(false)
        private set
    var hasPulse: Boolean by mutableStateOf(false)
        private set
    var perfOverlay: Int? by mutableStateOf(null)
        private set
    var gameProfile: Boolean? by mutableStateOf(null)
        private set

    /** The pages there are: each device page only with something to set on it (Battery with root, for its gauge). */
    var tabs: List<QuickTab> by mutableStateOf(listOf(QuickTab.SETTINGS))
        private set

    /** The rows of the page shown, each one item. */
    var rows: List<List<QuickItem>> by mutableStateOf(emptyList())
        private set
    var focused: QuickItem by mutableStateOf(QuickItem.VOLUME)
        private set

    var brightness: Int? by mutableStateOf(null)
        private set
    var canSetBrightness: Boolean by mutableStateOf(false)
        private set
    var autoBrightness: Boolean by mutableStateOf(false)
        private set
    var volumeSteps: Int by mutableIntStateOf(0)
        private set
    var volumeStep: Int by mutableIntStateOf(0)
        private set
    var muted: Boolean by mutableStateOf(false)
        private set
    var canSetDoNotDisturb: Boolean by mutableStateOf(false)
        private set
    var doNotDisturb: Boolean by mutableStateOf(false)
        private set
    var autoRotate: Boolean by mutableStateOf(false)
        private set
    var wifi: WifiStatus? by mutableStateOf(null)
        private set
    var bluetooth: BluetoothStatus? by mutableStateOf(null)
        private set
    var hasRoot: Boolean by mutableStateOf(false)
        private set
    var tuning: DeviceTuning? by mutableStateOf(null)
        private set
    var batteryMinutesLeft: Int? by mutableStateOf(null)
        private set
    var vitals: DeviceVitals? by mutableStateOf(null)
        private set

    /** The other open games Switch to offers, and the one it shows now (Left / Right go through them). */
    var switchTargets: List<dev.odinportal.lumen.home.shell.SwitchTarget> by mutableStateOf(emptyList())
        private set
    var switchIndex: Int by mutableIntStateOf(0)
        private set

    /** This session's play time, today's and a kids' profile's time left, set once a minute while the panel is open. */
    var play: PlayFigures? by mutableStateOf(null)

    val volumePercent: Int get() = if (volumeSteps <= 0) 0 else (volumeStep * 100f / volumeSteps).roundToInt()

    init {
        if (initialFocus != null) tab = tabOf(initialFocus)
        refresh()
        if (tab !in tabs) tab = QuickTab.SETTINGS
        rows = rowsOf(tab)
        focused = initialFocus?.takeIf { it in items() }
            ?: QuickItem.VOLUME.takeIf { it in items() }
            ?: items().firstOrNull()
            ?: QuickItem.VOLUME
    }

    /** Reads every value again (the panel opened, root answered, or something changed while it is open). */
    fun refresh() {
        brightness = controls.brightnessPercent()
        canSetBrightness = controls.canSetBrightness()
        val hasAuto = controls.hasAutoBrightness()
        autoBrightness = hasAuto && controls.isAutoBrightness()
        volumeSteps = controls.volumeSteps()
        volumeStep = controls.volumeStep()
        muted = controls.isMuted()
        canSetDoNotDisturb = controls.canSetDoNotDisturb()
        doNotDisturb = controls.isDoNotDisturb()
        autoRotate = controls.isAutoRotate()
        wifi = controls.wifi()
        bluetooth = controls.bluetooth()
        hasRoot = controls.hasRoot()
        tuning = controls.tuning()
        batteryMinutesLeft = controls.batteryMinutesLeft()
        vitals = controls.vitals()
        switchTargets = actions.openGames()
        switchIndex = switchIndex.coerceIn(0, maxOf(0, switchTargets.lastIndex))
        screenTimeoutMs = controls.screenTimeoutMs()
        haptics = controls.hapticFeedback()
        airplane = controls.airplaneMode()
        wifiName = controls.wifiName()
        perf = controls.perf()
        chargeMinutesLeft = controls.chargeMinutesLeft()
        batteryMilliwatts = controls.batteryMilliwatts()
        readLumen()
        rebuildTabs()
        rows = rowsOf(tab)
        if (focused !in items()) focused = items().firstOrNull() ?: focused
    }

    /** The pages there are now; a page shown that went (the external display unplugged) gives way to Settings. */
    private fun rebuildTabs() {
        tabs = buildList {
            add(QuickTab.SETTINGS)
            add(QuickTab.DISCORD)
            if (rowsOf(QuickTab.PERFORMANCE).isNotEmpty() || hasRoot) add(QuickTab.PERFORMANCE)
            add(QuickTab.BATTERY)
            for (page in LUMEN_TABS) if (rowsOf(page).isNotEmpty() || (page == QuickTab.EXTERNAL_DISPLAY && externalDisplay != null)) add(page)
        }
        if (tab !in tabs) {
            tab = QuickTab.SETTINGS
            armed = null
        }
    }

    /** A Power row's second-A window ran out: it asks again (called every half second while the panel shows). */
    fun expireArm() {
        if (armed != null && clock() - armedAt > CONFIRM_MS) armed = null
    }

    /** Lumen's own values (Appearance, External display, Notifications, Power), read again after each change. */
    private fun readLumen() {
        homeBackground = lumen.homeBackground()
        uiSize = lumen.uiSize()
        reducedMotion = lumen.reducedMotion()
        discordRichPresence = lumen.discordRichPresence()
        externalDisplay = lumen.externalDisplay()
        secondScreen = lumen.secondScreen()
        canRestart = lumen.canRestart()
        hasPulse = lumen.hasPulse()
        perfOverlay = lumen.perfOverlay()
        gameProfile = lumen.gameProfile()
    }

    private fun rowsOf(page: QuickTab): List<List<QuickItem>> = buildList {
        val device = tuning
        when (page) {
            QuickTab.SETTINGS -> {
                if (hasRunningGame) {
                    add(QuickItem.RETURN_TO_GAME)
                    add(QuickItem.CLOSE_GAME)
                }
                if (switchTargets.isNotEmpty()) add(QuickItem.SWITCH_GAME)
                // Sound
                if (volumeSteps > 0) add(QuickItem.VOLUME)
                if (device?.monoAudio != null) add(QuickItem.MONO_AUDIO)
                // Display
                if (brightness != null) add(QuickItem.BRIGHTNESS)
                if (controls.hasAutoBrightness()) add(QuickItem.AUTO_BRIGHTNESS)
                if (device?.refreshRate != null) add(QuickItem.REFRESH_RATE)
                if (device?.nightLight != null) add(QuickItem.NIGHT_LIGHT)
                if (screenTimeoutMs != null) add(QuickItem.SCREEN_TIMEOUT)
                if (device?.keepScreenOn != null) add(QuickItem.KEEP_SCREEN_ON)
                add(QuickItem.AUTO_ROTATE)
                // Direct switches require root; Android's connection controls are available without it.
                if (wifi != null) add(QuickItem.WIFI)
                if (bluetooth != null) add(QuickItem.BLUETOOTH)
                if (airplane != null) add(QuickItem.AIRPLANE_MODE)
                // Controller
                if (device?.controllerLayout != null) add(QuickItem.CONTROLLER_LAYOUT)
                if (device?.triggerMode != null) add(QuickItem.TRIGGERS)
                if (device?.gamepadMouse != null) add(QuickItem.GAMEPAD_MOUSE)
                // Lights: the colour and brightness only while they are on
                if (device?.stickLights != null) add(QuickItem.STICK_LIGHTS)
                if (device?.stickLights == true) add(QuickItem.LIGHT_COLOR)
                if (device?.lightBrightness != null && device.stickLights != false) add(QuickItem.LIGHT_BRIGHTNESS)
                // System
                if (hasRoot) add(QuickItem.SCREENSHOT)
            }
            QuickTab.DISCORD -> add(QuickItem.DISCORD_OVERVIEW)
            QuickTab.PERFORMANCE -> {
                // the overlay's figures come from root
                if (hasRoot && perfOverlay != null) add(QuickItem.PERF_OVERLAY)
                if (hasRoot && gameProfile != null && (device?.performanceMode != null || device?.fanMode != null)) add(QuickItem.GAME_PROFILE)
                if (device?.performanceMode != null) add(QuickItem.PERFORMANCE_MODE)
                if (device?.fanMode != null) add(QuickItem.FAN)
                if (hasPulse) add(QuickItem.OPEN_PULSE)
            }
            QuickTab.BATTERY -> {
                if (device?.bypassCharging != null) add(QuickItem.BYPASS_CHARGING)
                if (device?.chargeLimit != null) add(QuickItem.CHARGE_LIMIT)
                if (device?.chargingSpeed != null) add(QuickItem.CHARGING_SPEED)
            }
            QuickTab.APPEARANCE -> {
                if (homeBackground != null) add(QuickItem.HOME_BACKGROUND)
                if (uiSize != null) add(QuickItem.UI_SIZE)
                if (reducedMotion != null) add(QuickItem.REDUCED_MOTION)
            }
            QuickTab.EXTERNAL_DISPLAY -> {
                if (externalDisplay != null && secondScreen != null) add(QuickItem.SECOND_SCREEN)
            }
            QuickTab.NOTIFICATIONS -> {
                add(QuickItem.DO_NOT_DISTURB)
                if (notificationAccess == false) add(QuickItem.NOTIFICATION_ACCESS)
                if (notificationAccess == true && notices.isNotEmpty()) add(QuickItem.CLEAR_NOTIFICATIONS)
            }
            QuickTab.POWER -> {
                add(QuickItem.SLEEP)
                if (canRestart) {
                    add(QuickItem.RESTART)
                    add(QuickItem.SHUT_DOWN)
                }
                add(QuickItem.RETURN_TO_ANDROID)
                add(QuickItem.RESTART_LUMEN)
            }
        }
    }.map { listOf(it) }

    private fun items(): List<QuickItem> = rows.flatten()

    fun onAction(action: InputAction, isRepeat: Boolean) {
        if (discordPresence?.conversationFriendId?.value != null) {
            when (action) {
                InputAction.UP -> onDiscordScroll?.invoke(-1)
                InputAction.DOWN -> onDiscordScroll?.invoke(1)
                InputAction.CONFIRM -> if (!isRepeat) {
                    if (discordDraft.isBlank()) onDiscordEdit?.invoke() else sendDiscordDraft()
                }
                InputAction.BACK -> if (!isRepeat && closeDiscordConversation()) sound(UiSound.BACK)
                else -> Unit
            }
            return
        }
        when (action) {
            InputAction.UP -> if (railFocused) moveTab(-1) else if (isDiscordFriendList()) moveDiscordFriend(-1) else moveRow(-1)
            InputAction.DOWN -> if (railFocused) moveTab(1) else if (isDiscordFriendList()) moveDiscordFriend(1) else moveRow(1)
            InputAction.LEFT -> if (railFocused) leaveRail() else sideways(-1)
            InputAction.RIGHT -> if (!railFocused && (!isRepeat || focused != QuickItem.WIFI && focused != QuickItem.BLUETOOTH)) sideways(1)
            InputAction.PREV_TAB -> if (!isRepeat) moveTab(-1)
            InputAction.NEXT_TAB -> if (!isRepeat) moveTab(1)
            InputAction.CONFIRM -> if (!isRepeat) {
                if (railFocused) leaveRail()
                else activate(focused)
            }
            // as Steam: B in a page goes back to the icons, B there closes
            InputAction.BACK -> if (!isRepeat) {
                if (railFocused || items().isEmpty()) back() else toRail()
            }
            else -> Unit
        }
    }

    /** A tap on [item]: it takes focus and does what A does. */
    fun tap(item: QuickItem) {
        if (item !in items()) return
        railFocused = false
        focused = item
        activate(item)
    }

    fun openDiscordFriend(index: Int) {
        val controller = discordPresence ?: return
        val friends = controller.friends.value
        val friend = friends.getOrNull(index) ?: return
        discordFallbackIndex = index
        discordFocusedFriendId = friend.id.takeIf(String::isNotBlank)
        discordDraft = ""
        controller.openConversation(friend.id)
    }

    fun closeDiscordConversation(): Boolean {
        if (discordPresence?.closeConversation() != true) return false
        discordDraft = ""
        return true
    }

    fun updateDiscordDraft(value: String) {
        discordDraft = value
    }

    fun sendDiscordDraft() {
        val draft = discordDraft
        if (draft.isBlank()) return
        discordPresence?.sendMessage(draft)
        discordDraft = ""
    }

    private fun isDiscordFriendList(): Boolean =
        discordPresence?.let { controller ->
            tab == QuickTab.DISCORD && controller.conversationFriendId.value == null &&
                controller.state.value.status == DiscordLoginStatus.SIGNED_IN
        } == true

    private fun moveDiscordFriend(step: Int) {
        val controller = discordPresence ?: return
        val friends = if (controller.state.value.communicationEnabled) controller.friends.value else emptyList()
        val hasSharing = discordRichPresence != null
        val positions = buildList {
            add(-1)
            if (hasSharing) add(-2)
            addAll(friends.indices)
        }
        val current = positions.indexOf(discordFriendIndex).coerceAtLeast(0)
        discordFallbackIndex = positions[Math.floorMod(current + step, positions.size)]
        // Only set focused friend ID for valid friend indices (>= 0)
        discordFocusedFriendId = if (discordFallbackIndex >= 0) friends.getOrNull(discordFallbackIndex)?.id?.takeIf(String::isNotBlank) else null
        sound(UiSound.MOVE)
    }

    fun focusDiscordSelf() {
        if (!isDiscordFriendList()) return
        railFocused = false
        discordFallbackIndex = -1
        discordFocusedFriendId = null
        sound(UiSound.MOVE)
    }

    fun focusDiscordSharing() {
        if (!isDiscordFriendList() || discordRichPresence == null) {
            // Reset fallback index when sharing is disabled to avoid stale -2 value
            discordFallbackIndex = 0
            return
        }
        railFocused = false
        discordFallbackIndex = -2
        discordFocusedFriendId = null
        sound(UiSound.MOVE)
    }

    fun toggleDiscordSharing() {
        val enabled = discordRichPresence ?: return
        lumen.setDiscordRichPresence(!enabled)
        discordRichPresence = lumen.discordRichPresence()
        // Reset fallback index when sharing is disabled
        if (discordRichPresence == null) {
            discordFallbackIndex = 0
            discordFocusedFriendId = null
        }
    }

    private fun activateDiscord() {
        val controller = discordPresence ?: return
        if (controller.conversationFriendId.value != null || controller.state.value.status == DiscordLoginStatus.OFFLINE) return
        // Toggle sharing off if -2 (sharing selected) but sharing is actually disabled
        if (controller.state.value.status == DiscordLoginStatus.SIGNED_IN && discordFriendIndex == -2 && discordRichPresence != null) {
            toggleDiscordSharing()
            return
        }
        if (controller.state.value.status != DiscordLoginStatus.SIGNED_IN ||
            !controller.state.value.communicationEnabled
        ) {
            controller.enableMessaging()
            return
        }
        if (discordFriendIndex >= 0) openDiscordFriend(discordFriendIndex)
    }

    /** A tap on a page's icon. */
    fun tapTab(page: QuickTab) {
        if (page !in tabs) return
        showTab(page)
        railFocused = false
        rememberDiscordFocus()
    }

    private fun back() {
        sound(UiSound.BACK)
        actions.close()
    }

    private fun moveRow(step: Int) {
        val list = items()
        val target = list.getOrNull(list.indexOf(focused) + step) ?: return
        focused = target
        armed = null
        sound(UiSound.MOVE)
    }

    private fun moveTab(step: Int) {
        val next = tabs.getOrNull(tabs.indexOf(tab) + step) ?: return
        showTab(next)
    }

    private fun showTab(page: QuickTab) {
        if (page == tab) return
        if (focused in items()) tabFocus[tab] = focused
        tab = page
        armed = null
        rows = rowsOf(page)
        focused = tabFocus[page]?.takeIf { it in items() } ?: remembered?.takeIf { it in items() } ?: items().firstOrNull() ?: focused
        sound(UiSound.MOVE)
    }

    /** B in a page: back to its icon. */
    private fun toRail() {
        railFocused = true
        sound(UiSound.BACK)
    }

    /** Lumen's values again (a setting changed in Lumen or by the system while the panel is open). */
    fun refreshLumen() {
        readLumen()
        rebuildTabs()
        rows = rowsOf(tab)
        if (focused !in items()) focused = items().firstOrNull() ?: focused
    }

    /** The live figures are read only while Performance shows (root). */
    val showsPerf: Boolean get() = hasRoot && tab == QuickTab.PERFORMANCE

    fun refreshPerf() {
        perf = controls.perf()
    }

    /** Only while the panel shows them: Performance and Battery. */
    val showsVitals: Boolean get() = hasRoot && (tab == QuickTab.PERFORMANCE || tab == QuickTab.BATTERY)

    /** The temperatures and draw just read. */
    fun refreshVitals() {
        vitals = controls.vitals()
    }

    private fun leaveRail() {
        if (items().isEmpty()) return
        railFocused = false
        rememberDiscordFocus()
        sound(UiSound.MOVE)
    }

    private fun rememberDiscordFocus() {
        if (tab != QuickTab.DISCORD) return
        val friends = discordPresence?.friends?.value.orEmpty()
        // Only remember focus for valid friend indices
        val index = discordFriendIndex.takeIf { it >= 0 } ?: return
        discordFocusedFriendId = friends.getOrNull(index)?.id?.takeIf(String::isNotBlank)
    }

    private fun sideways(step: Int) {
        // a page with no rows (Performance with nothing to set) keeps the focus of the page left: never act on it
        if (focused !in items()) {
            if (step > 0) enterRail()
            return
        }
        when (focused) {
            QuickItem.BRIGHTNESS -> adjustBrightness(step)
            QuickItem.VOLUME -> adjustVolume(step)
            QuickItem.WIFI, QuickItem.BLUETOOTH -> if (step > 0) openConnectionSettings(focused)
            QuickItem.SWITCH_GAME -> if (switchTargets.size > 1) {
                switchIndex = Math.floorMod(switchIndex + step, switchTargets.size)
                sound(UiSound.MOVE)
            } else if (step > 0) {
                enterRail()
            }
            QuickItem.VIBRATION -> adjustVibration(step)
            QuickItem.LIGHT_BRIGHTNESS -> adjustLight(step)
            else -> {
                val choice = choiceRow(focused)
                if (choice != null) stepChoice(step, choice.choices, choice.current, choice.set) else if (step > 0) enterRail()
            }
        }
    }

    /** A row of a few settings: its settings, the one in force and how to set one. */
    private class ChoiceRow(val choices: List<TuningChoice>, val current: Int?, val set: (Int) -> Unit)

    private fun choiceRow(item: QuickItem): ChoiceRow? {
        val device = tuning
        return when (item) {
            QuickItem.PERFORMANCE_MODE -> ChoiceRow(PERFORMANCE_MODES, device?.performanceMode, controls::setPerformanceMode)
            QuickItem.REFRESH_RATE -> ChoiceRow(REFRESH_RATES, device?.refreshRate, controls::setRefreshRate)
            QuickItem.FAN -> ChoiceRow(FAN_MODES, device?.fanMode, controls::setFanMode)
            QuickItem.CONTROLLER_LAYOUT -> ChoiceRow(CONTROLLER_LAYOUTS, device?.controllerLayout) { controls.setDeviceChoice(DeviceChoice.CONTROLLER_LAYOUT, it) }
            QuickItem.TRIGGERS -> ChoiceRow(TRIGGER_MODES, device?.triggerMode) { controls.setDeviceChoice(DeviceChoice.TRIGGER_MODE, it) }
            QuickItem.LIGHT_COLOR -> ChoiceRow(LIGHT_COLORS, device?.lightColor) { controls.setDeviceChoice(DeviceChoice.LIGHT_COLOR, it) }
            QuickItem.CHARGING_SPEED -> ChoiceRow(CHARGING_SPEEDS, device?.chargingSpeed) { controls.setDeviceChoice(DeviceChoice.CHARGING_SPEED, it) }
            QuickItem.SCREEN_TIMEOUT -> ChoiceRow(SCREEN_TIMEOUTS, screenTimeoutMs?.let(::nearestTimeout)) { controls.setScreenTimeoutMs(it) }
            QuickItem.HOME_BACKGROUND -> ChoiceRow(HOME_BACKGROUNDS, homeBackground?.ordinal) { lumen.setHomeBackground(dev.odinportal.lumen.core.settings.HomeBackground.entries[it]) }
            QuickItem.PERF_OVERLAY -> ChoiceRow(PERF_OVERLAYS, perfOverlay) { lumen.setPerfOverlay(it) }
            QuickItem.UI_SIZE -> ChoiceRow(UI_SIZES, uiSize?.ordinal) { lumen.setUiSize(dev.odinportal.lumen.core.settings.UiSize.entries[it]) }
            else -> null
        }
    }

    /** The tuning a per-game profile keeps, as the device has it now. */
    private fun currentProfile() = TuningProfile(tuning?.performanceMode, tuning?.fanMode, tuning?.refreshRate)

    /** After a choice or switch: every value it may have changed, read back. */
    private fun readBack() {
        tuning = controls.tuning()
        if (gameProfile == true) lumen.tuningChanged(currentProfile())
        screenTimeoutMs = controls.screenTimeoutMs()
        haptics = controls.hapticFeedback()
        readLumen()
    }

    /** Right with a slider already full goes on to the icon column, so it is reachable from every row. */
    private fun atEnd(step: Int) {
        if (step > 0) enterRail()
    }

    private fun enterRail() {
        railFocused = true
        sound(UiSound.MOVE)
    }

    /** Left / Right through a tuning row's settings, stopping at either end (Right at the last goes to the icon column). */
    private fun stepChoice(step: Int, choices: List<TuningChoice>, current: Int?, set: (Int) -> Unit) {
        val index = choices.indexOfFirst { it.value == current }
        val next = choices.getOrNull(index + step)
        if (next == null) {
            if (step > 0) enterRail()
            return
        }
        set(next.value)
        readBack()
        sound(UiSound.MOVE)
    }

    private fun activate(item: QuickItem) {
        if (item !in items()) return
        // closeGame() triggers ShellController.closeRunningGame(), which already plays UiSound.CONFIRM.
        if (item != QuickItem.CLOSE_GAME) sound(UiSound.CONFIRM)
        when (item) {
            QuickItem.RETURN_TO_GAME -> actions.returnToGame()
            QuickItem.CLOSE_GAME -> actions.closeGame()
            QuickItem.DISCORD_OVERVIEW -> activateDiscord()
            QuickItem.SWITCH_GAME -> switchTargets.getOrNull(switchIndex)?.let { actions.switchTo(it.gameId) }
            QuickItem.BRIGHTNESS -> if (!canSetBrightness && controls.openBrightnessAccess()) actions.close()
            QuickItem.AUTO_BRIGHTNESS -> if (canSetBrightness) {
                controls.setAutoBrightness(!autoBrightness)
                // the Brightness slider is there only while the brightness is set by hand
                refresh()
            } else if (controls.openBrightnessAccess()) {
                actions.close()
            }
            QuickItem.VOLUME -> {
                controls.setMuted(!muted)
                muted = controls.isMuted()
            }
            QuickItem.DO_NOT_DISTURB -> if (canSetDoNotDisturb) {
                controls.setDoNotDisturb(!doNotDisturb)
                doNotDisturb = controls.isDoNotDisturb()
            } else if (controls.openDoNotDisturbAccess()) {
                actions.close()
            }
            QuickItem.WIFI -> if (hasRoot) {
                val on = wifi != WifiStatus.OFF
                controls.setWifiOn(!on)
                wifi = if (on) WifiStatus.OFF else WifiStatus.ON
            } else openConnectionSettings(item)
            QuickItem.BLUETOOTH -> if (hasRoot) {
                val on = bluetooth?.on == true
                controls.setBluetoothOn(!on)
                bluetooth = BluetoothStatus(on = !on)
            } else openConnectionSettings(item)
            QuickItem.AUTO_ROTATE -> if (canSetBrightness) {
                controls.setAutoRotate(!autoRotate)
                autoRotate = controls.isAutoRotate()
            } else if (controls.openBrightnessAccess()) {
                actions.close()
            }
            QuickItem.SLEEP -> actions.sleep()
            QuickItem.SCREENSHOT -> {
                // the panel goes first, so it isn't in the picture
                actions.close()
                controls.takeScreenshot()
            }
            QuickItem.MONO_AUDIO -> flip(DeviceSwitch.MONO_AUDIO, tuning?.monoAudio)
            QuickItem.KEEP_SCREEN_ON -> flip(DeviceSwitch.KEEP_SCREEN_ON, tuning?.keepScreenOn)
            QuickItem.PERFORMANCE_MODE, QuickItem.REFRESH_RATE, QuickItem.FAN, QuickItem.CONTROLLER_LAYOUT, QuickItem.TRIGGERS,
            QuickItem.LIGHT_COLOR, QuickItem.CHARGING_SPEED,
            -> choiceRow(item)?.let { cycle(it.choices, it.current, it.set) }
            QuickItem.GAMEPAD_MOUSE -> flip(DeviceSwitch.GAMEPAD_MOUSE, tuning?.gamepadMouse)
            QuickItem.VIBRATION, QuickItem.LIGHT_BRIGHTNESS -> Unit
            QuickItem.NIGHT_LIGHT -> flip(DeviceSwitch.NIGHT_LIGHT, tuning?.nightLight)
            QuickItem.STICK_LIGHTS -> {
                flip(DeviceSwitch.STICK_LIGHTS, tuning?.stickLights)
                rows = rowsOf(tab)
            }
            QuickItem.BYPASS_CHARGING -> flip(DeviceSwitch.BYPASS_CHARGING, tuning?.bypassCharging)
            QuickItem.CHARGE_LIMIT -> flip(DeviceSwitch.CHARGE_LIMIT, tuning?.chargeLimit)
            QuickItem.SCREEN_TIMEOUT, QuickItem.HOME_BACKGROUND, QuickItem.UI_SIZE,
            QuickItem.PERF_OVERLAY,
            -> choiceRow(item)?.let { cycle(it.choices, it.current, it.set) }
            QuickItem.GAME_PROFILE -> {
                lumen.setGameProfile(gameProfile != true, currentProfile())
                // the kept values come back as it turns off: read them once the device has them
                readBack()
            }
            QuickItem.HAPTICS -> {
                controls.setHapticFeedback(haptics != true)
                readBack()
            }
            // shown when the device has read it back, never before
            QuickItem.AIRPLANE_MODE -> controls.setAirplaneMode(airplane != true) { airplane = controls.airplaneMode() }
            QuickItem.BATTERY_SAVER -> controls.setBatterySaver(batterySaver != true) { batterySaver = controls.batterySaver() }
            QuickItem.OPEN_PULSE -> if (lumen.openPulse()) actions.close()
            QuickItem.REDUCED_MOTION -> {
                lumen.setReducedMotion(reducedMotion != true)
                readBack()
            }
            QuickItem.SECOND_SCREEN -> {
                lumen.setSecondScreen(secondScreen != true)
                readBack()
            }
            QuickItem.NOTIFICATION_ACCESS -> if (lumen.openNotificationAccess()) actions.close()
            QuickItem.CLEAR_NOTIFICATIONS -> {
                lumen.clearNotifications()
                refreshLumen()
            }
            QuickItem.RETURN_TO_ANDROID -> if (lumen.returnToAndroid()) actions.close()
            QuickItem.RESTART -> confirmed(item) { lumen.restart() }
            QuickItem.SHUT_DOWN -> confirmed(item) { lumen.shutdown() }
            QuickItem.RESTART_LUMEN -> confirmed(item) {
                actions.close()
                lumen.restartLumen()
            }
        }
    }

    fun openConnectionSettings(item: QuickItem) {
        if (item !in items() || (item != QuickItem.WIFI && item != QuickItem.BLUETOOTH)) return
        focused = item
        railFocused = false
        val opened = if (item == QuickItem.WIFI) controls.openWifiSettings() else controls.openBluetoothSettings()
        connectionSettingsError = if (opened) null else item
        if (opened) actions.close()
    }

    /** A disruptive row runs only on a second A within [CONFIRM_MS]; the first asks for it. */
    private fun confirmed(item: QuickItem, run: () -> Unit) {
        val now = clock()
        if (armed == item && now - armedAt <= CONFIRM_MS) {
            armed = null
            run()
        } else {
            armed = item
            armedAt = now
        }
    }

    /** A on one of the device's switches. */
    private fun flip(switch: DeviceSwitch, on: Boolean?) {
        controls.setDeviceSwitch(switch, on != true)
        tuning = controls.tuning()
    }

    /** A on a tuning row: the next setting, round to the first after the last. */
    private fun cycle(choices: List<TuningChoice>, current: Int?, set: (Int) -> Unit) {
        val index = choices.indexOfFirst { it.value == current }
        set(choices[Math.floorMod(index + 1, choices.size)].value)
        readBack()
    }

    /** A slider dragged or tapped (touch): [item]'s level at [fraction] of its line, in the buttons' steps. */
    fun setLevel(item: QuickItem, fraction: Float) {
        if (item !in items()) return
        focused = item
        when (item) {
            QuickItem.BRIGHTNESS -> {
                val current = brightness ?: return
                if (!canSetBrightness) return
                val target = ((fraction * 100f / BRIGHTNESS_STEP).roundToInt() * BRIGHTNESS_STEP).coerceIn(BRIGHTNESS_MIN, 100)
                if (target != current) {
                    controls.setBrightnessPercent(target)
                    brightness = target
                }
            }
            QuickItem.VOLUME -> adjustVolume((fraction * volumeSteps).roundToInt() - volumeStep)
            QuickItem.VIBRATION -> adjustVibration((fraction * VIBRATION_MAX).roundToInt() - (tuning?.vibration ?: return))
            QuickItem.LIGHT_BRIGHTNESS -> adjustLight((fraction * LIGHT_MAX).roundToInt() - (tuning?.lightBrightness ?: return))
            else -> Unit
        }
    }

    /** A tap on one of a tuning row's settings. */
    fun choose(item: QuickItem, value: Int) {
        if (item !in items()) return
        focused = item
        sound(UiSound.CONFIRM)
        when (item) {
            QuickItem.PERFORMANCE_MODE -> controls.setPerformanceMode(value)
            QuickItem.FAN -> controls.setFanMode(value)
            QuickItem.REFRESH_RATE -> controls.setRefreshRate(value)
            else -> choiceRow(item)?.set?.invoke(value) ?: return
        }
        readBack()
    }

    private fun adjustBrightness(step: Int) {
        val current = brightness ?: return
        if (!canSetBrightness) return
        val next = (current + step * BRIGHTNESS_STEP).coerceIn(BRIGHTNESS_MIN, 100)
        if (next == current) return atEnd(step)
        controls.setBrightnessPercent(next)
        brightness = next
        sound(UiSound.MOVE)
    }

    private fun adjustVibration(step: Int) {
        val current = tuning?.vibration ?: return
        val next = (current + step).coerceIn(0, VIBRATION_MAX)
        if (next == current) return atEnd(step)
        controls.setVibration(next)
        tuning = controls.tuning()
        sound(UiSound.MOVE)
    }

    private fun adjustLight(step: Int) {
        val current = tuning?.lightBrightness ?: return
        val next = (current + step).coerceIn(1, LIGHT_MAX)
        if (next == current) return atEnd(step)
        controls.setLightBrightness(next)
        tuning = controls.tuning()
        sound(UiSound.MOVE)
    }

    private fun adjustVolume(step: Int) {
        val next = (volumeStep + step).coerceIn(0, volumeSteps)
        if (next == volumeStep && !muted) return atEnd(step)
        if (muted && step > 0) controls.setMuted(false)
        if (next != volumeStep) controls.setVolumeStep(next)
        volumeStep = controls.volumeStep()
        muted = controls.isMuted()
    }

    companion object {
        /** One press moves the brightness 5 % along the system slider's curve. */
        const val BRIGHTNESS_STEP = 5

        /** Never all the way down: the slider's lowest point is the darkest the panel shows, not off. */
        const val BRIGHTNESS_MIN = 1

        /** Vibration strength runs 0 to 10 tenths. */
        const val VIBRATION_MAX = 10

        /** The sticks' light brightness runs 1 to 10 tenths (never off: Stick lights is the off). */
        const val LIGHT_MAX = 10

        /** Items that do one thing and close the panel: the next opening starts on a control instead. */
        val ONE_OFF = setOf(
            QuickItem.RETURN_TO_GAME, QuickItem.CLOSE_GAME, QuickItem.SWITCH_GAME, QuickItem.SLEEP, QuickItem.SCREENSHOT, QuickItem.OPEN_PULSE, QuickItem.NOTIFICATION_ACCESS,
            QuickItem.RETURN_TO_ANDROID, QuickItem.RESTART, QuickItem.SHUT_DOWN, QuickItem.RESTART_LUMEN,
        )

        /** The pages after Battery, each only with something on it. */
        val LUMEN_TABS = listOf(QuickTab.EXTERNAL_DISPLAY, QuickTab.POWER)

        /** A second A on a Power row within this long does it. */
        const val CONFIRM_MS = 4_000L

        fun tabOf(item: QuickItem): QuickTab = when (item) {
            QuickItem.DISCORD_OVERVIEW -> QuickTab.DISCORD
            QuickItem.PERFORMANCE_MODE, QuickItem.FAN, QuickItem.OPEN_PULSE, QuickItem.PERF_OVERLAY, QuickItem.GAME_PROFILE -> QuickTab.PERFORMANCE
            QuickItem.BYPASS_CHARGING, QuickItem.CHARGE_LIMIT, QuickItem.CHARGING_SPEED, QuickItem.BATTERY_SAVER -> QuickTab.BATTERY
            QuickItem.HOME_BACKGROUND, QuickItem.UI_SIZE, QuickItem.REDUCED_MOTION,
            -> QuickTab.APPEARANCE
            QuickItem.SECOND_SCREEN -> QuickTab.EXTERNAL_DISPLAY
            QuickItem.DO_NOT_DISTURB, QuickItem.NOTIFICATION_ACCESS, QuickItem.CLEAR_NOTIFICATIONS -> QuickTab.NOTIFICATIONS
            QuickItem.SLEEP, QuickItem.RESTART, QuickItem.SHUT_DOWN, QuickItem.RETURN_TO_ANDROID, QuickItem.RESTART_LUMEN,
            -> QuickTab.POWER
            else -> QuickTab.SETTINGS
        }
    }
}

/** Screen timeouts (`system screen_off_timeout`, ms) as Android's Display settings offer them. */
val SCREEN_TIMEOUTS = listOf(
    TuningChoice(30_000, "30s"),
    TuningChoice(60_000, "1m"),
    TuningChoice(120_000, "2m"),
    TuningChoice(300_000, "5m"),
    TuningChoice(600_000, "10m"),
    TuningChoice(1_800_000, "30m"),
)

/** A timeout set elsewhere (15 s, 3 min) as the nearest of [SCREEN_TIMEOUTS]. */
internal fun nearestTimeout(ms: Int): Int = SCREEN_TIMEOUTS.minBy { kotlin.math.abs(it.value.toLong() - ms) }.value

val HOME_BACKGROUNDS = listOf(TuningChoice(0, "Game art"), TuningChoice(1, "Backdrop"))
/** The performance overlay's levels (as Steam's): off, then more figures at each. */
val PERF_OVERLAYS = listOf(TuningChoice(0, "Off"), TuningChoice(1, "FPS"), TuningChoice(2, "Basic"), TuningChoice(3, "Detailed"), TuningChoice(4, "Full"))
val UI_SIZES = listOf(TuningChoice(0, "Compact"), TuningChoice(1, "Default"), TuningChoice(2, "Large"))

/** The device's performance modes (`system performance_mode`), as its Game Assistant names them. */
val PERFORMANCE_MODES = listOf(
    TuningChoice(0, "Normal"),
    TuningChoice(1, "Performance"),
    TuningChoice(2, "High"),
)

/** The screen's refresh rates: 60 Hz holds every game to 60 frames a second. */
val REFRESH_RATES = listOf(
    TuningChoice(60, "60 Hz"),
    TuningChoice(120, "120 Hz"),
)

/** The device's controller layouts (`system flip_button_layout`). */
val CONTROLLER_LAYOUTS = listOf(
    TuningChoice(1, "Xbox"),
    TuningChoice(0, "Retro"),
)

/** L2 / R2 as the device sends them (`system trigger_input_mode`). */
val TRIGGER_MODES = listOf(
    TuningChoice(0, "Analog"),
    TuningChoice(1, "Digital"),
    TuningChoice(2, "Both"),
)

/** The sticks' light colours, by their place in the root side's list (same order). */
val LIGHT_COLORS = listOf(
    TuningChoice(0, "Teal"),
    TuningChoice(1, "Cyan"),
    TuningChoice(2, "Red"),
    TuningChoice(3, "Green"),
    TuningChoice(4, "Blue"),
    TuningChoice(5, "Purple"),
    TuningChoice(6, "White"),
)

/** How fast the device charges (`system charging_limit_power_limit`): 9 V or 5 V. */
val CHARGING_SPEEDS = listOf(
    TuningChoice(0, "Fast"),
    TuningChoice(1, "Slow"),
)

/** The device's fan modes (`system fan_mode`) the panel offers; Off and Custom stay in the device's own settings. */
val FAN_MODES = listOf(
    TuningChoice(1, "Quiet"),
    TuningChoice(4, "Smart"),
    TuningChoice(5, "Sport"),
)


/**
 * Brightness slider conversions. Android's standard SettingsLib slider uses an HLG gamma curve, while some devices use
 * a linear slider. The device's `Settings.System.SCREEN_BRIGHTNESS` minimum and maximum are assumed to be 1 and 255.
 */
object BrightnessCurve {
    private const val R = 0.5f
    private const val A = 0.17883277f
    private const val B = 0.28466892f
    private const val C = 0.55991073f
    const val SETTING_MIN = 1
    const val SETTING_MAX = 255

    fun linearPercentOf(setting: Int): Int =
        ((setting.coerceIn(SETTING_MIN, SETTING_MAX) - SETTING_MIN) * 100f / (SETTING_MAX - SETTING_MIN)).roundToInt()

    fun linearSettingOf(percent: Int): Int =
        (SETTING_MIN + percent.coerceIn(0, 100) * (SETTING_MAX - SETTING_MIN) / 100f).roundToInt()

    /** The stored value (1 to 255) as the standard Android slider's percent. */
    fun percentOf(setting: Int): Int {
        val linear = (setting.coerceIn(SETTING_MIN, SETTING_MAX) - SETTING_MIN).toFloat() / (SETTING_MAX - SETTING_MIN)
        val normal = linear * 12f
        val gamma = if (normal <= 1f) sqrt(normal) * R else A * ln(normal - B) + C
        return (gamma * 100f).roundToInt().coerceIn(0, 100)
    }

    /** The slider's [percent] as the stored value (1 to 255). */
    fun settingOf(percent: Int): Int {
        val gamma = percent.coerceIn(0, 100) / 100f
        val ret = if (gamma <= R) (gamma / R) * (gamma / R) else exp((gamma - C) / A) + B
        val linear = (ret / 12f).coerceIn(0f, 1f)
        return (SETTING_MIN + linear * (SETTING_MAX - SETTING_MIN)).roundToInt().coerceIn(SETTING_MIN, SETTING_MAX)
    }
}
