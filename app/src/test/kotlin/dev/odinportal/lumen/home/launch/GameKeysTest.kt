package dev.odinportal.lumen.home.launch

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key routing for Home, Guide and the in-game quick panel (D-1, ADR-0020): what is taken from the game and what isn't. */
class GameKeysTest {
    private var now = 10_000L
    private val host = FakeHost()
    private val keys = GameKeys({ now }, host)

    private inner class FakeHost : GameKeys.Host {
        var game = true
        var paused = false
        var front = GameKeys.Front.GAME
        var canShowPanel = true
        var stream = false
        var guarding = false
        val calls = mutableListOf<String>()
        var scheduledAt: Long? = null
        val panel = FakePanel()

        override fun hasGame() = game
        override fun isPaused() = paused
        override fun front() = front
        override fun isStream() = stream
        override fun enterLumen() {
            calls += "lumen"
        }
        override fun requestResume() {
            calls += "resume"
        }
        override fun sendSystemHome() {
            calls += "home"
        }
        override fun swallowsSingleHome() = guarding
        override fun singleHomeSwallowed() {
            calls += "swallowed"
        }
        override fun pausedGameHomeSwallowed() {
            calls += "resume hint"
        }
        override fun dismissHomeHint() {
            calls += "hint gone"
        }
        override fun openPanel(): Boolean {
            if (!canShowPanel) return false
            calls += "panel"
            keys.panelOpened(panel)
            return true
        }
        override fun schedule(delayMillis: Long) {
            scheduledAt = now + delayMillis
        }
        var canShowOverLumen = true
        override fun openPanelOverLumen(): Boolean {
            if (!canShowOverLumen) return false
            calls += "panel over lumen"
            keys.panelOpened(panel)
            return true
        }
        override fun lumenHome() {
            calls += "lumen home"
        }
        override fun cancelSchedule() {
            scheduledAt = null
        }
    }

    private inner class FakePanel : GameKeys.Panel {
        val keysSeen = mutableListOf<String>()
        var closed = 0
        var systemKeys = 0
        var keyboardVisible = false

        override fun onKey(keyCode: Int, action: Int, repeatCount: Int) {
            keysSeen += "$keyCode ${if (action == KeyEvent.ACTION_DOWN) "down" else "up"}${if (repeatCount > 0) " repeat" else ""}"
        }
        override fun systemKeyPassed() {
            systemKeys++
        }
        override fun passKeyToInput(keyCode: Int) = keyboardVisible && keyCode != KeyEvent.KEYCODE_HOME
        override fun close(immediately: Boolean) {
            closed++
            keys.panelClosed(this)
        }
    }

    private fun down(code: Int, repeat: Int = 0) = keys.onKey(code, KeyEvent.ACTION_DOWN, repeat)
    private fun up(code: Int) = keys.onKey(code, KeyEvent.ACTION_UP, 0)

