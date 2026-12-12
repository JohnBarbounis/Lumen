package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.shell.DetachedGame
import dev.odinportal.lumen.home.shell.GameDeparture
import dev.odinportal.lumen.home.shell.GameFrontSignals
import dev.odinportal.lumen.home.shell.GamePausePort
import dev.odinportal.lumen.home.shell.LeftTo
import dev.odinportal.lumen.home.shell.PauseResume
import dev.odinportal.lumen.privileged.FreezeResult
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The packages Lumen has frozen, kept across a crash so the next start unfreezes them. */
interface FrozenPackages {
    fun read(): Set<String>
    fun write(packages: Set<String>)
}

/** Lumen's hold on audio focus while a game is paused behind it. */
interface PauseAudio {
    fun hold()
    fun release()
}

/**
 * Selene's GamePause for the game Lumen started (D-1, ADR-0019). Double-Home pauses it: Lumen holds audio focus and,
 * when a privileged backend can, freezes the game's processes. Resume, Close game and the game ending unfreeze it. Every
 * package is written down before it is frozen and crossed off once unfrozen; [sweep] unfreezes what an earlier run left.
 * Moonlight is never frozen: it is an online stream (Selene only mutes online games). Main thread.
 */
class GamePause(
    private val scope: CoroutineScope,
    private val gateway: PrivilegedGateway,
    private val store: FrozenPackages,
    private val audio: PauseAudio,
) : GamePausePort, GameFrontSignals {
    data class Game(
        val packageName: String,
        val freezable: Boolean,
        val title: String? = null,
        val gameId: String? = null,
    )

    private val mutex = Mutex()
    private val mutablePaused = MutableStateFlow(false)
    override val paused: StateFlow<Boolean> = mutablePaused.asStateFlow()

    override val freezesNativeChildren: Boolean get() = gateway.freezesNativeChildren

    /** The game Lumen started and still has open; null when none. */
    @Volatile
    var game: Game? = null
        private set

    /** The package this run froze (or may have: a freeze whose reply was lost) and hasn't unfrozen yet. */
    private var frozen: String? = null

    /** Packages handed off this run as background slots ([detach], [suspendForSwitch]): kept frozen, so [sweep] skips them. */
    private val keptSlots = mutableSetOf<String>()
    private var freezeJob: Job? = null

    /** The freeze of this pause found no process of the game: it was gone before Lumen came forward. */
    private var foundNoProcess = false

    override var onResumeRequested: () -> Unit = { scope.launch { resume() } }

    override var onCloseRequested: () -> Unit = {}

    /** Called when the game or the pause changes (the accessibility service re-checks its key filter). */
    var onChanged: () -> Unit = {}

    /** The game shared with optional Discord Rich Presence changed. */
    var onPresenceChanged: (Game?) -> Unit = {}

    /** Whether the game's own window is in front now (the accessibility service sees it); false when unknown. */
    var isGameInFront: () -> Boolean = { false }

    /** The game's own window came to the front ([packageName]) or left it (null): its play time counts only in front. */
    var onGameInFront: (packageName: String?) -> Unit = {}

    /** Lumen's accessibility service is running: it reports how the game leaves the front. Main thread. */
    var serviceWatching = false

    /** Since the game was last in front (or started): whether the service sent a single Home, and who took the front. */
    private var homeSent = false
    private var leftTo: LeftTo? = null

    /** The game's window has been in front since it was started (its runner may take a while to come up). */
    private var shownSinceWatch = false

    override var onGameWindowChanged: () -> Unit = {}
    override var onGameShown: () -> Unit = {}

    override fun departure(): GameDeparture? = if (serviceWatching) GameDeparture(homeSent, leftTo) else null

    override fun watch(packageName: String, source: GameSource, title: String?, gameId: String?) {
        val previous = game
        val next = Game(packageName, freezable = source != GameSource.MOONLIGHT, title = title, gameId = gameId)
        game = next
        // the game is on its way to the front: what came before is not how it leaves next
        homeSent = false
        leftTo = null
        shownSinceWatch = false
        if (previous != null && previous.packageName != packageName) {
            // a different game started: the old one is never left frozen
            mutablePaused.value = false
            foundNoProcess = false
            freezeJob?.cancel()
            audio.release()
            scope.launch { mutex.withLock { unfreezeLocked() } }
        }
        if (next.freezable) gateway.prepareAppFreeze()
        onChanged()
        onPresenceChanged(next)
    }

    /** Double-Home: Lumen is coming forward over the game. */
    fun pause() {
        val current = game ?: return
        if (mutablePaused.value) return
        mutablePaused.value = true
        foundNoProcess = false
        audio.hold()
        onChanged()
        if (!current.freezable) return
        freezeJob?.cancel()
        freezeJob = scope.launch {
            // `am freeze` is the forced freeze: a process with a binder call in flight at that moment is killed, not
            // retried. A game still drawing in front makes binder calls all the time; once Lumen is in front and the
            // game has stopped drawing, it makes almost none.
            delay(FREEZE_AFTER_MS)
            if (mutablePaused.value && game == current && isGameInFront()) {
                // Lumen never came forward (or the player went straight back): a game in front is never frozen, and
                // its sound is given back
                unpause()
                return@launch
            }
            mutex.withLock {
                if (!mutablePaused.value || game != current) return@withLock
                val pkg = current.packageName
                store.write(store.read() + pkg)
                when (val result = gateway.freezeApp(pkg)) {
                    is FreezeResult.Done -> frozen = pkg
                    // the call failed or hung: the game may be frozen all the same, so it stays written down and is
                    // unfrozen on Resume (unfreezing a game that isn't frozen does nothing)
                    is FreezeResult.Failed -> frozen = pkg
                    FreezeResult.NotRunning -> {
                        foundNoProcess = true
                        store.write(store.read() - pkg)
                    }
                    FreezeResult.Refused -> store.write(store.read() - pkg)
                    is FreezeResult.Unavailable -> {
                        store.write(store.read() - pkg)
                        if (result.state == PrivilegedState.PermissionRequired) gateway.requestAppFreezePermission()
                    }
                }
            }
        }
    }

    /** Home or the Guide button again while paused: back to the game (the shell's Resume). */
    fun requestResume() {
        if (mutablePaused.value) onResumeRequested()
    }

    override var openGames: () -> List<dev.odinportal.lumen.home.shell.SwitchTarget> = { emptyList() }
    override var onSwitchRequested: (String) -> Unit = {}
    override var runningArt: () -> String? = { null }
    override var runningGameId: () -> String? = { null }

    /** The quick panel's Switch to: the shell brings that suspended game back once Lumen is in front. */
    fun requestSwitch(gameId: String) {
        onSwitchRequested(gameId)
    }

    /** The quick panel's Close game, confirmed by the player: the shell closes the game Lumen started. */
    fun requestClose() {
        if (game != null) onCloseRequested()
    }

    override fun dissolveIntoGame(packageName: String, start: (quiet: Boolean) -> Unit) =
        GameScreenService.dissolveIntoGame(packageName, start)

    /** The game came back to the front some other way while paused: it only needs unfreezing. */
    fun resumeInPlace() {
        scope.launch { resume() }
    }

    /** The accessibility service saw the game ([gameInFront]) or another app come to the front. */
    fun frontChanged(gameInFront: Boolean) {
        val current = game ?: return
        if (gameInFront) {
            homeSent = false
            leftTo = null
            shownSinceWatch = true
            onGameShown()
        }
        onGameInFront(if (gameInFront) current.packageName else null)
    }

    /**
     * An app other than the game is in front: Lumen ([isLumen]) or another. The first one after the game is kept. Lumen
     * in front before the game ever came up is the launch itself (the runner's first windows are dialogs over Lumen's
     * screen), not the game going back to Lumen.
     */
    fun otherInFront(isLumen: Boolean) {
        if (game == null || leftTo != null) return
        if (isLumen && !shownSinceWatch) return
        leftTo = if (isLumen) LeftTo.LUMEN else LeftTo.OTHER
    }

    /** The service sent the player's single Home to the system. */
    fun homeSentToSystem() {
        if (game != null) homeSent = true
    }

    /** A window of the game changed while it is in front (not while paused, not while its launch is watched). */
    fun gameWindowChanged() {
        if (game != null && !mutablePaused.value) onGameWindowChanged()
    }

    override suspend fun resume(): PauseResume {
        val unfrozen = mutex.withLock { unfreezeLocked() }
        if (unfrozen == Unfreeze.STILL_FROZEN) return PauseResume.STILL_FROZEN
        val gone = unfrozen == Unfreeze.NO_PROCESS || foundNoProcess
        unpause()
        return if (gone) PauseResume.GONE else PauseResume.RESUMED
    }

    override suspend fun end(): Boolean {
        val ending = game
        val unfrozen = mutex.withLock { unfreezeLocked() }
        // a game started meanwhile (watch) is not the one ending
        if (game === ending) {
            game = null
            unpause()
            if (ending != null) onChanged()
            onPresenceChanged(null)
        }
        return unfrozen != Unfreeze.STILL_FROZEN
    }

    /**
     * Moves the paused game out of the active slot WITHOUT unfreezing it, so the caller can keep it suspended in the
     * background (a multi-slot Quick Resume slot) and own unfreezing it later ([releaseSlot]). The package stays written
     * down in [store] for crash recovery. Returns null (and changes nothing) unless there is a paused game this run has
     * actually frozen: a game not yet frozen can't be kept suspended reliably, so the caller ends it instead.
     */
    override suspend fun detach(): DetachedGame? {
        val current = game ?: return null
        val pkg = mutex.withLock {
            val frozenPkg = frozen ?: return@withLock null
            if (!mutablePaused.value || game !== current) return@withLock null
            freezeJob?.cancel()
            freezeJob = null
            frozen = null
            foundNoProcess = false
            game = null
            keptSlots += frozenPkg
            frozenPkg
        } ?: return null
        mutablePaused.value = false
        audio.release()
        onChanged()
        onPresenceChanged(null)
        return DetachedGame(pkg, current.title)
    }

    /**
     * Freezes the watched game now (Lumen is in front, so the game is in the background and safe to freeze) and hands it
     * off as a background slot without it having been paused first. Mirrors [detach]'s ownership transfer: the package is
     * written down for crash recovery, [game] is cleared so the next [watch] won't unfreeze it, and the caller unfreezes it
     * later via [releaseSlot]. Returns null (changing nothing) when there's no game, it isn't freezable, or the freeze is
     * refused/finds no process.
     */
    override suspend fun suspendForSwitch(): DetachedGame? {
        val current = game ?: return null
        if (!current.freezable) return null
        val pkg = mutex.withLock {
            if (game !== current) return@withLock null
            freezeJob?.cancel()
            freezeJob = null
            val name = current.packageName
            store.write(store.read() + name)
            val result = gateway.freezeApp(name)
            val kept = when (result) {
                // frozen, or the call failed but may have frozen all the same (unfrozen later on Resume, harmless if not)
                is FreezeResult.Done, is FreezeResult.Failed -> true
                FreezeResult.NotRunning, FreezeResult.Refused, is FreezeResult.Unavailable -> {
                    store.write(store.read() - name)
                    false
                }
            }
            if (!kept) return@withLock null
            frozen = null
            foundNoProcess = false
            game = null
            keptSlots += name
            name
        } ?: return null
        mutablePaused.value = false
        audio.release()
        onChanged()
        onPresenceChanged(null)
        return DetachedGame(pkg, current.title)
    }

    /** Unfreezes a background slot's package and crosses it off [store]. Safe if it is already unfrozen or gone. */
    override suspend fun releaseSlot(packageName: String) {
        mutex.withLock {
            keptSlots -= packageName
            val result = gateway.unfreezeApp(packageName)
            if (result.isSettled()) store.write(store.read() - packageName)
        }
    }

    /**
     * Unfreezes every package an earlier run (or a lost backend) left frozen, except the game paused now: that one is
     * unfrozen by its Resume.
     */
    suspend fun sweep() {
        if (store.read().isEmpty()) return
        mutex.withLock {
            val pausedNow = frozen.takeIf { mutablePaused.value }
            for (pkg in store.read() - setOfNotNull(pausedNow) - keptSlots) {
                if (gateway.unfreezeApp(pkg).isSettled()) {
                    store.write(store.read() - pkg)
                    if (pkg == frozen) frozen = null
                }
            }
        }
    }

    private fun unpause() {
        freezeJob?.cancel()
        freezeJob = null
        foundNoProcess = false
        val wasPaused = mutablePaused.value
        mutablePaused.value = false
        audio.release()
        if (wasPaused) onChanged()
    }

    private enum class Unfreeze { DONE, NO_PROCESS, STILL_FROZEN }

    /** Unfreezes what this run froze. A failed unfreeze stays written down for [sweep]. */
    private suspend fun unfreezeLocked(): Unfreeze {
        val pkg = frozen ?: return Unfreeze.DONE
        val result = gateway.unfreezeApp(pkg)
        if (!result.isSettled()) return Unfreeze.STILL_FROZEN
        frozen = null
        store.write(store.read() - pkg)
        return if (result == FreezeResult.NotRunning) Unfreeze.NO_PROCESS else Unfreeze.DONE
    }

    /** Unfrozen, or nothing left to unfreeze. */
    private fun FreezeResult.isSettled(): Boolean =
        this is FreezeResult.Done || this == FreezeResult.NotRunning || this == FreezeResult.Refused

    private companion object {
        /** Lumen is in front within a few hundred ms of double-Home; the game is frozen once it has stopped drawing. */
        const val FREEZE_AFTER_MS = 1_500L
    }
}
