package dev.odinportal.lumen.home.report

import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.metadata.CredentialState
import dev.odinportal.lumen.core.retro.RaAccountState
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.steam.SteamAccountState
import dev.odinportal.lumen.privileged.PrivilegedState

/** Where Settings > Report a problem sends people, shown and opened without the scheme's noise. */
const val ISSUES_URL = "https://github.com/mattxslv/Lumen/issues"
const val ISSUES_LABEL = "github.com/mattxslv/Lumen/issues"

/** The build and the device, as Android reports them (no serials, no user names). */
data class ReportEnvironment(
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val packageName: String,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdk: Int,
    val buildDisplay: String,
    val fingerprint: String,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val densityDpi: Int,
)

/** What the report reads from Android: the build, the device, and Lumen's own recent log and last crash. */
interface ProblemReportSource {
    fun environment(): ReportEnvironment

    /** Lumen's recent warnings and errors, oldest first. */
    fun recentLog(): List<String>

    /** The redacted summary of the last crash, if one was recorded. */
    fun lastCrash(): String?
}

object NoProblemReportSource : ProblemReportSource {
    override fun environment() = ReportEnvironment("?", 0, "?", "?", "?", "?", "?", 0, "?", "?", 0, 0, 0)
    override fun recentLog(): List<String> = emptyList()
    override fun lastCrash(): String? = null
}

/** Everything the report says about the app's state, gathered by the shell. Only counts, yes/no and setting keys get out. */
data class ProblemReportState(
    val settings: UiSettings,
    /** Settings' Changed keys ([dev.odinportal.lumen.home.screens.changedSettings]). */
    val changedSettings: Set<String>,
    val games: List<GameEntry>,
    val hiddenGames: Int,
    val steam: SteamAccountState,
    val retro: RaAccountState,
    val steamGridDbKey: CredentialState?,
    val steamWebApiKey: CredentialState? = null,
    val customArtServer: Boolean,
    val downloadAlerts: Boolean,
    val shizuku: PrivilegedState,
    val loadingScreenService: Boolean,
    val usageAccess: Boolean,
    val lumenIsHome: Boolean,
    /** Values that must never appear (account and profile names, ids, titles): scrubbed from the log lines too. */
    val privateValues: Collection<String> = emptyList(),
)

object ProblemReport {
    const val MAX_CHARS = 3_800
    const val LOG_LINES = 50
    private const val CRASH_LINES = 8
    private const val MIN_PRIVATE_LENGTH = 3

    fun build(env: ReportEnvironment, state: ProblemReportState, log: List<String>, lastCrash: String?): String {
        val head = buildString {
            appendLine("Lumen problem report")
            appendLine("Lumen: ${env.versionName} (${env.versionCode}), ${env.buildType}, ${env.packageName}")
            appendLine("Device: ${env.manufacturer} ${env.model}")
            appendLine("Android: ${env.androidRelease} (SDK ${env.sdk}), ${env.buildDisplay}")
            appendLine("Fingerprint: ${env.fingerprint}")
            appendLine("Screen: ${env.screenWidthPx}x${env.screenHeightPx}, ${env.densityDpi} dpi")
            appendLine("Changed settings: ${state.changedSettings.sorted().joinToString(", ").ifEmpty { "none" }}")
            appendLine("Games: ${gameCounts(state.games)}; hidden ${state.hiddenGames}")
            appendLine(
                "Connected: Steam ${yesNo(state.steam is SteamAccountState.SignedIn)}, " +
                    "RetroAchievements ${yesNo(state.retro is RaAccountState.SignedIn)}, " +
                    "Steam Web API key ${yesNo(state.steamWebApiKey == CredentialState.PRESENT)}, " +
                    "SteamGridDB key ${yesNo(state.steamGridDbKey == CredentialState.PRESENT)}, " +
                    "own art server ${yesNo(state.customArtServer)}, " +
                    "GameNative alerts ${yesNo(state.downloadAlerts)}",
            )
            appendLine(
                "Access: Shizuku ${shizukuState(state.shizuku)}, " +
                    "loading screen service ${yesNo(state.loadingScreenService)}, " +
                    "usage access ${yesNo(state.usageAccess)}, " +
                    "Lumen is home ${yesNo(state.lumenIsHome)}",
            )
        }
        val scrub = Scrubber(state.privateValues + state.games.map { it.title } + accountValues(state))
        val crash = lastCrash?.lineSequence()?.filter { it.isNotBlank() }?.take(CRASH_LINES)?.map { scrub.clean(crashTime(it)) }?.toList().orEmpty()
        val crashBlock = if (crash.isEmpty()) "" else "\nLast crash:\n" + crash.joinToString("\n") + "\n"
        val budget = MAX_CHARS - head.length - crashBlock.length - LOG_HEADER.length
        val logLines = log.takeLast(LOG_LINES).map(scrub::clean).toMutableList()
        // the newest lines matter most: drop the oldest until it fits
        while (logLines.isNotEmpty() && logLines.sumOf { it.length + 1 } > budget) logLines.removeAt(0)
        val logBlock = LOG_HEADER + (if (logLines.isEmpty()) "none\n" else logLines.joinToString("\n", postfix = "\n"))
        return (head + crashBlock + logBlock).take(MAX_CHARS)
    }

