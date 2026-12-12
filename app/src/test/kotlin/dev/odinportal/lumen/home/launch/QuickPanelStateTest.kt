package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.settings.HomeBackground
import dev.odinportal.lumen.core.settings.UiSize
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.SwitchTarget
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.privileged.DeviceChoice
import dev.odinportal.lumen.privileged.DeviceSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeQuickControls(
    var brightness: Int? = 50,
    var brightnessAllowed: Boolean = true,
    var steps: Int = 15,
    var step: Int = 6,
    var mutedNow: Boolean = false,
    var autoAvailable: Boolean = true,
    var autoOn: Boolean = false,
    var dndAllowed: Boolean = true,
    var dndOn: Boolean = false,
    var wifiNow: WifiStatus? = WifiStatus.CONNECTED,
    var bluetoothNow: BluetoothStatus? = BluetoothStatus(on = false),
    var rotateOn: Boolean = false,
    var root: Boolean = false,
    var tuningNow: DeviceTuning? = null,
    var minutesLeft: Int? = null,
) : QuickControls {
    val calls = mutableListOf<String>()
    var accessOpens = true

    /** The brightness set by hand before automatic brightness took over, shown again when it is turned off. */
    private var manualBrightness = brightness ?: 50

    override fun brightnessPercent(): Int? = if (autoOn) null else brightness
    override fun canSetBrightness(): Boolean = brightnessAllowed
    override fun setBrightnessPercent(percent: Int) {
        calls += "brightness $percent"
        brightness = percent
    }
    override fun openBrightnessAccess(): Boolean {
        calls += "access"
        return accessOpens
    }
    override fun hasAutoBrightness(): Boolean = autoAvailable
    override fun isAutoBrightness(): Boolean = autoOn
    override fun setAutoBrightness(on: Boolean) {
        calls += if (on) "auto on" else "auto off"
        if (on) manualBrightness = brightness ?: manualBrightness else brightness = brightness ?: manualBrightness
        autoOn = on
    }
    override fun volumeSteps(): Int = steps
    override fun volumeStep(): Int = step
    override fun setVolumeStep(step: Int) {
        calls += "volume $step"
        this.step = step
    }
    override fun isMuted(): Boolean = mutedNow
    override fun setMuted(muted: Boolean) {
        calls += if (muted) "mute" else "unmute"
        mutedNow = muted
    }
    override fun canSetDoNotDisturb(): Boolean = dndAllowed
    override fun isDoNotDisturb(): Boolean = dndOn
    override fun setDoNotDisturb(on: Boolean) {
        calls += if (on) "dnd on" else "dnd off"
        dndOn = on
    }
    override fun openDoNotDisturbAccess(): Boolean {
        calls += "dnd access"
        return accessOpens
    }
    override fun isAutoRotate(): Boolean = rotateOn
    override fun setAutoRotate(on: Boolean) {
        calls += if (on) "rotate on" else "rotate off"
        rotateOn = on
    }
    override fun wifi(): WifiStatus? = wifiNow
    override fun bluetooth(): BluetoothStatus? = bluetoothNow
    override fun hasRoot(): Boolean = root
    override fun setWifiOn(on: Boolean) {
        calls += if (on) "wifi on" else "wifi off"
    }
    override fun setBluetoothOn(on: Boolean) {
        calls += if (on) "bluetooth on" else "bluetooth off"
    }
    override fun tuning(): DeviceTuning? = tuningNow
    override fun setPerformanceMode(mode: Int) {
        calls += "performance $mode"
        tuningNow = tuningNow?.copy(performanceMode = mode)
    }
    override fun setRefreshRate(hz: Int) {
        calls += "refresh $hz"
        tuningNow = tuningNow?.copy(refreshRate = hz)
    }
    override fun setFanMode(mode: Int) {
        calls += "fan $mode"
        tuningNow = tuningNow?.copy(fanMode = mode)
    }
    override fun setVibration(tenths: Int) {
        calls += "vibration $tenths"
        tuningNow = tuningNow?.copy(vibration = tenths)
    }
    override fun setDeviceSwitch(switch: DeviceSwitch, on: Boolean) {
        calls += "switch $switch $on"
        tuningNow = tuningNow?.let {
            when (switch) {
                DeviceSwitch.STICK_LIGHTS -> it.copy(stickLights = on)
                DeviceSwitch.BYPASS_CHARGING -> it.copy(bypassCharging = on)
                DeviceSwitch.CHARGE_LIMIT -> it.copy(chargeLimit = on)
                DeviceSwitch.NIGHT_LIGHT -> it.copy(nightLight = on)
                DeviceSwitch.GAMEPAD_MOUSE -> it.copy(gamepadMouse = on)
                DeviceSwitch.KEEP_SCREEN_ON -> it.copy(keepScreenOn = on)
                DeviceSwitch.MONO_AUDIO -> it.copy(monoAudio = on)
            }
        }
    }
    override fun setDeviceChoice(choice: DeviceChoice, value: Int) {
        calls += "choice $choice $value"
        tuningNow = tuningNow?.let {
            when (choice) {
                DeviceChoice.CONTROLLER_LAYOUT -> it.copy(controllerLayout = value)
                DeviceChoice.TRIGGER_MODE -> it.copy(triggerMode = value)
                DeviceChoice.LIGHT_COLOR -> it.copy(lightColor = value)
                DeviceChoice.SCREEN_PWM -> it.copy(screenPwm = value)
                DeviceChoice.CHARGING_SPEED -> it.copy(chargingSpeed = value)
            }
        }
    }
    override fun setLightBrightness(tenths: Int) {
        calls += "light $tenths"
        tuningNow = tuningNow?.copy(lightBrightness = tenths)
    }
    override fun batteryMinutesLeft(): Int? = minutesLeft
    var vitalsNow: DeviceVitals? = null
    override fun vitals(): DeviceVitals? = vitalsNow
    override fun readVitals(onRead: () -> Unit) {
        calls += "read vitals"
        onRead()
    }
    override fun takeScreenshot() {
        calls += "screenshot"
    }

    /** Airplane mode and battery saver as root reads them (null: no root); a set is only read back once [finishPending] runs. */
    var airplaneNow: Boolean? = null
    var saverNow: Boolean? = null
    private val pending = mutableListOf<() -> Unit>()
    override fun airplaneMode(): Boolean? = airplaneNow
    override fun setAirplaneMode(on: Boolean, onDone: () -> Unit) {
        calls += if (on) "airplane on" else "airplane off"
        pending += {
            airplaneNow = on
            onDone()
        }
    }
    override fun batterySaver(): Boolean? = saverNow
    override fun setBatterySaver(on: Boolean, onDone: () -> Unit) {
        calls += if (on) "saver on" else "saver off"
        pending += {
            saverNow = on
            onDone()
        }
    }

    /** Root answers every set waiting on it. */
    fun finishPending() {
        val waiting = pending.toList()
        pending.clear()
        waiting.forEach { it() }
    }

    var timeoutNow: Int? = null
    override fun screenTimeoutMs(): Int? = timeoutNow
    override fun setScreenTimeoutMs(ms: Int) {
        calls += "timeout $ms"
        timeoutNow = ms
    }
    var hapticsNow: Boolean? = null
    override fun hapticFeedback(): Boolean? = hapticsNow
    override fun setHapticFeedback(on: Boolean) {
        calls += if (on) "haptics on" else "haptics off"
        hapticsNow = on
    }
    var perfNow: PerfStats? = null
    override fun perf(): PerfStats? = perfNow

    /** Root with the device's tuning (by default Normal, the Smart fan and vibration at 60 %). */
    fun withDeviceRoot(tuning: DeviceTuning = DeviceTuning(performanceMode = 0, fanMode = 4, vibration = 6)): FakeQuickControls {
        root = true
        tuningNow = tuning
        return this
    }
}

class FakeQuickActions : QuickActions {
    val calls = mutableListOf<String>()
    override fun close() {
        calls += "close"
    }
    override fun closeGame() {
        calls += "close game"
    }
    override fun sleep() {
        calls += "sleep"
    }
    var games: List<SwitchTarget> = emptyList()
    override fun openGames() = games
    override fun switchTo(gameId: String) {
        calls += "switch $gameId"
    }
}

/** Lumen's own settings and the device's power actions, each null (hidden) until a test sets it. */
class FakeQuickLumen : QuickLumen {
    val calls = mutableListOf<String>()
    var layout: HomeMode? = null
    var background: HomeBackground? = null
    var themeList: List<Pair<String, String>> = emptyList()
    var themeNow: String? = null
    var size: UiSize? = null
    var motion: Boolean? = null
    var tilt: Boolean? = null
    var display: ExternalDisplayInfo? = null
    var second: Boolean? = null
    var access: Boolean? = null
    var notices: List<NoticeLine> = emptyList()
    var restartable = false
    var pulse = false

    override fun homeLayout() = layout
    override fun setHomeLayout(mode: HomeMode) {
        calls += "layout $mode"
        layout = mode
    }
    override fun homeBackground() = background
    override fun setHomeBackground(background: HomeBackground) {
        calls += "background $background"
        this.background = background
    }
    override fun themes() = themeList
    override fun themeId() = themeNow
    override fun setTheme(id: String) {
        calls += "theme $id"
        themeNow = id
    }
    override fun uiSize() = size
    override fun setUiSize(size: UiSize) {
        calls += "size $size"
        this.size = size
    }
    override fun reducedMotion() = motion
    override fun setReducedMotion(on: Boolean) {
        calls += "motion $on"
        motion = on
    }
    override fun parallax() = tilt
    override fun setParallax(on: Boolean) {
        calls += "parallax $on"
        tilt = on
    }
    override fun externalDisplay() = display
    override fun secondScreen() = second
    override fun setSecondScreen(on: Boolean) {
        calls += "second $on"
        second = on
    }
    override fun notificationAccess() = access
    override fun notifications() = notices
    override fun clearNotifications() {
        calls += "clear"
        notices = emptyList()
    }
    override fun canRestart() = restartable
    override fun restart() {
        calls += "restart"
    }
    override fun shutdown() {
        calls += "shutdown"
    }
    override fun returnToAndroid(): Boolean {
        calls += "android"
        return false
    }
    override fun restartLumen() {
        calls += "restart lumen"
    }
    override fun hasPulse() = pulse
}

class QuickPanelStateTest {
    private val controls = FakeQuickControls()
    private val actions = FakeQuickActions()
    private val lumen = FakeQuickLumen()
    private val sounds = mutableListOf<UiSound>()
    private var now = 1_000L

    /** The panel opens on the icon column; [onRail] false goes into the page first (silently, as a tap on its icon). */
    private fun state(initial: QuickItem? = null, onRail: Boolean = false, title: String? = null) =
        QuickPanelState(controls, actions, title, initial, lumen = lumen, clock = { now }) { sounds += it }
            .also { if (!onRail) it.tapTab(it.tab) }

