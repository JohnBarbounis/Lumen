package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.sound.UiSound
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * User, 2026-12-07: two notices drew over each other. Like the PS5's, notices now queue: one on screen at a time, the
 * next only after the one up has gone, repeats dropped, at most a few waiting.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoticeQueueTest {
    private fun TestScope.shell(): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = backgroundScope)
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    private fun TestScope.advance(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    /** One notice's whole turn: its time on screen and the gap while it slides out. */
    private val turn = ShellController.NOTICE_MILLIS + ShellController.NOTICE_GAP_MILLIS

    /** User, 2026-12-07: like the PS5's PS button, View opens what a notice is about while it is up. */
    @Test
    fun viewOpensANoticesPageAndOnlyThen() = runTest {
        val (_, controller) = shell()
        controller.showNotice("SteamGridDB", "Square art needs a key", NoticeKind.INFO, open = Destination.SteamGridDbKey)
        runCurrent()
        controller.onAction(dev.odinportal.lumen.home.input.InputAction.OPTIONS, isRepeat = false)
        runCurrent()
        assertEquals(Destination.SteamGridDbKey, controller.navigator.current.destination)
        assertNull("opening it puts it away", controller.notice)
    }

    @Test
    fun aNoticeThatOpensNothingLeavesViewToTheScreen() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Portal 2", "Updated", NoticeKind.DONE)
        runCurrent()
        controller.onAction(dev.odinportal.lumen.home.input.InputAction.OPTIONS, isRepeat = false)
        runCurrent()
        assertTrue(controller.navigator.current.destination != Destination.SteamGridDbKey)
        assertEquals("Portal 2", controller.notice?.title)
    }

    @Test
    fun twoNoticesNeverShowAtOnceAndFollowInOrder() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Portal 2", "Updated", NoticeKind.DONE)
        controller.showNotice("Celeste", "Updated", NoticeKind.DONE)
        runCurrent()

        assertEquals("the first stays up, alone", "Portal 2", controller.notice?.title)
        assertEquals(listOf("Celeste"), controller.queuedNotices.map { it.title })

        advance(ShellController.NOTICE_MILLIS)
        assertNull("the first leaves before the next comes in", controller.notice)
        advance(ShellController.NOTICE_GAP_MILLIS)
        assertEquals("Celeste", controller.notice?.title)
        assertTrue(controller.queuedNotices.isEmpty())

        advance(turn)
        assertNull(controller.notice)
    }

    @Test
    fun aNoticePostedWhileOneLeavesWaitsForItToGo() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Portal 2", "Updated", NoticeKind.DONE)
        advance(ShellController.NOTICE_MILLIS)
        assertNull(controller.notice)
        controller.showNotice("Celeste", "Updated", NoticeKind.DONE)
        assertNull("not over the one still sliding out", controller.notice)
        advance(ShellController.NOTICE_GAP_MILLIS)
        assertEquals("Celeste", controller.notice?.title)
    }

    @Test
    fun theSameNoticeTwiceInARowShowsOnce() = runTest {
        val (shell, controller) = shell()
        controller.showNotice("Screenshot saved", "", NoticeKind.DONE)
        controller.showNotice("Screenshot saved", "", NoticeKind.DONE)
        controller.showNotice("Celeste", "Updated", NoticeKind.DONE)
        controller.showNotice("Celeste", "Updated", NoticeKind.DONE)
        runCurrent()

        assertEquals("Screenshot saved", controller.notice?.title)
        assertEquals(listOf("Celeste"), controller.queuedNotices.map { it.title })
        assertEquals("one sound per notice shown", listOf(UiSound.NOTIFY), shell.sounds.played.toList())
    }

    @Test
    fun theQueueKeepsOnlyTheNewest() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Up", "", NoticeKind.DONE)
        (1..5).forEach { controller.showNotice("Game $it", "Updated", NoticeKind.DONE) }
        runCurrent()

        assertEquals(ShellController.NOTICE_QUEUE_MAX, controller.queuedNotices.size)
        assertEquals(listOf("Game 3", "Game 4", "Game 5"), controller.queuedNotices.map { it.title })
    }

    @Test
    fun aTapLetsTheNextOneIn() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Portal 2", "Updated", NoticeKind.DONE)
        controller.showNotice("Celeste", "Updated", NoticeKind.DONE)
        controller.dismissNotice()
        assertNull(controller.notice)
        advance(ShellController.NOTICE_GAP_MILLIS)
        assertEquals("Celeste", controller.notice?.title)
    }

    @Test
    fun aProblemStaysALittleLonger() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Celeste", "Couldn't start")
        advance(ShellController.NOTICE_MILLIS)
        assertEquals("Celeste", controller.notice?.title)
        advance(ShellController.NOTICE_ALERT_MILLIS - ShellController.NOTICE_MILLIS)
        assertNull(controller.notice)
    }

    @Test
    fun aNoticeWithTheSameKeyReplacesTheOneUpInPlace() = runTest {
        val (_, controller) = shell()
        controller.showNotice("Checking for updates…", "", NoticeKind.INFO, key = "check")
        val first = controller.notice!!
        controller.showNotice("Lumen 1.1.0", "Up to date", NoticeKind.DONE, key = "check")

        assertEquals("Lumen 1.1.0", controller.notice?.title)
        assertEquals("the same card, no slide out and in", first.id, controller.notice?.id)
        assertTrue(controller.queuedNotices.isEmpty())
    }

    /** User, 2026-12-07: "too much text". The remaining start-up reminders are short and have no paths. */
    @Test
    fun remainingNoticesAreShort() {
        val notices = listOf(
            "SteamGridDB" to "Square art needs a key",
        )
        notices.forEach { (title, body) ->
            assertTrue("\"$body\" is at most 5 words", body.split(' ').size <= 5)
            assertTrue("no Settings path in \"$body\"", !body.contains('>'))
            assertTrue(title.split(' ').size <= 3)
        }
        assertEquals("GameNative closed it", GameExit.closedEarlyHint(dev.odinportal.lumen.core.library.GameSource.GAMENATIVE, "app.gamenative"))
    }
}