    private const val LOG_HEADER = "\nRecent log:\n"

    /** The crash summary's `time=<millis>` as a UTC time (long digit runs are scrubbed as ids). */
    private fun crashTime(line: String): String {
        val match = CRASH_TIME.find(line) ?: return line
        val instant = java.time.Instant.ofEpochMilli(match.groupValues[1].toLong()).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        return line.replaceRange(match.range, "time=$instant")
    }

    private val CRASH_TIME = Regex("""^time=(\d{1,15})\b""")

    private fun yesNo(on: Boolean) = if (on) "yes" else "no"

    private fun gameCounts(games: List<GameEntry>): String {
        val counts = games.groupingBy { it.source }.eachCount()
        return GameSource.entries.joinToString(", ") { "${sourceName(it)} ${counts[it] ?: 0}" }
    }

    private fun sourceName(source: GameSource) = when (source) {
        GameSource.ANDROID_NATIVE -> "Android"
        GameSource.GAMENATIVE -> "GameNative"
        GameSource.MOONLIGHT -> "Moonlight"
        GameSource.DROIDDECK -> "DroidDeck"
        GameSource.EMULATION -> "ROMs"
    }

    private fun shizukuState(state: PrivilegedState) = when (state) {
        is PrivilegedState.Connected -> "connected"
        PrivilegedState.Connecting -> "connecting"
        PrivilegedState.NotInstalled -> "not installed"
        PrivilegedState.NotRunning -> "not running"
        PrivilegedState.PermissionRequired -> "needs permission"
        is PrivilegedState.Failed -> "failed"
    }

    private fun accountValues(state: ProblemReportState): List<String> = buildList {
        (state.steam as? SteamAccountState.SignedIn)?.let { add(it.steamId); it.accountName?.let(::add) }
        (state.retro as? RaAccountState.SignedIn)?.let { add(it.username) }
        (state.retro as? RaAccountState.SignedOut)?.username?.let(::add)
    }

    /** Takes out known private values, then anything shaped like an email, URL, path, IP address, long id or token. */
    private class Scrubber(values: Collection<String>) {
        private val known = values.map(String::trim).filter { it.length >= MIN_PRIVATE_LENGTH }.distinct().sortedByDescending { it.length }

        fun clean(line: String): String {
            var out = line
            known.forEach { out = out.replace(it, "[redacted]", ignoreCase = true) }
            PATTERNS.forEach { out = it.replace(out, "[redacted]") }
            return out
        }
    }

    private val PATTERNS = listOf(
        Regex("""(?i)\bpin\W{0,3}\d+"""),
        // a labelled secret or network name, whatever its value looks like: "key=…", "token: …", "Bearer …", "SSID …"
        Regex("""(?i)\b(api[_ -]?key|key|token|access_token|refresh_token|webapi_token|steamLoginSecure|steamRefresh_steam|cookie|nonce|sessionid|secret|password|passwd|bearer|authorization|ssid|bssid)\b\s*[:=]?\s*\S+"""),
        // a JWT (Steam's tokens), even unlabelled
        Regex("""\beyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]*\.[A-Za-z0-9_-]*"""),
        Regex("""(?i)\b[0-9a-f]{2}(:[0-9a-f]{2}){5}\b"""),
        Regex("""(?i)(?<![\w:])(?=[0-9a-f:]*::|(?:[0-9a-f]{1,4}:){7})[0-9a-f]{0,4}(:[0-9a-f]{0,4}){2,7}(%\w+)?"""),
        Regex("""(?i)\bprimary(:|%3A)\S*"""),
        Regex("""(?i)\b[A-Z]:\\Users\\\S*"""),
        Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+"""),
        Regex("""\b[a-zA-Z][a-zA-Z0-9+.-]*://\S+"""),
        Regex("""(?<![\w.])/(storage|sdcard|data|mnt|home|Users)/\S*"""),
        Regex("""\b\d{1,3}(\.\d{1,3}){3}\b"""),
        Regex("""\b\d{7,}\b"""),
        // a bare 32-hex key (Steam Web API, SteamGridDB), even one with no digit or no letter
        Regex("""(?i)\b[0-9a-f]{32}\b"""),
        Regex("""\b(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{20,}\b"""),
    )
}
