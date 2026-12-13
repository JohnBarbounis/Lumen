package dev.odinportal.lumen.home.display

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How Lumen votes the panel's refresh rate while it is in front (ADR-0011). */
enum class RefreshPolicy { DYNAMIC, ALWAYS_HIGH, ALWAYS_LOW }

data class DisplayModeSpec(val id: Int, val width: Int, val height: Int, val refreshHz: Float)

/** The slowest mode and the mode nearest 120 Hz at the current resolution. */
data class RefreshModes(val lowId: Int, val highId: Int) {
    companion object {
        /** Null when the current resolution offers a single refresh rate: there is nothing to vote. */
        fun pick(current: DisplayModeSpec, supported: List<DisplayModeSpec>): RefreshModes? {
            val sameSize = supported.filter { it.width == current.width && it.height == current.height }
            val low = sameSize.minByOrNull { it.refreshHz } ?: return null
            val high = sameSize.minByOrNull { kotlin.math.abs(it.refreshHz - 120f) } ?: return null
            val fastest = sameSize.maxOf { it.refreshHz }
            if (fastest - low.refreshHz < MIN_RATE_GAP_HZ) return null
            return RefreshModes(lowId = low.id, highId = high.id)
        }

        private const val MIN_RATE_GAP_HZ = 1f
    }
}

/** Writes `WindowManager.LayoutParams.preferredDisplayModeId`; 0 means no preference. */
fun interface RefreshWindow {
    fun setPreferredDisplayModeId(modeId: Int)
}

/**
 * Lumen's frontend refresh vote. Input and navigation clear the vote at once (the system rate, 120 Hz on the
 * Odin); after [idleDelayMillis] without either, it votes the low mode. The delay covers every interactive
 * transition (the longest, the backdrop crossfade, is 700 ms). The window is
 * written only when the wanted mode changes, and the vote is cleared whenever Lumen is not in front.
 */
class RefreshVoter(
    private val scope: CoroutineScope,
    private val window: RefreshWindow,
    private var modes: RefreshModes?,
    private val idleDelayMillis: Long = IDLE_DELAY_MILLIS,
) {
    private var active = false
    private var policy = RefreshPolicy.DYNAMIC
    private var written = NO_PREFERENCE
    private var dropJob: Job? = null

    /** The mode id currently written to the window; 0 is no preference. */
    val votedModeId: Int get() = written

    fun resume() {
        active = true
        onActivity()
    }

    /** Lumen left the foreground, or a game is starting: never leave a vote behind. */
    fun pause() {
        active = false
        cancelDrop()
        write(NO_PREFERENCE)
    }

    /**
     * Lumen's window moved to another display (the AYN Thor's second screen): the old display's mode ids mean nothing
     * there, so the vote is dropped and made again from [modes], that display's own.
     */
    fun setModes(modes: RefreshModes?) {
        if (this.modes == modes) return
        this.modes = modes
        cancelDrop()
        write(NO_PREFERENCE)
        if (active) onActivity()
    }

    fun setPolicy(policy: RefreshPolicy) {
        if (this.policy == policy) return
        this.policy = policy
        if (active) onActivity()
    }

    /** Input, or a navigation or notice change: the UI may move, so go fast and restart the drop timer. */
    fun onActivity() {
        val modes = modes ?: return
        if (!active) return
        cancelDrop()
        when (policy) {
            RefreshPolicy.ALWAYS_HIGH -> write(modes.highId)
            RefreshPolicy.ALWAYS_LOW -> write(modes.lowId)
            RefreshPolicy.DYNAMIC -> {
                write(NO_PREFERENCE)
                dropJob = scope.launch {
                    delay(idleDelayMillis)
                    dropJob = null
                    write(modes.lowId)
                }
            }
        }
    }

    private fun cancelDrop() {
        dropJob?.cancel()
        dropJob = null
    }

    private fun write(modeId: Int) {
        if (modeId == written) return
        written = modeId
        window.setPreferredDisplayModeId(modeId)
    }

    companion object {
        const val NO_PREFERENCE = 0
        const val IDLE_DELAY_MILLIS = 1_500L
    }
}
