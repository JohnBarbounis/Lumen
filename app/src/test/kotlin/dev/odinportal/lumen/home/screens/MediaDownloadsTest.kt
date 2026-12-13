package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.metadata.IngestPolicy
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.fakes.FakeMediaStorage
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.DIALOG_TAG
import dev.odinportal.lumen.home.ui.DOWNLOAD_CARD_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class MediaDownloadsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun start(downloads: MediaDownloads?) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, mediaStorage = FakeMediaStorage(downloads))
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        // (the pure copy and layout tests start no shell)
        if (!::router.isInitialized) return
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun afterGuard() {
        shell.now += 1_000
    }

    private val unanswered = MediaDownloads(consent = MediaConsent.UNASKED)

    private val downloads: MediaDownloads get() = shell.mediaStorage.state.value!!

    /** A fresh install (no stored choice) downloads at once: no question on the first home, the library is fetched. */
    @Test
    fun aFreshInstallDownloadsWithoutAsking() {
        start(MediaDownloads())

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
        assertNull(controller.dialog)
        compose.onNodeWithTag(DIALOG_TAG).assertDoesNotExist()
        assertEquals(listOf("g1", "g2", "g3"), shell.metadata.ingestRequests.single().toList())
    }

    /** Not now (or Stop downloads) chosen before stays: nothing is fetched and nothing asks. */
    @Test
    fun aStoredNotNowStaysOff() {
        start(MediaDownloads(consent = MediaConsent.NOT_NOW))

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
        assertNull(controller.dialog)
        assertTrue(shell.metadata.ingestRequests.isEmpty())
    }

    /** An older install that never answered is still asked once on the first home with games. */
    @Test
    fun theHomeAsksBeforeTheFirstDownloadAndNothingIsFetchedUntilDownload() {
        start(unanswered)

        compose.onNodeWithTag(DIALOG_TAG).assertExists()
        compose.onNodeWithText("Download game media?").assertExists()
        assertTrue("no ingest before consent", shell.metadata.ingestRequests.isEmpty())

        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
        assertNull(controller.dialog)
        assertEquals(listOf("g1", "g2", "g3"), shell.metadata.ingestRequests.single().toList())
    }

    @Test
    fun aPressRightAsTheQuestionOpensDoesNotAnswerIt() {
        start(unanswered)

        press(KeyEvent.KEYCODE_BUTTON_A)

        assertNotNull(controller.dialog)
        assertEquals(MediaConsent.UNASKED, downloads.consent)
    }

    @Test
    fun notNowKeepsDownloadsOffAndDoesNotAskAgain() {
        start(unanswered)

        press(KeyEvent.KEYCODE_BUTTON_B)

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
        assertNull(controller.dialog)
        compose.onNodeWithTag(DIALOG_TAG).assertDoesNotExist()
        assertTrue(shell.metadata.ingestRequests.isEmpty())
    }

    @Test
    fun theSwitchesChooseWhatIsDownloaded() {
        start(unanswered)

        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, controller.dialog!!.focusedRow)
        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(controller.dialog!!.switches[1].checked)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = true), downloads)
    }

    @Test
    fun theDownloadCardShowsWhatIsFetchedAndHowFar() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades") }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
        compose.onNodeWithText("Game media").assertExists()
        compose.onNodeWithText("Hades · 12 of 40").assertExists()
        assertEquals(11f / 40f, controller.downloadCard!!.fraction)

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Idle }
        compose.waitForIdle()
        val done = controller.downloadCard!!
        assertTrue(done.finished)
        assertEquals("Downloaded", done.line)
        assertEquals(1f, done.fraction)

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused("A game is running") }
        compose.waitForIdle()
        assertNull(controller.downloadCard)
    }

    /** User, 2026-12-07: "two notifications showing up" (the media card and a notice, stacked). One at a time. */
    @Test
    fun aNoticeTakesTheSpotAndTheCardComesBackAfter() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Running(done = 1, total = 4, currentTitle = "Hades") }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()

        compose.runOnUiThread { controller.showNotice("SteamGridDB", "Square art needs a key") }
        compose.waitForIdle()
        compose.onNodeWithTag(dev.odinportal.lumen.home.ui.NOTICE_TAG).assertExists()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertDoesNotExist()

        compose.runOnUiThread { controller.dismissNotice() }
        compose.waitForIdle()
        compose.onNodeWithTag(dev.odinportal.lumen.home.ui.NOTICE_TAG).assertDoesNotExist()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
    }

    @Test
    fun withProgressCardsOffNoDownloadCardShows() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(notifications = it.notifications.copy(progressCards = false)) }
            shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades")
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertDoesNotExist()
        assertNotNull("still followed for Settings' row", controller.downloadCard)

        // turned back on, the card shows at once
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(notifications = it.notifications.copy(progressCards = true)) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
    }

    @Test
    fun settingsStopsDownloadsAfterSeleneQuestion() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        openSettingsRow(DownloadSettingsKeys.MEDIA)

        compose.onNodeWithText("Stop downloads?").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
    }

    @Test
    fun settingsAsksForConsentAgainWhenDownloadsAreOff() {
        start(MediaDownloads(consent = MediaConsent.NOT_NOW))
        openSettingsRow(DownloadSettingsKeys.MEDIA)

        compose.onNodeWithText("Download game media?").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
    }

    @Test
    fun settingsSwitchesGameArt() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()

        clickRow(DownloadSettingsKeys.GAME_ART)
        assertFalse(downloads.gameArt)
        compose.onNodeWithText("Trailers").assertDoesNotExist()
    }

    @Test
    fun clearingDownloadedMediaShowsItsSizeAndAsksFirst() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        shell.mediaStorage.bytes = 1_288_490_189L
        openSettingsRow(DownloadSettingsKeys.CLEAR)

        compose.onNodeWithText("Clear downloaded media?").assertExists()
        compose.onNodeWithText("Removes 1.2 GB of downloaded media.")
            .assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("the safe answer is chosen first", 0, shell.mediaStorage.cleared)

        openSettingsRow(DownloadSettingsKeys.CLEAR)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, shell.mediaStorage.cleared)
        assertEquals(0L, controller.mediaBytes)
    }

    /** Pause downloads keeps a card up that says so; a tap on it opens Settings > Downloads on Resume. */
    @Test
    fun aPausedPassKeepsItsCardAndATapOpensDownloadSettings() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED, paused = true))

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused(IngestPolicy.PAUSE_USER, done = 11, total = 40) }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
        compose.onNodeWithText("Paused · 12 of 40").assertExists()
        assertEquals(11f / 40f, controller.downloadCard!!.fraction)

        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithTag(DownloadSettingsKeys.STATUS).assertExists()
        compose.onNodeWithText("Paused · 12 of 40").assertExists()
        compose.onNodeWithText("Resume downloads").assertExists()
        // focus is on Resume: A resumes
        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(downloads.paused)
        assertEquals(MediaConsent.ALLOWED, downloads.consent)
    }

    /** A running pass's card opens Settings > Downloads too; a game, the screen or going offline hide it. */
    @Test
    fun aTapOnTheRunningCardOpensDownloadSettingsAndOtherPausesHideIt() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades") }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).performClick()
        compose.waitForIdle()
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.onNodeWithText("Downloading · 12 of 40").assertExists()
        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue("A on Pause pauses", downloads.paused)

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused(IngestPolicy.PAUSE_OFFLINE) }
        compose.waitForIdle()
        assertNull(controller.downloadCard)
        // stopped while paused: no "Downloaded"
        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused(IngestPolicy.PAUSE_USER, done = 3, total = 40) }
        compose.waitForIdle()
        assertTrue(controller.downloadCard!!.paused)
        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Idle }
        compose.waitForIdle()
        assertNull(controller.downloadCard)
    }

    /** Settings > Downloads: the status row follows the pass, Pause / Resume flips the stored flag, both go with downloads off. */
    @Test
    fun settingsShowsTheStatusAndPausesAndResumes() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()
        compose.showSettingsRow(DownloadSettingsKeys.STATUS)
        compose.onNodeWithText("Up to date").assertExists()

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades") }
        compose.waitForIdle()
        compose.onNodeWithText("Downloading · 12 of 40").assertExists()

        clickRow(DownloadSettingsKeys.PAUSE)
        assertTrue(downloads.paused)
        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused(IngestPolicy.PAUSE_USER, done = 11, total = 40) }
        compose.waitForIdle()
        compose.onNodeWithText("Paused · 12 of 40").assertExists()
        compose.onNodeWithText("Resume downloads").assertExists()

        clickRow(DownloadSettingsKeys.PAUSE)
        assertFalse(downloads.paused)
        compose.onNodeWithText("Pause downloads").assertExists()

        compose.runOnUiThread { shell.mediaStorage.state.value = MediaDownloads(consent = MediaConsent.NOT_NOW) }
        compose.waitForIdle()
        compose.onNodeWithTag(DownloadSettingsKeys.STATUS).assertDoesNotExist()
        compose.onNodeWithTag(DownloadSettingsKeys.PAUSE).assertDoesNotExist()
    }

    /** A pause counts as changed (Settings > Changed) and sits in Downloads under the status. */
    @Test
    fun aPauseShowsInChangedAndTheRowsSitInDownloads() {
        val d = dev.odinportal.lumen.home.shell.ShellPreferenceDefaults
        fun changed(downloads: MediaDownloads) = changedSettings(
            dev.odinportal.lumen.core.settings.UiSettings(), downloads, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER,
            dev.odinportal.lumen.home.shell.BatterySaver.WHEN_LOW, dev.odinportal.lumen.home.display.RefreshPolicy.DYNAMIC, d.HOME_MODE,
        )
        assertFalse(DownloadSettingsKeys.PAUSE in changed(MediaDownloads()))
        assertTrue(DownloadSettingsKeys.PAUSE in changed(MediaDownloads(paused = true)))
        assertEquals("Downloads", settingsSectionOf(DownloadSettingsKeys.STATUS))
        assertEquals("Downloads", settingsSectionOf(DownloadSettingsKeys.PAUSE))
    }

    /** Every Downloads row is listed under Downloads (an unlisted one fell to Advanced > More, user 2026-12-07). */
    @Test
    fun everyDownloadsRowSitsUnderDownloads() {
        val keys = DownloadSettingsKeys::class.java.declaredFields
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
        assertTrue(DownloadSettingsKeys.INSTALLED_ONLY in keys)
        keys.forEach { assertEquals(it, "Downloads", settingsSectionOf(it)) }
    }

    /** The Status row's bar: how far the pass is while it runs or is held, nothing when up to date. */
    @Test
    fun theStatusBarFillsAsGamesFinish() {
        val on = MediaDownloads(consent = MediaConsent.ALLOWED)
        assertEquals(0.25f, mediaDownloadProgress(IngestState.Running(10, 40, "Hades"), on)!!, 0.001f)
        assertEquals(0.5f, mediaDownloadProgress(IngestState.Paused("Paused by you", 20, 40), on.copy(paused = true))!!, 0.001f)
        assertNull(mediaDownloadProgress(IngestState.Idle, on))
        assertNull(mediaDownloadProgress(IngestState.Paused("Offline"), on))
        assertNull(mediaDownloadProgress(IngestState.Running(1, 4, null), MediaDownloads(consent = MediaConsent.NOT_NOW)))
    }

    /** The status row's copy for every state. */
    @Test
    fun theStatusLineSaysHowFarThePassIs() {
        val on = MediaDownloads(consent = MediaConsent.ALLOWED)
        assertEquals("Up to date", mediaDownloadStatus(IngestState.Idle, on))
        assertEquals("Downloading · 1 of 4", mediaDownloadStatus(IngestState.Running(0, 4, "A"), on))
        assertEquals("Offline", mediaDownloadStatus(IngestState.Paused(IngestPolicy.PAUSE_OFFLINE), on))
        assertEquals("Up to date", mediaDownloadStatus(IngestState.Paused(IngestPolicy.PAUSE_GAME_RUNNING), on))
        assertEquals("Paused · 4 of 4", mediaDownloadStatus(IngestState.Paused(IngestPolicy.PAUSE_USER, 3, 4), on.copy(paused = true)))
        assertEquals("Paused", mediaDownloadStatus(IngestState.Paused(IngestPolicy.PAUSE_USER), on.copy(paused = true)))
        assertNull(mediaDownloadStatus(IngestState.Idle, MediaDownloads(consent = MediaConsent.NOT_NOW, paused = true)))
    }

    private fun openSettingsRow(key: String) {
        if (controller.navigator.current.destination != Destination.Settings) {
            compose.runOnUiThread { controller.navigate(Destination.Settings) }
            compose.waitForIdle()
        }
        clickRow(key)
    }

    private fun clickRow(key: String) {
        compose.showSettingsRow(key)
        compose.onNodeWithTag(key).performClick()
        compose.waitForIdle()
    }
}
