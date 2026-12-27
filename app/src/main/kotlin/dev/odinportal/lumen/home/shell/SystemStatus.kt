package dev.odinportal.lumen.home.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Date

@Immutable
/**
 * [charging]: energy is going in (charging or full); [plugged]: a charger is connected, filling the battery or not;
 * [passthrough]: on the charger with the device's Charging separation on, so the charger runs the device and the battery rests.
 */
data class BatteryInfo(val levelPercent: Int, val charging: Boolean, val plugged: Boolean = charging, val passthrough: Boolean = false)

/** A connected Wi-Fi network and its signal level, or a null level while the signal is unavailable. */
data class WifiSignal(val level: Int?, val maxLevel: Int)

/** Wi-Fi connection and signal, observed while the home screen is started. */
@Composable
fun rememberWifiSignal(): State<WifiSignal?> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = remember { mutableStateOf<WifiSignal?>(null) }
    DisposableEffect(context, lifecycleOwner) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val wifi = context.getSystemService(WifiManager::class.java)
        val maxLevel = wifi.maxSignalLevel
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        var current: ConnectivityManager.NetworkCallback? = null
        var rssiReceiver: BroadcastReceiver? = null

        fun register() {
            if (current != null) return
            val networks = linkedMapOf<Network, Int?>()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (current !== this) return
                    networks[network] = null
                    state.value = WifiSignal(null, maxLevel)
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (current !== this || network !in networks) return
                    val rssi = (capabilities.transportInfo as? WifiInfo)?.rssi?.takeIf { it in -126..0 }
                        ?: capabilities.signalStrength.takeIf { it in -126..0 }
                    networks[network] = rssi?.let(wifi::calculateSignalLevel)
                    state.value = WifiSignal(networks.values.last(), maxLevel)
                }

                override fun onLost(network: Network) {
                    if (current !== this) return
                    networks.remove(network)
                    state.value = if (networks.isEmpty()) null else WifiSignal(networks.values.last(), maxLevel)
                }
            }
            current = callback
            manager.registerNetworkCallback(request, callback, Handler(Looper.getMainLooper()))
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (current !== callback || intent.action != WifiManager.RSSI_CHANGED_ACTION) return
                    val network = networks.keys.lastOrNull() ?: return
                    val rssi = intent.getIntExtra(WifiManager.EXTRA_NEW_RSSI, Int.MIN_VALUE)
                    if (rssi !in -126..0) return
                    val level = wifi.calculateSignalLevel(rssi)
                    networks[network] = level
                    state.value = WifiSignal(level, maxLevel)
                }
            }
            context.registerReceiver(receiver, IntentFilter(WifiManager.RSSI_CHANGED_ACTION), Context.RECEIVER_EXPORTED)
            rssiReceiver = receiver
        }

        fun unregister() {
            val callback = current ?: return
            current = null
            manager.unregisterNetworkCallback(callback)
            rssiReceiver?.let(context::unregisterReceiver)
            rssiReceiver = null
            state.value = null
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> register()
                Lifecycle.Event.ON_STOP -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
    return state
}

/**
 * Battery from the sticky ACTION_BATTERY_CHANGED broadcast, read on start and observed only while
 * the activity is started. No polling.
 */
@Composable
fun rememberBatteryInfo(): State<BatteryInfo?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<BatteryInfo?>(null) }
    val filter = remember { IntentFilter(Intent.ACTION_BATTERY_CHANGED) }
    fun update(intent: Intent?) {
        val parsed = parseBattery(intent, chargingSeparationOn(context))
        if (parsed != null && parsed != state.value) state.value = parsed
    }
    LifecycleReceiver(filter) { intent -> update(intent) }
    // the device's Charging separation switch (its quick settings tile) shows at once, not at the next battery broadcast
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = update(context.registerReceiver(null, filter))
        }
        resolver.registerContentObserver(Settings.System.getUriFor(CHARGING_SEPARATION_KEY), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return state
}

/** AYN's Charging separation (bypass / passthrough charging) setting; absent on other devices. */
internal const val CHARGING_SEPARATION_KEY = "is_charging_separation"

private fun chargingSeparationOn(context: Context): Boolean =
    try {
        Settings.System.getInt(context.contentResolver, CHARGING_SEPARATION_KEY, 0) == 1
    } catch (_: SecurityException) {
        false
    }

/**
 * Time text, refreshed by ACTION_TIME_TICK / TIME_SET / TIMEZONE_CHANGED while started; [use24Hour] as Lumen's setting has
 * it, null for Android's own 12 / 24-hour choice.
 */
@Composable
fun rememberClockText(use24Hour: Boolean? = null): State<String> {
    val context = LocalContext.current
    val format = rememberUpdatedState(use24Hour)
    val state = remember { mutableStateOf(formatTime(context, use24Hour)) }
    LaunchedEffect(use24Hour) { state.value = formatTime(context, use24Hour) }
    val filter = remember {
        IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
    }
    LifecycleReceiver(filter, onStart = { state.value = formatTime(context, format.value) }) {
        val text = formatTime(context, format.value)
        if (text != state.value) state.value = text
    }
    return state
}

private fun formatTime(context: Context, use24Hour: Boolean?): String = clockFormat(context, use24Hour).format(Date())

/** The clock's format: Android's own, or 24-hour ("13:45") / 12-hour ("1:45 PM") in the device's language. */
internal fun clockFormat(context: Context, use24Hour: Boolean?): java.text.DateFormat {
    if (use24Hour == null) return DateFormat.getTimeFormat(context)
    val locale = context.resources.configuration.locales[0]
    return java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, if (use24Hour) "Hm" else "hm"), locale)
}

private fun parseBattery(intent: Intent?, separationOn: Boolean): BatteryInfo? {
    if (intent == null) return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
    return BatteryInfo(
        levelPercent = level * 100 / scale,
        charging = isCharging(status),
        plugged = isOnCharger(status, plugged),
        passthrough = isPassthrough(status, plugged, separationOn),
    )
}

/** Energy is going in: charging, or full on the charger. */
internal fun isCharging(status: Int): Boolean =
    status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

/**
 * On the charger: charging or full, or simply plugged in. The device reports "discharging" while plugged in when its charge
 * limit holds the battery, or when the charger delivers nothing (user, 2026-12-05).
 */
internal fun isOnCharger(status: Int, plugged: Int): Boolean = isCharging(status) || plugged != 0

/** Passthrough: a charger is in, Charging separation is on, and the battery isn't being filled (the charger runs the device). */
internal fun isPassthrough(status: Int, plugged: Int, separationOn: Boolean): Boolean =
    separationOn && plugged != 0 && status != BatteryManager.BATTERY_STATUS_CHARGING

@Composable
private fun LifecycleReceiver(filter: IntentFilter, onStart: () -> Unit = {}, onReceive: (Intent?) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner, filter) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onReceive(intent)
        }
        var registered = false
        fun register() {
            if (registered) return
            onStart()
            val sticky = context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            registered = true
            onReceive(sticky)
        }
        fun unregister() {
            if (!registered) return
            context.unregisterReceiver(receiver)
            registered = false
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> register()
                Lifecycle.Event.ON_STOP -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
}
