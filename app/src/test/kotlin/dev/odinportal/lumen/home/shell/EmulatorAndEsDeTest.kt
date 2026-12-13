package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.library.EsDeImportResult
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.screens.EMULATOR_AUTOMATIC
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SettingsKeys
import dev.odinportal.lumen.home.screens.changedSettings
import dev.odinportal.lumen.home.screens.emulatorItems
import dev.odinportal.lumen.home.screens.resetLumenSettings
import dev.odinportal.lumen.home.screens.settingsGroupOf
import dev.odinportal.lumen.home.screens.settingsSectionOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Settings > Games > Emulators, emulator choices through backup and reset, and Import from ES-DE. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EmulatorAndEsDeTest {
    private val duck = "com.github.stenzek.duckstation"
    private val retro = "com.retroarch.aarch64"

    private fun TestScope.shell(): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = backgroundScope)
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    @Test
    fun onlySystemsWithMoreThanOneEmulatorGetARowStartingOnAutomatic() {
        val picked = mutableListOf<Pair<String, String?>>()
        val items = emulatorItems(
            installed = mapOf(
                "psx" to listOf(duck, retro),
                "ps2" to listOf("xyz.aethersx2.android"),
                "ps3" to listOf("com.armsx3", "com.armsx3.play"),
                "nes" to emptyList(),
            ),
            systemChoices = emptyMap(),
        ) { system, pkg -> picked += system to pkg }
        val psx = items.single()
        assertEquals(SettingsKeys.emulator("psx"), psx.key)
        assertEquals("PlayStation", psx.label)
        assertEquals(listOf(EMULATOR_AUTOMATIC, "DuckStation", "RetroArch"), psx.options)
        assertEquals(0, psx.selected)
        psx.onSelect(2)
        psx.onSelect(0)
        assertEquals(listOf("psx" to retro, "psx" to null), picked)

        val chosen = emulatorItems(mapOf("psx" to listOf(duck, retro)), mapOf("psx" to retro)) { _, _ -> }.single()
        assertEquals(2, chosen.selected)
        // a choice no longer installed shows as Automatic
        val gone = emulatorItems(mapOf("psx" to listOf(duck, retro)), mapOf("psx" to "com.retroarch.ra32")) { _, _ -> }.single()
        assertEquals(0, gone.selected)
    }

    @Test
    fun theRowsLiveInGamesUnderEmulatorsAndImportUnderGameSources() {
        assertEquals(SettingsGroup.GAMES, settingsGroupOf(SettingsKeys.emulator("psx")))
        assertEquals("Emulators", settingsSectionOf(SettingsKeys.emulator("psx")))
        assertEquals("More", settingsSectionOf(SettingsKeys.emulator("ps3")))
        assertEquals(SettingsGroup.GAMES, settingsGroupOf(SettingsKeys.IMPORT_ES_DE))
        assertEquals("Game sources", settingsSectionOf(SettingsKeys.IMPORT_ES_DE))
    }

    @Test
    fun aSystemsChoiceCountsAsChanged() {
        val d = ShellPreferenceDefaults
        val changed = changedSettings(
            UiSettings(), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME,
            d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
            systemEmulators = mapOf("psx" to retro),
        )
        assertEquals(setOf(SettingsKeys.emulator("psx")), changed)
    }

    @Test
    fun choosingAnEmulatorSavesItAndRescansTheLibrary() = runTest {
        val (shell, controller) = shell()
        val before = shell.library.refreshCount
        controller.setSystemEmulator("psx", retro)
        controller.setGameEmulator(fakeGame(1), duck)
        runCurrent()
        assertEquals(EmulatorChoices(mapOf("psx" to retro), mapOf("g1" to duck)), shell.library.emulators.value)
        assertTrue(shell.library.refreshCount >= before + 2)
        controller.setGameEmulator(fakeGame(1), null)
        runCurrent()
        assertEquals(EmulatorChoices(mapOf("psx" to retro)), shell.library.emulators.value)
    }

    @Test
    fun backupCarriesTheChoicesAndRestoreAppliesThem() = runTest {
        val (shell, controller) = shell()
        val choices = EmulatorChoices(mapOf("psx" to retro), mapOf("g2" to duck))
        shell.library.emulators.value = choices
        val text = controller.currentBackup().toJson()
        shell.library.emulators.value = EmulatorChoices()

        controller.applyBackup(SettingsBackup.fromJson(text, controller.currentBackup()))
        runCurrent()
        assertEquals(choices, shell.library.emulators.value)
    }

    @Test
    fun resetPutsSystemsBackOnAutomaticButKeepsEachGamesOwn() = runTest {
        val (shell, controller) = shell()
        shell.library.emulators.value = EmulatorChoices(mapOf("psx" to retro), mapOf("g2" to duck))
        resetLumenSettings(controller)
        runCurrent()
        assertEquals(EmulatorChoices(games = mapOf("g2" to duck)), shell.library.emulators.value)
    }

    @Test
    fun importFromEsDeReadsThePickedFolderAndSaysWhatItAdded() = runTest {
        val (shell, controller) = shell()
        val esde = "content://com.android.externalstorage.documents/tree/primary%3AES-DE"
        shell.library.suggestedEsDe = "content://com.android.externalstorage.documents/document/primary%3AES-DE"
        shell.folderPicker.result = esde
        shell.library.esDeResult = EsDeImportResult(gamelists = 4, matched = 30, favourites = 12, hidden = 3)

        controller.importFromEsDe()
        runCurrent()

        assertEquals(listOf(esde), shell.library.esDeImports)
        assertEquals(shell.library.suggestedEsDe, shell.folderPicker.initialUris.last())
        assertEquals("Imported 12 favourites, 3 hidden", controller.notice?.body)
        assertEquals(NoticeKind.DONE, controller.notice?.kind)
    }

    @Test
    fun theImportNoticeSaysWhatHappened() {
        assertEquals("Imported 1 favourite, 0 hidden", esDeImportNotice(EsDeImportResult(1, 5, 1, 0)).body)
        assertEquals("Imported 2 favourites, 1 hidden", esDeImportNotice(EsDeImportResult(1, 5, 2, 1)).body)
        val none = esDeImportNotice(EsDeImportResult(0, 0, 0, 0))
        assertEquals("No game lists found", none.body)
        assertTrue(none.error)
        assertTrue(esDeImportNotice(EsDeImportResult(3, 0, 0, 0)).error)
        val nothingNew = esDeImportNotice(EsDeImportResult(3, 10, 0, 0))
        assertEquals("Nothing new to import", nothingNew.body)
        assertTrue(!nothingNew.error)
    }
}
