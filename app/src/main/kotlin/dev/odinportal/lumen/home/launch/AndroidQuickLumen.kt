package dev.odinportal.lumen.home.launch

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.Display
import dev.odinportal.lumen.core.settings.HomeBackground
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.settings.UiSize
import dev.odinportal.lumen.home.display.MainDisplayLaunch
import dev.odinportal.lumen.home.shell.ShellPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The quick panel's Lumen side on Android: Lumen's own settings (written as Settings writes them, so Lumen behind the
 * game and its Settings follow), the connected display, notifications through Lumen's notification listener, and the
 * Power page's actions. Main thread.
 */
internal class AndroidQuickLumen(
    private val context: Context,
    /** The running game's performance profile; null where there are none. */
    private val profiles: GameProfiles? = null,
    private val scope: CoroutineScope,
    private val shell: ShellPreferences,
    private val ui: StateFlow<UiSettings>,
    private val writeUi: suspend ((UiSettings) -> UiSettings) -> Unit,
    /** The root side's restart and shut down; null without root. */
    private val power: RootPower? = null,
) : QuickLumen {
    /** Restart and shut down through root. */
    interface RootPower {
        fun available(): Boolean
        fun restart()
        fun shutdown()
    }

    /** A write is seen at once by the next read, before the settings store has caught up. */
    private var pending: UiSettings? = null
    private val settings: UiSettings get() = pending?.takeIf { ui.value != it } ?: ui.value.also { pending = null }

    private fun update(transform: (UiSettings) -> UiSettings) {
        pending = transform(settings)
        scope.launch { writeUi(transform) }
    }

    override fun homeBackground(): HomeBackground = settings.homeBackground
    override fun setHomeBackground(background: HomeBackground) = update { it.copy(homeBackground = background) }
    override fun uiSize(): UiSize = settings.uiSize
    override fun setUiSize(size: UiSize) = update { it.copy(uiSize = size) }
    override fun reducedMotion(): Boolean = settings.reducedMotion
    override fun setReducedMotion(on: Boolean) = update { it.copy(reducedMotion = on) }
    override fun discordRichPresence(): Boolean = ui.value.discordRichPresence
    override fun setDiscordRichPresence(on: Boolean) {
        scope.launch { writeUi { it.copy(discordRichPresence = on) } }
    }

    override fun externalDisplay(): ExternalDisplayInfo? {
        val manager = context.getSystemService(DisplayManager::class.java) ?: return null
        val display = manager.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && it.flags and Display.FLAG_PRIVATE == 0 }
            ?: return null
        val mode = display.mode
        return ExternalDisplayInfo(display.name, mode.physicalWidth, mode.physicalHeight, mode.refreshRate)
    }

    override fun secondScreen(): Boolean = settings.secondScreen
    override fun setSecondScreen(on: Boolean) = update { it.copy(secondScreen = on) }

    private val listener = ComponentName(context, ProviderDownloadListener::class.java)

    override fun notificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == listener }
    }

    override fun notifications(): List<NoticeLine> {
        val service = ProviderDownloadListener.connected ?: return emptyList()
        val all = runCatching { service.activeNotifications.orEmpty() }.getOrDefault(emptyArray())
        // ongoing ones too (a download, a game's or an app's running notice), as Android's own shade lists them: clearable
        // only, two showed when the device had five (user, 2026-12-10). Group summaries repeat their group; Clear all still
        // clears only what can be cleared.
        return all
            .filter { noticeShown(it.packageName, context.packageName, it.notification.flags, it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)) }
            .sortedByDescending { it.postTime }
            .map { sbn ->
                val extras = sbn.notification.extras
                NoticeLine(
                    app = appName(sbn.packageName),
                    title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString(),
                    text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() },
                )
            }
    }

    override fun clearNotifications() {
        runCatching { ProviderDownloadListener.connected?.cancelAllNotifications() }
    }

    override fun openNotificationAccess(): Boolean = start(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString()),
    ) || start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    override fun canRestart(): Boolean = power?.available() == true
    override fun restart() {
        power?.restart()
    }

    override fun shutdown() {
        power?.shutdown()
    }

    /** The device's own home screen: the system's launcher, never Lumen. */
    override fun returnToAndroid(): Boolean {
        val pm = context.packageManager
        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.packageName != "com.android.settings" }
        val pick = homes.firstOrNull { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 } ?: homes.firstOrNull()
            ?: return false
        return start(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClassName(pick.activityInfo.packageName, pick.activityInfo.name))
    }

    /**
     * Lumen's process ends and Android starts it again for its accessibility service (the game keeps running; its
     * session's play time so far is kept, as after any restart).
     */
    override fun restartLumen() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, RESTART_AFTER_MS)
    }

    override fun gameProfile(): Boolean? = profiles?.takeIf { it.gameId != null }?.active()
    override fun setGameProfile(on: Boolean, current: TuningProfile) {
        profiles?.setActive(on, current)
    }

    override fun tuningChanged(current: TuningProfile) {
        profiles?.tuningChanged(current)
    }

    override fun perfOverlay(): Int = settings.perfOverlay
    override fun setPerfOverlay(level: Int) = update { it.copy(perfOverlay = level.coerceIn(0, 4)) }

    override fun hasPulse(): Boolean = context.packageManager.getLaunchIntentForPackage(PULSE) != null
    override fun openPulse(): Boolean = context.packageManager.getLaunchIntentForPackage(PULSE)?.let(::start) == true

    private fun appName(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun start(intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), MainDisplayLaunch.options())
    }.isSuccess

    private companion object {
        const val PULSE = "com.kei.pulse"

        /** Long enough for the panel to close first. */
        const val RESTART_AFTER_MS = 300L
    }
}

/** Whether a notification is listed in Quick settings: any with a title, ongoing too, but not a group's summary nor Lumen's own. */
internal fun noticeShown(packageName: String, lumenPackage: String, flags: Int, title: CharSequence?): Boolean =
    !title.isNullOrBlank() && packageName != lumenPackage && (flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0
