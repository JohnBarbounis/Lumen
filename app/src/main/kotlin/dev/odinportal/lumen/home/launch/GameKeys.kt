package dev.odinportal.lumen.home.launch

import android.view.KeyEvent

/**
 * What Home, Guide and the quick panel do with the controller's keys while a game Lumen started is open (D-1, ADR-0020).
 * [GameScreenService] hands it every Home and Guide key, and every key while the panel is open; true means the key is
 * taken (the game never sees it).
 *
 * - Game in front: Home twice or Guide once opens Lumen over the game and pauses it; Home held opens the quick panel
 *   over the running game; one short Home is the system's, sent once the double-press window has passed.
 * - A PC stream (Moonlight) in front: Home twice or Guide opens the quick panel over the stream instead. Moonlight drops
 *   the stream as soon as it leaves the front, so leaving it would end the game (user, 2026-12-07); the panel keeps the
 *   stream up, and in it Guide only closes it.
 * - Lumen with a game still open: Home twice returns to it, and Home held opens the quick panel.
 *   Guide also resumes a game paused by Lumen.
 * - Panel open: it takes every key but the system's own (volume, power, recents). B closes it, Home closes it, Guide
 *   goes to Lumen. A key that was already down when the panel opened keeps going to the game, its up included, so the
 *   game never sees a button stuck down.
 *
 * Main thread. Key codes, not [KeyEvent]s, so it runs in plain unit tests.
 */
internal class GameKeys(private val clock: () -> Long, private val host: Host) {
    enum class Front { GAME, LUMEN, OTHER }

    interface Host {
        /** A game Lumen started is open. */
        fun hasGame(): Boolean
        fun isPaused(): Boolean
        fun front(): Front

        /** Selene's GoHomeFromGuide: Lumen comes forward over the game, which pauses. */
        fun enterLumen()

        /** Back to the open game (the shell's Resume). */
        fun requestResume()

        /** The player's single Home, for the system. */
        fun sendSystemHome()

        /** Lumen does the device's accidental-Home protection now ([HomeButtonGuard]): a lone Home tap is swallowed. */
        fun swallowsSingleHome(): Boolean = false

        /** A Home press that may be a lone tap, with [swallowsSingleHome]: the player is told at once how to reach Lumen. */
        fun singleHomeSwallowed() = Unit

        /** A Home press while Lumen covers a paused game: the player is told how to resume it. */
        fun pausedGameHomeSwallowed() = Unit

        /** The second Home came (or the hold opened the panel): the hint from a swallowed Home goes. */
        fun dismissHomeHint() = Unit

        /** Shows the quick panel; false when it can't be shown now (a loading screen is up, say). */
        fun openPanel(): Boolean

        /** The game is a stream that ends when it leaves the front (Moonlight): it stays in front, under the panel. */
        fun isStream(): Boolean = false

        /** Shows the quick panel over Lumen itself (Home held with Lumen in front); false when it can't. */
        fun openPanelOverLumen(): Boolean = false

        /** A Home tap with Lumen in front, for the system (Lumen's own Home); no game is told of it. */
        fun lumenHome() = sendSystemHome()

        /** Calls [tick] after [delayMillis], replacing any earlier call still waiting. */
        fun schedule(delayMillis: Long)
        fun cancelSchedule()
    }

    /** The open quick panel. */
    interface Panel {
        /** A controller key for the panel ([KeyEvent.ACTION_DOWN] or [KeyEvent.ACTION_UP]). */
        fun onKey(keyCode: Int, action: Int, repeatCount: Int)

        /** Volume went to the system: the panel reads it again. */
        fun systemKeyPassed()

        fun passKeyToInput(keyCode: Int): Boolean = false

        /**
         * Removes the panel: a short fade, or at once when [immediately] (Lumen's guide fade pictures the screen next).
         * It calls [panelClosed] as soon as it no longer takes keys.
         */
        fun close(immediately: Boolean = false)
    }

    private val home = DoubleHomeDetector(clock)
    private var pendingHomeFront: Front? = null
    private var homeGuarded = false

    /** Key codes whose down was taken: their repeats and up are taken too. */
    private val takenKeys = mutableSetOf<Int>()
    private var enteredLumenAt = 0L

    /** The open quick panel; it gets keys first. */
    var panel: Panel? = null
        private set

    val panelOpen: Boolean get() = panel != null

    /** The open panel was opened over Lumen, not a game: Lumen in front is where it belongs. */
    var panelOverLumen: Boolean = false
        private set

    /** When Home went down with Lumen in front (held, it opens the panel; a tap is Lumen's Home); null when it isn't down. */
    private var lumenHomeAt: Long? = null