    private fun QuickPanelState.press(vararg actions: InputAction) = actions.forEach { onAction(it, isRepeat = false) }

    private val QuickPanelState.items get() = rows.flatten()

    @Test
    fun onlyRealControlsGetARowInTheOrderTheyAreUsed() {
        val panel = state()
        assertEquals(listOf(QuickItem.VOLUME, QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.AUTO_ROTATE), panel.items)
        // one item a row
        assertTrue(panel.rows.all { it.size == 1 })
        // no root, no tuning, nothing of Lumen's: no Performance, Appearance or External display
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.BATTERY, QuickTab.NOTIFICATIONS, QuickTab.POWER), panel.tabs)
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB), state(QuickItem.DO_NOT_DISTURB).items)
        assertEquals(listOf(QuickItem.SLEEP, QuickItem.RETURN_TO_ANDROID, QuickItem.RESTART_LUMEN), state(QuickItem.SLEEP).items)
        // automatic brightness, no light sensor, a fixed volume
        controls.brightness = null
        controls.autoAvailable = false
        controls.steps = 0
        assertEquals(listOf(QuickItem.AUTO_ROTATE), state().items)
    }

    @Test
    fun wifiAndBluetoothRowsExistOnlyWithRoot() {
        assertFalse(QuickItem.WIFI in state().items)
        assertFalse(QuickItem.BLUETOOTH in state().items)
        controls.root = true
        assertEquals(
            listOf(
                QuickItem.VOLUME, QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.AUTO_ROTATE, QuickItem.WIFI,
                QuickItem.BLUETOOTH, QuickItem.SCREENSHOT,
            ),
            state().items,
        )
        // root, but the device has no Wi-Fi or Bluetooth
        controls.wifiNow = null
        controls.bluetoothNow = null
        assertFalse(QuickItem.WIFI in state().items)
        assertFalse(QuickItem.BLUETOOTH in state().items)
    }

    @Test
    fun rootAnsweringWhileOpenAddsItsRowsOnRefresh() {
        val panel = state()
        assertFalse(QuickItem.WIFI in panel.items)
        controls.withDeviceRoot()
        panel.refresh()
        assertTrue(QuickItem.WIFI in panel.items)
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.PERFORMANCE, QuickTab.BATTERY, QuickTab.NOTIFICATIONS, QuickTab.POWER), panel.tabs)
    }

    @Test
    fun wifiAndBluetoothToggleDirectlyThroughRootAndShowAtOnce() {
        controls.root = true
        val panel = state(QuickItem.WIFI)
        assertEquals(QuickItem.WIFI, panel.focused)
        panel.press(InputAction.CONFIRM)
        assertEquals(WifiStatus.OFF, panel.wifi)
        assertEquals(false, rowLook(panel, QuickItem.WIFI).switchOn)
        panel.press(InputAction.CONFIRM)
        assertEquals(WifiStatus.ON, panel.wifi)
        panel.press(InputAction.DOWN, InputAction.CONFIRM)
        assertEquals(QuickItem.BLUETOOTH, panel.focused)
        assertTrue(panel.bluetooth?.on == true)
        panel.press(InputAction.CONFIRM)
        assertFalse(panel.bluetooth?.on == true)
        assertEquals(listOf("wifi off", "wifi on", "bluetooth on", "bluetooth off"), controls.calls)
        // nothing opens another app: the panel stays
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun upAndDownWalkEveryRowAndStopAtTheEnds() {
        val panel = state(QuickItem.VOLUME)
        val walked = mutableListOf(panel.focused)
        repeat(10) {
            panel.press(InputAction.DOWN)
            walked += panel.focused
        }
        assertEquals(panel.items, walked.distinct())
        assertEquals(QuickItem.AUTO_ROTATE, panel.focused)
        repeat(10) { panel.press(InputAction.UP) }
        assertEquals(QuickItem.VOLUME, panel.focused)
    }

    @Test
    fun autoBrightnessOffShowsTheSliderAndOnHidesIt() {
        controls.autoOn = true
        val panel = state(QuickItem.AUTO_BRIGHTNESS)
        assertFalse(QuickItem.BRIGHTNESS in panel.items)
        assertTrue(panel.autoBrightness)
        // the brightness row is gone while it is automatic: the Display section starts on Auto-brightness
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.items.first { sectionOf(it) == "DISPLAY" })
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("auto off"), controls.calls)
        assertFalse(panel.autoBrightness)
        assertTrue(QuickItem.BRIGHTNESS in panel.items)
        assertEquals(50, panel.brightness)
        // focus stays on the switch; the slider is right above it
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        panel.press(InputAction.UP, InputAction.RIGHT)
        assertEquals(55, panel.brightness)
        panel.press(InputAction.DOWN, InputAction.CONFIRM)
        assertTrue(panel.autoBrightness)
        assertFalse(QuickItem.BRIGHTNESS in panel.items)
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
    }

    @Test
    fun autoBrightnessWithoutTheGrantAsksAndNeverWrites() {
        controls.brightnessAllowed = false
        val panel = state(QuickItem.AUTO_BRIGHTNESS)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
        assertFalse(controls.autoOn)
    }

    @Test
    fun doNotDisturbTogglesWithAccessAndAsksWithout() {
        val panel = state(QuickItem.DO_NOT_DISTURB)
        panel.press(InputAction.CONFIRM)
        assertTrue(panel.doNotDisturb)
        panel.press(InputAction.CONFIRM)
        assertFalse(panel.doNotDisturb)
        assertEquals(listOf("dnd on", "dnd off"), controls.calls)
        assertEquals(emptyList<String>(), actions.calls)

        controls.calls.clear()
        controls.dndAllowed = false
        val asking = state(QuickItem.DO_NOT_DISTURB)
        assertEquals("Allow", rowLook(asking, QuickItem.DO_NOT_DISTURB).value)
        asking.press(InputAction.CONFIRM)
        assertEquals(listOf("dnd access"), controls.calls)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun anAccessPageThatWontOpenKeepsThePanel() {
        controls.dndAllowed = false
        controls.accessOpens = false
        state(QuickItem.DO_NOT_DISTURB).press(InputAction.CONFIRM)
        assertEquals(listOf("dnd access"), controls.calls)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun doNotDisturbTurnedOnElsewhereShowsOnRefresh() {
        val panel = state()
        assertFalse(panel.doNotDisturb)
        controls.dndOn = true
        panel.refresh()
        assertTrue(panel.doNotDisturb)
    }

    @Test
    fun gameActionsAppearOnlyForARunningGameAndCloseThroughTheirActionPorts() {
        val running = state(title = "Hades")
        assertEquals(listOf(QuickItem.RETURN_TO_GAME, QuickItem.CLOSE_GAME, QuickItem.VOLUME), running.items.take(3))
        assertFalse(QuickItem.RETURN_TO_GAME in state(title = null).items)
        assertFalse(QuickItem.CLOSE_GAME in state(title = null).items)
        val untitledGame = QuickPanelState(controls, actions, title = null, hasRunningGame = true)
        assertTrue(QuickItem.RETURN_TO_GAME in untitledGame.rows.flatten())

        running.tap(QuickItem.RETURN_TO_GAME)
        assertEquals(listOf("close"), actions.calls)
        actions.calls.clear()
        state(QuickItem.CLOSE_GAME, title = "Hades").press(InputAction.CONFIRM)
        assertEquals(listOf("close game"), actions.calls)
    }

    @Test
    fun theNextOpeningNeverStartsOnAOneOffAction() {
        assertTrue(QuickItem.RETURN_TO_GAME in QuickPanelState.ONE_OFF)
        assertTrue(QuickItem.CLOSE_GAME in QuickPanelState.ONE_OFF)
        assertTrue(QuickItem.SWITCH_GAME in QuickPanelState.ONE_OFF)
        assertTrue(QuickItem.SLEEP in QuickPanelState.ONE_OFF)
        assertTrue(QuickItem.SCREENSHOT in QuickPanelState.ONE_OFF)
        assertFalse(QuickItem.DO_NOT_DISTURB in QuickPanelState.ONE_OFF)
        assertFalse(QuickItem.VIBRATION in QuickPanelState.ONE_OFF)
    }

    @Test
    fun itOpensOnTheIconsOfSettingsOrOfThePageLeft() {
        val fresh = state(onRail = true)
        assertTrue(fresh.railFocused)
        assertEquals(QuickTab.SETTINGS, fresh.tab)
        assertEquals(QuickItem.VOLUME, fresh.focused)
        val left = state(QuickItem.RETURN_TO_ANDROID, onRail = true)
        assertTrue(left.railFocused)
        assertEquals(QuickTab.POWER, left.tab)
        // A goes in on the row left
        left.press(InputAction.CONFIRM)
        assertFalse(left.railFocused)
        assertEquals(QuickItem.RETURN_TO_ANDROID, left.focused)
        controls.steps = 0
        // the remembered row is gone: the page's first row
        assertEquals(QuickItem.BRIGHTNESS, state(QuickItem.VOLUME).focused)
    }

    @Test
    fun leftOrAGoIntoThePageAndBComesBackOutThenCloses() {
        val panel = state(onRail = true)
        panel.press(InputAction.DOWN, InputAction.DOWN, InputAction.DOWN, InputAction.DOWN)
        assertEquals(QuickTab.POWER, panel.tab)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.SLEEP, panel.focused)
        panel.press(InputAction.DOWN, InputAction.BACK)
        // B in a page: back to its icon, nothing closes
        assertTrue(panel.railFocused)
        assertEquals(emptyList<String>(), actions.calls)
        // back in on the row left
        panel.press(InputAction.CONFIRM)
        assertEquals(QuickItem.RETURN_TO_ANDROID, panel.focused)
        assertEquals(emptyList<String>(), lumen.calls)
        panel.press(InputAction.BACK, InputAction.BACK)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun aPageLeftAndComeBackToStartsOnTheRememberedRow() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.FAN, onRail = true)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        panel.press(InputAction.DOWN, InputAction.UP, InputAction.LEFT)
        assertEquals(QuickItem.FAN, panel.focused)
    }

    @Test
    fun leftAndRightOnASliderAdjustItAlongTheSystemCurve() {
        val panel = state(QuickItem.BRIGHTNESS)
        panel.onAction(InputAction.RIGHT, isRepeat = false)
        panel.onAction(InputAction.RIGHT, isRepeat = true)
        assertEquals(60, panel.brightness)
        assertEquals("60%", rowLook(panel, QuickItem.BRIGHTNESS).value)
        assertEquals(listOf("brightness 55", "brightness 60"), controls.calls)
        controls.brightness = 3
        panel.refresh()
        panel.press(InputAction.LEFT, InputAction.LEFT)
        // never all the way to off, and Left at the bottom stays on the slider (not the icon column)
        assertEquals(QuickPanelState.BRIGHTNESS_MIN, panel.brightness)
        assertEquals(QuickItem.BRIGHTNESS, panel.focused)
        assertFalse(panel.railFocused)
    }

    @Test
    fun volumeStepsByTheDevicesOwnStepsAndRightUnmutes() {
        val panel = state(QuickItem.VOLUME)
        assertEquals(40, panel.volumePercent)
        panel.press(InputAction.LEFT)
        assertEquals(5, controls.step)
        panel.press(InputAction.CONFIRM)
        assertTrue(panel.muted)
        assertEquals("Muted", rowLook(panel, QuickItem.VOLUME).value)
        panel.press(InputAction.RIGHT)
        assertFalse(panel.muted)
        assertEquals(6, controls.step)
        assertEquals(listOf("volume 5", "mute", "unmute", "volume 6"), controls.calls)
        controls.step = 15
        panel.refresh()
        // Right at full goes on to the icon column, Left comes back without changing it
        panel.press(InputAction.RIGHT)
        assertEquals(15, controls.step)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(15, controls.step)
        // Left at nothing stays on the slider
        controls.step = 0
        panel.refresh()
        panel.press(InputAction.LEFT)
        assertEquals(0, controls.step)
        assertFalse(panel.railFocused)
    }

    @Test
    fun slidersSetByTouchSnapToTheButtonsSteps() {
        val display = state(QuickItem.AUTO_ROTATE)
        display.setLevel(QuickItem.BRIGHTNESS, 0.73f)
        assertEquals(QuickItem.BRIGHTNESS, display.focused)
        assertEquals(75, display.brightness)
        display.setLevel(QuickItem.BRIGHTNESS, 0f)
        assertEquals(QuickPanelState.BRIGHTNESS_MIN, display.brightness)
        val panel = state(QuickItem.VOLUME)
        panel.setLevel(QuickItem.VOLUME, 1f)
        assertEquals(QuickItem.VOLUME, panel.focused)
        assertEquals(15, controls.step)
        // a row that isn't there is ignored
        panel.setLevel(QuickItem.VIBRATION, 0.5f)
        assertEquals(QuickItem.VOLUME, panel.focused)
    }

    @Test
    fun brightnessNotAllowedAsksOnceAndNeverWrites() {
        controls.brightnessAllowed = false
        val panel = state(QuickItem.BRIGHTNESS)
        panel.press(InputAction.RIGHT)
        panel.setLevel(QuickItem.BRIGHTNESS, 1f)
        assertEquals(emptyList<String>(), controls.calls)
        assertEquals("Allow", rowLook(panel, QuickItem.BRIGHTNESS).value)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("access"), controls.calls)
        // Android's page is in front: the panel gets out of its way
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun bClosesOnce() {
        val panel = state(onRail = true)
        panel.press(InputAction.BACK)
        panel.onAction(InputAction.BACK, isRepeat = true)
        assertEquals(listOf("close"), actions.calls)
    }

    @Test
    fun aHeldConfirmActsOnce() {
        val panel = state(QuickItem.DO_NOT_DISTURB)
        panel.onAction(InputAction.CONFIRM, isRepeat = false)
        panel.onAction(InputAction.CONFIRM, isRepeat = true)
        assertEquals(listOf("dnd on"), controls.calls)
    }

    @Test
    fun aTapFocusesAndActs() {
        val panel = state()
        panel.tap(QuickItem.VOLUME)
        assertEquals(QuickItem.VOLUME, panel.focused)
        assertTrue(panel.muted)
        // a row that isn't there does nothing
        panel.tap(QuickItem.WIFI)
        assertEquals(QuickItem.VOLUME, panel.focused)
    }

    @Test
    fun refreshPicksUpVolumeChangedOutside() {
        val panel = state()
        controls.step = 12
        panel.refresh()
        assertEquals(80, panel.volumePercent)
    }

    @Test
    fun switchToShowsOnlyWithAnotherGameKeptAndGoesThroughThem() {
        assertFalse(QuickItem.SWITCH_GAME in state().items)

        actions.games = listOf(SwitchTarget("g1", "Zelda"), SwitchTarget("g2", "Genshin Impact"))
        val panel = state(QuickItem.SWITCH_GAME)
        // first on the page
        assertEquals(listOf(QuickItem.SWITCH_GAME), panel.rows[0])
        assertEquals(QuickItem.SWITCH_GAME, panel.focused)
        assertEquals("Zelda", rowLook(panel, QuickItem.SWITCH_GAME).value)

        panel.press(InputAction.RIGHT)
        assertEquals(1, panel.switchIndex)
        assertEquals("Genshin Impact", rowLook(panel, QuickItem.SWITCH_GAME).value)
        panel.press(InputAction.RIGHT)
        assertEquals(0, panel.switchIndex)
        // round the other way too, never into the icon column
        panel.press(InputAction.LEFT)
        assertEquals(1, panel.switchIndex)
        assertFalse(panel.railFocused)

        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("switch g2"), actions.calls)
    }

    @Test
    fun withOneGameKeptSwitchToNamesItAndRightGoesToTheIconColumn() {
        actions.games = listOf(SwitchTarget("g1", "Hades"))
        val panel = state(QuickItem.SWITCH_GAME)
        assertEquals("Hades", rowLook(panel, QuickItem.SWITCH_GAME).value)
        // Left has nothing to do
        panel.press(InputAction.LEFT)
        assertEquals(0, panel.switchIndex)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertEquals(0, panel.switchIndex)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT, InputAction.CONFIRM)
        assertEquals(listOf("switch g1"), actions.calls)
    }

    @Test
    fun keptGamesGoingAwayKeepTheChoiceInRange() {
        actions.games = listOf(SwitchTarget("g1", "Zelda"), SwitchTarget("g2", "Genshin Impact"))
        val panel = state(QuickItem.SWITCH_GAME)
        panel.press(InputAction.RIGHT)
        actions.games = listOf(SwitchTarget("g1", "Zelda"))
        panel.refresh()
        assertEquals(0, panel.switchIndex)
        actions.games = emptyList()
        panel.refresh()
        assertFalse(QuickItem.SWITCH_GAME in panel.items)
        assertEquals(panel.items.first(), panel.focused)
    }

    @Test
    fun everyControlRowIsListedUnderItsSection() {
        assertEquals("SOUND", sectionOf(QuickItem.VOLUME))
        assertEquals("SOUND", sectionOf(QuickItem.MONO_AUDIO))
        assertEquals("DISPLAY", sectionOf(QuickItem.AUTO_ROTATE))
        assertEquals("SYSTEM", sectionOf(QuickItem.SCREENSHOT))
        assertEquals("CONNECTIONS", sectionOf(QuickItem.WIFI))
        assertEquals("CONNECTIONS", sectionOf(QuickItem.BLUETOOTH))
        assertEquals("SYSTEM", sectionOf(QuickItem.DO_NOT_DISTURB))
        assertEquals("SYSTEM", sectionOf(QuickItem.SLEEP))
        assertEquals("PERFORMANCE", sectionOf(QuickItem.PERFORMANCE_MODE))
        assertEquals("DISPLAY", sectionOf(QuickItem.REFRESH_RATE))
        assertEquals("PERFORMANCE", sectionOf(QuickItem.FAN))
        assertEquals("CONTROLLER", sectionOf(QuickItem.VIBRATION))
        assertEquals("DISPLAY", sectionOf(QuickItem.NIGHT_LIGHT))
        assertEquals("CONTROLLER", sectionOf(QuickItem.CONTROLLER_LAYOUT))
        assertEquals("CONTROLLER", sectionOf(QuickItem.TRIGGERS))
        assertEquals("CONTROLLER", sectionOf(QuickItem.GAMEPAD_MOUSE))
        assertEquals("LIGHTS", sectionOf(QuickItem.STICK_LIGHTS))
        assertEquals("LIGHTS", sectionOf(QuickItem.LIGHT_COLOR))
        assertEquals("LIGHTS", sectionOf(QuickItem.LIGHT_BRIGHTNESS))
        assertEquals("BATTERY", sectionOf(QuickItem.BYPASS_CHARGING))
        assertEquals("BATTERY", sectionOf(QuickItem.CHARGE_LIMIT))
        assertEquals("CONNECTIONS", sectionOf(QuickItem.AIRPLANE_MODE))
        assertEquals("CONTROLLER", sectionOf(QuickItem.HAPTICS))
        assertEquals("DISPLAY", sectionOf(QuickItem.SCREEN_TIMEOUT))
        assertEquals(QuickTab.SETTINGS, QuickPanelState.tabOf(QuickItem.NIGHT_LIGHT))
        // a section's rows are together on every page, never split by another section's
        controls.withDeviceRoot(ALL_TUNING)
        controls.airplaneNow = false
        controls.hapticsNow = true
        controls.timeoutNow = 60_000
        val panel = state()
        // Settings holds the old Display, Controller and Lights pages as sections, in this order
        assertEquals(
            listOf("SOUND", "DISPLAY", "CONNECTIONS", "CONTROLLER", "LIGHTS", "SYSTEM"),
            panel.items.map(::sectionOf).distinct(),
        )
        for (page in panel.tabs) {
            panel.tapTab(page)
            val sections = panel.items.filter { it != QuickItem.SWITCH_GAME }.map(::sectionOf)
            if (sections.isEmpty()) continue
            val runs = listOf(sections.first()) + sections.zipWithNext().filter { it.first != it.second }.map { it.second }
            assertEquals(sections.distinct(), runs)
        }
    }

    @Test
    fun eachDeviceRowIsOnItsOwnPageAndAPageShowsOnlyWithRows() {
        val pages = mapOf(
            QuickTab.SETTINGS to listOf(
                QuickItem.VOLUME, QuickItem.MONO_AUDIO, QuickItem.BRIGHTNESS, QuickItem.NIGHT_LIGHT, QuickItem.REFRESH_RATE,
                QuickItem.KEEP_SCREEN_ON, QuickItem.SCREEN_TIMEOUT, QuickItem.WIFI, QuickItem.BLUETOOTH,
                QuickItem.AIRPLANE_MODE, QuickItem.VIBRATION, QuickItem.HAPTICS, QuickItem.CONTROLLER_LAYOUT, QuickItem.TRIGGERS,
                QuickItem.GAMEPAD_MOUSE, QuickItem.STICK_LIGHTS, QuickItem.LIGHT_COLOR, QuickItem.LIGHT_BRIGHTNESS, QuickItem.SCREENSHOT,
            ),
            QuickTab.DISCORD to listOf(QuickItem.DISCORD_OVERVIEW),
            QuickTab.PERFORMANCE to listOf(QuickItem.PERFORMANCE_MODE, QuickItem.FAN, QuickItem.OPEN_PULSE),
            QuickTab.BATTERY to listOf(QuickItem.BYPASS_CHARGING, QuickItem.CHARGE_LIMIT, QuickItem.CHARGING_SPEED, QuickItem.BATTERY_SAVER),
            QuickTab.APPEARANCE to listOf(
                QuickItem.HOME_LAYOUT, QuickItem.HOME_BACKGROUND, QuickItem.THEME, QuickItem.UI_SIZE, QuickItem.REDUCED_MOTION, QuickItem.PARALLAX,
            ),
            QuickTab.EXTERNAL_DISPLAY to listOf(QuickItem.SECOND_SCREEN),
            QuickTab.NOTIFICATIONS to listOf(QuickItem.DO_NOT_DISTURB, QuickItem.NOTIFICATION_ACCESS, QuickItem.CLEAR_NOTIFICATIONS),
            QuickTab.POWER to listOf(QuickItem.SLEEP, QuickItem.RESTART, QuickItem.SHUT_DOWN, QuickItem.RETURN_TO_ANDROID, QuickItem.RESTART_LUMEN),
        )
        for ((page, items) in pages) for (item in items) assertEquals(item.name, page, QuickPanelState.tabOf(item))
        controls.withDeviceRoot(ALL_TUNING)
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.PERFORMANCE, QuickTab.BATTERY, QuickTab.NOTIFICATIONS, QuickTab.POWER), state().tabs)
        // everything there: every page, Lumen's after Battery
        lumen.layout = HomeMode.SPOTLIGHT
        lumen.display = ExternalDisplayInfo("TV", 1920, 1080, 60f)
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.PERFORMANCE, QuickTab.BATTERY) + QuickPanelState.LUMEN_TABS, state().tabs)
        // no root: Performance only for PULSE's row
        controls.root = false
        controls.tuningNow = null
        assertFalse(QuickTab.PERFORMANCE in state().tabs)
        lumen.pulse = true
        assertTrue(QuickTab.PERFORMANCE in state().tabs)
    }

    @Test
    fun autoRotateTogglesOnceAllowedAndAsksOtherwise() {
        val panel = state(QuickItem.AUTO_ROTATE)
        panel.press(InputAction.CONFIRM)
        assertTrue(controls.rotateOn)
        assertTrue(panel.autoRotate)
        panel.press(InputAction.CONFIRM)
        assertFalse(controls.rotateOn)

        controls.brightnessAllowed = false
        val asking = state(QuickItem.AUTO_ROTATE)
        assertEquals("Allow", rowLook(asking, QuickItem.AUTO_ROTATE).value)
        asking.press(InputAction.CONFIRM)
        assertTrue(controls.calls.contains("access"))
        assertTrue(actions.calls.contains("close"))
    }

    @Test
    fun sleepHandsTheScreenToTheService() {
        state(QuickItem.SLEEP).press(InputAction.CONFIRM)
        assertEquals(listOf("sleep"), actions.calls)
    }

    // Pages and the icon column

    @Test
    fun theShouldersSwitchPagesAndStopAtTheEnds() {
        controls.withDeviceRoot()
        val panel = state()
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.PERFORMANCE, QuickTab.BATTERY, QuickTab.NOTIFICATIONS, QuickTab.POWER), panel.tabs)
        assertEquals(QuickTab.SETTINGS, panel.tab)
        panel.press(InputAction.NEXT_TAB)
        assertEquals(QuickTab.DISCORD, panel.tab)
        assertEquals(listOf(QuickItem.DISCORD_OVERVIEW), panel.items)
        panel.press(InputAction.NEXT_TAB)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertEquals(listOf(QuickItem.PERFORMANCE_MODE, QuickItem.FAN), panel.items)
        // the page's first row takes the focus; the rows keep it
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
        assertFalse(panel.railFocused)
        panel.press(InputAction.NEXT_TAB)
        assertEquals(QuickTab.BATTERY, panel.tab)
        panel.press(InputAction.NEXT_TAB)
        assertEquals(QuickTab.NOTIFICATIONS, panel.tab)
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB), panel.items)
        panel.press(InputAction.NEXT_TAB, InputAction.NEXT_TAB)
        assertEquals(QuickTab.POWER, panel.tab)
        panel.press(InputAction.PREV_TAB, InputAction.PREV_TAB, InputAction.PREV_TAB, InputAction.PREV_TAB, InputAction.PREV_TAB)
        assertEquals(QuickTab.SETTINGS, panel.tab)
        assertEquals(panel.items.first(), panel.focused)
        panel.press(InputAction.PREV_TAB)
        assertEquals(QuickTab.SETTINGS, panel.tab)
        // a held shoulder doesn't run through the pages
        panel.onAction(InputAction.NEXT_TAB, isRepeat = true)
        assertEquals(QuickTab.SETTINGS, panel.tab)
    }

    @Test
    fun rightOnAPlainRowEntersTheIconColumnWhereUpAndDownSwitchPages() {
        controls.withDeviceRoot(DeviceTuning(performanceMode = 2, fanMode = 4, vibration = 6))
        val panel = state(QuickItem.DO_NOT_DISTURB)
        // Left on a plain row does nothing
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.DO_NOT_DISTURB, panel.focused)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        assertEquals(QuickTab.NOTIFICATIONS, panel.tab)
        // Right again stays put
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.UP, InputAction.UP)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertTrue(panel.railFocused)
        panel.press(InputAction.DOWN, InputAction.DOWN, InputAction.DOWN, InputAction.DOWN)
        assertEquals(QuickTab.POWER, panel.tab)
        panel.press(InputAction.UP, InputAction.UP, InputAction.UP, InputAction.UP, InputAction.UP)
        assertEquals(QuickTab.SETTINGS, panel.tab)
        panel.press(InputAction.DOWN, InputAction.DOWN, InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
        // back in (Right at High), then A goes back to the rows and sets nothing
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        assertEquals(emptyList<String>(), controls.calls)
        panel.press(InputAction.CONFIRM)
        assertFalse(panel.railFocused)
        assertEquals(emptyList<String>(), controls.calls)
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
    }

    @Test
    fun theIconColumnTakesTheFocusAndGivesItBack() {
        val panel = state(QuickItem.SLEEP)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.DOWN, InputAction.UP, InputAction.DOWN)
        assertEquals(QuickTab.POWER, panel.tab)
        panel.press(InputAction.CONFIRM)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.SLEEP, panel.focused)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test
    fun aTapOnAPageIconShowsItAndGivesTheRowsTheFocus() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.SLEEP)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.tapTab(QuickTab.PERFORMANCE)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
        panel.tapTab(QuickTab.SETTINGS)
        assertEquals(QuickTab.SETTINGS, panel.tab)

        // a page that isn't there is ignored (no root: no Performance)
        val one = QuickPanelState(FakeQuickControls(), actions, "Hades")
        one.tapTab(QuickTab.PERFORMANCE)
        assertEquals(QuickTab.SETTINGS, one.tab)
    }

    @Test
    fun aTapOnARowLeavesTheIconColumn() {
        val panel = state(QuickItem.SLEEP)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.tap(QuickItem.RETURN_TO_ANDROID)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.RETURN_TO_ANDROID, panel.focused)
    }

    @Test
    fun itReopensOnThePerformancePageWhenLeftThere() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.FAN)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertEquals(QuickItem.FAN, panel.focused)
        // without root now: back on Settings
        controls.root = false
        controls.tuningNow = null
        val plain = state(QuickItem.FAN)
        assertEquals(QuickTab.SETTINGS, plain.tab)
        assertEquals(QuickItem.VOLUME, plain.focused)
    }

    @Test
    fun aPerformancePageWithNothingToSetNeverActsOnARowItDoesntShow() {
        // root, but the device reported none of its tuning: Performance is there (for its figures) with no rows
        controls.withDeviceRoot(DeviceTuning())
        val panel = state()
        assertEquals(QuickItem.VOLUME, panel.focused)
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.PERFORMANCE, QuickTab.BATTERY, QuickTab.NOTIFICATIONS, QuickTab.POWER), panel.tabs)
        panel.press(InputAction.NEXT_TAB, InputAction.NEXT_TAB)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertTrue(panel.rows.isEmpty())
        // the Settings page's row isn't shown here: Left, A and Right leave it alone
        panel.press(InputAction.LEFT, InputAction.CONFIRM, InputAction.DOWN)
        assertEquals(emptyList<String>(), controls.calls)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        assertEquals(emptyList<String>(), controls.calls)
        // nothing on this page to go back to
        panel.press(InputAction.LEFT, InputAction.CONFIRM)
        assertTrue(panel.railFocused)
        panel.press(InputAction.UP, InputAction.UP)
        assertEquals(QuickTab.SETTINGS, panel.tab)

        // nor Auto-rotate, remembered from the last opening
        val rotating = state(QuickItem.AUTO_ROTATE)
        rotating.press(InputAction.NEXT_TAB, InputAction.CONFIRM)
        assertEquals(emptyList<String>(), controls.calls)
        assertEquals(emptyList<String>(), actions.calls)
    }

    // Performance rows

    @Test
    fun performanceRowsExistOnlyForTheTuningTheDeviceReported() {
        assertFalse(QuickTab.PERFORMANCE in state().tabs)
        controls.withDeviceRoot(DeviceTuning(performanceMode = 1))
        val panel = state()
        panel.tapTab(QuickTab.PERFORMANCE)
        assertEquals(listOf(QuickItem.PERFORMANCE_MODE), panel.items)
        controls.tuningNow = DeviceTuning(fanMode = 5, vibration = 3)
        panel.refresh()
        assertEquals(listOf(QuickItem.FAN), panel.items)
        assertEquals(QuickItem.FAN, panel.focused)
    }

    @Test
    fun leftAndRightStepThroughThePerformanceModesAndRightAtTheLastEntersTheIconColumn() {
        assertEquals(listOf(0, 1, 2), PERFORMANCE_MODES.map { it.value })
        controls.withDeviceRoot()
        val panel = state(QuickItem.PERFORMANCE_MODE)
        assertEquals("Normal", rowLook(panel, QuickItem.PERFORMANCE_MODE).value)
        panel.press(InputAction.RIGHT)
        assertEquals(1, panel.tuning?.performanceMode)
        assertEquals("Performance", rowLook(panel, QuickItem.PERFORMANCE_MODE).value)
        panel.press(InputAction.RIGHT)
        assertEquals(2, panel.tuning?.performanceMode)
        assertEquals("High", rowLook(panel, QuickItem.PERFORMANCE_MODE).value)
        // stops at the last and goes on to the icon column; Left comes back
        panel.press(InputAction.RIGHT)
        assertEquals(2, panel.tuning?.performanceMode)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(2, panel.tuning?.performanceMode)
        panel.press(InputAction.LEFT, InputAction.LEFT)
        assertEquals(0, panel.tuning?.performanceMode)
        // Left at the first does nothing
        panel.press(InputAction.LEFT)
        assertEquals(0, panel.tuning?.performanceMode)
        assertFalse(panel.railFocused)
        assertEquals(listOf("performance 1", "performance 2", "performance 1", "performance 0"), controls.calls)
    }

    @Test
    fun leftAndRightStepThroughTheFanModes() {
        assertEquals(listOf(1, 4, 5), FAN_MODES.map { it.value })
        controls.withDeviceRoot(DeviceTuning(fanMode = 1))
        val panel = state(QuickItem.FAN)
        assertEquals("Quiet", rowLook(panel, QuickItem.FAN).value)
        panel.press(InputAction.RIGHT, InputAction.RIGHT, InputAction.RIGHT)
        assertEquals(5, panel.tuning?.fanMode)
        assertEquals("Sport", rowLook(panel, QuickItem.FAN).value)
        assertEquals(listOf("fan 4", "fan 5"), controls.calls)
        // the third Right went on to the icon column
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        panel.press(InputAction.LEFT, InputAction.LEFT)
        assertEquals(1, panel.tuning?.fanMode)
        panel.press(InputAction.LEFT)
        assertEquals(1, panel.tuning?.fanMode)
        assertFalse(panel.railFocused)
    }

    @Test
    fun aFanModeSetInTheDevicesOwnSettingsIsNamedAndRightStartsFromTheFirst() {
        controls.withDeviceRoot(DeviceTuning(fanMode = 6))
        val panel = state(QuickItem.FAN)
        assertEquals("Custom", rowLook(panel, QuickItem.FAN).value)
        panel.press(InputAction.RIGHT)
        assertEquals(1, panel.tuning?.fanMode)
        controls.tuningNow = DeviceTuning(fanMode = 0)
        panel.refresh()
        assertEquals("Off", rowLook(panel, QuickItem.FAN).value)
        // Left from a mode the panel doesn't offer does nothing
        controls.calls.clear()
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(emptyList<String>(), controls.calls)
    }

    @Test
    fun aCyclesTheTuningRowsRoundToTheFirst() {
        controls.withDeviceRoot(DeviceTuning(performanceMode = 1, fanMode = 5))
        val panel = state(QuickItem.PERFORMANCE_MODE)
        panel.press(InputAction.CONFIRM)
        assertEquals(2, panel.tuning?.performanceMode)
        panel.press(InputAction.CONFIRM)
        assertEquals(0, panel.tuning?.performanceMode)
        panel.press(InputAction.DOWN, InputAction.CONFIRM)
        assertEquals(1, panel.tuning?.fanMode)
        panel.press(InputAction.CONFIRM)
        assertEquals(4, panel.tuning?.fanMode)
        assertEquals(listOf("performance 2", "performance 0", "fan 1", "fan 4"), controls.calls)
    }

    @Test
    fun chooseSetsATappedSettingAndFocusesItsRow() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.FAN)
        panel.choose(QuickItem.FAN, 5)
        assertEquals(QuickItem.FAN, panel.focused)
        assertEquals(5, panel.tuning?.fanMode)
        panel.choose(QuickItem.PERFORMANCE_MODE, 2)
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
        assertEquals(2, panel.tuning?.performanceMode)
        // not a tuning row, or a row that isn't on this page: nothing set
        panel.choose(QuickItem.VIBRATION, 3)
        panel.choose(QuickItem.VOLUME, 1)
        assertEquals(listOf("fan 5", "performance 2"), controls.calls)
        assertEquals(6, panel.tuning?.vibration)
    }

    @Test
    fun theRefreshRateRowExistsOnlyWhenTheDeviceReportsIt() {
        assertEquals(listOf(60, 120), REFRESH_RATES.map { it.value })
        controls.withDeviceRoot()
        val panel = state()
        assertFalse(QuickItem.REFRESH_RATE in panel.items)
        controls.tuningNow = DeviceTuning(performanceMode = 0, fanMode = 4, vibration = 6, refreshRate = 120)
        panel.refresh()
        assertEquals(
            listOf(QuickItem.BRIGHTNESS, QuickItem.AUTO_BRIGHTNESS, QuickItem.REFRESH_RATE, QuickItem.AUTO_ROTATE),
            panel.items.filter { sectionOf(it) == "DISPLAY" },
        )
        assertEquals(QuickTab.SETTINGS, QuickPanelState.tabOf(QuickItem.REFRESH_RATE))
        assertEquals("Refresh rate", rowLook(panel, QuickItem.REFRESH_RATE).label)
        assertEquals("120 Hz", rowLook(panel, QuickItem.REFRESH_RATE).value)
    }

    @Test
    fun leftRightAAndATapSetTheRefreshRate() {
        controls.withDeviceRoot(DeviceTuning(refreshRate = 60))
        val panel = state(QuickItem.REFRESH_RATE)
        assertEquals(QuickItem.REFRESH_RATE, panel.focused)
        assertEquals("60 Hz", rowLook(panel, QuickItem.REFRESH_RATE).value)
        // Left at the first does nothing
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertEquals(120, panel.tuning?.refreshRate)
        assertEquals("120 Hz", rowLook(panel, QuickItem.REFRESH_RATE).value)
        assertFalse(panel.railFocused)
        // Right at the last goes on to the icon column, setting nothing
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT, InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(60, panel.tuning?.refreshRate)
        panel.press(InputAction.CONFIRM)
        assertEquals(120, panel.tuning?.refreshRate)
        panel.choose(QuickItem.REFRESH_RATE, 60)
        assertEquals(60, panel.tuning?.refreshRate)
        assertEquals(listOf("refresh 120", "refresh 60", "refresh 120", "refresh 60"), controls.calls)
    }

    @Test
    fun rightOnAFullSliderEntersTheIconColumnAndLeftAtTheBottomDoesNothing() {
        controls.brightness = 100
        val panel = state(QuickItem.BRIGHTNESS)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        assertEquals(100, panel.brightness)
        assertEquals(emptyList<String>(), controls.calls)
        // Left goes back to the slider without changing it, then turns it down
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(QuickItem.BRIGHTNESS, panel.focused)
        assertEquals(100, panel.brightness)
        panel.press(InputAction.LEFT)
        assertEquals(95, panel.brightness)
        assertFalse(panel.railFocused)
        controls.brightness = QuickPanelState.BRIGHTNESS_MIN
        panel.refresh()
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(QuickPanelState.BRIGHTNESS_MIN, panel.brightness)
    }

    @Test
    fun theShouldersSwitchPagesFromTheIconColumn() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.SLEEP)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.PREV_TAB)
        assertEquals(QuickTab.NOTIFICATIONS, panel.tab)
        panel.press(InputAction.NEXT_TAB)
        assertEquals(QuickTab.POWER, panel.tab)
    }

    @Test
    fun theDevicesSwitchesGetARowOnlyWhenReported() {
        controls.withDeviceRoot()
        val bare = state()
        assertFalse(QuickItem.NIGHT_LIGHT in bare.items)
        bare.tapTab(QuickTab.PERFORMANCE)
        assertEquals(listOf(QuickItem.PERFORMANCE_MODE, QuickItem.FAN), bare.items)

        controls.withDeviceRoot(ALL_TUNING)
        val panel = state()
        // Mono audio right after Volume
        assertEquals(panel.items.indexOf(QuickItem.VOLUME) + 1, panel.items.indexOf(QuickItem.MONO_AUDIO))
        // Night Light right after Refresh rate
        val settings = panel.items
        assertEquals(settings.indexOf(QuickItem.REFRESH_RATE) + 1, settings.indexOf(QuickItem.NIGHT_LIGHT))
        // every device row on exactly one page
        val all = panel.tabs.flatMap { page ->
            panel.tapTab(page)
            panel.items
        }
        assertEquals(all.distinct(), all)
        val device = QuickItem.entries.dropWhile { it != QuickItem.BRIGHTNESS }.takeWhile { it != QuickItem.SCREEN_TIMEOUT }
        assertTrue(all.containsAll(device))
    }

    @Test
    fun aFlipsTheDevicesSwitches() {
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.NIGHT_LIGHT)
        assertEquals(false, rowLook(panel, QuickItem.NIGHT_LIGHT).switchOn)
        panel.press(InputAction.CONFIRM)
        assertEquals(true, panel.tuning?.nightLight)
        assertEquals(true, rowLook(panel, QuickItem.NIGHT_LIGHT).switchOn)
        panel.press(InputAction.CONFIRM)
        assertEquals(false, panel.tuning?.nightLight)

        panel.tap(QuickItem.BYPASS_CHARGING)
        assertFalse(panel.items.contains(QuickItem.BYPASS_CHARGING))
        panel.tapTab(QuickTab.BATTERY)
        panel.tap(QuickItem.BYPASS_CHARGING)
        assertEquals(true, panel.tuning?.bypassCharging)
        panel.tap(QuickItem.CHARGE_LIMIT)
        assertEquals(false, panel.tuning?.chargeLimit)
        assertEquals(
            listOf(
                "switch NIGHT_LIGHT true", "switch NIGHT_LIGHT false", "switch BYPASS_CHARGING true", "switch CHARGE_LIMIT false",
            ),
            controls.calls,
        )
    }

    @Test
    fun stickLightsOffHidesTheirColourAndBrightnessAndOnBringsThemBack() {
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.STICK_LIGHTS)
        assertEquals(QuickTab.SETTINGS, panel.tab)
        assertTrue(QuickItem.LIGHT_COLOR in panel.items)
        assertTrue(QuickItem.LIGHT_BRIGHTNESS in panel.items)
        panel.press(InputAction.CONFIRM)
        assertEquals(false, panel.tuning?.stickLights)
        assertFalse(QuickItem.LIGHT_COLOR in panel.items)
        assertFalse(QuickItem.LIGHT_BRIGHTNESS in panel.items)
        assertEquals(QuickItem.STICK_LIGHTS, panel.focused)
        // the colour's and slider's places are gone: Down goes straight on to the next section
        panel.press(InputAction.DOWN)
        assertEquals(QuickItem.SCREENSHOT, panel.focused)
        panel.press(InputAction.UP, InputAction.CONFIRM)
        assertEquals(true, panel.tuning?.stickLights)
        assertTrue(QuickItem.LIGHT_COLOR in panel.items)
        assertTrue(QuickItem.LIGHT_BRIGHTNESS in panel.items)
        assertEquals(listOf("switch STICK_LIGHTS false", "switch STICK_LIGHTS true"), controls.calls)
        // lights the device reports off open without the colour or the slider
        controls.withDeviceRoot(ALL_TUNING.copy(stickLights = false))
        assertFalse(QuickItem.LIGHT_COLOR in state(QuickItem.STICK_LIGHTS).items)
        assertFalse(QuickItem.LIGHT_BRIGHTNESS in state(QuickItem.STICK_LIGHTS).items)
        // lights not reported at all: no colour row either
        controls.withDeviceRoot(ALL_TUNING.copy(stickLights = null))
        assertFalse(QuickItem.LIGHT_COLOR in state(QuickItem.STICK_LIGHTS).items)
    }

    // Controller and lights

    @Test
    fun theControllerRowsExistOnlyWhenTheDeviceReportsThem() {
        controls.withDeviceRoot()
        val bare = state()
        for (item in listOf(QuickItem.CONTROLLER_LAYOUT, QuickItem.TRIGGERS, QuickItem.GAMEPAD_MOUSE, QuickItem.LIGHT_COLOR)) {
            assertFalse(item.name, item in bare.items)
        }
        controls.withDeviceRoot(DeviceTuning(triggerMode = 0))
        assertEquals(listOf(QuickItem.TRIGGERS), state(QuickItem.TRIGGERS).items.filter { sectionOf(it) == "CONTROLLER" })
    }

    @Test
    fun theButtonLayoutStepsBetweenXboxAndRetro() {
        assertEquals(listOf(1, 0), CONTROLLER_LAYOUTS.map { it.value })
        assertEquals(listOf("Xbox", "Retro"), CONTROLLER_LAYOUTS.map { it.label })
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.CONTROLLER_LAYOUT)
        assertEquals("Button layout", rowLook(panel, QuickItem.CONTROLLER_LAYOUT).label)
        assertEquals("Xbox", rowLook(panel, QuickItem.CONTROLLER_LAYOUT).value)
        // Left at the first does nothing
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertEquals(0, panel.tuning?.controllerLayout)
        assertEquals("Retro", rowLook(panel, QuickItem.CONTROLLER_LAYOUT).value)
        // Right at the last: the icon column
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT, InputAction.CONFIRM)
        assertEquals(1, panel.tuning?.controllerLayout)
        panel.press(InputAction.CONFIRM)
        assertEquals(0, panel.tuning?.controllerLayout)
        assertEquals(
            listOf("choice CONTROLLER_LAYOUT 0", "choice CONTROLLER_LAYOUT 1", "choice CONTROLLER_LAYOUT 0"),
            controls.calls,
        )
    }

    @Test
    fun theTriggersStepThroughAnalogDigitalAndBothAndACyclesThem() {
        assertEquals(listOf(0, 1, 2), TRIGGER_MODES.map { it.value })
        assertEquals(listOf("Analog", "Digital", "Both"), TRIGGER_MODES.map { it.label })
        controls.withDeviceRoot(ALL_TUNING.copy(triggerMode = 0))
        val panel = state(QuickItem.TRIGGERS)
        assertEquals("Triggers", rowLook(panel, QuickItem.TRIGGERS).label)
        assertEquals("Analog", rowLook(panel, QuickItem.TRIGGERS).value)
        panel.press(InputAction.RIGHT, InputAction.RIGHT)
        assertEquals("Both", rowLook(panel, QuickItem.TRIGGERS).value)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        // A goes round to the first after the last
        panel.press(InputAction.CONFIRM)
        assertEquals(0, panel.tuning?.triggerMode)
        assertEquals(listOf("choice TRIGGER_MODE 1", "choice TRIGGER_MODE 2", "choice TRIGGER_MODE 0"), controls.calls)
    }

    @Test
    fun aFlipsControllerAsMouse() {
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.GAMEPAD_MOUSE)
        val look = rowLook(panel, QuickItem.GAMEPAD_MOUSE)
        assertEquals("Controller as mouse", look.label)
        assertEquals(false, look.switchOn)
        panel.press(InputAction.CONFIRM)
        assertEquals(true, panel.tuning?.gamepadMouse)
        assertEquals(true, rowLook(panel, QuickItem.GAMEPAD_MOUSE).switchOn)
        // a switch: Right goes to the icon column, it doesn't flip
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        panel.tap(QuickItem.GAMEPAD_MOUSE)
        assertEquals(false, panel.tuning?.gamepadMouse)
        assertEquals(listOf("switch GAMEPAD_MOUSE true", "switch GAMEPAD_MOUSE false"), controls.calls)
    }

    @Test
    fun theLightColourStepsThroughItsSwatchesAndTakesATap() {
        assertEquals(listOf("Teal", "Cyan", "Red", "Green", "Blue", "Purple", "White"), LIGHT_COLORS.map { it.label })
        assertEquals((0..6).toList(), LIGHT_COLORS.map { it.value })
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.LIGHT_COLOR)
        assertEquals("Light colour", rowLook(panel, QuickItem.LIGHT_COLOR).label)
        assertEquals("Teal", rowLook(panel, QuickItem.LIGHT_COLOR).value)
        panel.press(InputAction.LEFT)
        assertEquals(0, panel.tuning?.lightColor)
        panel.press(InputAction.RIGHT)
        assertEquals("Cyan", rowLook(panel, QuickItem.LIGHT_COLOR).value)
        panel.choose(QuickItem.LIGHT_COLOR, 6)
        assertEquals("White", rowLook(panel, QuickItem.LIGHT_COLOR).value)
        assertEquals(QuickItem.LIGHT_COLOR, panel.focused)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT, InputAction.CONFIRM)
        assertEquals(0, panel.tuning?.lightColor)
        assertEquals(
            listOf("choice LIGHT_COLOR 1", "choice LIGHT_COLOR 6", "choice LIGHT_COLOR 0"),
            controls.calls,
        )
    }

    @Test
    fun aColourSetElsewhereIsCustomAndRightStartsFromTheFirst() {
        controls.withDeviceRoot(ALL_TUNING.copy(lightColor = null))
        val panel = state(QuickItem.LIGHT_COLOR)
        assertEquals("Custom", rowLook(panel, QuickItem.LIGHT_COLOR).value)
        panel.press(InputAction.LEFT)
        assertEquals(emptyList<String>(), controls.calls)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertEquals(0, panel.tuning?.lightColor)
        assertEquals(listOf("choice LIGHT_COLOR 0"), controls.calls)
    }

    @Test
    fun chooseSetsTheControllerSettingsToo() {
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.VIBRATION)
        panel.choose(QuickItem.CONTROLLER_LAYOUT, 0)
        assertEquals(QuickItem.CONTROLLER_LAYOUT, panel.focused)
        panel.choose(QuickItem.TRIGGERS, 1)
        assertEquals(QuickItem.TRIGGERS, panel.focused)
        assertEquals(0, panel.tuning?.controllerLayout)
        assertEquals(1, panel.tuning?.triggerMode)
        // a switch isn't a choice
        panel.choose(QuickItem.GAMEPAD_MOUSE, 1)
        assertEquals(listOf("choice CONTROLLER_LAYOUT 0", "choice TRIGGER_MODE 1"), controls.calls)
        // the colour row hidden with the lights off takes no tap
        controls.withDeviceRoot(ALL_TUNING.copy(stickLights = false))
        controls.calls.clear()
        state(QuickItem.STICK_LIGHTS).choose(QuickItem.LIGHT_COLOR, 3)
        assertEquals(emptyList<String>(), controls.calls)
    }

    @Test
    fun lightBrightnessStepsFromOneToTenAndRightAtFullEntersTheIconColumn() {
        controls.withDeviceRoot(ALL_TUNING.copy(lightBrightness = 9))
        val panel = state(QuickItem.LIGHT_BRIGHTNESS)
        assertEquals("90%", rowLook(panel, QuickItem.LIGHT_BRIGHTNESS).value)
        panel.press(InputAction.RIGHT)
        assertEquals(10, panel.tuning?.lightBrightness)
        assertFalse(panel.railFocused)
        panel.press(InputAction.RIGHT)
        assertTrue(panel.railFocused)
        assertEquals(10, panel.tuning?.lightBrightness)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        // never below one: off is Stick lights
        panel.setLevel(QuickItem.LIGHT_BRIGHTNESS, 0f)
        assertEquals(1, panel.tuning?.lightBrightness)
        panel.press(InputAction.LEFT)
        assertEquals(1, panel.tuning?.lightBrightness)
        assertFalse(panel.railFocused)
        panel.setLevel(QuickItem.LIGHT_BRIGHTNESS, 0.5f)
        assertEquals(5, panel.tuning?.lightBrightness)
        // A does nothing on a slider
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("light 10", "light 1", "light 5"), controls.calls)
        assertEquals(10, QuickPanelState.LIGHT_MAX)
    }

    @Test
    fun vibrationStepsByTenthsWithinItsRange() {
        controls.withDeviceRoot(DeviceTuning(vibration = 9))
        val panel = state(QuickItem.VIBRATION)
        assertEquals("90%", rowLook(panel, QuickItem.VIBRATION).value)
        panel.press(InputAction.RIGHT, InputAction.RIGHT)
        assertEquals(10, panel.tuning?.vibration)
        assertEquals("100%", rowLook(panel, QuickItem.VIBRATION).value)
        // the second Right, at full, went on to the icon column; Left comes back
        assertTrue(panel.railFocused)
        panel.press(InputAction.LEFT)
        assertFalse(panel.railFocused)
        assertEquals(10, panel.tuning?.vibration)
        panel.setLevel(QuickItem.VIBRATION, 0.04f)
        assertEquals(0, panel.tuning?.vibration)
        // Left at nothing stays on the slider
        panel.press(InputAction.LEFT)
        assertEquals(0, panel.tuning?.vibration)
        assertFalse(panel.railFocused)
        panel.setLevel(QuickItem.VIBRATION, 0.5f)
        assertEquals(5, panel.tuning?.vibration)
        // A does nothing on a slider
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("vibration 10", "vibration 0", "vibration 5"), controls.calls)
    }

    @Test
    fun timeLeftReadsInHoursAndMinutes() {
        assertEquals("3h 57m", timeLeft(237))
        assertEquals("1h 0m", timeLeft(60))
        assertEquals("59m", timeLeft(59))
        assertEquals("0m", timeLeft(0))
        assertEquals("48h 0m", timeLeft(48 * 60))
    }

    // Sounds

    @Test
    fun movesConfirmsAndBackPlayTheirSounds() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.VOLUME)
        panel.press(InputAction.DOWN)
        assertEquals(listOf(UiSound.MOVE), sounds)
        sounds.clear()
        // a move past the end is silent
        panel.press(InputAction.UP, InputAction.UP)
        assertEquals(listOf(UiSound.MOVE), sounds)
        sounds.clear()
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf(UiSound.CONFIRM), sounds)
        sounds.clear()
        panel.press(InputAction.NEXT_TAB, InputAction.NEXT_TAB)
        assertEquals(listOf(UiSound.MOVE, UiSound.MOVE), sounds)
        sounds.clear()
        panel.press(InputAction.RIGHT)
        assertEquals(listOf(UiSound.MOVE), sounds)
        sounds.clear()
        panel.press(InputAction.LEFT, InputAction.LEFT)
        // back to Normal; Left at the first is silent
        assertEquals(listOf(UiSound.MOVE), sounds)
        sounds.clear()
        panel.press(InputAction.RIGHT, InputAction.RIGHT, InputAction.RIGHT, InputAction.LEFT)
        // to High, into the icon column and back out
        assertEquals(List(4) { UiSound.MOVE }, sounds)
        sounds.clear()
        panel.choose(QuickItem.FAN, 1)
        assertEquals(listOf(UiSound.CONFIRM), sounds)
        sounds.clear()
        // B out to the icons, B again closes
        panel.press(InputAction.BACK)
        assertEquals(listOf(UiSound.BACK), sounds)
        assertEquals(emptyList<String>(), actions.calls)
        panel.press(InputAction.BACK)
        assertEquals(listOf(UiSound.BACK, UiSound.BACK), sounds)
        assertEquals(listOf("close"), actions.calls)
    }

    // New rows

    @Test
    fun theNewRootRowsShowWhenReportedAndAct() {
        controls.withDeviceRoot(ALL_TUNING)
        val panel = state(QuickItem.MONO_AUDIO)
        assertEquals(QuickItem.MONO_AUDIO, panel.focused)
        panel.press(InputAction.CONFIRM)
        assertEquals(true, panel.tuning?.monoAudio)
        assertTrue(QuickItem.KEEP_SCREEN_ON in panel.items)
        assertFalse(panel.items.any { it.name == "SCREEN_PWM" })
        panel.tap(QuickItem.KEEP_SCREEN_ON)
        assertEquals(true, panel.tuning?.keepScreenOn)
        panel.tapTab(QuickTab.BATTERY)
        panel.choose(QuickItem.CHARGING_SPEED, 1)
        assertEquals("Slow", rowLook(panel, QuickItem.CHARGING_SPEED).value)
        assertEquals(
            listOf(
                "switch MONO_AUDIO true",
                "switch KEEP_SCREEN_ON true",
                "choice CHARGING_SPEED 1",
            ),
            controls.calls,
        )
        // without them reported: no rows
        controls.withDeviceRoot()
        assertFalse(QuickItem.MONO_AUDIO in state().items)
        assertFalse(QuickItem.KEEP_SCREEN_ON in state(QuickItem.AUTO_ROTATE).items)
    }

    @Test
    fun screenshotClosesThePanelThenTakesOneAndOnlyWithRoot() {
        assertFalse(QuickItem.SCREENSHOT in state().items)
        controls.root = true
        state(QuickItem.SCREENSHOT).press(InputAction.CONFIRM)
        assertEquals(listOf("close"), actions.calls)
        assertEquals(listOf("screenshot"), controls.calls)
    }

    @Test
    fun theReadoutIsWantedOnlyOnPerformanceAndBatteryWithRoot() {
        assertFalse(state().showsVitals)
        controls.withDeviceRoot()
        controls.vitalsNow = DeviceVitals(cpuTempC = 41, gpuTempC = 38, drawMilliwatts = 4200, batteryTempTenths = 285)
        val panel = state()
        assertFalse(panel.showsVitals)
        assertEquals(41, panel.vitals?.cpuTempC)
        panel.tapTab(QuickTab.PERFORMANCE)
        assertTrue(panel.showsVitals)
        controls.vitalsNow = DeviceVitals(cpuTempC = 55)
        panel.refreshVitals()
        assertEquals(55, panel.vitals?.cpuTempC)
        panel.tapTab(QuickTab.BATTERY)
        assertTrue(panel.showsVitals)
        assertEquals(
            listOf("CPU" to "41°C", "GPU" to "38°C", "POWER" to "4.2 W"),
            vitalsStats(DeviceVitals(cpuTempC = 41, gpuTempC = 38, drawMilliwatts = 4200)),
        )
        // charging (negative draw) and a zone that didn't read are left out
        assertEquals(listOf("CPU" to "41°C"), vitalsStats(DeviceVitals(cpuTempC = 41, drawMilliwatts = -9000)))
        assertEquals(emptyList<Pair<String, String>>(), vitalsStats(null))
    }

    // Quick Access pages

    /** L1 / R1 away from a page and back lands on the row left there, not the page's first. */
    @Test
    fun eachPageKeepsItsFocusedRowWhenTheShouldersLeaveAndComeBack() {
        controls.withDeviceRoot()
        val panel = state(QuickItem.VOLUME)
        panel.press(InputAction.DOWN, InputAction.DOWN)
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        panel.press(InputAction.NEXT_TAB, InputAction.NEXT_TAB)
        assertEquals(QuickItem.PERFORMANCE_MODE, panel.focused)
        panel.press(InputAction.DOWN)
        assertEquals(QuickItem.FAN, panel.focused)
        // through Battery (no rows) to Power and back
        panel.press(InputAction.NEXT_TAB, InputAction.NEXT_TAB, InputAction.NEXT_TAB)
        assertEquals(QuickTab.POWER, panel.tab)
        panel.press(InputAction.DOWN)
        assertEquals(QuickItem.RETURN_TO_ANDROID, panel.focused)
        panel.press(InputAction.PREV_TAB, InputAction.PREV_TAB, InputAction.PREV_TAB)
        assertEquals(QuickTab.PERFORMANCE, panel.tab)
        assertEquals(QuickItem.FAN, panel.focused)
        panel.press(InputAction.PREV_TAB, InputAction.PREV_TAB)
        assertEquals(QuickItem.AUTO_BRIGHTNESS, panel.focused)
        // a tap on the icon too
        panel.tapTab(QuickTab.POWER)
        assertEquals(QuickItem.RETURN_TO_ANDROID, panel.focused)
    }

    /** Restart, Shut down and Restart Lumen act only on a second A in time; the first only asks for it. */
    /** "Press A again" goes when the second A would no longer do it, so the row never promises more than it does. */
    @Test
    fun anArmedPowerRowAsksAgainOnceItsTimeRunsOut() {
        lumen.restartable = true
        val panel = state(QuickItem.RESTART)
        panel.press(InputAction.CONFIRM)
        now += QuickPanelState.CONFIRM_MS
        panel.expireArm()
        assertEquals(QuickItem.RESTART, panel.armed)
        now += 1
        panel.expireArm()
        assertEquals(null, panel.armed)
        assertEquals("Restart", rowLook(panel, QuickItem.RESTART).label)
    }

    /** The external display unplugged while its page shows: the panel goes back to Settings, not to a page that's gone. */
    @Test
    fun aPageThatGoesWhileShownGivesWayToSettings() {
        lumen.display = ExternalDisplayInfo("TV", 1920, 1080, 60f)
        lumen.second = false
        val panel = state()
        panel.tapTab(QuickTab.EXTERNAL_DISPLAY)
        assertEquals(QuickTab.EXTERNAL_DISPLAY, panel.tab)
        lumen.display = null
        panel.refresh()
        assertEquals(QuickTab.SETTINGS, panel.tab)
        assertTrue(QuickTab.EXTERNAL_DISPLAY !in panel.tabs)
    }

    @Test
    fun aPowerRowNeedsASecondAWithinTheConfirmTime() {
        lumen.restartable = true
        val panel = state(QuickItem.RESTART)
        assertEquals(listOf(QuickItem.SLEEP, QuickItem.RESTART, QuickItem.SHUT_DOWN, QuickItem.RETURN_TO_ANDROID, QuickItem.RESTART_LUMEN), panel.items)
        assertEquals("Restart", rowLook(panel, QuickItem.RESTART).label)
        panel.press(InputAction.CONFIRM)
        assertEquals(emptyList<String>(), lumen.calls)
        assertEquals(QuickItem.RESTART, panel.armed)
        assertEquals("Press A again to restart", rowLook(panel, QuickItem.RESTART).label)
        now += QuickPanelState.CONFIRM_MS
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("restart"), lumen.calls)
        assertEquals(null, panel.armed)
        // too late: the second A only asks again
        lumen.calls.clear()
        panel.press(InputAction.CONFIRM)
        now += QuickPanelState.CONFIRM_MS + 1
        panel.press(InputAction.CONFIRM)
        assertEquals(emptyList<String>(), lumen.calls)
        assertEquals(QuickItem.RESTART, panel.armed)
        // a different row armed doesn't count for this one
        panel.tap(QuickItem.SHUT_DOWN)
        assertEquals(QuickItem.SHUT_DOWN, panel.armed)
        assertEquals(emptyList<String>(), lumen.calls)
        panel.tap(QuickItem.SHUT_DOWN)
        assertEquals(listOf("shutdown"), lumen.calls)
        // Restart Lumen closes the panel first
        panel.tap(QuickItem.RESTART_LUMEN)
        assertEquals(emptyList<String>(), actions.calls)
        assertEquals("Press A again to restart Lumen", rowLook(panel, QuickItem.RESTART_LUMEN).label)
        panel.tap(QuickItem.RESTART_LUMEN)
        assertEquals(listOf("close"), actions.calls)
        assertEquals(listOf("shutdown", "restart lumen"), lumen.calls)
    }

    /** A Power row asked about and then left (another row or page) must not act on the next A. */
    @Test
    fun movingTheFocusDisarmsAPowerRow() {
        lumen.restartable = true
        val panel = state(QuickItem.RESTART)
        panel.press(InputAction.CONFIRM)
        assertEquals(QuickItem.RESTART, panel.armed)
        panel.press(InputAction.DOWN)
        assertEquals(null, panel.armed)
        assertEquals("Restart", rowLook(panel, QuickItem.RESTART).label)
        panel.press(InputAction.UP, InputAction.CONFIRM)
        assertEquals(emptyList<String>(), lumen.calls)
        assertEquals(QuickItem.RESTART, panel.armed)
        panel.press(InputAction.PREV_TAB)
        assertEquals(null, panel.armed)
        panel.press(InputAction.NEXT_TAB, InputAction.CONFIRM)
        assertEquals(emptyList<String>(), lumen.calls)
        // and without root there is nothing to restart or shut down
        lumen.restartable = false
        val plain = state(QuickItem.RESTART)
        assertFalse(QuickItem.RESTART in plain.items)
        assertFalse(QuickItem.SHUT_DOWN in plain.items)
    }

    /** Appearance's rows set Lumen's own settings and show what Lumen reads back afterwards. */
    @Test
    fun appearanceRowsSetLumensSettingsAndShowWhatItReadsBack() {
        lumen.layout = HomeMode.SPOTLIGHT
        lumen.background = HomeBackground.GAME_ART
        lumen.themeList = listOf("selene" to "Selene", "deck" to "Deck")
        lumen.themeNow = "selene"
        lumen.size = UiSize.DEFAULT
        lumen.motion = false
        lumen.tilt = true
        val panel = state(QuickItem.HOME_LAYOUT)
        assertEquals(QuickTab.APPEARANCE, panel.tab)
        assertEquals(
            listOf(QuickItem.HOME_LAYOUT, QuickItem.HOME_BACKGROUND, QuickItem.THEME, QuickItem.UI_SIZE, QuickItem.REDUCED_MOTION, QuickItem.PARALLAX),
            panel.items,
        )
        assertEquals("Spotlight", rowLook(panel, QuickItem.HOME_LAYOUT).value)
        panel.press(InputAction.RIGHT)
        assertEquals(HomeMode.LIBRARY, panel.homeLayout)
        assertEquals("Library", rowLook(panel, QuickItem.HOME_LAYOUT).value)
        panel.press(InputAction.DOWN, InputAction.CONFIRM)
        assertEquals("Wallpaper", rowLook(panel, QuickItem.HOME_BACKGROUND).value)
        assertEquals("Selene", rowLook(panel, QuickItem.THEME).value)
        panel.press(InputAction.DOWN, InputAction.RIGHT)
        assertEquals("Deck", rowLook(panel, QuickItem.THEME).value)
        panel.choose(QuickItem.UI_SIZE, 2)
        assertEquals("Large", rowLook(panel, QuickItem.UI_SIZE).value)
        panel.tap(QuickItem.REDUCED_MOTION)
        assertEquals(true, rowLook(panel, QuickItem.REDUCED_MOTION).switchOn)
        panel.tap(QuickItem.PARALLAX)
        assertEquals(false, rowLook(panel, QuickItem.PARALLAX).switchOn)
        assertEquals(
            listOf("layout LIBRARY", "background BACKGROUND_ONLY", "theme deck", "size LARGE", "motion true", "parallax false"),
            lumen.calls,
        )
        // changed in Lumen while the panel is open: shown as read
        lumen.themeNow = "selene"
        panel.refreshLumen()
        assertEquals("Selene", rowLook(panel, QuickItem.THEME).value)
    }

    /** Airplane mode and battery saver go through root: the switch moves only once root has read the new value. */
    @Test
    fun airplaneModeAndBatterySaverShowTheNewValueOnlyOnceRootReadsItBack() {
        controls.withDeviceRoot()
        controls.airplaneNow = false
        controls.saverNow = false
        val panel = state(QuickItem.AIRPLANE_MODE)
        assertEquals(QuickItem.AIRPLANE_MODE, panel.focused)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("airplane on"), controls.calls)
        assertEquals(false, panel.airplane)
        assertEquals(false, rowLook(panel, QuickItem.AIRPLANE_MODE).switchOn)
        controls.finishPending()
        assertEquals(true, panel.airplane)
        assertEquals(true, rowLook(panel, QuickItem.AIRPLANE_MODE).switchOn)

        panel.tapTab(QuickTab.BATTERY)
        panel.tap(QuickItem.BATTERY_SAVER)
        assertEquals(false, rowLook(panel, QuickItem.BATTERY_SAVER).switchOn)
        controls.finishPending()
        assertEquals(true, rowLook(panel, QuickItem.BATTERY_SAVER).switchOn)
        assertEquals(listOf("airplane on", "saver on"), controls.calls)
    }

    /** A setting Lumen can't read (no root, no access, nothing to choose from) has no row at all. */
    @Test
    fun rowsWithNoValueAreLeftOut() {
        // no root: no airplane mode or battery saver; no timeout or haptics access
        val plain = state()
        for (item in listOf(QuickItem.AIRPLANE_MODE, QuickItem.SCREEN_TIMEOUT, QuickItem.HAPTICS)) assertFalse(item.name, item in plain.items)
        plain.tapTab(QuickTab.BATTERY)
        assertFalse(QuickItem.BATTERY_SAVER in plain.items)
        controls.timeoutNow = 60_000
        controls.hapticsNow = false
        plain.refresh()
        plain.tapTab(QuickTab.SETTINGS)
        assertTrue(QuickItem.SCREEN_TIMEOUT in plain.items)
        assertTrue(QuickItem.HAPTICS in plain.items)
        // a theme without the list, or the list without a theme: no Theme row
        lumen.layout = HomeMode.SPOTLIGHT
        lumen.themeNow = "selene"
        assertEquals(listOf(QuickItem.HOME_LAYOUT), state(QuickItem.HOME_LAYOUT).items)
        lumen.themeList = listOf("selene" to "Selene")
        lumen.themeNow = null
        assertEquals(listOf(QuickItem.HOME_LAYOUT), state(QuickItem.HOME_LAYOUT).items)
        // nothing of Appearance at all: no page
        lumen.layout = null
        assertFalse(QuickTab.APPEARANCE in state().tabs)
        // notifications: Allow without access, Clear all only with something to clear
        lumen.access = false
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB, QuickItem.NOTIFICATION_ACCESS), state(QuickItem.DO_NOT_DISTURB).items)
        lumen.access = true
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB), state(QuickItem.DO_NOT_DISTURB).items)
        lumen.notices = listOf(NoticeLine("Mail", "Hi", null))
        val notices = state(QuickItem.CLEAR_NOTIFICATIONS)
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB, QuickItem.CLEAR_NOTIFICATIONS), notices.items)
        notices.press(InputAction.CONFIRM)
        assertEquals(listOf("clear"), lumen.calls)
        assertEquals(listOf(QuickItem.DO_NOT_DISTURB), notices.items)
        assertEquals(QuickItem.DO_NOT_DISTURB, notices.focused)
    }

    /** External display is a page only while a display is connected. */
    @Test
    fun theExternalDisplayPageAppearsOnlyWithADisplayConnected() {
        lumen.second = false
        val none = state()
        assertFalse(QuickTab.EXTERNAL_DISPLAY in none.tabs)
        lumen.display = ExternalDisplayInfo("LG TV", 1920, 1080, 59.94f)
        none.refresh()
        assertEquals(listOf(QuickTab.SETTINGS, QuickTab.DISCORD, QuickTab.BATTERY, QuickTab.EXTERNAL_DISPLAY, QuickTab.NOTIFICATIONS, QuickTab.POWER), none.tabs)
        val panel = state(QuickItem.SECOND_SCREEN)
        assertEquals(QuickTab.EXTERNAL_DISPLAY, panel.tab)
        assertEquals(listOf(QuickItem.SECOND_SCREEN), panel.items)
        panel.press(InputAction.CONFIRM)
        assertEquals(listOf("second true"), lumen.calls)
        assertEquals(true, rowLook(panel, QuickItem.SECOND_SCREEN).switchOn)
        assertEquals("1920 × 1080 · 60 Hz", displayLine(lumen.display!!))
        // connected, but no second-screen setting: the page still shows the display, with no row
        lumen.second = null
        val bare = state()
        assertTrue(QuickTab.EXTERNAL_DISPLAY in bare.tabs)
        bare.tapTab(QuickTab.EXTERNAL_DISPLAY)
        assertTrue(bare.items.isEmpty())
    }

    /** Performance's figures: frame time from the frame rate, RAM in GB, and nothing for a figure that didn't read. */
    @Test
    fun perfStatsFormatsEachFigureAndLeavesOutWhatDidntRead() {
        assertEquals(
            listOf(
                "FPS" to "60", "FRAME" to "16.8 ms", "CPU" to "40%", "GPU" to "70%", "CPU TEMP" to "50°C", "GPU TEMP" to "45°C",
                "GPU CLOCK" to "900 MHz", "RAM" to "5.9 GB", "POWER" to "7.3 W",
            ),
            perfStats(
                PerfStats(fps = 59.6f, cpuPercent = 40, gpuPercent = 70, gpuMhz = 900, ramUsedMb = 6000, ramTotalMb = 12288),
                DeviceVitals(cpuTempC = 50, gpuTempC = 45, drawMilliwatts = 7300),
            ),
        )
        assertEquals(listOf("FPS" to "120", "FRAME" to "8.3 ms"), perfStats(PerfStats(fps = 120f), null))
        // no frames: no frame time
        assertEquals(listOf("FPS" to "0"), perfStats(PerfStats(fps = 0f), null))
        // RAM is what's in use; charging (negative draw) shows no power
        assertEquals(listOf("CPU" to "12%", "RAM" to "3.9 GB"), perfStats(PerfStats(cpuPercent = 12, ramUsedMb = 4000), DeviceVitals(drawMilliwatts = -5000)))
        assertEquals(emptyList<Pair<String, String>>(), perfStats(null, null))
    }

    /** A timeout set elsewhere (15 s, 3 min) shows and steps from the nearest of the panel's own. */
    @Test
    fun aScreenTimeoutSetElsewhereReadsAsTheNearestOffered() {
        assertEquals(30_000, nearestTimeout(15_000))
        assertEquals(30_000, nearestTimeout(0))
        assertEquals(60_000, nearestTimeout(60_000))
        assertEquals(120_000, nearestTimeout(180_000))
        assertEquals(1_800_000, nearestTimeout(3_600_000))
        controls.timeoutNow = 15_000
        val panel = state(QuickItem.SCREEN_TIMEOUT)
        assertEquals("30s", rowLook(panel, QuickItem.SCREEN_TIMEOUT).value)
        panel.press(InputAction.RIGHT)
        assertEquals(listOf("timeout 60000"), controls.calls)
        assertEquals("1m", rowLook(panel, QuickItem.SCREEN_TIMEOUT).value)
    }
}

