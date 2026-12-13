package dev.odinportal.lumen.home.display

import dev.odinportal.lumen.home.theme.AmbientRate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshVoterTest {
    private class FakeWindow : RefreshWindow {
        val writes = mutableListOf<Int>()
        override fun setPreferredDisplayModeId(modeId: Int) {
            writes += modeId
        }
    }

    private val odinModes = RefreshModes(lowId = LOW, highId = HIGH)

    @Test
    fun prefers120HzOverFasterSupportedModes() {
        val modes = listOf(
            DisplayModeSpec(1, 1920, 1080, 60f),
            DisplayModeSpec(2, 1920, 1080, 120f),
            DisplayModeSpec(3, 1920, 1080, 144f),
        )
        assertEquals(RefreshModes(lowId = 1, highId = 2), RefreshModes.pick(modes[0], modes))
        assertEquals(RefreshModes(lowId = 2, highId = 2), RefreshModes.pick(modes[2], modes.drop(1)))
    }

    private fun TestScope.voter(window: FakeWindow, modes: RefreshModes? = odinModes): RefreshVoter =
        RefreshVoter(backgroundScope, window, modes)

    private fun TestScope.advance(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun votesTheLowModeAfterQuietDelay() = runTest {
        val window = FakeWindow()
        voter(window).resume()
        advance(1_499)
        assertEquals(emptyList<Int>(), window.writes)
        advance(1)
        assertEquals(listOf(LOW), window.writes)
    }

    @Test
    fun inputClearsTheVoteImmediately() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(2_000)
        voter.onActivity()
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE), window.writes)
        assertEquals(RefreshVoter.NO_PREFERENCE, voter.votedModeId)
    }

    @Test
    fun activityRestartsTheTimerWithoutRewritingTheWindow() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(1_000)
        voter.onActivity()
        advance(1_000)
        voter.onActivity()
        advance(1_499)
        assertEquals("a navigation event keeps 120 Hz and never writes the same mode twice", emptyList<Int>(), window.writes)
        advance(1)
        assertEquals(listOf(LOW), window.writes)
    }

    @Test
    fun pauseClearsTheVoteAndStopsTheTimer() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(1_500)
        voter.pause()
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE), window.writes)
        advance(10_000)
        voter.onActivity()
        advance(10_000)
        assertEquals("input while paused does not vote", listOf(LOW, RefreshVoter.NO_PREFERENCE), window.writes)
    }

    @Test
    fun pauseBeforeTheDropWritesNothing() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(500)
        voter.pause()
        advance(5_000)
        assertEquals(emptyList<Int>(), window.writes)
    }

    @Test
    fun resumeAfterPauseDropsAgain() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(1_500)
        voter.pause()
        voter.resume()
        advance(1_500)
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE, LOW), window.writes)
    }

    @Test
    fun singleRefreshRateDisplayNeverWrites() = runTest {
        val window = FakeWindow()
        val voter = voter(window, modes = null)
        voter.resume()
        advance(5_000)
        voter.onActivity()
        voter.setPolicy(RefreshPolicy.ALWAYS_LOW)
        voter.pause()
        assertEquals(emptyList<Int>(), window.writes)
    }

    @Test
    fun fixedPoliciesHoldTheirMode() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        voter.setPolicy(RefreshPolicy.ALWAYS_HIGH)
        advance(5_000)
        assertEquals(listOf(HIGH), window.writes)
        voter.setPolicy(RefreshPolicy.ALWAYS_LOW)
        voter.onActivity()
        advance(5_000)
        assertEquals(listOf(HIGH, LOW), window.writes)
        voter.pause()
        assertEquals(listOf(HIGH, LOW, RefreshVoter.NO_PREFERENCE), window.writes)
    }

    @Test
    fun picksLowestAndHighestRateAtTheCurrentResolution() {
        val current = DisplayModeSpec(id = 1, width = 1080, height = 1920, refreshHz = 120.00001f)
        val supported = listOf(
            current,
            DisplayModeSpec(id = 2, width = 1080, height = 1920, refreshHz = 60f),
            DisplayModeSpec(id = 3, width = 720, height = 1280, refreshHz = 30f),
            DisplayModeSpec(id = 4, width = 720, height = 1280, refreshHz = 144f),
        )
        assertEquals(RefreshModes(lowId = 2, highId = 1), RefreshModes.pick(current, supported))
    }

    @Test
    fun singleRateAtTheCurrentResolutionPicksNothing() {
        val current = DisplayModeSpec(id = 1, width = 1080, height = 1920, refreshHz = 60f)
        val supported = listOf(current, DisplayModeSpec(id = 2, width = 720, height = 1280, refreshHz = 120f))
        assertNull(RefreshModes.pick(current, supported))
    }

    @Test
    fun ambientRateIsTheLargestEvenShareUpToForty() {
        assertEquals(40, AmbientRate.fpsFor(120.00001f))
        assertEquals(40, AmbientRate.fpsFor(120f))
        assertEquals(30, AmbientRate.fpsFor(60f))
        assertEquals(30, AmbientRate.fpsFor(59.94f))
        assertEquals(30, AmbientRate.fpsFor(90f))
        assertEquals(36, AmbientRate.fpsFor(144f))
    }

    @Test
    fun movingToAnotherDisplayDropsTheOldVoteAndVotesThatDisplaysModes() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(2_000)
        assertEquals(listOf(LOW), window.writes)
        // the Thor's second screen: its own mode ids
        voter.setModes(RefreshModes(lowId = 7, highId = 8))
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE), window.writes)
        advance(1_500)
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE, 7), window.writes)
    }

    @Test
    fun aDisplayWithOneRateLeavesNoVoteBehind() = runTest {
        val window = FakeWindow()
        val voter = voter(window).also { it.resume() }
        advance(2_000)
        voter.setModes(null)
        advance(5_000)
        assertEquals(listOf(LOW, RefreshVoter.NO_PREFERENCE), window.writes)
        voter.setPolicy(RefreshPolicy.ALWAYS_HIGH)
        assertEquals(RefreshVoter.NO_PREFERENCE, voter.votedModeId)
    }

    private companion object {
        const val LOW = 2
        const val HIGH = 1
    }
}
