package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.shell.GameDeparture
import dev.odinportal.lumen.home.shell.LeftTo
import dev.odinportal.lumen.home.shell.PauseResume
import dev.odinportal.lumen.privileged.DeviceSnapshot
import dev.odinportal.lumen.privileged.FreezeResult
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import dev.odinportal.lumen.privileged.ServiceInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GamePauseTest {
    private val gateway = FakeFreezeGateway()
    private val store = MemoryFrozenPackages()
    private val audio = FakeAudio()

    private fun TestScope.pause() = GamePause(this, gateway, store, audio)

    @Test
    fun pauseFreezesAndHoldsAudioAndResumeUndoesBoth() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        assertEquals(1, gateway.prepares)

        pause.pause()
        advanceUntilIdle()
        assertTrue(pause.paused.value)
        assertTrue(audio.held)
        assertEquals(listOf("freeze com.game"), gateway.calls)
        assertEquals(setOf("com.game"), store.packages)

        assertEquals(PauseResume.RESUMED, pause.resume())
        assertFalse(pause.paused.value)
        assertFalse(audio.held)
        assertEquals(listOf("freeze com.game", "unfreeze com.game"), gateway.calls)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun withoutTheServiceThereIsNoDeparture() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.otherInFront(isLumen = true)
        assertNull(pause.departure())
    }

    @Test
    fun theDepartureIsTheFirstAppInFrontAfterTheGameAndAnyHomeSentSinceItWasInFront() = runTest {
        val pause = pause()
        pause.serviceWatching = true
        pause.watch("com.game", GameSource.EMULATION)
        assertEquals(GameDeparture(homeSent = false, leftTo = null), pause.departure())

        pause.frontChanged(gameInFront = true)
        pause.frontChanged(gameInFront = false)
        pause.otherInFront(isLumen = false)
        // recents, then Lumen: the first app after the game is what counts
        pause.otherInFront(isLumen = true)
        assertEquals(GameDeparture(homeSent = false, leftTo = LeftTo.OTHER), pause.departure())

        // back in the game: a fresh start, and the shell hears of it
        var shown = 0
        pause.onGameShown = { shown++ }
        pause.frontChanged(gameInFront = true)
        assertEquals(1, shown)
        pause.homeSentToSystem()
        pause.frontChanged(gameInFront = false)
        pause.otherInFront(isLumen = true)
        assertEquals(GameDeparture(homeSent = true, leftTo = LeftTo.LUMEN), pause.departure())

        // a launch or Resume of the game starts afresh too
        pause.watch("com.game", GameSource.EMULATION)
        assertEquals(GameDeparture(homeSent = false, leftTo = null), pause.departure())
    }

    /** The runner's first windows are dialogs over Lumen's screen: Lumen in front then is the launch, not a departure. */
    @Test
    fun lumenInFrontBeforeTheGameCameUpIsNotTheGameLeavingToLumen() = runTest {
        val pause = pause()
        pause.serviceWatching = true
        pause.watch("app.gamenative", GameSource.GAMENATIVE)
        pause.otherInFront(isLumen = true)
        assertEquals(GameDeparture(homeSent = false, leftTo = null), pause.departure())

        // another app before the game came up still counts (the system launcher after Home during the launch)
        pause.otherInFront(isLumen = false)
        assertEquals(GameDeparture(homeSent = false, leftTo = LeftTo.OTHER), pause.departure())

        pause.watch("app.gamenative", GameSource.GAMENATIVE)
        pause.frontChanged(gameInFront = true)
        pause.frontChanged(gameInFront = false)
        pause.otherInFront(isLumen = true)
        assertEquals(GameDeparture(homeSent = false, leftTo = LeftTo.LUMEN), pause.departure())
    }

    @Test
    fun nothingIsRecordedWithoutAWatchedGame() = runTest {
        val pause = pause()
        pause.serviceWatching = true
        pause.otherInFront(isLumen = false)
        pause.homeSentToSystem()
        var changes = 0
        pause.onGameWindowChanged = { changes++ }
        pause.gameWindowChanged()
        assertEquals(GameDeparture(homeSent = false, leftTo = null), pause.departure())
        assertEquals(0, changes)
    }

    @Test
    fun aWindowChangeOfTheGameIsPassedOnExceptWhilePaused() = runTest {
        val pause = pause()
        var changes = 0
        pause.onGameWindowChanged = { changes++ }
        pause.watch("app.gamenative", GameSource.GAMENATIVE)
        pause.gameWindowChanged()
        assertEquals(1, changes)
        pause.pause()
        pause.gameWindowChanged()
        assertEquals(1, changes)
    }

    @Test
    fun theGameIsFrozenOnlyOnceLumenIsInFrontAndAQuickResumeFreezesNothing() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        runCurrent()
        // `am freeze` kills a process with a binder call in flight: never while the game is still drawing in front
        assertTrue(gateway.calls.isEmpty())

        assertEquals(PauseResume.RESUMED, pause.resume())
        advanceUntilIdle()
        assertTrue(gateway.calls.isEmpty())
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun thePackageIsWrittenDownBeforeItIsFrozen() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.GAMENATIVE)
        pause.pause()
        advanceUntilIdle()
        assertEquals(setOf("com.game"), gateway.storedWhenFreezing)
    }

    @Test
    fun moonlightIsNeverFrozenOnlyHeld() = runTest {
        val pause = pause()
        pause.watch("com.limelight", GameSource.MOONLIGHT)
        pause.pause()
        advanceUntilIdle()
        assertTrue(pause.paused.value)
        assertTrue(audio.held)
        assertTrue(gateway.calls.isEmpty())
        assertEquals(0, gateway.prepares)
        assertEquals(PauseResume.RESUMED, pause.resume())
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun noBackendMeansNothingRecordedAndNothingToUnfreeze() = runTest {
        gateway.freezeResult = FreezeResult.Unavailable(PrivilegedState.NotInstalled)
        val pause = pause()
        pause.watch("com.game", GameSource.ANDROID_NATIVE)
        pause.pause()
        advanceUntilIdle()
        assertTrue(pause.paused.value)
        assertEquals(emptySet<String>(), store.packages)
        assertFalse(gateway.permissionAsked)

        assertEquals(PauseResume.RESUMED, pause.resume())
        assertEquals(listOf("freeze com.game"), gateway.calls)
    }

    @Test
    fun missingShizukuPermissionIsAskedFor() = runTest {
        gateway.freezeResult = FreezeResult.Unavailable(PrivilegedState.PermissionRequired)
        val pause = pause()
        pause.watch("com.game", GameSource.ANDROID_NATIVE)
        pause.pause()
        advanceUntilIdle()
        assertTrue(gateway.permissionAsked)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun aFailedUnfreezeStaysPausedAndWrittenDown() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()

        gateway.unfreezeResult = FreezeResult.Unavailable(PrivilegedState.NotRunning)
        assertEquals(PauseResume.STILL_FROZEN, pause.resume())
        assertTrue(pause.paused.value)
        assertTrue(audio.held)
        assertEquals(setOf("com.game"), store.packages)

        gateway.unfreezeResult = FreezeResult.Done(1)
        assertEquals(PauseResume.RESUMED, pause.resume())
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun aGameThatEndedWhilePausedIsSettledAndReportedGone() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        gateway.unfreezeResult = FreezeResult.NotRunning
        assertEquals(PauseResume.GONE, pause.resume())
        assertFalse(pause.paused.value)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun endUnfreezesAndForgetsTheGame() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        pause.end()
        assertNull(pause.game)
        assertFalse(pause.paused.value)
        assertFalse(audio.held)
        assertEquals("unfreeze com.game", gateway.calls.last())
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun startingAnotherGameUnfreezesThePausedOne() = runTest {
        val pause = pause()
        pause.watch("com.first", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        pause.watch("com.second", GameSource.EMULATION)
        advanceUntilIdle()
        assertFalse(pause.paused.value)
        assertEquals("unfreeze com.first", gateway.calls.last())
        assertEquals("com.second", pause.game?.packageName)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun pauseWithoutAGameDoesNothing() = runTest {
        val pause = pause()
        pause.pause()
        advanceUntilIdle()
        assertFalse(pause.paused.value)
        assertFalse(audio.held)
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun sweepUnfreezesWhatAnEarlierRunLeftButNotTheGamePausedNow() = runTest {
        store.packages = setOf("com.left")
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()

        pause.sweep()
        assertEquals(listOf("freeze com.game", "unfreeze com.left"), gateway.calls)
        assertEquals(setOf("com.game"), store.packages)
    }

    @Test
    fun aGameSuspendedForASwitchStaysFrozenThroughASweepUntilItsSlotIsReleased() = runTest {
        // Lumen coming back to the front sweeps; a game kept as a background slot must not be thawed by it
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        val kept = pause.suspendForSwitch()
        assertEquals("com.game", kept?.packageName)
        assertEquals(setOf("com.game"), store.packages)

        pause.sweep()
        assertEquals(listOf("freeze com.game"), gateway.calls)
        assertEquals(setOf("com.game"), store.packages)

        pause.releaseSlot("com.game")
        assertEquals(listOf("freeze com.game", "unfreeze com.game"), gateway.calls)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun aDetachedSlotStaysFrozenThroughASweep() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        assertEquals("com.game", pause.detach()?.packageName)

        pause.sweep()
        assertEquals(listOf("freeze com.game"), gateway.calls)
    }

    @Test
    fun aStreamIsNeverSuspendedForASwitch() = runTest {
        val pause = pause()
        pause.watch("com.stream", GameSource.MOONLIGHT)
        assertNull(pause.suspendForSwitch())
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun sweepKeepsWhatItCouldNotUnfreeze() = runTest {
        store.packages = setOf("com.left")
        gateway.unfreezeResult = FreezeResult.Unavailable(PrivilegedState.Connecting)
        pause().sweep()
        assertEquals(setOf("com.left"), store.packages)
    }

    @Test
    fun sweepWithNothingWrittenDownCallsNothing() = runTest {
        pause().sweep()
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun aGameStillInFrontWhenTheFreezeIsDueIsNeverFrozenAndGetsItsSoundBack() = runTest {
        // Lumen didn't come forward (or the player went straight back to the game)
        val pause = pause()
        pause.isGameInFront = { true }
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        assertTrue(gateway.calls.isEmpty())
        assertFalse(pause.paused.value)
        assertFalse(audio.held)
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun aFreezeWhoseReplyWasLostIsUnfrozenOnResume() = runTest {
        // Shizuku died (or the call hung) mid-freeze: the game may be frozen all the same, and must never stay so
        gateway.freezeResult = FreezeResult.Failed("binder died")
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        assertEquals(setOf("com.game"), store.packages)

        assertEquals(PauseResume.RESUMED, pause.resume())
        assertEquals("unfreeze com.game", gateway.calls.last())
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun aGameWithNoProcessWhenPausedIsReportedGoneOnResume() = runTest {
        gateway.freezeResult = FreezeResult.NotRunning
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        assertEquals(emptySet<String>(), store.packages)
        assertEquals(PauseResume.GONE, pause.resume())
    }

    @Test
    fun aGameLeftFrozenByAFailedEndIsSweptOnceTheBackendIsBack() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        gateway.unfreezeResult = FreezeResult.Unavailable(PrivilegedState.NotRunning)
        assertFalse(pause.end())
        assertNull(pause.game)
        assertEquals(setOf("com.game"), store.packages)

        // Shizuku is back: no longer paused, so the sweep unfreezes it
        gateway.unfreezeResult = FreezeResult.Done(1)
        pause.sweep()
        assertEquals("unfreeze com.game", gateway.calls.last())
        assertEquals(emptySet<String>(), store.packages)
    }

    @Test
    fun endDoesNotForgetAGameWatchedWhileItWasUnfreezing() = runTest {
        val pause = pause()
        pause.watch("com.game", GameSource.EMULATION)
        pause.pause()
        advanceUntilIdle()
        gateway.unfreezeGate = kotlinx.coroutines.CompletableDeferred()
        val ending = launch { pause.end() }
        runCurrent()
        // the game starts again (Resume found it gone) while the old pause is still being undone
        pause.watch("com.game", GameSource.EMULATION)
        gateway.unfreezeGate!!.complete(Unit)
        ending.join()
        assertEquals("com.game", pause.game?.packageName)
    }

    @Test
    fun endTellsTheServiceToDropItsKeyFilterEvenWhenNotPaused() = runTest {
        val pause = pause()
        var changes = 0
        pause.onChanged = { changes++ }
        pause.watch("com.game", GameSource.EMULATION)
        changes = 0
        pause.end()
        assertEquals(1, changes)
    }

    @Test
    fun presenceObserverFollowsTheWatchedGameUntilItEnds() = runTest {
        val pause = pause()
        val changes = mutableListOf<GamePause.Game?>()
        pause.onPresenceChanged = changes::add

        pause.watch("com.game", GameSource.EMULATION, title = "Example Game")
        pause.end()

        assertEquals(listOf(GamePause.Game("com.game", freezable = true, title = "Example Game"), null), changes)
    }

    @Test
    fun returnIsRequestedOnlyWhileAGameIsWatched() = runTest {
        val pause = pause()
        var requests = 0
        pause.onResumeRequested = { requests++ }
        pause.requestResume()
        assertEquals(0, requests)
        pause.watch("com.game", GameSource.EMULATION)
        pause.requestResume()
        assertEquals(1, requests)
        pause.pause()
        pause.requestResume()
        assertEquals(2, requests)
        pause.end()
        pause.requestResume()
        assertEquals(2, requests)
    }

    private inner class FakeFreezeGateway : PrivilegedGateway {
        override val state: StateFlow<PrivilegedState> =
            MutableStateFlow(PrivilegedState.Connected(ServiceInfo(2000, 1, "shizuku", 2)))
        var freezeResult: FreezeResult = FreezeResult.Done(1)
        var unfreezeResult: FreezeResult = FreezeResult.Done(1)
        val calls = mutableListOf<String>()
        var prepares = 0
        var permissionAsked = false
        var storedWhenFreezing: Set<String>? = null

        override fun start() = Unit
        override fun requestPermission() = Unit
        override suspend fun readSnapshot(): DeviceSnapshot? = null
        override fun stop() = Unit

        override suspend fun freezeApp(packageName: String): FreezeResult {
            calls += "freeze $packageName"
            storedWhenFreezing = store.packages
            return freezeResult
        }

        var unfreezeGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

        override suspend fun unfreezeApp(packageName: String): FreezeResult {
            calls += "unfreeze $packageName"
            unfreezeGate?.await()
            return unfreezeResult
        }

        override fun prepareAppFreeze() {
            prepares++
        }

        override fun requestAppFreezePermission() {
            permissionAsked = true
        }
    }

    private class MemoryFrozenPackages : FrozenPackages {
        var packages: Set<String> = emptySet()
        override fun read(): Set<String> = packages
        override fun write(packages: Set<String>) {
            this.packages = packages
        }
    }

    private class FakeAudio : PauseAudio {
        var held = false
        override fun hold() {
            held = true
        }

        override fun release() {
            held = false
        }
    }
}
