package dev.odinportal.lumen.home.launch

import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager
import dev.odinportal.lumen.privileged.DeviceChoice
import dev.odinportal.lumen.privileged.DeviceSwitch
import dev.odinportal.lumen.privileged.QuickRadio
import kotlin.math.abs
import android.provider.Settings

/**
 * The quick panel's controls on Android (ADR-0020): the media volume through [AudioManager] (no permission, no system
 * volume panel), the brightness and its automatic mode through `Settings.System` once the player has allowed "Modify
 * system settings", Do Not Disturb through [NotificationManager] once the player has allowed "Do Not Disturb access", the
 * Wi-Fi and Bluetooth status (install-time permissions only: no location, no nearby devices, so no network name), Android's
 * own pages for them, and the performance app's own screen. Nothing privileged, no ADB grant, no Shizuku.
 */
class AndroidQuickControls(
    private val context: Context,
    /** "Modify system settings" granted (tests stand in for Android's own check). */
    private val canWrite: () -> Boolean = { Settings.System.canWrite(context) },
    /** Root (the device's PServer), for Wi-Fi, Bluetooth and the device's tuning; null without it. */
    private val root: QuickRoot? = null,
) : QuickControls {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val resolver get() = context.contentResolver
    // This model's SystemUI slider uses a linear scale instead of Android's usual gamma curve.
    private val linearBrightness = Build.MANUFACTURER.equals("ayn", ignoreCase = true) &&
        Build.MODEL.equals("Odin3 Portal", ignoreCase = true)

    override fun brightnessPercent(): Int? {
        val mode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        // automatic brightness moves the value itself: a slider here would not hold
        if (mode != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) return null
        val setting = runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull() ?: return null
        return if (linearBrightness) BrightnessCurve.linearPercentOf(setting) else BrightnessCurve.percentOf(setting)
    }

    override fun canSetBrightness(): Boolean = canWrite()

    override fun screenTimeoutMs(): Int? =
        if (canWrite()) runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) }.getOrNull() else null

    override fun setScreenTimeoutMs(ms: Int) {
        if (canWrite()) runCatching { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms) }
    }

    override fun hapticFeedback(): Boolean? =
        if (canWrite()) runCatching { Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED) != 0 }.getOrNull() else null

    override fun setHapticFeedback(on: Boolean) {
        if (canWrite()) runCatching { Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, if (on) 1 else 0) }
    }

    override fun chargeMinutesLeft(): Int? {
        val battery = context.getSystemService(BatteryManager::class.java) ?: return null
        if (!battery.isCharging) return null
        return battery.computeChargeTimeRemaining().takeIf { it > 0 }?.let { (it / 60_000L).toInt() }
    }

    override fun batteryMilliwatts(): Int? {
        val battery = context.getSystemService(BatteryManager::class.java) ?: return null
        val microAmps = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != 0L && it != Long.MIN_VALUE } ?: return null
        val sticky = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val milliVolts = sticky.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).takeIf { it > 0 } ?: return null
        // the current's sign differs between devices: charging decides it
        val magnitude = (kotlin.math.abs(microAmps) * milliVolts / 1_000_000L).toInt()
        return if (battery.isCharging) magnitude else -magnitude
    }

    override fun setBrightnessPercent(percent: Int) {
        if (!canSetBrightness()) return
        val setting = if (linearBrightness) BrightnessCurve.linearSettingOf(percent) else BrightnessCurve.settingOf(percent)
        runCatching { Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, setting) }
    }

    override fun openBrightnessAccess(): Boolean {
        val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent, dev.odinportal.lumen.home.display.MainDisplayLaunch.options()) }.isSuccess
    }

    override fun hasAutoBrightness(): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) != null

    override fun isAutoBrightness(): Boolean =
        Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) ==
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    override fun setAutoBrightness(on: Boolean) {
        if (!canSetBrightness()) return
        val mode = if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        runCatching { Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode) }
    }

    override fun isAutoRotate(): Boolean = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    override fun setAutoRotate(on: Boolean) {
        if (!canSetBrightness()) return
        if (!on) {
            // locked where it is now: Android holds a locked screen at the user rotation, and the device's panel is
            // portrait by nature, so a stale 0 would turn apps that follow it on their side
            runCatching {
                val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)
                    ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                display?.rotation?.let { Settings.System.putInt(resolver, Settings.System.USER_ROTATION, it) }
            }
        }
        runCatching { Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0) }
    }

    override fun volumeSteps(): Int {
        val audio = audio ?: return 0
        if (audio.isVolumeFixed) return 0
        return audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    override fun volumeStep(): Int = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0

    override fun setVolumeStep(step: Int) {
        // flag 0: no system volume panel over the game and the panel
        audio?.setStreamVolume(AudioManager.STREAM_MUSIC, step.coerceIn(0, volumeSteps()), 0)
    }

    override fun isMuted(): Boolean = audio?.isStreamMute(AudioManager.STREAM_MUSIC) == true

    override fun setMuted(muted: Boolean) {
        audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
    }

    override fun canSetDoNotDisturb(): Boolean = notifications?.isNotificationPolicyAccessGranted == true

    override fun isDoNotDisturb(): Boolean {
        val filter = notifications?.currentInterruptionFilter ?: return false
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    /**
     * Priority only, or everything again. From Android 15, for an app targeting it, Android may keep this as Lumen's own
     * Do Not Disturb rule: turning it off then ends Lumen's, not one the player or a schedule turned on (the row then still
     * reads On, as it should).
     */
    override fun setDoNotDisturb(on: Boolean) {
        if (!canSetDoNotDisturb()) return
        val filter = if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        runCatching { notifications?.setInterruptionFilter(filter) }
    }

    override fun openDoNotDisturbAccess(): Boolean = start(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    override fun wifi(): WifiStatus? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) return null
        val wifi = context.getSystemService(WifiManager::class.java) ?: return null
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val onWifi = runCatching {
            connectivity?.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)
        return wifiStatus(runCatching { wifi.isWifiEnabled }.getOrDefault(false), onWifi)
    }

    override fun bluetooth(): BluetoothStatus? {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        // isEnabled needs no permission from Android 12; the audio device comes from the audio outputs, which need none either
        val on = runCatching { adapter.isEnabled }.getOrDefault(false)
        val outputs = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().map { it.type to it.productName?.toString() }
        return bluetoothStatus(on, outputs)
    }

    override fun openWifiSettings(): Boolean =
        startConnectionSettings(Intent(Settings.Panel.ACTION_WIFI)) || startConnectionSettings(Intent(Settings.ACTION_WIFI_SETTINGS))

    override fun openBluetoothSettings(): Boolean = startConnectionSettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    private fun startConnectionSettings(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), dev.odinportal.lumen.home.display.MainDisplayLaunch.options())
        true
    } catch (error: android.content.ActivityNotFoundException) {
        android.util.Log.w("QuickControls", "Android connection settings unavailable", error)
        false
    } catch (error: SecurityException) {
        android.util.Log.w("QuickControls", "Android connection settings denied", error)
        false
    }

    override fun hasRoot(): Boolean = root?.available == true

    override fun setWifiOn(on: Boolean) {
        root?.setRadio(QuickRadio.WIFI, on)
    }

    override fun setBluetoothOn(on: Boolean) {
        root?.setRadio(QuickRadio.BLUETOOTH, on)
    }

    override fun tuning(): DeviceTuning? = root?.tuning

    override fun setPerformanceMode(mode: Int) {
        root?.setPerformanceMode(mode)
    }

    override fun setRefreshRate(hz: Int) {
        root?.setRefreshRate(hz)
    }

    override fun setFanMode(mode: Int) {
        root?.setFanMode(mode)
    }

    override fun setVibration(tenths: Int) {
        root?.setVibration(tenths) { buzz(tenths) }
    }

    override fun setDeviceSwitch(switch: DeviceSwitch, on: Boolean) {
        root?.setDeviceSwitch(switch, on)
    }

    override fun setLightBrightness(tenths: Int) {
        root?.setLightBrightness(tenths)
    }

    override fun setDeviceChoice(choice: DeviceChoice, value: Int) {
        root?.setDeviceChoice(choice, value)
    }

    override fun vitals(): DeviceVitals? = root?.vitals

    override fun airplaneMode(): Boolean? = root?.airplane?.takeIf { root.available }
    override fun setAirplaneMode(on: Boolean, onDone: () -> Unit) {
        root?.setAirplaneMode(on, onDone)
    }

    override fun batterySaver(): Boolean? = root?.batterySaver?.takeIf { root.available }
    override fun setBatterySaver(on: Boolean, onDone: () -> Unit) {
        root?.setBatterySaver(on, onDone)
    }

    override fun wifiName(): String? = root?.wifiName
    override fun perf(): PerfStats? = root?.perf
    override fun readPerf(onRead: () -> Unit) {
        root?.readPerf(onRead)
    }

    override fun readVitals(onRead: () -> Unit) {
        root?.readVitals(onRead)
    }

    override fun takeScreenshot() {
        root?.takeScreenshot()
    }

    /**
     * A short buzz at the vibration strength just set. The device sets the strength as its motor's voltage, so this goes at
     * full amplitude and the motor makes it as strong as games' rumble will be.
     */
    private fun buzz(tenths: Int) {
        if (tenths <= 0) return
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        runCatching { vibrator.vibrate(VibrationEffect.createOneShot(BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    /** Reads root again ([onChanged] when it answers), allowing Lumen's brightness and Do Not Disturb if not yet allowed. */
    fun prepareRoot(onChanged: () -> Unit) {
        root?.prepare(needsGrant = !canSetBrightness() || !canSetDoNotDisturb(), onChanged = onChanged)
    }

    private var drawEstimate: Float? = null

    override fun batteryMinutesLeft(): Int? {
        val battery = context.getSystemService(BatteryManager::class.java) ?: return null
        if (battery.isCharging) return null
        val charge = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val current = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        // smoothed, so the time left doesn't jump with each frame's draw
        val draw = abs(current).toFloat().takeIf { it > 0f } ?: return null
        val smoothed = drawEstimate?.let { it + (draw - it) * DRAW_SMOOTHING } ?: draw
        drawEstimate = smoothed
        return batteryMinutes(charge, smoothed)
    }

    private fun start(intent: Intent): Boolean = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), dev.odinportal.lumen.home.display.MainDisplayLaunch.options()) }.isSuccess
}

