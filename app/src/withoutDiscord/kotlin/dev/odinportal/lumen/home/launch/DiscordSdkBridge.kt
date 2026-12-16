package dev.odinportal.lumen.home.launch

import android.app.Activity

internal object DiscordSdkBridge {
    const val available: Boolean = false

    fun setEngineActivity(activity: Activity) = Unit

    fun loadNative() = Unit
}