    fun onKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        panel?.let { return panelKey(it, keyCode, action, repeatCount) }
        if (keyCode == KeyEvent.KEYCODE_HOME || keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return pauseKey(keyCode, action, repeatCount)
        // the rest of a press the panel took before it closed: the game never gets half of it
        if (keyCode in takenKeys) {
            if (action == KeyEvent.ACTION_UP) takenKeys.remove(keyCode)
            return true
        }
        return false
    }

    /** Called back after [Host.schedule]: a lone Home goes to the system, a held one opens the panel. */
    fun tick() {
        lumenHomeAt?.let { at ->
            val left = at + DoubleHomeDetector.HOLD_MILLIS - clock()
            if (left > 0L) {
                host.schedule(left)
                return
            }
            lumenHomeAt = null
            if (host.openPanelOverLumen()) panelOverLumen = true else host.lumenHome()
            return
        }
        if (home.expire()) {
            sendPendingHome()
            return
        }
        val toHold = home.millisToHold()
        if (toHold == null) {
            // up before its window ended (a long one, with the protection on): look again when it ends
            home.millisToExpire()?.let(host::schedule)
            return
        }
        if (toHold > 0L) {
            host.schedule(toHold)
            return
        }
        if (!home.holdExpired()) return
        val front = host.front()
        val canOpen = pendingHomeFront == Front.GAME && host.hasGame() && !host.isPaused() && front == Front.GAME
        val canOpenOverLumen = pendingHomeFront == Front.LUMEN && host.hasGame() && front == Front.LUMEN
        if (homeGuarded) host.dismissHomeHint()
        val opened = when {
            canOpen -> host.openPanel()
            canOpenOverLumen -> host.openPanelOverLumen().also { if (it) panelOverLumen = true }
            else -> false
        }
        if (!opened) {
            if (pendingHomeFront == Front.LUMEN) host.lumenHome() else host.sendSystemHome()
        }
        pendingHomeFront = null
        homeGuarded = false
    }

    /** The panel is up: it takes keys from now on. */
    fun panelOpened(open: Panel) {
        panel = open
    }

    /** The panel no longer takes keys (closed, or removed because the game left the front). */
    fun panelClosed(closed: Panel) {
        if (panel === closed) {
            panel = null
            panelOverLumen = false
        }
    }

    /** The panel's Home, or Guide while it is open: Lumen over the paused game (over Lumen, the panel just goes). */
    fun goToLumen() {
        val overLumen = panelOverLumen
        panel?.close(immediately = true)
        if (!overLumen) enterLumen()
    }

    /**
     * The game Lumen started is no longer open: a single Home still waiting is the player's and is never swallowed. A
     * panel over Lumen and a Home held in Lumen are no game's, so they stay.
     */
    fun gameGone() {
        if (!panelOverLumen) panel?.close()
        if (home.cancel()) {
            host.cancelSchedule()
            if (pendingHomeFront == Front.LUMEN) host.lumenHome() else host.sendSystemHome()
            pendingHomeFront = null
            homeGuarded = false
        }
    }

    private fun panelKey(open: Panel, keyCode: Int, action: Int, repeatCount: Int): Boolean {
        if (action == KeyEvent.ACTION_UP) {
            if (!takenKeys.remove(keyCode)) return false
            if (keyCode != KeyEvent.KEYCODE_HOME && keyCode != KeyEvent.KEYCODE_BUTTON_MODE) open.onKey(keyCode, action, 0)
            return true
        }
        if (action != KeyEvent.ACTION_DOWN) return false
        if (keyCode in SYSTEM_KEYS) {
            if (keyCode == KeyEvent.KEYCODE_APP_SWITCH) open.close() else open.systemKeyPassed()
            return false
        }
        if (repeatCount > 0) {
            if (keyCode !in takenKeys) return false
            if (keyCode != KeyEvent.KEYCODE_HOME && keyCode != KeyEvent.KEYCODE_BUTTON_MODE) open.onKey(keyCode, action, repeatCount)
            return true
        }
        if (keyCode !in takenKeys && open.passKeyToInput(keyCode)) return false
        takenKeys += keyCode
        when (keyCode) {
            KeyEvent.KEYCODE_HOME -> open.close()
            KeyEvent.KEYCODE_BUTTON_MODE -> if (host.isStream()) open.close() else goToLumen()
            else -> open.onKey(keyCode, action, 0)
        }
        return true
    }