/**
 * Minutes left from the charge (µAh) and the draw: µA as Android documents it, though some devices report mA, which
 * would read as days; a result past two days is taken as that and scaled. Null when either is unknown.
 */
internal fun batteryMinutes(chargeMicroAmpHours: Long, draw: Float): Int? {
    if (chargeMicroAmpHours <= 0L || chargeMicroAmpHours == Long.MIN_VALUE || draw <= 0f) return null
    var hours = chargeMicroAmpHours / draw
    if (hours > 48f) hours /= 1000f
    return (hours * 60f).toInt().takeIf { it in 1..(48 * 60) }
}

private const val DRAW_SMOOTHING = 0.3f

/** Wi-Fi as the panel shows it: off, on with nothing joined, or carrying the connection. */
internal fun wifiStatus(enabled: Boolean, activeOnWifi: Boolean): WifiStatus = when {
    activeOnWifi -> WifiStatus.CONNECTED
    enabled -> WifiStatus.ON
    else -> WifiStatus.OFF
}

/** The audio output types that are a Bluetooth device. */
internal val BLUETOOTH_AUDIO = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST,
    AudioDeviceInfo.TYPE_HEARING_AID,
)

/** Bluetooth from its switch and the audio outputs ([outputs]: type and product name): the first Bluetooth one is named. */
internal fun bluetoothStatus(on: Boolean, outputs: List<Pair<Int, String?>>): BluetoothStatus {
    if (!on) return BluetoothStatus(on = false)
    val device = outputs.firstOrNull { it.first in BLUETOOTH_AUDIO }
    return BluetoothStatus(on = true, audioDevice = device?.let { it.second?.trim()?.takeIf(String::isNotEmpty) ?: "Audio device" })
}

/** The vibration preview's length. */
private const val BUZZ_MS = 120L
