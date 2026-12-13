package dev.odinportal.lumen.home.shell

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.media.GameMusic
import dev.odinportal.lumen.home.media.SongGame
import dev.odinportal.lumen.home.media.SongPlayer
import dev.odinportal.lumen.home.media.SongSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The shell frees the song player when Lumen goes out of sight (onStop) or the system trims memory from
 * TRIM_MEMORY_UI_HIDDEN up, and only stops them on pause, dim or idle.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MediaPlayerReleaseShellTest {
    private class FakeSongPlayer : SongPlayer {
        override var listener: SongPlayer.Listener? = null
        var released = false
        override fun play(videoId: String, volume: Int) = Unit
        override fun setVolume(volume: Int) = Unit
        override fun stop() = Unit
        override fun release() {
            released = true
        }

        @Composable
        override fun Host() = Unit
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val songPlayers = mutableListOf<FakeSongPlayer>()
    private val songs = object : SongSource {
        override suspend fun songsFor(game: SongGame): List<String> = listOf("songAAAAAAA")
        override fun skip(game: SongGame, videoId: String) = Unit
    }
    private val shell = FakeShell(
        games = listOf(fakeGame(1)),
        scope = scope,
        songs = songs,
        songPlayers = { FakeSongPlayer().also { songPlayers += it } },
    )
    private val controller by lazy { ShellController(shell.deps, startWithOnboarding = false) }

    @After
    fun tearDown() = scope.cancel()

    private fun settle(millis: Long = 3_000) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun startSong() {
        controller.onLumenResumed()
        controller.music.select(SongGame("g", "G"))
        settle()
    }

    @Test
    fun pausingStopsTheSongAndHidingFreesIt() {
        shell.preferences.songs.value = true
        startSong()
        val song = songPlayers.single()

        controller.onLumenPaused()
        settle(GameMusic.SETTLE_MS)
        assertFalse(song.released)

        controller.onLumenStopped()
        assertTrue(song.released)

        controller.onLumenResumed()
        settle()
        assertEquals(2, songPlayers.size)
        assertFalse(songPlayers.last().released)
    }

    @Test
    fun trimMemoryFromUiHiddenUpFreesThePlayers() {
        shell.preferences.songs.value = true
        startSong()

        controller.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertFalse(songPlayers.single().released)

        controller.onLumenPaused()
        controller.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertTrue(songPlayers.single().released)
    }
}
