package dev.odinportal.lumen.home.launch

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeKeyRepeaterTest {
    @Test
    fun heldVolumeKeyRepeatsUntilKeyUp() {
        val fixture = Fixture()
        fixture.repeater.onKey(VolumeKeyAction.RAISE, KeyEvent.ACTION_DOWN, repeatCount = 0)
        assertEquals(listOf(VolumeKeyAction.RAISE), fixture.adjustments)
        assertEquals(VolumeKeyRepeater.INITIAL_REPEAT_DELAY_MS, fixture.delay)

        fixture.runRepeat()
        fixture.runRepeat()
        assertEquals(listOf(VolumeKeyAction.RAISE, VolumeKeyAction.RAISE, VolumeKeyAction.RAISE), fixture.adjustments)
        assertEquals(VolumeKeyRepeater.REPEAT_INTERVAL_MS, fixture.delay)

        val pending = fixture.scheduled
        fixture.repeater.onKey(VolumeKeyAction.RAISE, KeyEvent.ACTION_UP, repeatCount = 0)
        assertNull(fixture.scheduled)
        pending?.run()
        assertEquals(3, fixture.adjustments.size)
    }

    @Test
    fun nativeRepeatEventsReplaceTheFallbackTimer() {
        val fixture = Fixture()
        fixture.repeater.onKey(VolumeKeyAction.LOWER, KeyEvent.ACTION_DOWN, repeatCount = 0)
        val pending = fixture.scheduled

        fixture.repeater.onKey(VolumeKeyAction.LOWER, KeyEvent.ACTION_DOWN, repeatCount = 1)

        assertEquals(listOf(VolumeKeyAction.LOWER, VolumeKeyAction.LOWER), fixture.adjustments)
        assertNull(fixture.scheduled)
        pending?.run()
        assertEquals(2, fixture.adjustments.size)
    }

    @Test
    fun muteDoesNotRepeatWhileHeld() {
        val fixture = Fixture()
        fixture.repeater.onKey(VolumeKeyAction.TOGGLE_MUTE, KeyEvent.ACTION_DOWN, repeatCount = 0)
        fixture.repeater.onKey(VolumeKeyAction.TOGGLE_MUTE, KeyEvent.ACTION_DOWN, repeatCount = 1)

        assertEquals(listOf(VolumeKeyAction.TOGGLE_MUTE), fixture.adjustments)
        assertNull(fixture.scheduled)
    }

    private class Fixture {
        val adjustments = mutableListOf<VolumeKeyAction>()
        var scheduled: Runnable? = null
        var delay: Long? = null

        val repeater = VolumeKeyRepeater(
            schedule = { task, wait -> scheduled = task; delay = wait },
            cancelCallback = { task -> if (scheduled === task) { scheduled = null; delay = null } },
            adjust = { action -> adjustments.add(action) },
        )

        fun runRepeat() {
            val task = scheduled ?: error("No repeat is scheduled")
            scheduled = null
            task.run()
        }
    }
}
