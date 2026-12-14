package dev.odinportal.lumen.home.launch

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioDeviceInfo
import android.os.VibratorManager
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBuild
import org.robolectric.annotation.Config
import dev.odinportal.lumen.privileged.DeviceSnapshot
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidQuickControlsTest {
    private val app = RuntimeEnvironment.getApplication()
    private var writable = false
    private val controls = AndroidQuickControls(app, canWrite = { writable })
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Test
    fun wifiIsOffOnOrCarryingTheConnection() {
        assertEquals(WifiStatus.OFF, wifiStatus(enabled = false, activeOnWifi = false))
        assertEquals(WifiStatus.ON, wifiStatus(enabled = true, activeOnWifi = false))
        assertEquals(WifiStatus.CONNECTED, wifiStatus(enabled = true, activeOnWifi = true))
    }

    @Test
    fun bluetoothNamesTheAudioDeviceWhenAndroidDoes() {
        val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Odin"
        assertEquals(BluetoothStatus(on = false), bluetoothStatus(false, listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Buds")))
        assertEquals(BluetoothStatus(on = true), bluetoothStatus(true, listOf(speaker)))
        assertEquals(BluetoothStatus(true, "Buds"), bluetoothStatus(true, listOf(speaker, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to " Buds ")))
        assertEquals(BluetoothStatus(true, "Audio device"), bluetoothStatus(true, listOf(AudioDeviceInfo.TYPE_BLE_HEADSET to "")))
        assertEquals("Buds", bluetoothStatus(true, listOf(AudioDeviceInfo.TYPE_BLE_HEADSET to "Buds")).audioDevice)
    }

    @Test
    fun autoRotateWritesOnlyWithTheGrantAndLocksWhereTheScreenIs() {
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        Settings.System.putInt(resolver, Settings.System.USER_ROTATION, 3)
        assertTrue(controls.isAutoRotate())
        controls.setAutoRotate(false)
        assertTrue(controls.isAutoRotate())

        writable = true
        controls.setAutoRotate(false)
        assertFalse(controls.isAutoRotate())
        // locked at the screen's rotation now, not a stale one
        val screen = app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).rotation
        assertEquals(screen, Settings.System.getInt(resolver, Settings.System.USER_ROTATION))
        controls.setAutoRotate(true)
        assertTrue(controls.isAutoRotate())
    }

    @Test
    fun autoBrightnessWritesTheModeOnlyWithTheGrant() {
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 82)
        writable = false
        assertTrue(controls.isAutoBrightness())
        // automatic: no slider
        assertNull(controls.brightnessPercent())
        controls.setAutoBrightness(false)
        assertTrue(controls.isAutoBrightness())

        writable = true
        controls.setAutoBrightness(false)
        assertFalse(controls.isAutoBrightness())
        assertEquals(79, controls.brightnessPercent())
        controls.setAutoBrightness(true)
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
    }

    @Test
    fun odin3PortalBrightnessUsesItsSystemSlidersLinearScale() {
        ShadowBuild.setManufacturer("ayn")
        ShadowBuild.setModel("Odin3 Portal")
        val portal = AndroidQuickControls(app, canWrite = { true })
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 94)
        assertEquals(37, portal.brightnessPercent())

        portal.setBrightnessPercent(40)
        assertEquals(103, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(40, portal.brightnessPercent())
        portal.setBrightnessPercent(0)
        assertEquals(1, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        portal.setBrightnessPercent(100)
        assertEquals(255, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
    }

    @Test
    fun otherModelsKeepTheStandardAndroidBrightnessCurve() {
        ShadowBuild.setManufacturer("ayn")
        ShadowBuild.setModel("Another model")
        val other = AndroidQuickControls(app, canWrite = { true })
        val resolver = app.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        other.setBrightnessPercent(40)
        assertEquals(15, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(41, other.brightnessPercent())
    }

    @Test
    fun doNotDisturbNeedsThePlayersAccessAndReadsTheSystemsState() {
        shadowOf(notifications).setNotificationPolicyAccessGranted(false)
        assertFalse(controls.canSetDoNotDisturb())
        controls.setDoNotDisturb(true)
        assertFalse(controls.isDoNotDisturb())

        // turned on elsewhere (the shade, a schedule): the row reads it
        shadowOf(notifications).setNotificationPolicyAccessGranted(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertTrue(controls.isDoNotDisturb())

        assertTrue(controls.canSetDoNotDisturb())
        controls.setDoNotDisturb(false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.currentInterruptionFilter)
        assertFalse(controls.isDoNotDisturb())
        controls.setDoNotDisturb(true)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.currentInterruptionFilter)
        assertTrue(controls.isDoNotDisturb())
    }

    @Test
    fun theDoNotDisturbAllowRowOpensAndroidsOwnPage() {
        assertTrue(controls.openDoNotDisturbAccess())
        assertEquals(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, nextActivity().action)
    }

    @Test
    fun connectionRowsOpenAndroidControlsWithoutRoot() {
        assertTrue(controls.openWifiSettings())
        assertEquals(Settings.Panel.ACTION_WIFI, nextActivity().action)
        assertTrue(controls.openBluetoothSettings())
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, nextActivity().action)
    }

    @Test
    fun withoutRootThereIsNoTuningAndTheRootSwitchesDoNothing() {
        assertFalse(controls.hasRoot())
        assertNull(controls.tuning())
        controls.setWifiOn(false)
        controls.setBluetoothOn(true)
        controls.setPerformanceMode(1)
        controls.setFanMode(4)
        controls.setVibration(5)
        assertNull(controls.tuning())
    }

    @Test
    fun aVibrationTheDeviceTookBuzzesOnceAndNothingBuzzesOtherwise() {
        var accepts = true
        val gateway = object : PrivilegedGateway {
            override val state = MutableStateFlow<PrivilegedState>(PrivilegedState.NotRunning)
            override fun start() = Unit
            override fun stop() = Unit
            override fun requestPermission() = Unit
            override suspend fun readSnapshot(): DeviceSnapshot? = null
            override suspend fun setVibration(tenths: Int): Boolean = accepts
        }
        val rooted = AndroidQuickControls(app, canWrite = { true }, root = QuickRoot(CoroutineScope(Dispatchers.Unconfined), gateway))
        val vibrator = shadowOf(app.getSystemService(VibratorManager::class.java).defaultVibrator)

        // nothing to feel at zero
        rooted.setVibration(0)
        assertFalse(vibrator.isVibrating)
        // a write the device refused gives no preview
        accepts = false
        rooted.setVibration(8)
        assertFalse(vibrator.isVibrating)

        accepts = true
        rooted.setVibration(6)
        assertTrue(vibrator.isVibrating)
        assertEquals(120L, vibrator.milliseconds)
    }

    @Test
    fun batteryMinutesFromTheChargeAndTheDrawInMicroamps() {
        // 3 000 mAh at 1 A: three hours
        assertEquals(180, batteryMinutes(3_000_000L, 1_000_000f))
        assertEquals(45, batteryMinutes(750_000L, 1_000_000f))
        // 4 000 mAh at 1.5 A
        assertEquals(160, batteryMinutes(4_000_000L, 1_500_000f))
    }

    @Test
    fun aDrawReportedInMilliampsIsScaledInsteadOfReadingAsDays() {
        assertEquals(180, batteryMinutes(3_000_000L, 1_000f))
        assertEquals(160, batteryMinutes(4_000_000L, 1_500f))
    }

    @Test
    fun batteryMinutesAreNullWhenUnknownOrNotBelievable() {
        assertNull(batteryMinutes(0L, 1_000_000f))
        assertNull(batteryMinutes(-5L, 1_000_000f))
        // BatteryManager's "not supported"
        assertNull(batteryMinutes(Long.MIN_VALUE, 1_000_000f))
        assertNull(batteryMinutes(3_000_000L, 0f))
        assertNull(batteryMinutes(3_000_000L, -1f))
        // still past two days once scaled
        assertNull(batteryMinutes(5_000_000L, 1f))
        // under a minute
        assertNull(batteryMinutes(1_000L, 1_000_000f))
    }

    private fun nextActivity(): Intent {
        val intent = shadowOf(app).nextStartedActivity
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        return intent
    }
}