    /**
     * Which app is in front when the key comes decides: the game Lumen started (Home twice or Guide pauses it, Home held
     * opens the panel), Lumen over an open game (Home twice returns to it), or anything else (the key is the system's).
     */
    private fun pauseKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        if (action == KeyEvent.ACTION_UP) {
            val taken = takenKeys.remove(keyCode)
            if (keyCode == KeyEvent.KEYCODE_HOME && lumenHomeAt != null) {
                // up before the hold: Lumen's own Home, as the press would have been
                lumenHomeAt = null
                host.cancelSchedule()
                host.lumenHome()
                return taken
            }
            if (keyCode == KeyEvent.KEYCODE_HOME && home.release()) {
                // held past the double-press window, not long enough to be a hold: the system's Home (or, with Lumen
                // doing the accidental-Home protection, a lone press swallowed)
                host.cancelSchedule()
                sendPendingHome()
            }
            return taken
        }
        if (action != KeyEvent.ACTION_DOWN) return false
        if (repeatCount > 0) return keyCode in takenKeys
        val now = clock()
        if (keyCode == KeyEvent.KEYCODE_HOME && lumenHomeHolds(now)) {
            // Quick settings in Lumen too (user, 2026-12-10): held it opens the panel, a tap is Home as always
            lumenHomeAt = now
            host.schedule(DoubleHomeDetector.HOLD_MILLIS)
            takenKeys += keyCode
            return true
        }
        if (!host.hasGame()) return false
        val front = host.front()
        if (pendingHomeFront != null && pendingHomeFront != front && home.cancel()) {
            host.cancelSchedule()
            sendPendingHome()
        }
        val taken = when {
            // the rest of the press that just opened Lumen (the device may send Home and Guide together)
            enteredLumenAt != 0L && now - enteredLumenAt < ENTER_GUARD_MS -> true
            front == Front.LUMEN && keyCode == KeyEvent.KEYCODE_HOME -> when (
                home.press(guarded = host.isPaused() && host.swallowsSingleHome())
            ) {
                DoubleHomeDetector.Press.FIRST -> {
                    pendingHomeFront = Front.LUMEN
                    homeGuarded = host.isPaused() && host.swallowsSingleHome()
                    host.schedule(home.millisToNextCheck())
                    if (homeGuarded) host.pausedGameHomeSwallowed()
                    true
                }
                DoubleHomeDetector.Press.SECOND -> {
                    returnToGame()
                    true
                }
            }
            host.isPaused() && (front == Front.LUMEN || front == Front.GAME) -> {
                returnToGame()
                true
            }
            front != Front.GAME -> false
            keyCode == KeyEvent.KEYCODE_BUTTON_MODE -> {
                pauseOrPanel()
                true
            }
            home.press(guarded = host.swallowsSingleHome()) == DoubleHomeDetector.Press.FIRST -> {
                pendingHomeFront = Front.GAME
                homeGuarded = host.swallowsSingleHome()
                host.schedule(home.millisToNextCheck())
                // the hint shows now, not once the double-press window has passed
                if (host.swallowsSingleHome()) host.singleHomeSwallowed()
                true
            }
            else -> {
                pauseOrPanel()
                true
            }
        }
        if (taken) takenKeys += keyCode
        return taken
    }

    /** Home twice or Guide: Lumen over the paused game, or for a stream the panel over it (Lumen only if it can't show). */
    private fun pauseOrPanel() {
        if (host.swallowsSingleHome()) host.dismissHomeHint()
        if (host.isStream()) {
            host.cancelSchedule()
            home.reset()
            pendingHomeFront = null
            homeGuarded = false
            enteredLumenAt = clock()
            if (host.openPanel()) return
        }
        enterLumen()
    }

    /**
      * With no game, Home in Lumen only waits to see whether it is held, unless it just opened Lumen.
     */
    private fun lumenHomeHolds(now: Long): Boolean {
        if (host.front() != Front.LUMEN) return false
        if (enteredLumenAt != 0L && now - enteredLumenAt < ENTER_GUARD_MS) return false
        return !host.hasGame()
    }

    private fun sendPendingHome() {
        if (!homeGuarded) {
            if (pendingHomeFront == Front.LUMEN) host.lumenHome() else host.sendSystemHome()
        }
        pendingHomeFront = null
        homeGuarded = false
    }

    private fun returnToGame() {
        host.cancelSchedule()
        home.reset()
        pendingHomeFront = null
        homeGuarded = false
        host.dismissHomeHint()
        host.requestResume()
    }

    private fun enterLumen() {
        host.cancelSchedule()
        home.reset()
        pendingHomeFront = null
        homeGuarded = false
        enteredLumenAt = clock()
        host.enterLumen()
    }

    companion object {
        /** Presses this soon after Lumen was opened belong to the same press. */
        const val ENTER_GUARD_MS = 300L

        /** Keys the panel leaves to the system: volume and power work as always; recents closes the panel. */
        val SYSTEM_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_SLEEP,
            KeyEvent.KEYCODE_WAKEUP,
            KeyEvent.KEYCODE_APP_SWITCH,
        )
    }
}
