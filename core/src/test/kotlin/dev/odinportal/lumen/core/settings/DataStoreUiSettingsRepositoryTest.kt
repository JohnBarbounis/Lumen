package dev.odinportal.lumen.core.settings

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Spotlight, Notifications and start-up sound settings are kept in the typed settings file and read back as written. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataStoreUiSettingsRepositoryTest {
    private val repository = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication())

    /** Emulator choices start empty (first installed), come back as written and can be taken away again. */
    @Test
    fun emulatorChoicesAreKeptAndReadBack() = runBlocking {
        repository.updateEmulatorChoices { dev.odinportal.lumen.core.library.EmulatorChoices() }
        assertEquals(dev.odinportal.lumen.core.library.EmulatorChoices(), repository.currentEmulatorChoices())

        val gameId = "rom:psx:primary:ROMs/psx/A = B.chd"
        repository.updateEmulatorChoices { it.withSystem("psx", "com.retroarch.aarch64").withGame(gameId, "com.github.stenzek.duckstation").withRunner("gamenative:STEAM:1", "gamehub.lite") }
        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).currentEmulatorChoices()
        assertEquals(mapOf("psx" to "com.retroarch.aarch64"), read.systems)
        assertEquals(mapOf(gameId to "com.github.stenzek.duckstation"), read.games)
        assertEquals(mapOf("gamenative:STEAM:1" to "gamehub.lite"), read.runners)

        repository.updateEmulatorChoices { it.withSystem("psx", null).withGame(gameId, null).withRunner("gamenative:STEAM:1", null) }
        assertEquals(dev.odinportal.lumen.core.library.EmulatorChoices(), repository.currentEmulatorChoices())
    }

    @Test
    fun newSettingsStartAsLumenShipsAndComeBackAsWritten() = runBlocking {
        repository.update { UiSettings() }
        val shipped = repository.settings.first()
        assertEquals(SpotlightSettings(), shipped.spotlight)
        assertEquals(NotificationSettings(), shipped.notifications)
        assertEquals(true, shipped.startUpSound)

        val spotlight = SpotlightSettings(
            capturesCard = false,
            activityCard = false,
            surpriseCard = false,
            newsCard = false,
            storeCard = false,
            cardPictures = false,
            expandedArtwork = false,
            trailerDelay = TrailerDelay.NEVER,
            idleScreen = IdleScreenAfter.MIN_20,
            backgroundShade = 25,
        )
        val notifications = NotificationSettings(
            sessionCard = false,
            progressCards = false,
            sound = false,
            time = NoticeTime.LONG,
            updateChecks = false,
        )
        repository.update { it.copy(startUpSound = false, spotlight = spotlight, notifications = notifications) }

        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first()
        assertEquals(spotlight, read.spotlight)
        assertEquals(notifications, read.notifications)
        assertEquals(false, read.startUpSound)

        // a shade outside the slider is kept on it
        repository.update { it.copy(spotlight = it.spotlight.copy(backgroundShade = 140)) }
        assertEquals(100, repository.settings.first().spotlight.backgroundShade)
    }

    /** Second screen starts off (on only on the Thor) and is kept as written. */
    @Test
    fun secondScreenStartsOffOffTheThorAndIsKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals("a handheld other than the Thor plugged into a TV keeps games on the TV", false, repository.settings.first().secondScreen)
        repository.update { it.copy(secondScreen = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().secondScreen)
    }

    /** Settings > Library starts with everything shown and keeps each switch as written. */
    @Test
    fun librarySettingsStartShownAndAreKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(LibrarySettings(trailers = true, genres = true, achievements = true), repository.settings.first().library)
        val library = LibrarySettings(trailers = false, genres = false, achievements = false)
        repository.update { it.copy(library = library) }
        assertEquals(library, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().library)
        repository.update { it.copy(library = it.library.copy(genres = true)) }
        assertEquals(library.copy(genres = true), repository.settings.first().library)
    }

    /** Each layout's options, Steam's automatic update and the Store's owned games start as Lumen shipped and are kept. */
    @Test
    fun layoutAndAccountSettingsStartAsBeforeAndAreKept() = runBlocking {
        repository.update { UiSettings() }
        val fresh = repository.settings.first()
        assertEquals(GameLibrarySettings(), fresh.gameLibrary)
        assertEquals(ArtBookSettings(), fresh.artBook)
        assertEquals(true, fresh.spotlight.achievements && fresh.spotlight.stats && fresh.spotlight.screenshots)
        assertEquals(true, fresh.library.stats && fresh.library.logos)
        assertEquals(true, fresh.steamAutoSync)
        assertEquals(false, fresh.storeHideOwned)

        val changed = fresh.copy(
            spotlight = fresh.spotlight.copy(achievements = false, stats = false, screenshots = false),
            library = fresh.library.copy(stats = false, logos = false),
            gameLibrary = GameLibrarySettings(LibraryTileSize.LARGE, LibraryTileNames.OFF, LibraryBackground.GAME_ART, dimNotInstalled = false),
            artBook = ArtBookSettings(ArtBookPanelArt.GAMES, logos = false, speed = ArtBookSpeed.SLOW, sources = false, systems = false),
            steamAutoSync = false,
            storeHideOwned = true,
        )
        repository.update { changed }
        assertEquals(changed, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first())
        repository.update { UiSettings() }
    }

    /** The 24-hour clock follows Android until it is set, then keeps what was chosen, and can go back to Android's. */
    @Test
    fun theClockFormatIsAndroidsUntilChosen() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(null, repository.settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = false) }
        assertEquals(false, repository.settings.first().clock24Hour)
        repository.update { it.copy(clock24Hour = null) }
        assertEquals(null, repository.settings.first().clock24Hour)
    }

    /** High contrast is off as Lumen ships and is kept once turned on, and off again. */
    @Test
    fun highContrastIsKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(false, repository.settings.first().highContrast)
        repository.update { it.copy(highContrast = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().highContrast)
        repository.update { it.copy(highContrast = false) }
        assertEquals(false, repository.settings.first().highContrast)
    }

    @Test
    fun discordRichPresenceStartsOffAndIsKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(false, repository.settings.first().discordRichPresence)
        repository.update { it.copy(discordRichPresence = true) }
        assertEquals(true, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().discordRichPresence)
    }

    /** The top bar's clock and battery start shown and are kept hidden once turned off. */
    @Test
    fun topBarItemsStartShownAndAreKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(true, repository.settings.first().topBarClock)
        assertEquals(true, repository.settings.first().topBarBattery)
        repository.update { it.copy(topBarClock = false, topBarBattery = false) }
        val reread = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first()
        assertEquals(false, reread.topBarClock)
        assertEquals(false, reread.topBarBattery)
    }

    /** The top bar's source logos start always shown and a stored choice is kept. */
    @Test
    fun sourceLogosStartShownAndAreKept() = runBlocking {
        repository.update { UiSettings() }
        assertEquals(SourceLogos.ALWAYS, repository.settings.first().sourceLogos)
        repository.update { it.copy(sourceLogos = SourceLogos.WITH_NAME) }
        assertEquals(SourceLogos.WITH_NAME, DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).settings.first().sourceLogos)
    }

    /** A fresh install (no stored choice) downloads art and trailers; a stored Not now is kept as it was. */
    @Test
    fun mediaDownloadsStartAllowedAndAStoredChoiceIsKept() = runBlocking {
        val fresh = repository.mediaDownloads.first()
        assertEquals(MediaConsent.ALLOWED, fresh.consent)
        assertEquals(true, fresh.artAllowed)
        assertEquals(true, fresh.trailersAllowed)

        repository.updateMediaDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).mediaDownloads.first()
        assertEquals(MediaConsent.NOT_NOW, read.consent)
        assertEquals(false, read.allowed)

        repository.updateMediaDownloads { it.copy(consent = MediaConsent.UNASKED) }
        assertEquals(MediaConsent.UNASKED, repository.mediaDownloads.first().consent)
    }

    /** Pause downloads is kept across restarts with consent and the switches untouched; a fresh install isn't paused. */
    @Test
    fun pausedDownloadsAreKept() = runBlocking {
        assertEquals(false, MediaDownloads().paused)
        repository.updateMediaDownloads { MediaDownloads() }
        assertEquals(false, repository.mediaDownloads.first().paused)
        repository.updateMediaDownloads { it.copy(paused = true) }
        val read = DataStoreUiSettingsRepository(RuntimeEnvironment.getApplication()).mediaDownloads.first()
        assertEquals(true, read.paused)
        assertEquals(MediaConsent.ALLOWED, read.consent)
        assertEquals(true, read.allowed)
        repository.updateMediaDownloads { it.copy(paused = false) }
        assertEquals(false, repository.mediaDownloads.first().paused)
    }

    /** A "Not now" answered to the pre-release question (the old key) doesn't carry over: 1.0 starts with downloads on. */
    @Test
    fun aPreReleaseNotNowIsNotCarriedOver() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        app.lumenPreferences.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("media_consent")] = MediaConsent.NOT_NOW.name }
        assertEquals(MediaConsent.ALLOWED, repository.mediaDownloads.first().consent)
    }

    @Test
    fun onlyTheThorCountsAsTheThor() {
        assertEquals(true, DeviceModel.isThor("AYN Thor", null))
        assertEquals(true, DeviceModel.isThor(null, "thor"))
        assertEquals(false, DeviceModel.isThor("Odin3", "odin3", null))
    }
}
