package dev.odinportal.lumen.home.media

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Plays a game's song; [Listener.onUnplayable] says a video can't play here so the next one can be tried. */
interface SongPlayer {
    interface Listener {
        fun onUnplayable(videoId: String)

        /** [videoId] is playing (heard): the background music gives way to it. */
        fun onPlaying(videoId: String) = Unit
    }

    var listener: Listener?

    /** Starts [videoId] from the beginning, fading in to [volume] (0-100); it loops until stopped. */
    fun play(videoId: String, volume: Int)

    fun setVolume(volume: Int)

    /** Fades out, then stops. */
    fun stop()

    fun release()

    /** Where the player lives in the view tree (it needs a window to play); it draws nothing visible. */
    @Composable
    fun Host()
}

/**
 * A game's song through YouTube's official IFrame Player API in a hidden [WebView]: nothing is
 * downloaded or extracted. The page holds a 200 × 200 CSS px player (YouTube's least) clipped into a 1-pixel view.
 * [GameMusic] releases it (the WebView leaves its parent and is destroyed) whenever Lumen is hidden or memory is trimmed,
 * and makes a new one for the next song.
 */
class YouTubeSongPlayer(context: Context) : SongPlayer {
    override var listener: SongPlayer.Listener? = null

    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var playing: String? = null
    private var released = false

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    internal val webView: WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.domStorageEnabled = true
        // the page is an inline embed: it never needs the device's files or other apps' content
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setOnTouchListener { _, _ -> true }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
        }
        addJavascriptInterface(Bridge(), BRIDGE)
    }

    override fun play(videoId: String, volume: Int) {
        check(!released) { "play() after release()" }
        require(VIDEO_ID.matches(videoId)) { "Not a YouTube video id: $videoId" }
        generation++
        playing = videoId
        webView.resumeTimers()
        webView.onResume()
        webView.loadDataWithBaseURL(
            BASE_URL,
            songHtml(videoId, volume.coerceIn(0, 100), generation),
            "text/html",
            "utf-8",
            null,
        )
    }

    override fun setVolume(volume: Int) {
        if (released || playing == null) return
        webView.evaluateJavascript("typeof lumenFade === 'function' && lumenFade(${volume.coerceIn(0, 100)}, $VOLUME_FADE_MS)", null)
    }

    override fun stop() {
        if (released || playing == null) return
        playing = null
        val stopping = ++generation
        webView.evaluateJavascript("typeof lumenFade === 'function' && lumenFade(0, $STOP_FADE_MS)", null)
        main.postDelayed({
            if (generation != stopping || released) return@postDelayed
            webView.loadUrl("about:blank")
            webView.onPause()
        }, STOP_FADE_MS + 60L)
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        playing = null
        main.removeCallbacksAndMessages(null)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.loadUrl("about:blank")
        webView.onPause()
        webView.removeJavascriptInterface(BRIDGE)
        webView.destroy()
    }

    @Composable
    override fun Host() {
        AndroidView(
            factory = { webView.also { (it.parent as? ViewGroup)?.removeView(it) } },
            modifier = Modifier.size(1.dp).graphicsLayer { alpha = 0.01f },
        )
    }

    private fun onError(fromGeneration: Int, code: Int) {
        if (fromGeneration != generation || released) return
        val videoId = playing ?: return
        if (code in UNPLAYABLE_ERRORS || code == 2 || code == 5) listener?.onUnplayable(videoId)
    }

    private fun onPlaying(fromGeneration: Int) {
        if (fromGeneration != generation || released) return
        val videoId = playing ?: return
        listener?.onPlaying(videoId)
    }

    /** Called by the page on a WebView thread; everything is handed to the main thread. */
    private inner class Bridge {
        @JavascriptInterface
        fun onError(fromGeneration: Int, code: Int) {
            main.post { this@YouTubeSongPlayer.onError(fromGeneration, code) }
        }

        @JavascriptInterface
        fun onPlaying(fromGeneration: Int) {
            main.post { this@YouTubeSongPlayer.onPlaying(fromGeneration) }
        }
    }

    companion object {
        private const val BRIDGE = "LumenSong"
        private const val BASE_URL = "https://dev.odinportal.lumen"
        private val UNPLAYABLE_ERRORS = setOf(100, 101, 150)
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

        /** A song fades in over 1.5 s and out over 0.8 s, so moving between games never cuts a song off hard. */
        const val FADE_IN_MS = 1_500
        const val STOP_FADE_MS = 800
        const val VOLUME_FADE_MS = 250

        fun songHtml(videoId: String, volume: Int, generation: Int): String = """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=200">
            <style>html, body { margin: 0; width: 200px; height: 200px; background: #000; overflow: hidden; }
            #player, iframe { width: 200px; height: 200px; border: 0; }</style>
            </head><body>
            <div id="player"></div>
            <script>
            var player = null, fadeTimer = null, level = 0;
            function lumenFade(target, ms) {
              if (!player || !player.setVolume) return;
              if (fadeTimer) clearInterval(fadeTimer);
              var from = level, steps = Math.max(1, Math.round(ms / 50)), step = 0;
              fadeTimer = setInterval(function () {
                step++;
                level = from + (target - from) * (step / steps);
                player.setVolume(Math.round(level));
                if (step >= steps) { clearInterval(fadeTimer); fadeTimer = null; }
              }, 50);
            }
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                host: 'https://www.youtube-nocookie.com',
                width: '200', height: '200', videoId: '$videoId',
                playerVars: { autoplay: 1, controls: 0, playsinline: 1, rel: 0, iv_load_policy: 3, disablekb: 1, fs: 0, origin: '$BASE_URL' },
                events: {
                  onReady: function (event) { event.target.unMute(); event.target.setVolume(0); level = 0; event.target.playVideo(); lumenFade($volume, $FADE_IN_MS); },
                  onStateChange: function (event) { if (event.data === 1) { $BRIDGE.onPlaying($generation); } if (event.data === 0) { event.target.seekTo(0, true); event.target.playVideo(); } },
                  onError: function (event) { $BRIDGE.onError($generation, event.data); }
                }
              });
            }
            </script>
            <script src="https://www.youtube.com/iframe_api"></script>
            </body></html>
        """.trimIndent()
    }
}
