package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.session.EndedSession
import dev.odinportal.lumen.core.settings.IdleScreenAfter
import dev.odinportal.lumen.core.settings.NoticeTime
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.sound.UiSound
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings > Notifications, the start-up sound and Spotlight's timers, as the shell honours them. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationSettingsTest {
    private fun TestScope.shell(idle: IdleController? = null): Pair<FakeShell, ShellController> {
        val shell = if (idle == null) {
            FakeShell(games = (1..3).map { fakeGame(it) }, scope = backgroundScope)
        } else {
            FakeShell(games = (1..3).map { fakeGame(it) }, scope = backgroundScope, idle = idle)
        }
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    private fun FakeShell.set(transform: (UiSettings) -> UiSettings) {
        settings.state.value = transform(settings.state.value)
    }

    private fun FakeShell.notify(transform: (NotificationSettings) -> NotificationSettings) =
        set { it.copy(notifications = transform(it.notifications)) }

    private fun FakeShell.takePlayed(): List<UiSound> = sounds.played.toList().also { sounds.played.clear() }

    private fun TestScope.advance(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun noticesStayForTheChosenNotificationTime() = runTest {
        val (shell, controller) = shell()
        controller.showNotice("Settings backed up", "", NoticeKind.DONE)
        advance(ShellController.NOTICE_MILLIS - 1)
        assertNotNull(controller.notice)
        advance(1)
        assertNull(controller.notice)
        advance(ShellController.NOTICE_GAP_MILLIS)

        // Short still keeps a notice up at least 3.5 s (user, 2026-12-07: some went too fast)
        shell.notify { it.copy(time = NoticeTime.SHORT) }
        controller.showNotice("Settings backed up", "", NoticeKind.DONE)
        advance(ShellController.NOTICE_MIN_MILLIS - 1)
        assertNotNull("Short never goes under the minimum", controller.notice)
        advance(1)
        assertNull(controller.notice)
        advance(ShellController.NOTICE_GAP_MILLIS)

        shell.notify { it.copy(time = NoticeTime.LONG) }
        controller.showNotice("Settings backed up", "", NoticeKind.DONE)
        advance(ShellController.NOTICE_MILLIS * 2 - 1)
        assertNotNull(controller.notice)
        advance(1)
        assertNull(controller.notice)
    }

    @Test
    fun theSessionCardFollowsItsSwitchAndTheNotificationTime() = runTest {
        val (shell, controller) = shell()
        shell.notify { it.copy(sessionCard = false) }
        controller.showSessionEnded(listOf(EndedSession("g1", 600_000)))
        runCurrent()
        assertNull(controller.sessionCard)
        assertTrue(shell.takePlayed().isEmpty())

        shell.notify { it.copy(sessionCard = true, time = NoticeTime.SHORT) }
        controller.showSessionEnded(listOf(EndedSession("g1", 600_000)))
        runCurrent()
        assertEquals("g1", controller.sessionCard?.gameId)
        assertEquals(listOf(UiSound.NOTIFY), shell.takePlayed())
        advance(ShellController.SESSION_CARD_MILLIS / 2)
        assertNull(controller.sessionCard)
    }

    @Test
    fun notificationSoundOffSilencesNoticesAndCardsButNotDialogs() = runTest {
        val (shell, controller) = shell()
        shell.notify { it.copy(sound = false) }
        controller.showNotice("Couldn't start Game 1", "It closed as soon as it opened.")
        controller.showSessionEnded(listOf(EndedSession("g2", 600_000)))
        shell.metadata.ingest.value = IngestState.Running(done = 0, total = 4, currentTitle = "Game 1")
        runCurrent()
        assertNotNull(controller.notice)
        assertNotNull(controller.sessionCard)
        assertNotNull(controller.downloadCard)
        assertTrue(shell.takePlayed().isEmpty())

        controller.openDialog(ShellDialog(
                icon = LumenIcon.ERROR, title = "Reset Lumen settings?", body = "", yesLabel = "Reset", noLabel = "Keep them",
                warning = true, widthSu = ShellDialog.WIDTH, onYes = {}, onNo = {},
            ),)
        assertEquals(listOf(UiSound.ALERT), shell.takePlayed())
    }

    @Test
    fun progressCardsOffMakeNoSoundWhileTheDownloadIsStillFollowed() = runTest {
        val (shell, controller) = shell()
        shell.notify { it.copy(progressCards = false) }
        shell.metadata.ingest.value = IngestState.Running(done = 1, total = 4, currentTitle = "Game 1")
        runCurrent()
        assertTrue(shell.takePlayed().isEmpty())
        // Settings' Download game media row still counts it
        assertEquals("2 of 4", controller.downloadCard?.count)

        shell.metadata.ingest.value = IngestState.Idle
        runCurrent()
        shell.notify { it.copy(progressCards = true) }
        advance(10_000)
        shell.metadata.ingest.value = IngestState.Running(done = 0, total = 4, currentTitle = "Game 1")
        runCurrent()
        assertEquals(listOf(UiSound.OPEN_PANEL), shell.takePlayed())
    }

    @Test
    fun theStartUpSoundSwitchSilencesTheChime() = runTest {
        val (shell, controller) = shell()
        shell.set { it.copy(startUpSound = false) }
        controller.playBoot()
        runCurrent()
        assertTrue(shell.takePlayed().isEmpty())
    }

    @Test
    fun theIdleScreenSettingReachesTheIdleTimer() = runTest {
        val idle = IdleController(backgroundScope, clock = { testScheduler.currentTime })
        val (shell, _) = shell(idle)
        idle.start()
        shell.set { it.copy(spotlight = SpotlightSettings(idleScreen = IdleScreenAfter.MIN_5)) }
        runCurrent()
        advance(5 * 60_000L)
        assertTrue(idle.state.value.idleScreen)

        idle.onInput()
        shell.set { it.copy(spotlight = SpotlightSettings(idleScreen = IdleScreenAfter.NEVER)) }
        runCurrent()
        advance(60 * 60_000L)
        assertFalse(idle.state.value.idleScreen)
    }
}