    @Test
    fun keyboardReceivesControllerKeysWithoutLosingAnAlreadyTakenRelease() {
        keys.panelOpened(host.panel)
        assertTrue(down(KeyEvent.KEYCODE_BUTTON_A))
        host.panel.keyboardVisible = true
        assertTrue(up(KeyEvent.KEYCODE_BUTTON_A))
        assertFalse(down(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(up(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(down(KeyEvent.KEYCODE_BACK))
        assertFalse(up(KeyEvent.KEYCODE_BACK))
        assertTrue(down(KeyEvent.KEYCODE_HOME))
    }

    /** Moves the clock on, running the host's scheduled tick when it comes due. */
    private fun advance(millis: Long) {
        val end = now + millis
        while (true) {
            val at = host.scheduledAt ?: break
            if (at > end) break
            now = at
            host.scheduledAt = null
            keys.tick()
        }
        now = end
    }

    private fun tap(code: Int, heldMillis: Long = 60): Pair<Boolean, Boolean> {
        val d = down(code)
        advance(heldMillis)
        return d to up(code)
    }

    /**
     * Lumen doing the device's accidental-Home protection: a tap is swallowed, twice is Lumen, held is the panel. The hint
     * shows at the press, not after the double-press window (user, 2026-12-10: "theres a delay"), and goes when Lumen or
     * the panel opens.
     */
    @Test
    fun withLumenGuardingHomeATapIsSwallowedTwiceIsLumenAndHeldIsThePanel() {
        host.guarding = true
        tap(KeyEvent.KEYCODE_HOME)
        assertEquals("the hint shows at once", listOf("swallowed"), host.calls)
        advance(DoubleHomeDetector.GUARDED_WINDOW_MILLIS)
        assertEquals("nothing is owed to the system", listOf("swallowed"), host.calls)

        host.calls.clear()
        tap(KeyEvent.KEYCODE_HOME)
        tap(KeyEvent.KEYCODE_HOME)
        advance(1_000)
        assertEquals(listOf("swallowed", "hint gone", "lumen"), host.calls)

        host.calls.clear()
        host.paused = false
        down(KeyEvent.KEYCODE_HOME)
        advance(2_000)
        assertEquals(listOf("swallowed", "hint gone", "panel"), host.calls)
    }

    /**
     * With the protection on, the second press still counts after the player has read the hint (user, 2026-12-10: "i read
     * it for a bit, then i press again so it registers"); without it the window stays short, so Home isn't held up.
     */
    @Test
    fun withLumenGuardingHomeASlowSecondPressStillGoesToLumen() {
        host.guarding = true
        tap(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.GUARDED_WINDOW_MILLIS - 200)
        tap(KeyEvent.KEYCODE_HOME)
        assertEquals(listOf("swallowed", "hint gone", "lumen"), host.calls)

        host.calls.clear()
        host.paused = false
        host.guarding = false
        advance(1_000)
        tap(KeyEvent.KEYCODE_HOME)
        advance(1_000)
        assertEquals(listOf("home"), host.calls)
    }

    /** A PC stream ends when Moonlight leaves the front: Home twice opens the panel over it, never Lumen (user, 2026-12-07). */
    @Test
    fun homeTwiceOnAStreamOpensThePanelOverItInsteadOfLumen() {
        host.stream = true
        tap(KeyEvent.KEYCODE_HOME)
        tap(KeyEvent.KEYCODE_HOME)
        advance(1_000)

        assertEquals(listOf("panel"), host.calls)
        assertTrue(keys.panelOpen)
    }

    @Test
    fun guideOnAStreamOpensThePanelAndGuideAgainOnlyClosesIt() {
        host.stream = true
        tap(KeyEvent.KEYCODE_BUTTON_MODE)
        assertEquals(listOf("panel"), host.calls)

        advance(1_000)
        tap(KeyEvent.KEYCODE_BUTTON_MODE)
        assertEquals(listOf("panel"), host.calls)
        assertEquals(1, host.panel.closed)
    }

    @Test
    fun aStreamWhosePanelCantShowStillReachesLumen() {
        host.stream = true
        host.canShowPanel = false
        tap(KeyEvent.KEYCODE_HOME)
        tap(KeyEvent.KEYCODE_HOME)

        assertEquals(listOf("lumen"), host.calls)
    }

    private fun openPanel() {
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        assertTrue(keys.panelOpen)
    }

    @Test
    fun holdingHomeOpensThePanelAndSendsNoHome() {
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        advance(DoubleHomeDetector.HOLD_MILLIS - 1)
        assertEquals(emptyList<String>(), host.calls)
        advance(1)
        assertEquals(listOf("panel"), host.calls)
        assertTrue(keys.panelOpen)
        // the system's own repeats and the up of that press are taken, and don't close the panel
        assertTrue(down(KeyEvent.KEYCODE_HOME, repeat = 1))
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        assertTrue(keys.panelOpen)
        advance(2_000)
        assertEquals(listOf("panel"), host.calls)
    }

    @Test
    fun aShortHomeIsStillTheSystemsOnceTheWindowPasses() {
        val (downTaken, upTaken) = tap(KeyEvent.KEYCODE_HOME)
        assertTrue(downTaken)
        assertTrue(upTaken)
        advance(DoubleHomeDetector.WINDOW_MILLIS)
        assertEquals(listOf("home"), host.calls)
        assertFalse(keys.panelOpen)
    }

    @Test
    fun aHomeLetGoBetweenTheWindowAndTheHoldIsTheSystemsAtOnce() {
        down(KeyEvent.KEYCODE_HOME)
        advance(400)
        assertEquals(emptyList<String>(), host.calls)
        up(KeyEvent.KEYCODE_HOME)
        assertEquals(listOf("home"), host.calls)
        advance(1_000)
        assertEquals(listOf("home"), host.calls)
    }

    @Test
    fun homeTwiceStillOpensLumenAndGuideToo() {
        tap(KeyEvent.KEYCODE_HOME)
        advance(100)
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        assertEquals(listOf("lumen"), host.calls)
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        advance(1_000)
        assertEquals(listOf("lumen"), host.calls)

        host.calls.clear()
        advance(1_000)
        assertTrue(down(KeyEvent.KEYCODE_BUTTON_MODE))
        assertEquals(listOf("lumen"), host.calls)
    }

    @Test
    fun homeTwiceFromLumenResumesThePausedGame() {
        host.paused = true
        host.front = GameKeys.Front.LUMEN
        assertTrue(tap(KeyEvent.KEYCODE_HOME).first)
        assertEquals(emptyList<String>(), host.calls)

        advance(100)
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        assertEquals(listOf("hint gone", "resume"), host.calls)
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        advance(1_000)
        assertEquals(listOf("hint gone", "resume"), host.calls)
    }

    @Test
    fun homeTwiceFromLumenReturnsToTheRunningGame() {
        host.front = GameKeys.Front.LUMEN
        tap(KeyEvent.KEYCODE_HOME)
        tap(KeyEvent.KEYCODE_HOME)
        advance(1_000)
        assertEquals(listOf("hint gone", "resume"), host.calls)
    }

    @Test
    fun homeInLumenWithARunningGameStillSupportsSinglePressAndHold() {
        host.front = GameKeys.Front.LUMEN
        host.guarding = true
        tap(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.WINDOW_MILLIS)
        assertEquals(listOf("lumen home"), host.calls)

        host.calls.clear()
        down(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertEquals(listOf("panel over lumen"), host.calls)
    }

    @Test
    fun aGameDisappearingDuringALumenHomePressDoesNotResumeIt() {
        host.front = GameKeys.Front.LUMEN
        tap(KeyEvent.KEYCODE_HOME)
        host.game = false
        keys.gameGone()
        tap(KeyEvent.KEYCODE_HOME)
        advance(1_000)
        assertEquals(listOf("lumen home", "lumen home"), host.calls)
    }

    @Test
    fun homePressesOnDifferentForegroundAppsDoNotFormADoublePress() {
        tap(KeyEvent.KEYCODE_HOME)
        host.front = GameKeys.Front.LUMEN
        tap(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.WINDOW_MILLIS)
        assertEquals(listOf("home", "lumen home"), host.calls)
    }

    @Test
    fun aHomeHoldDoesNotOpenThePanelOnAnotherForegroundApp() {
        down(KeyEvent.KEYCODE_HOME)
        host.front = GameKeys.Front.LUMEN
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertEquals(listOf("home"), host.calls)
        assertFalse(keys.panelOpen)
    }

    @Test
    fun guideInLumenDoesNotResumeAnUnpausedGame() {
        host.front = GameKeys.Front.LUMEN
        assertFalse(down(KeyEvent.KEYCODE_BUTTON_MODE))
        assertFalse(up(KeyEvent.KEYCODE_BUTTON_MODE))
        assertTrue(host.calls.isEmpty())
    }

    @Test
    fun aSingleHomeFromLumenDoesNotResumeThePausedGame() {
        host.paused = true
        host.front = GameKeys.Front.LUMEN
        tap(KeyEvent.KEYCODE_HOME)
        assertEquals(emptyList<String>(), host.calls)

        advance(DoubleHomeDetector.WINDOW_MILLIS)
        assertEquals(listOf("lumen home"), host.calls)
    }

    @Test
    fun aGuardedHomeFromLumenExplainsHowToResumeThePausedGame() {
        host.paused = true
        host.front = GameKeys.Front.LUMEN
        host.guarding = true
        tap(KeyEvent.KEYCODE_HOME)
        assertEquals(listOf("resume hint"), host.calls)

        advance(100)
        tap(KeyEvent.KEYCODE_HOME)
        assertEquals(listOf("resume hint", "hint gone", "resume"), host.calls)
    }

    @Test
    fun holdingHomeInLumenOverThePausedGameOpensQuickSettings() {
        host.paused = true
        host.front = GameKeys.Front.LUMEN
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertEquals(listOf("panel over lumen"), host.calls)
        assertTrue(keys.panelOpen)
        assertTrue(keys.panelOverLumen)
    }

    @Test
    fun aHoldThatCantShowThePanelIsTheSystemsHome() {
        host.canShowPanel = false
        down(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertEquals(listOf("home"), host.calls)
        assertFalse(keys.panelOpen)
    }

    @Test
    fun withAnotherAppInFrontHomeIsNeverTaken() {
        host.front = GameKeys.Front.OTHER
        assertFalse(down(KeyEvent.KEYCODE_HOME))
        assertFalse(up(KeyEvent.KEYCODE_HOME))
        assertFalse(down(KeyEvent.KEYCODE_DPAD_DOWN))
    }

    @Test
    fun withThePanelClosedTheGameGetsEveryOtherKey() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK)) {
            assertFalse(down(code))
            assertFalse(up(code))
        }
    }

    @Test
    fun whileOpenNoControllerKeyReachesTheGame() {
        openPanel()
        val controller = listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        )
        for (code in controller) {
            assertTrue("down $code", down(code))
            assertTrue("repeat $code", down(code, repeat = 1))
            assertTrue("up $code", up(code))
        }
        assertTrue(keys.panelOpen)
        assertEquals("${KeyEvent.KEYCODE_DPAD_UP} down", host.panel.keysSeen.first())
        assertTrue("${KeyEvent.KEYCODE_DPAD_UP} down repeat" in host.panel.keysSeen)
        assertTrue("${KeyEvent.KEYCODE_BUTTON_A} up" in host.panel.keysSeen)
    }

    @Test
    fun bGoesToThePanelWhichClosesItself() {
        openPanel()
        assertTrue(down(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(listOf("${KeyEvent.KEYCODE_BUTTON_B} down"), host.panel.keysSeen)
        host.panel.close()
        assertFalse(keys.panelOpen)
        // the up of the press that closed it is still taken: the game never gets half a press
        assertTrue(up(KeyEvent.KEYCODE_BUTTON_B))
        assertFalse(down(KeyEvent.KEYCODE_BUTTON_B))
    }

    @Test
    fun homeClosesThePanelAndIsNotTheSystemsHome() {
        openPanel()
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        assertEquals(1, host.panel.closed)
        assertFalse(keys.panelOpen)
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        advance(1_000)
        assertEquals(listOf("panel"), host.calls)
    }

    @Test
    fun guideWhileOpenGoesToLumen() {
        openPanel()
        assertTrue(down(KeyEvent.KEYCODE_BUTTON_MODE))
        assertEquals(1, host.panel.closed)
        assertEquals(listOf("panel", "lumen"), host.calls)
        assertTrue(up(KeyEvent.KEYCODE_BUTTON_MODE))
    }

    @Test
    fun volumeAndPowerStayTheSystemsAndRecentsClosesThePanel() {
        openPanel()
        assertFalse(down(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(up(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(down(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertFalse(down(KeyEvent.KEYCODE_POWER))
        assertEquals(3, host.panel.systemKeys)
        assertTrue(keys.panelOpen)
        assertFalse(down(KeyEvent.KEYCODE_APP_SWITCH))
        assertFalse(keys.panelOpen)
    }

    @Test
    fun aKeyAlreadyDownWhenThePanelOpenedKeepsItsUpForTheGame() {
        // A held in the game, then Home held to open the panel
        assertFalse(down(KeyEvent.KEYCODE_BUTTON_A))
        openPanel()
        assertFalse(up(KeyEvent.KEYCODE_BUTTON_A))
        assertFalse(down(KeyEvent.KEYCODE_BUTTON_A, repeat = 3))
        assertTrue(host.panel.keysSeen.isEmpty())
    }

    @Test
    fun thePanelsHomeGoesToLumen() {
        openPanel()
        keys.goToLumen()
        assertFalse(keys.panelOpen)
        assertEquals(listOf("panel", "lumen"), host.calls)
        // the rest of that press (the device may send Home with it) is not a second press
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        assertEquals(listOf("panel", "lumen"), host.calls)
    }

    @Test
    fun theGameGoingAwayClosesThePanelAndGivesBackAnOwedHome() {
        openPanel()
        host.game = false
        keys.gameGone()
        assertFalse(keys.panelOpen)
        assertEquals(listOf("panel"), host.calls)

        host.game = true
        tap(KeyEvent.KEYCODE_HOME)
        host.game = false
        keys.gameGone()
        assertEquals(listOf("panel", "home"), host.calls)
        assertNull(host.scheduledAt)
    }

    /** Quick settings in Lumen too (user, 2026-12-10): Home held there opens the panel over Lumen, a tap is Lumen's Home. */
    @Test
    fun withLumenInFrontHomeHeldOpensThePanelAndATapIsHome() {
        host.game = false
        host.front = GameKeys.Front.LUMEN
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        advance(80)
        assertTrue(up(KeyEvent.KEYCODE_HOME))
        assertEquals(listOf("lumen home"), host.calls)
        advance(1_000)
        assertEquals("nothing more once it is up", listOf("lumen home"), host.calls)

        host.calls.clear()
        assertTrue(down(KeyEvent.KEYCODE_HOME))
        advance(DoubleHomeDetector.HOLD_MILLIS)
        assertEquals(listOf("panel over lumen"), host.calls)
        assertTrue(keys.panelOverLumen)
        assertTrue("the rest of the press is the panel's", up(KeyEvent.KEYCODE_HOME))

        // no game to leave: the window changes that say so leave the panel alone, and Guide only closes it
        keys.gameGone()
        assertTrue(keys.panelOpen)
        down(KeyEvent.KEYCODE_BUTTON_MODE)
        assertEquals(1, host.panel.closed)
        assertFalse(keys.panelOverLumen)
        assertEquals(listOf("panel over lumen"), host.calls)
    }

    @Test
    fun withLumenInFrontAHoldThatCantShowThePanelIsHome() {
        host.game = false
        host.front = GameKeys.Front.LUMEN
        host.canShowOverLumen = false
        down(KeyEvent.KEYCODE_HOME)
        advance(DoubleHomeDetector.HOLD_MILLIS)
        up(KeyEvent.KEYCODE_HOME)
        assertEquals(listOf("lumen home"), host.calls)
    }
}
