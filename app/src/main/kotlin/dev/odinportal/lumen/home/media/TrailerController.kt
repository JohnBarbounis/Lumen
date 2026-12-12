package dev.odinportal.lumen.home.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.odinportal.lumen.core.metadata.Trailer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import dev.odinportal.lumen.core.settings.TrailerDelay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which player shows a trailer: Media3 for Steam's streams, YouTube's IFrame embed in a WebView for YouTube videos. */
enum class TrailerBackend { EXOPLAYER, WEBVIEW }

enum class TrailerFormat(val backend: TrailerBackend) {
    DASH(TrailerBackend.EXOPLAYER),
    HLS(TrailerBackend.EXOPLAYER),
    PROGRESSIVE(TrailerBackend.EXOPLAYER),

    /** [TrailerSource.uri] is the YouTube video id. */
    YOUTUBE(TrailerBackend.WEBVIEW),
}

data class TrailerSource(val uri: String, val format: TrailerFormat)

/** The stream to play for [trailer]: DASH first, then HLS, then the progressive mp4, then a YouTube video. */
fun pickTrailerSource(trailer: Trailer): TrailerSource? {
    trailer.dashUrl?.takeIf { it.isNotBlank() }?.let { return TrailerSource(it, TrailerFormat.DASH) }
    trailer.hlsUrl?.takeIf { it.isNotBlank() }?.let { return TrailerSource(it, TrailerFormat.HLS) }
    trailer.mp4Url?.takeIf { it.isNotBlank() }?.let { return TrailerSource(it, TrailerFormat.PROGRESSIVE) }
    trailer.youtubeId?.takeIf { it.isNotBlank() }?.let { return TrailerSource(it, TrailerFormat.YOUTUBE) }
    return null
}

fun trailerBackend(trailer: Trailer): TrailerBackend? = pickTrailerSource(trailer)?.format?.backend

/** The one video player Lumen uses. Implementations must be driven from the main thread. */
interface TrailerPlayer {
    interface Listener {
        fun onFirstFrame()
        fun onEnded()
        fun onError(message: String)

        /** The source can never play (a removed video, or one whose owner disabled embedding). */
        fun onUnplayable(message: String)
    }

    var listener: Listener?
    fun play(source: TrailerSource, muted: Boolean, loop: Boolean)

    /** Unmuting also resumes a trailer the system paused (another player took the audio focus). */
    fun setMuted(muted: Boolean)

    /** Stops decoding and drops the media; the instance can play again. */
    fun stop()
    fun release()

    /** The video picture, sized by [modifier]. Composed only while something plays. */
    @Composable
    fun Surface(modifier: Modifier)
}

fun interface TrailerPlayerFactory {
    fun create(): TrailerPlayer
}

/** Where a trailer shows: Spotlight's trailer card, Library's trailer box, or the full-screen viewer. */
enum class TrailerSlot { SPOTLIGHT_CARD, LIBRARY_BOX, VIEWER }

/**
 * [autoplay] requests wait for the trailer delay ([delayMillis] when set, else the setting's or the policy's) and are off
 * in reduced motion; viewer requests play at once.
 */
data class TrailerRequest(
    val slot: TrailerSlot,
    val gameId: String,
    val source: TrailerSource,
    val autoplay: Boolean = true,
    val delayMillis: Long? = null,
)

sealed interface TrailerState {
    data object Idle : TrailerState
    data class Waiting(val request: TrailerRequest) : TrailerState
    data class Playing(val request: TrailerRequest, val showingFrames: Boolean) : TrailerState
}

/** Selene's trailer delay (`trailerdelay`, default 2.5 s). */
data class TrailerPolicy(val delayMillis: Long = 2_500L)

/**
 * Owns the single [TrailerPlayer]: created on the first trailer and reused for every later one. Pausing, dimming or
 * idling only stops it; [releasePlayer] (Lumen hidden behind a game, or memory trimmed) frees it, and the next trailer
 * makes a new one. Rebuilding it on every pause left a decoder thread and WebView memory behind each time. A trailer starts after it has been requested unchanged for the trailer delay; changing the
 * request (focus moved) stops it at once. Nothing plays while Lumen is paused, dimmed or idle, and autoplay is off in
 * reduced motion. A source the player reports unplayable is never tried again and is handed to [onUnplayable].
 * Sound follows Selene: Spotlight and the viewer use the trailer-sound setting, which R3 ([toggleSound]) flips for the
 * session; a Library trailer always starts muted and R3 turns its sound on until focus moves on. Main thread only.
 */
