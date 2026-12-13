package dev.odinportal.lumen.home.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Plays the home's background track; the Android side is a MediaPlayer, tests fake it. Main thread. */
interface AmbientPlayer {
    /** Fades in to [volume] (0-100) from where it was paused (the start when new), looping. Asks for audio focus first. */
    fun play(volume: Int)

    fun setVolume(volume: Int)

    /** Fades out, then pauses where it is and gives audio focus back. */
    fun pause()

    fun release()
}

/** What decides whether the background music plays (D-4). Each field is one reason it may not. */
data class AmbientInputs(
    /** Settings > Sound & music > Background music. */
    val enabled: Boolean = true,
    /** Settings > Sound & music > Music volume, 0-100. */
    val volume: Int = 50,
    /** Lumen is resumed: not behind a game or another app, and the screen is on. */
    val inFront: Boolean = true,
    /** From Play until Lumen leaves the front: no music over the loading screen (Selene's HoldMusicForLaunch). */
    val launching: Boolean = false,
    /** A game is paused behind Lumen (double-Home): Selene's music stays paused while a game runs. */
    val gamePaused: Boolean = false,
    /** The selected game's song is playing: it takes over (Selene's UniPlaySong plays the default track only without one). */
    val gameSong: Boolean = false,
    /** The screen is dimmed or shows the idle screen. */
    val idle: Boolean = false,
    /** Settings > Battery saver is saving now. */
    val batterySaving: Boolean = false,
) {
    val wanted: Boolean
        get() = enabled && volume > 0 && inFront && !launching && !gamePaused && !gameSong && !idle &&
            !batterySaving
}

/**
 * Selene's background music (UniPlaySong's default track, Selene OST) in Lumen: it plays whenever Lumen is in front and
 * nothing else should be heard, at the music volume. A game's song takes over and it comes back
 * after them; Play, a game paused behind Lumen, Lumen leaving the front (a game, another app, the screen off), the
 * screen dimming and the battery saver pause it. It fades in once it has been wanted for [SETTLE_MS] (so a quick change between two songs,
 * or a quick press through the home, doesn't bring it in for a moment) and fades out at once. A pause longer than
 * [RELEASE_AFTER_MS] releases the player, so nothing is held while a game runs or the screen is off. Main thread.
 */
class AmbientMusic(
    private val scope: CoroutineScope,
    private val playerFactory: () -> AmbientPlayer,
) {
    var inputs = AmbientInputs()
        private set

    private var player: AmbientPlayer? = null
    private var playing = false
    private var startJob: Job? = null
    private var releaseJob: Job? = null

    /** Whether the music is (fading) in now. */
    val isPlaying: Boolean get() = playing

    /** Applied on every call (the first one starts it even when nothing differs from the defaults). */
    fun update(change: (AmbientInputs) -> AmbientInputs) {
        val before = inputs
        inputs = change(before)
        apply(volumeChanged = inputs.volume != before.volume)
    }

    /** Lumen is going away for good. */
    fun release() {
        startJob?.cancel()
        releaseJob?.cancel()
        player?.release()
        player = null
        playing = false
    }

    private fun apply(volumeChanged: Boolean) {
        if (inputs.wanted) {
            releaseJob?.cancel()
            releaseJob = null
            when {
                playing -> if (volumeChanged) player?.setVolume(inputs.volume)
                startJob?.isActive != true -> startJob = scope.launch {
                    delay(SETTLE_MS)
                    val active = player ?: playerFactory().also { player = it }
                    playing = true
                    active.play(inputs.volume)
                }
            }
            return
        }
        startJob?.cancel()
        startJob = null
        if (playing) {
            playing = false
            player?.pause()
        }
        if (player != null && releaseJob?.isActive != true) {
            releaseJob = scope.launch {
                delay(RELEASE_AFTER_MS)
                player?.release()
                player = null
            }
        }
    }

    companion object {
        /** Long enough for the next game's song to start (GameMusic waits 1 s) before the background track comes in. */
        const val SETTLE_MS = 1_200L

        /** A quick look away keeps the player (and its place in the track); longer releases it. */
        const val RELEASE_AFTER_MS = 30_000L
    }
}

/** No background music (tests, or a build without the track). */
object NoAmbientPlayer : AmbientPlayer {
    override fun play(volume: Int) = Unit
    override fun setVolume(volume: Int) = Unit
    override fun pause() = Unit
    override fun release() = Unit
}
