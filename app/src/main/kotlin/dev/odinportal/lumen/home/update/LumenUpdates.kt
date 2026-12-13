package dev.odinportal.lumen.home.update

import dev.odinportal.lumen.core.diagnostics.LumenLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** A Lumen release on GitHub: its version, its notes and the APK to install. */
data class LumenRelease(val version: String, val notes: String, val apkUrl: String?)

/** What asking for the latest release gave. */
sealed interface ReleaseLookup {
    data class Found(val release: LumenRelease) : ReleaseLookup

    /** The repository is there but has no release yet. */
    data object NothingPublished : ReleaseLookup

    /** The repository itself can't be seen (not public yet, renamed or removed). */
    data object SourceUnavailable : ReleaseLookup

    /** No connection: the host couldn't be resolved or reached. */
    data object Offline : ReleaseLookup

    /** GitHub's hourly limit for unsigned requests is used up. */
    data object RateLimited : ReleaseLookup

    data class Failed(val reason: String) : ReleaseLookup
}

/** Where releases come from: the public repository's latest release. */
fun interface ReleaseSource {
    suspend fun latest(): ReleaseLookup
}

/** What Settings > Check for updates found. */
sealed interface UpdateStatus {
    data class Available(val release: LumenRelease) : UpdateStatus
    data object UpToDate : UpdateStatus
    data object NothingPublished : UpdateStatus
    data object SourceUnavailable : UpdateStatus
    data object Offline : UpdateStatus
    data object RateLimited : UpdateStatus
    data class Failed(val reason: String) : UpdateStatus
}

/** The notice for a check that found no update to show: [error] ones play the alert sound. */
data class UpdateNotice(val title: String, val body: String, val error: Boolean)

/** The notice for [status], or null when there is an update (the Update screen opens instead). */
fun updateNotice(status: UpdateStatus, currentVersion: String): UpdateNotice? = when (status) {
    is UpdateStatus.Available -> null
    UpdateStatus.UpToDate -> UpdateNotice("Lumen $currentVersion", "Up to date", error = false)
    UpdateStatus.NothingPublished -> UpdateNotice("Lumen $currentVersion", "No updates yet", error = false)
    UpdateStatus.SourceUnavailable -> UpdateNotice("Update check", "Release source unavailable", error = true)
    UpdateStatus.Offline -> UpdateNotice("Update check", "No internet connection", error = true)
    UpdateStatus.RateLimited -> UpdateNotice("Update check", "Try again in an hour", error = true)
    is UpdateStatus.Failed -> UpdateNotice("Update check", "Couldn't check", error = true)
}

/** Downloads and installs an update's APK; Android asks the user to confirm and checks it's signed like this Lumen. */
interface UpdateInstaller {
    /** Downloads [url], reporting 0..1; returns the file. */
    suspend fun download(url: String, version: String, progress: (Float) -> Unit): File

    /** Hands the APK to Android's installer; false when Android refused at once. */
    fun install(apk: File): Boolean

    /** Android's answer after the hand-over when it didn't install the update (its reason), else null. */
    val refusal: StateFlow<String?>
}

/** Is [newest] a later version than [current]? Only the numbers count ("0.2.0" > "0.1.0-m1-dev"). */
fun isNewerVersion(newest: String, current: String): Boolean {
    fun numbers(v: String): List<Int> = v.trimStart('v').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = numbers(newest)
    val b = numbers(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

/** GitHub's latest-release answer: the tag as the version, the body as notes, the first .apk asset. */
fun parseRelease(json: String): LumenRelease? {
    val root = JSONObject(json)
    val tag = root.optString("tag_name").trimStart('v').takeIf { it.isNotEmpty() } ?: return null
    val assets = root.optJSONArray("assets")
    var apk: String? = null
    if (assets != null) {
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://github.com/")) {
                apk = url
                break
            }
        }
    }
    return LumenRelease(tag, root.optString("body"), apk)
}

/** Release notes as plain lines (Selene's UpdateScreen.Plain): links, bold and headings unwrapped, bullets as "•". */
fun plainNotes(markdown: String): String {
    if (markdown.isBlank()) return "Fixes and improvements."
    var s = markdown.replace("\r", "")
    s = s.replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
    s = s.replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
    s = s.replace(Regex("(?m)^#+\\s*"), "")
    s = s.replace(Regex("(?m)^\\s*[-*]\\s+"), "• ")
    s = s.replace(Regex("\\n{3,}"), "\n\n")
    return s.trim()
}

/**
 * Selene's UpdateCheck: once a day, a moment after start, is there a newer Lumen on GitHub? If so a notice says so (each
 * version once) and the menu gets an Update item; Settings > Check for updates looks at once.
 */
class UpdateCheck(
    private val scope: CoroutineScope,
    private val source: ReleaseSource,
    private val currentVersion: String,
    private val stateFile: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutableAvailable = MutableStateFlow<LumenRelease?>(null)
    val available: StateFlow<LumenRelease?> = mutableAvailable

    /**
     * The daily check, a few seconds after start; [onNew] for a version not told about before. Nothing is looked up when
     * [allowed] says no then (Settings > Notifications > Update notifications off).
     */
    fun later(allowed: suspend () -> Boolean = { true }, onNew: (LumenRelease) -> Unit) {
        scope.launch {
            delay(START_DELAY_MILLIS)
            if (!allowed()) return@launch
            val (checkedAt, told) = readState()
            if (clock() - checkedAt < DAY_MILLIS) return@launch
            val newest = (fetch() as? ReleaseLookup.Found)?.release
            val newer = newest?.takeIf { isNewerVersion(it.version, currentVersion) }
            writeState(clock(), newer?.version ?: told)
            if (newer == null) return@launch
            mutableAvailable.value = newer
            if (newer.version != told) onNew(newer)
        }
    }

    /** Looks now. */
    suspend fun checkNow(): UpdateStatus = when (val lookup = fetch()) {
        is ReleaseLookup.Found -> {
            val newest = lookup.release
            if (isNewerVersion(newest.version, currentVersion)) {
                mutableAvailable.value = newest
                UpdateStatus.Available(newest)
            } else {
                UpdateStatus.UpToDate
            }
        }
        ReleaseLookup.NothingPublished -> UpdateStatus.NothingPublished
        ReleaseLookup.SourceUnavailable -> UpdateStatus.SourceUnavailable
        ReleaseLookup.Offline -> UpdateStatus.Offline
        ReleaseLookup.RateLimited -> UpdateStatus.RateLimited
        is ReleaseLookup.Failed -> UpdateStatus.Failed(lookup.reason)
    }

    private suspend fun fetch(): ReleaseLookup = try {
        source.latest()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LumenLog.w("LumenUpdate", "Update check failed", e.message)
        ReleaseLookup.Failed("Something went wrong. Try again later.")
    }

    private suspend fun readState(): Pair<Long, String> = withContext(io) {
        val parts = runCatching { stateFile.readText().trim().split(' ') }.getOrDefault(emptyList())
        (parts.getOrNull(0)?.toLongOrNull() ?: 0L) to parts.getOrElse(1) { "" }
    }

    private suspend fun writeState(at: Long, told: String) = withContext(io) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            stateFile.writeText("$at $told")
        }
    }

    companion object {
        private const val START_DELAY_MILLIS = 3_000L
        private const val DAY_MILLIS = 20 * 60 * 60_000L
    }
}