@Stable
class TrailerController(
    private val scope: CoroutineScope,
    private val factory: TrailerPlayerFactory,
    private val policy: TrailerPolicy = TrailerPolicy(),
    private val onUnplayable: (TrailerRequest) -> Unit = {},
) {
    var state: TrailerState by mutableStateOf(TrailerState.Idle)
        private set

    var player: TrailerPlayer? = null
        private set

    private var request: TrailerRequest? = null
    private var owner: Any? = null
    private var finished: TrailerRequest? = null
    private val unplayable = mutableSetOf<TrailerSource>()
    private var resumed = true
    private var suppressed = false
    private var reducedMotion = false
    private var previewSoundOn by mutableStateOf(false)
    /** Settings > Spotlight > Trailer delay; [NEVER_DELAY] keeps trailers without their own delay from starting by themselves. */
    private var autoplayDelayMillis: Long? = null
    private var librarySound by mutableStateOf(false)
    private var job: Job? = null
    /** The picture waits ([holdFrames]): the first frame came while held, and the most it waits. */
    private var framesHeld = false
    private var frameWaiting = false
    private var holdJob: Job? = null

    /** The playing trailer has its sound on. */
    var soundOn: Boolean by mutableStateOf(false)
        private set

    /**
     * The trailer waiting or playing has its sound on (or will, once it plays). Nothing else of Lumen's may start sound
     * over it: a song or the background music would take the audio focus, and the trailer's player pauses for good on
     * losing it (Lumen#6: the trailer stopped a second in with Trailer sound on).
     */
    val withSound: Boolean
        get() = soundFor((state as? TrailerState.Waiting)?.request ?: (state as? TrailerState.Playing)?.request)

    private val listener = object : TrailerPlayer.Listener {
        override fun onFirstFrame() {
            val playing = state as? TrailerState.Playing ?: return
            if (playing.showingFrames) return
            if (framesHeld) {
                // the game's song is still starting: the picture waits for it, a little at most
                frameWaiting = true
                holdJob?.cancel()
                holdJob = scope.launch {
                    delay(MAX_FRAME_HOLD_MILLIS)
                    showFrames()
                }
                return
            }
            state = playing.copy(showingFrames = true)
        }

        override fun onEnded() {
            val playing = state as? TrailerState.Playing ?: return
            finish(playing.request)
        }

        override fun onError(message: String) {
            val current = (state as? TrailerState.Playing)?.request ?: (state as? TrailerState.Waiting)?.request ?: return
            finish(current)
        }

        override fun onUnplayable(message: String) {
            val current = (state as? TrailerState.Playing)?.request ?: (state as? TrailerState.Waiting)?.request ?: return
            unplayable += current.source
            finish(current)
            this@TrailerController.onUnplayable(current)
        }
    }

    /**
     * While [held], a trailer's first frame waits before it shows (the game's song starting, so both begin together),
     * [MAX_FRAME_HOLD_MILLIS] at most.
     */
    fun holdFrames(held: Boolean) {
        framesHeld = held
        if (!held && frameWaiting) showFrames()
    }

    private fun showFrames() {
        holdJob?.cancel()
        holdJob = null
        frameWaiting = false
        val playing = state as? TrailerState.Playing ?: return
        if (!playing.showingFrames) state = playing.copy(showingFrames = true)
    }

    /** Sets what [owner] wants shown; null stops it. The latest owner wins. */
    fun request(owner: Any, request: TrailerRequest?) {
        if (request == null && this.owner !== owner) return
        this.owner = if (request == null) null else owner
        if (request != this.request) {
            this.request = request
            if (request != finished) finished = null
        }
        update()
    }

    /** Drops [owner]'s request when it leaves the screen. */
    fun clear(owner: Any) = request(owner, null)

    fun setResumed(resumed: Boolean) {
        this.resumed = resumed
        update()
    }

    /** True while the screen is dimmed or showing the idle screen. */
    fun setSuppressed(suppressed: Boolean) {
        this.suppressed = suppressed
        update()
    }

    fun setReducedMotion(reduced: Boolean) {
        reducedMotion = reduced
        update()
    }

    /**
     * Trailer delay: how long a Shelf or Art Book game stays selected
     * before its trailer plays, or never. The shipped choice is the policy's delay (Selene's 2.5 s). Requests with their own
     * delay (the Store's) keep it.
     */
    fun setAutoplayDelay(delay: TrailerDelay) {
        val next = when {
            delay == TrailerDelay.NEVER -> NEVER_DELAY
            delay == SHIPPED_DELAY -> null
            else -> delay.millis
        }
        if (next == autoplayDelayMillis) return
        autoplayDelayMillis = next
        // a trailer already waiting starts over with the new delay; one playing plays on unless it is never to play
        val waiting = state as? TrailerState.Waiting
        if (waiting != null) {
            cancelJob()
            state = TrailerState.Idle
        }
        update()
    }

    private fun delayFor(request: TrailerRequest): Long = request.delayMillis ?: autoplayDelayMillis ?: policy.delayMillis

    /** The trailer-sound setting: Spotlight and viewer trailers play with sound. */
    fun setPreviewSound(on: Boolean) {
        previewSoundOn = on
        applySound()
    }

    /** R3: flips the playing trailer's sound. False when nothing is playing. */
    fun toggleSound(): Boolean {
        val playing = state as? TrailerState.Playing ?: return false
        if (playing.request.slot == TrailerSlot.LIBRARY_BOX) librarySound = !librarySound else previewSoundOn = !previewSoundOn
        applySound()
        return true
    }

    private fun soundFor(request: TrailerRequest?): Boolean = when (request?.slot) {
        null -> false
        TrailerSlot.LIBRARY_BOX -> librarySound
        TrailerSlot.SPOTLIGHT_CARD, TrailerSlot.VIEWER -> previewSoundOn
    }

    private fun applySound() {
        val sound = soundFor((state as? TrailerState.Playing)?.request)
        soundOn = sound
        player?.setMuted(!sound)
    }

    private fun update() {
        if (!resumed || suppressed) {
            cancelJob()
            if (state != TrailerState.Idle) player?.stop()
            state = TrailerState.Idle
            return
        }
        val wanted = request?.takeIf {
            it != finished && it.source !in unplayable && (!it.autoplay || (!reducedMotion && delayFor(it) != NEVER_DELAY))
        }
        val current = when (val s = state) {
            is TrailerState.Waiting -> s.request
            is TrailerState.Playing -> s.request
            TrailerState.Idle -> null
        }
        if (wanted == current) return
        cancelJob()
        player?.stop()
        librarySound = false
        soundOn = false
        if (wanted == null) {
            state = TrailerState.Idle
            return
        }
        state = TrailerState.Waiting(wanted)
        job = scope.launch {
            if (wanted.autoplay) delay(delayFor(wanted))
            val active = player ?: factory.create().also {
                it.listener = listener
                player = it
            }
            state = TrailerState.Playing(wanted, showingFrames = false)
            soundOn = soundFor(wanted)
            // Like Selene's card (`OnPreviewEnded`), every trailer loops for as long as its game stays selected.
            active.play(wanted.source, muted = !soundOn, loop = true)
            job = null
        }
    }

    private fun finish(done: TrailerRequest) {
        finished = done
        cancelJob()
        player?.stop()
        librarySound = false
        soundOn = false
        state = TrailerState.Idle
    }

    private fun cancelJob() {
        job?.cancel()
        job = null
        holdJob?.cancel()
        holdJob = null
        frameWaiting = false
    }

    /** Frees the player (its decoders, its WebView); a trailer still wanted starts again on a new one. */
    fun releasePlayer() {
        val current = player ?: return
        val wasActive = state != TrailerState.Idle
        cancelJob()
        player = null
        current.listener = null
        current.release()
        state = TrailerState.Idle
        if (wasActive) update()
    }
}

/** [TrailerController.setAutoplayDelay]'s "never". */
private const val NEVER_DELAY = -1L

private val SHIPPED_DELAY = dev.odinportal.lumen.core.settings.SpotlightSettings().trailerDelay

/** The longest a trailer's picture waits for the game's song to start ([TrailerController.holdFrames]). */
internal const val MAX_FRAME_HOLD_MILLIS = 3_000L
