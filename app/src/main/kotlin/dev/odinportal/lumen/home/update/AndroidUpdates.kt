package dev.odinportal.lumen.home.update

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** One HTTP answer: its status code, GitHub's `X-RateLimit-Remaining` header, and the body (read only for 200). */
class HttpAnswer(val code: Int, val rateLimitRemaining: String? = null, val body: String? = null)

/**
 * The latest release of the public repository through GitHub's API (HTTPS, GitHub's own hosts only). GitHub answers 404
 * both when the repository has no release and when the repository can't be seen, so a 404 is told apart by asking for
 * the repository itself.
 */
class GitHubReleaseSource(
    private val userAgent: String,
    private val repo: String = PUBLIC_REPO,
    private val get: (String) -> HttpAnswer = { url -> httpGet(url, userAgent) },
) : ReleaseSource {
    override suspend fun latest(): ReleaseLookup = withContext(Dispatchers.IO) {
        try {
            val answer = get("$API/repos/$repo/releases/latest")
            when (answer.code) {
                200 -> answer.body?.let(::parseRelease)?.let { ReleaseLookup.Found(it) }
                    ?: ReleaseLookup.Failed("The latest release has no version number.")
                404 -> {
                    val repository = get("$API/repos/$repo")
                    when (repository.code) {
                        200 -> ReleaseLookup.NothingPublished
                        404 -> ReleaseLookup.SourceUnavailable
                        else -> httpFailure(repository)
                    }
                }
                else -> httpFailure(answer)
            }
        } catch (e: IOException) {
            LumenLog.w(TAG, "Update check failed: ${e.javaClass.simpleName}", e.message)
            connectionFailure(e)
        } catch (e: JSONException) {
            LumenLog.w(TAG, "Update check failed", e.message)
            ReleaseLookup.Failed("GitHub's answer couldn't be read.")
        }
    }

    companion object {
        private const val TAG = "LumenUpdate"
        private const val API = "https://api.github.com"
        const val PUBLIC_REPO = "JohnBarbounis/Lumen"

        /** A non-200, non-404 answer: the hourly limit (403 or 429 with no requests left), GitHub down, or another error. */
        fun httpFailure(answer: HttpAnswer): ReleaseLookup = when {
            answer.code == 429 || (answer.code == 403 && answer.rateLimitRemaining == "0") -> ReleaseLookup.RateLimited
            answer.code >= 500 -> ReleaseLookup.Failed("GitHub isn't answering right now. Try again later.")
            else -> ReleaseLookup.Failed("GitHub answered with error ${answer.code}.")
        }

        /** No route to GitHub at all is "offline"; a slow or broken connection is a failure. */
        fun connectionFailure(e: IOException): ReleaseLookup = when (e) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException -> ReleaseLookup.Offline
            is SocketTimeoutException -> ReleaseLookup.Failed("GitHub didn't answer in time. Try again later.")
            else -> ReleaseLookup.Failed("The connection to GitHub failed. Try again later.")
        }

        private fun httpGet(url: String, userAgent: String): HttpAnswer {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                val code = connection.responseCode
                val body = if (code == 200) connection.inputStream.use { readReleaseJson(it) } else null
                if (code != 200) LumenLog.w(TAG, "GitHub answered HTTP $code", url)
                return HttpAnswer(code, connection.getHeaderField("X-RateLimit-Remaining"), body)
            } finally {
                connection.disconnect()
            }
        }
    }
}

/**
 * Downloads the APK into the cache and hands it to [PackageInstaller]. Android shows its own confirmation and installs it
 * only if it is signed with the same key as this Lumen, so nothing else can be slipped in.
 */
class AndroidUpdateInstaller(private val context: Context, private val userAgent: String) : UpdateInstaller {
    private val mutableRefusal = MutableStateFlow<String?>(null)
    override val refusal: StateFlow<String?> = mutableRefusal

    override suspend fun download(url: String, version: String, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        require(url.startsWith("https://github.com/")) { "Updates come from GitHub only" }
        val folder = File(context.cacheDir, "update").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val target = File(folder, apkFileName(version))
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent)
            val code = connection.responseCode
            if (code != 200) throw IOException("The download answered HTTP $code")
            val host = connection.url.host
            if (connection.url.protocol != "https" || !(host == "github.com" || host.endsWith(".githubusercontent.com"))) {
                throw IOException("The download was sent somewhere other than GitHub ($host)")
            }
            val total = connection.contentLengthLong
            var read = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        if (total > 0) progress((read.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (total > 0 && read != total) throw IOException("The download stopped early ($read of $total bytes)")
            target
        } finally {
            connection.disconnect()
        }
    }

    override fun install(apk: File): Boolean = try {
        mutableRefusal.value = null
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("lumen.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) } }
            listenForStatus()
            val intent = Intent(ACTION_STATUS).setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
        true
    } catch (e: IOException) {
        LumenLog.w(TAG, "Update not handed over", e.message)
        false
    } catch (e: SecurityException) {
        LumenLog.w(TAG, "Update not handed over", e.message)
        false
    }

    private var listening = false

    /** Android answers with "needs the user": its confirmation screen is opened then. */
    private fun listenForStatus() {
        if (listening) return
        listening = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), dev.odinportal.lumen.home.display.MainDisplayLaunch.options())
                } else if (status != PackageInstaller.STATUS_SUCCESS) {
                    val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    LumenLog.w(TAG, "Update not installed", message)
                    mutableRefusal.value = when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> "The install was cancelled."
                        PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                            "It isn't signed like this Lumen, so Android kept the one you have."
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough space for it."
                        PackageInstaller.STATUS_FAILURE_INVALID -> "That download isn't Lumen, so Android kept the one you have."
                        else -> "Android didn't install it."
                    }
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(ACTION_STATUS), Context.RECEIVER_NOT_EXPORTED)
    }

    companion object {
        private const val TAG = "LumenUpdate"
        private const val ACTION_STATUS = "dev.odinportal.lumen.home.UPDATE_STATUS"
    }
}

/** GitHub's release JSON is a few KB: anything past this is refused rather than read into memory. */
internal const val MAX_RELEASE_JSON_BYTES = 1024 * 1024

internal fun readReleaseJson(input: java.io.InputStream): String {
    val bytes = input.readNBytes(MAX_RELEASE_JSON_BYTES + 1)
    if (bytes.size > MAX_RELEASE_JSON_BYTES) throw IOException("GitHub's answer is larger than $MAX_RELEASE_JSON_BYTES bytes")
    return String(bytes, Charsets.UTF_8)
}

/** The downloaded APK's name: the release tag kept to version characters, so it can never name a path. */
internal fun apkFileName(version: String): String =
    "Lumen-${version.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }.take(40).ifEmpty { "update" }}.apk"
