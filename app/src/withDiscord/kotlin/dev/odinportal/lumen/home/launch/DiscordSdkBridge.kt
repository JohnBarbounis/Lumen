package dev.odinportal.lumen.home.launch

import android.app.Activity
import com.discord.socialsdk.DiscordSocialSdkInit

internal object DiscordSdkBridge {
    const val available: Boolean = true

    fun setEngineActivity(activity: Activity) {
        DiscordSocialSdkInit.setEngineActivity(activity)
    }

    fun loadNative() {
        System.loadLibrary("lumen_discord")
    }
}