class BrightnessCurveTest {
    @Test
    fun theDevicesStoredValueReadsAsTheSlidersPercent() {
        // screen_brightness=82 on the device [VERIFIED 2026-12-03]: about four fifths along Android's slider
        assertEquals(79, BrightnessCurve.percentOf(82))
        assertEquals(0, BrightnessCurve.percentOf(1))
        assertEquals(100, BrightnessCurve.percentOf(255))
        assertEquals(50, BrightnessCurve.percentOf(BrightnessCurve.settingOf(50)))
    }

    @Test
    fun everyPercentRoundTripsWithinOneAndStaysInRange() {
        for (percent in 0..100) {
            val setting = BrightnessCurve.settingOf(percent)
            assertTrue(setting in BrightnessCurve.SETTING_MIN..BrightnessCurve.SETTING_MAX)
            // at the bottom several percents share one stored step (1 to 255 is coarse there), so only from 20 % up
            if (percent >= 20) assertTrue("$percent -> $setting", kotlin.math.abs(BrightnessCurve.percentOf(setting) - percent) <= 1)
        }
        assertEquals(BrightnessCurve.SETTING_MAX, BrightnessCurve.settingOf(100))
    }

    @Test
    fun higherPercentsNeverStoreLessLight() {
        var last = 0
        for (percent in 0..100) {
            val setting = BrightnessCurve.settingOf(percent)
            assertTrue(setting >= last)
            last = setting
        }
    }

}

/** Every tuning setting the device reports. */
private val ALL_TUNING = DeviceTuning(
    performanceMode = 0,
    fanMode = 4,
    vibration = 6,
    refreshRate = 120,
    stickLights = true,
    lightBrightness = 5,
    bypassCharging = false,
    chargeLimit = true,
    nightLight = false,
    controllerLayout = 1,
    triggerMode = 2,
    gamepadMouse = false,
    lightColor = 0,
    keepScreenOn = false,
    monoAudio = false,
    screenPwm = 1,
    chargingSpeed = 0,
)
