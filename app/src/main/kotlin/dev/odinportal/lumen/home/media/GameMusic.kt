package dev.odinportal.lumen.home.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.core.music.GameSongSearch
import dev.odinportal.lumen.core.music.GameSongStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** The game whose song may play. */
/** [makers]: the developer and publisher, whose own channels carry the official soundtrack. */
data class SongGame(val id: String, val title: String, val makers: List<String> = emptyList())

/** Where songs come from and are remembered; the Android side reads YouTube and a file, tests fake it. */
interface SongSource {
    /** The videos for [game], best first; empty when none was found. Remembered, so a game is searched once. */
    suspend fun songsFor(game: SongGame): List<String>

    /** [videoId] didn't play for [game]: it is skipped from now on. */
    fun skip(game: SongGame, videoId: String)
}

/** No songs anywhere (tests, or before the Android source exists). */
object NoSongs : SongSource {
    override suspend fun songsFor(game: SongGame): List<String> = emptyList()
    override fun skip(game: SongGame, videoId: String) = Unit
}

/**
 * The selected game's song plays while you browse (Home, Details) once the selection has rested [SETTLE_MS].
 * It never plays over a game or with Lumen out of sight. An unplayable video is skipped. Main thread.
 */
class GameMusic(
    private val scope: CoroutineScope,
    private val source: SongSource,
    private val playerFactory: () -> SongPlayer,
) {
    /** Created with the first song; observed so its host view joins the window then. */
    var player: SongPlayer? by mutableStateOf(null)
        private set

    /** A game's song is being heard (from its first played frame until it is stopped): the background music gives way. */
    var songPlaying: Boolean by mutableStateOf(false)
        private set

    private var game: SongGame? = null
    private var active = false
    private var songsOn = false
    private var volume = 50

    private var job: Job? = null
    private var playingFor: SongGame? = null

    fun select(game: SongGame?) {
        // the same game with its makers known by now: no new song
        val same = this.game?.id == game?.id
        this.game = game
        if (!same) update()
    }

    /** Lumen is in front on a browsing screen (Home, Details) and not dimmed. */
    fun setActive(active: Boolean) {
        if (this.active == active) return
        this.active = active
        update()
    }

    fun setPreferences(songs: Boolean, volume: Int) {
        val volumeChanged = this.volume != volume
        songsOn = songs
        this.volume = volume
        if (volumeChanged && playingFor != null) player?.setVolume(volume)
        update()
    }

    /**
     * Lumen is hidden (or memory is trimmed): the player and its WebView are destroyed, and the next song makes a new one.
     * A song still wanted (memory trimmed while browsing) starts again.
     */
    fun release() {
        job?.cancel()
        job = null
        val current = player
        player = null
        current?.listener = null
        current?.release()
        playingFor = null
        songPlaying = false
        update()
    }

    private fun wanted(): SongGame? {
        val selected = game ?: return null
        if (!active || !songsOn || volume == 0) return null
        return selected
    }

    private fun update() {
        val want = wanted()
        if (want?.id == playingFor?.id) return
        stopSong()
        if (want == null) return
        playingFor = want
        job = scope.launch {
            delay(SETTLE_MS)
            playFirstPlayable(want)
        }
    }

    private suspend fun playFirstPlayable(game: SongGame) {
        val songs = try {
            source.songsFor(game)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            songPlaying = false
            return
        }
        val videoId = songs.firstOrNull()
        if (videoId == null) {
            // none (left) for this game: the background music stays
            songPlaying = false
            return
        }
        val active = player ?: playerFactory().also { player = it }
        active.listener = object : SongPlayer.Listener {
            override fun onUnplayable(videoId: String) {
                if (playingFor != game) return
                songPlaying = false
                source.skip(game, videoId)
                job = scope.launch { playFirstPlayable(game) }
            }

            override fun onPlaying(videoId: String) {
                if (playingFor == game) {
                    songPlaying = true
                }
            }
        }
        active.play(videoId, volume)
    }

    private fun stopSong() {
        job?.cancel()
        job = null
        if (playingFor != null) player?.stop()
        playingFor = null
        songPlaying = false
    }

    companion object {
        /** Selene sets UniPlaySong's hover settle to 1 s. */
        const val SETTLE_MS = 1_000L
    }
}

/** Songs from YouTube's search ([GameSongSearch]), remembered per game in [store]; "none found" is asked again after a week. */
class YouTubeSongSource(
    private val store: GameSongStore,
    private val clock: () -> Long = System::currentTimeMillis,
) : SongSource {
    override suspend fun songsFor(game: SongGame): List<String> {
        val known = withContext(Dispatchers.IO) { store.get(game.id) }
        val fresh = known != null && known.version == GameSongSearch.PICK_VERSION &&
            (known.videoIds.isNotEmpty() || clock() - known.searchedAtMillis < RETRY_EMPTY_MS)
        val entry = if (fresh) {
            known!!
        } else {
            val found = GameSongSearch.search(game.title, game.makers)
            GameSongStore.Entry(found, emptySet(), clock()).also { entry ->
                withContext(Dispatchers.IO) { store.put(game.id, entry) }
            }
        }
        return entry.videoIds.filter { it !in entry.skipped }
    }

    override fun skip(game: SongGame, videoId: String) = store.skip(game.id, videoId)

    private companion object {
        const val RETRY_EMPTY_MS = 7L * 24 * 60 * 60 * 1000
    }
}
