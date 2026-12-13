package dev.odinportal.lumen.home.media

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-4: Selene OST behind the home, giving way to game songs, launches and Lumen leaving the front. */
@OptIn(ExperimentalCoroutinesApi::class)
class AmbientMusicTest {
    private class FakePlayer : AmbientPlayer {
        val calls = mutableListOf<String>()
        var released = false

        override fun play(volume: Int) {
            calls += "play $volume"
        }

        override fun setVolume(volume: Int) {
            calls += "volume $volume"
        }

        override fun pause() {
            calls += "pause"
        }

        override fun release() {
            calls += "release"
            released = true
        }
    }

    private val players = mutableListOf<FakePlayer>()
    private val player: FakePlayer get() = players.last()

    private fun TestScope.ambient() = AmbientMusic(this) { FakePlayer().also { players += it } }

    private fun TestScope.settle() {
        advanceTimeBy(AmbientMusic.SETTLE_MS + 1)
        runCurrent()
    }

    @Test
    fun itPlaysOnlyWhenNothingElseShouldBeHeard() {
        val quiet = AmbientInputs()
        assertTrue(quiet.wanted)
        listOf(
            quiet.copy(enabled = false),
            quiet.copy(volume = 0),
            quiet.copy(inFront = false),
            quiet.copy(launching = true),
            quiet.copy(gamePaused = true),
            quiet.copy(gameSong = true),
            quiet.copy(idle = true),
            quiet.copy(batterySaving = true),
        ).forEach { assertFalse(it.toString(), it.wanted) }
    }

    @Test
    fun onByDefaultItFadesInOnceLumenHasSettled() = runTest {
        val ambient = ambient()
        assertTrue(players.isEmpty())
        // a fresh start: settings equal to the defaults still start it
        ambient.update { it }
        advanceTimeBy(AmbientMusic.SETTLE_MS - 100)
        ambient.update { it }
        assertTrue(players.isEmpty())
        settle()
        assertEquals(listOf("play 50"), player.calls)
        assertTrue(ambient.isPlaying)
        ambient.update { it }
        assertEquals(listOf("play 50"), player.calls)
    }

    @Test
    fun aGameSongTakesOverAndTheMusicComesBackAfterIt() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        settle()
        ambient.update { it.copy(gameSong = true) }
        runCurrent()
        assertEquals(listOf("play 50", "pause"), player.calls)
        ambient.update { it.copy(gameSong = false) }
        settle()
        assertEquals(listOf("play 50", "pause", "play 50"), player.calls)
        // the same player: it carries on where it was paused
        assertEquals(1, players.size)
    }

    @Test
    fun movingBetweenTwoGamesSongsDoesNotBringItInForAMoment() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50, gameSong = true) }
        settle()
        assertTrue(players.isEmpty())
        // one song stops, the next game's starts a second later
        ambient.update { it.copy(gameSong = false) }
        advanceTimeBy(1_000)
        ambient.update { it.copy(gameSong = true) }
        settle()
        assertTrue(players.isEmpty())
    }

    @Test
    fun playPausesItAndItResumesWhenLumenIsBack() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        settle()
        // Play: the loading screen; then the game takes the front
        ambient.update { it.copy(launching = true) }
        runCurrent()
        ambient.update { it.copy(inFront = false) }
        assertEquals(listOf("play 50", "pause"), player.calls)
        // back from the game
        ambient.update { it.copy(inFront = true, launching = false) }
        settle()
        assertEquals(listOf("play 50", "pause", "play 50"), player.calls)
    }

    @Test
    fun aLongPauseReleasesThePlayerAndTheNextStartMakesANewOne() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        settle()
        ambient.update { it.copy(inFront = false) }
        advanceTimeBy(AmbientMusic.RELEASE_AFTER_MS - 1_000)
        runCurrent()
        assertFalse(player.released)
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(player.released)
        ambient.update { it.copy(inFront = true) }
        settle()
        assertEquals(2, players.size)
        assertEquals(listOf("play 50"), player.calls)
    }

    @Test
    fun aShortPauseKeepsThePlayer() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        settle()
        ambient.update { it.copy(inFront = false) }
        advanceTimeBy(AmbientMusic.RELEASE_AFTER_MS / 2)
        ambient.update { it.copy(inFront = true) }
        settle()
        advanceTimeBy(AmbientMusic.RELEASE_AFTER_MS)
        runCurrent()
        assertEquals(1, players.size)
        assertFalse(player.released)
    }

    @Test
    fun itFollowsTheMusicVolumeAndTheSwitch() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        settle()
        ambient.update { it.copy(volume = 80) }
        assertEquals("volume 80", player.calls.last())
        ambient.update { it.copy(volume = 0) }
        assertEquals("pause", player.calls.last())
        ambient.update { it.copy(volume = 30) }
        settle()
        assertEquals("play 30", player.calls.last())

        ambient.update { it.copy(enabled = false) }
        assertEquals("pause", player.calls.last())
        advanceTimeBy(AmbientMusic.RELEASE_AFTER_MS + 1)
        runCurrent()
        assertTrue(player.released)
        assertFalse(ambient.isPlaying)
    }

    @Test
    fun aChangeWhileSettlingNeverStartsItLate() = runTest {
        val ambient = ambient()
        ambient.update { it.copy(volume = 50) }
        advanceTimeBy(500)
        ambient.update { it.copy(inFront = false) }
        settle()
        assertTrue(players.isEmpty())
    }
}
