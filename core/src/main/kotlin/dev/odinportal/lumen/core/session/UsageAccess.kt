package dev.odinportal.lumen.core.session

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings

/** Opt-in UsageStats evidence ("Usage access" special access, granted by the user in Settings). */
interface UsageAccess {
    fun isGranted(): Boolean

    /**
     * Foreground time of [packageName] in [fromMillis, toMillis] from its ACTIVITY_RESUMED/PAUSED pairs,
     * or null when usage access is missing or the package has no RESUMED event in the window.
     */
    fun foregroundMillis(packageName: String, fromMillis: Long, toMillis: Long): Long?

    /**
     * Whether an activity of [packageName] opened since [fromMillis] is still alive (stopped in the background, not
     * destroyed); null without usage access or when the package shows no activity since then.
     */
    fun isStillOpen(packageName: String, fromMillis: Long, toMillis: Long): Boolean? = null

    companion object {
        fun create(context: Context): UsageAccess = AndroidUsageAccess(context)

        fun settingsIntent(): Intent =
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

class AndroidUsageAccess(private val context: Context) : UsageAccess {
    @Suppress("DEPRECATION")
    override fun isGranted(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    override fun foregroundMillis(packageName: String, fromMillis: Long, toMillis: Long): Long? {
        if (!isGranted() || toMillis <= fromMillis) return null
        val usageStats = context.getSystemService(UsageStatsManager::class.java)
        val events = usageStats.queryEvents(fromMillis, toMillis) ?: return null
        val records = generateSequence {
            if (!events.hasNextEvent()) return@generateSequence null
            val event = UsageEvents.Event()
            events.getNextEvent(event)
            UsageEventRecord(event.timeStamp, event.eventType, event.packageName, event.className)
        }
        return ForegroundTime.sum(records, packageName, fromMillis, toMillis)
    }

    override fun isStillOpen(packageName: String, fromMillis: Long, toMillis: Long): Boolean? {
        if (!isGranted() || toMillis <= fromMillis) return null
        val usageStats = context.getSystemService(UsageStatsManager::class.java)
        val events = usageStats.queryEvents(fromMillis, toMillis) ?: return null
        val records = generateSequence {
            if (!events.hasNextEvent()) return@generateSequence null
            val event = UsageEvents.Event()
            events.getNextEvent(event)
            UsageEventRecord(event.timeStamp, event.eventType, event.packageName, event.className)
        }
        return OpenActivities.stillOpen(records, packageName)
    }
}

/**
 * What the usage events can say about whether an app is still open. Android records no ACTIVITY_DESTROYED event: the
 * system turns it into ACTIVITY_STOPPED when the activity was still visible and drops it otherwise
 * (`UsageStatsService.reportEvent`, Android 15). An activity stopped normally was paused first; one whose process died
 * while it was on screen (a crash, a force stop, a game ending its own process) goes from RESUMED straight to STOPPED
 * (`ActivityRecord.setState`: "The app may be died while visible (no PAUSED state)"). An app killed in the background
 * leaves no event at all, so the events can prove an app gone but never prove it open.
 */
object OpenActivities {
    /**
     * False when the last activity of [packageName] on screen died there (RESUMED then STOPPED with no PAUSED between) and
     * nothing of it came to the front since, or the device shut down since; true when it was seen otherwise; null when it
     * wasn't seen at all.
     */
    fun stillOpen(events: Sequence<UsageEventRecord>, packageName: String): Boolean? {
        val lastByActivity = HashMap<String, Int>()
        var seen = false
        var gone = false
        for (event in events) {
            if (event.type == UsageEvents.Event.DEVICE_SHUTDOWN) {
                if (seen) gone = true
                continue
            }
            if (event.packageName != packageName) continue
            val activity = event.className.orEmpty()
            when (event.type) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    seen = true
                    gone = false
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> seen = true
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    seen = true
                    if (lastByActivity[activity] == UsageEvents.Event.ACTIVITY_RESUMED) gone = true
                }
                else -> continue
            }
            lastByActivity[activity] = event.type
        }
        return when {
            !seen -> null
            gone -> false
            else -> true
        }
    }
}

data class UsageEventRecord(val timeMillis: Long, val type: Int, val packageName: String?, val className: String?)

object ForegroundTime {
    /**
     * Sums the time any activity of [packageName] was resumed, until PAUSED (or STOPPED when it died on screen, see
     * [OpenActivities]). Screen-off and lock-screen intervals are excluded. DEVICE_SHUTDOWN closes open intervals;
     * a DEVICE_STARTUP without a shutdown (power loss) closes them at the last event before it.
     */
    fun sum(events: Sequence<UsageEventRecord>, packageName: String, fromMillis: Long, toMillis: Long): Long? {
        val resumed = HashSet<String>()
        var openedAt: Long? = null
        var interactive = true
        var locked = false
        var lastEventAt = fromMillis
        var sawResume = false
        var total = 0L

        fun updateInterval(time: Long) {
            val count = resumed.isNotEmpty() && interactive && !locked
            val opened = openedAt
            if (!count && opened != null) {
                total += (time.coerceIn(fromMillis, toMillis) - opened).coerceAtLeast(0)
                openedAt = null
            } else if (count && opened == null) {
                openedAt = time.coerceIn(fromMillis, toMillis)
            }
        }

        for (event in events) {
            val time = event.timeMillis
            when {
                event.type == UsageEvents.Event.DEVICE_SHUTDOWN || event.type == UsageEvents.Event.DEVICE_STARTUP -> {
                    resumed.clear()
                    updateInterval(if (event.type == UsageEvents.Event.DEVICE_STARTUP) lastEventAt else time)
                }
                event.type == UsageEvents.Event.SCREEN_NON_INTERACTIVE -> interactive = false
                event.type == UsageEvents.Event.SCREEN_INTERACTIVE -> interactive = true
                event.type == UsageEvents.Event.KEYGUARD_SHOWN -> locked = true
                event.type == UsageEvents.Event.KEYGUARD_HIDDEN -> locked = false
                event.packageName != packageName -> Unit
                event.type == UsageEvents.Event.ACTIVITY_RESUMED -> {
                    sawResume = true
                    resumed += event.className.orEmpty()
                }
                // STOPPED with no PAUSED before it: the process died while the activity was on screen
                event.type == UsageEvents.Event.ACTIVITY_PAUSED || event.type == UsageEvents.Event.ACTIVITY_STOPPED -> {
                    resumed.remove(event.className.orEmpty())
                }
            }
            updateInterval(time)
            lastEventAt = maxOf(lastEventAt, time)
        }
        resumed.clear()
        updateInterval(toMillis)
        return if (sawResume) total else null
    }
}
