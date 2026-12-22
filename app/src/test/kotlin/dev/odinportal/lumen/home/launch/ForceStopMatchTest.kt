package dev.odinportal.lumen.home.launch

import android.app.Application
import android.content.Intent
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GameAppInfoIntentTest {
    @Test
    fun appInfoTargetsGameWithoutAddingTaskToRecents() {
        val intent = gameAppInfoIntent("example.game")

        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:example.game", intent.data.toString())
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0)
    }
}

/** Close game finds App info's Force stop and the confirmation's OK in any language, and never presses the wrong button. */
class ForceStopMatchTest {
    private class FakeNode(
        override val viewId: String? = null,
        override val text: CharSequence? = null,
        override val description: CharSequence? = null,
        override val isClickable: Boolean = false,
        override val isEnabled: Boolean = true,
        override val isVisible: Boolean = true,
        kids: List<FakeNode> = emptyList(),
    ) : UiNode {
        override var parent: UiNode? = null
        override val children: List<UiNode> = kids
        var clicks = 0

        init {
            kids.forEach { it.parent = this }
        }

        override fun click(): Boolean {
            clicks++
            return true
        }
    }

    private fun button(id: String?, text: String?, enabled: Boolean = true) =
        FakeNode(viewId = id, text = text, isClickable = true, isEnabled = enabled)

    /** App info's action buttons as SettingsLib lays them out: Open, Uninstall, Force stop. */
    private fun appInfo(open: String?, uninstall: String?, forceStop: String?, forceStopEnabled: Boolean = true) =
        FakeNode(
            viewId = "com.android.settings:id/content_parent",
            kids = listOf(
                FakeNode(text = "Some Game"),
                button("com.android.settings:id/button1", open),
                button("com.android.settings:id/button2", uninstall),
                button("com.android.settings:id/button3", forceStop, forceStopEnabled),
            ),
        )

    private fun dialog(title: String?, ok: String?, cancel: String?) =
        FakeNode(
            kids = listOf(
                FakeNode(viewId = "android:id/alertTitle", text = title),
                button("android:id/button2", cancel),
                button("android:id/button1", ok),
            ),
        )

    private val german = ForceStopLabels(setOf("Beenden erzwingen"), setOf("OK"))
    private val japanese = ForceStopLabels(setOf("強制停止"), setOf("OK", "確認"))
    private val unknown = ForceStopLabels(emptySet(), emptySet())

    private fun clickedText(node: UiNode?) = node?.text?.toString()

    @Test
    fun germanSettingsByIdAndOwnLabel() {
        val page = appInfo("Öffnen", "Deinstallieren", "Beenden erzwingen")
        assertEquals("Beenden erzwingen", clickedText(ForceStopMatch.forceStopButton(listOf(page), german)))
        val confirm = dialog("Beenden erzwingen?", "OK", "Abbrechen")
        assertEquals("OK", clickedText(ForceStopMatch.confirmButton(listOf(confirm), german)))
    }

    @Test
    fun japaneseSettingsByLabelWhenTheIdsAreUnknown() {
        val page = FakeNode(
            kids = listOf(
                button("com.vendor.settings:id/open", "開く"),
                FakeNode(viewId = "com.vendor.settings:id/stop", isClickable = true, kids = listOf(FakeNode(text = "強制停止"))),
            ),
        )
        val found = ForceStopMatch.forceStopButton(listOf(page), japanese)
        assertEquals("com.vendor.settings:id/stop", found?.viewId)
        val confirm = FakeNode(kids = listOf(button(null, "キャンセル"), button(null, "確認")))
        assertEquals("確認", clickedText(ForceStopMatch.confirmButton(listOf(confirm), japanese)))
    }

    @Test
    fun idsAloneWhenThereAreNoLabels() {
        val page = appInfo(open = null, uninstall = null, forceStop = null)
        assertEquals("com.android.settings:id/button3", ForceStopMatch.forceStopButton(listOf(page), unknown)?.viewId)
        val confirm = dialog(null, null, null)
        assertEquals("android:id/button1", ForceStopMatch.confirmButton(listOf(confirm), unknown)?.viewId)
    }

    @Test
    fun anUnreadableLanguageStillUsesTheIdWhenSettingsWordsAreMissing() {
        // Settings' strings couldn't be read: the id is trusted over the English fallback
        val page = appInfo("Ouvrir", "Désinstaller", "Forcer l'arrêt")
        assertEquals("Forcer l'arrêt", clickedText(ForceStopMatch.forceStopButton(listOf(page), unknown)))
    }

    @Test
    fun anIdIsNeverTrustedOverADifferentKnownWord() {
        // a vendor Settings where button3 is something else: the label Settings itself gave Force stop wins
        val page = FakeNode(
            kids = listOf(
                button("com.android.settings:id/button3", "Deinstallieren"),
                button("com.android.settings:id/stop", "Beenden erzwingen"),
            ),
        )
        assertEquals("Beenden erzwingen", clickedText(ForceStopMatch.forceStopButton(listOf(page), german)))
        val onlyWrong = FakeNode(kids = listOf(button("com.android.settings:id/button3", "Deinstallieren")))
        assertNull(ForceStopMatch.forceStopButton(listOf(onlyWrong), german))
    }

    @Test
    fun appInfosOwnButton1IsNotTheConfirmation() {
        val page = appInfo("Öffnen", "Deinstallieren", "Beenden erzwingen")
        assertNull(ForceStopMatch.confirmButton(listOf(page), german))
    }

    @Test
    fun capitalsSpacingAndQuestionMarksDoNotMatter() {
        val page = FakeNode(kids = listOf(button(null, "  FORCE  STOP ")))
        assertTrue(ForceStopMatch.forceStopButton(listOf(page), unknown) != null)
        assertEquals("beenden erzwingen", ForceStopLabels.normalise("Beenden erzwingen?"))
    }

    @Test
    fun englishIsTheLastResort() {
        val page = FakeNode(kids = listOf(button(null, "Force stop")))
        assertTrue(ForceStopMatch.forceStopButton(listOf(page), german) != null)
        assertTrue(ForceStopMatch.confirmButton(listOf(FakeNode(kids = listOf(button(null, "OK")))), unknown) != null)
    }

    @Test
    fun hiddenButtonsAreSkippedAndTheLabelsClickableParentIsPressed() {
        val hidden = FakeNode(viewId = "com.android.settings:id/button3", text = "Beenden erzwingen", isClickable = true, isVisible = false)
        assertNull(ForceStopMatch.forceStopButton(listOf(FakeNode(kids = listOf(hidden))), german))
        val label = FakeNode(text = "Beenden erzwingen")
        val row = FakeNode(isClickable = true, kids = listOf(label))
        assertSame(row, ForceStopMatch.forceStopButton(listOf(FakeNode(kids = listOf(row))), german))
    }

    @Test
    fun forceStopPressesTheButtonThenTheConfirmation() {
        val results = mutableListOf<Boolean>()
        val stop = ForceStop(german) { results += it }
        val page = appInfo("Öffnen", "Deinstallieren", "Beenden erzwingen")
        stop.step(emptyList())
        assertFalse(stop.pressedButton)
        stop.step(listOf(page))
        assertTrue(stop.pressedButton)
        assertEquals(1, (page.children[3] as FakeNode).clicks)
        assertEquals(0, (page.children[2] as FakeNode).clicks)
        // no dialog yet: nothing more is pressed
        stop.step(listOf(page))
        assertEquals(1, (page.children[3] as FakeNode).clicks)
        assertTrue(results.isEmpty())
        val confirm = dialog("Beenden erzwingen?", "OK", "Abbrechen")
        stop.step(listOf(page, confirm))
        assertEquals(1, (confirm.children[2] as FakeNode).clicks)
        assertEquals(0, (confirm.children[1] as FakeNode).clicks)
        assertEquals(listOf(true), results)
    }

    @Test
    fun anAlreadyStoppedGameIsDone() {
        val results = mutableListOf<Boolean>()
        val stop = ForceStop(japanese) { results += it }
        val page = appInfo("開く", "アンインストール", "強制停止", forceStopEnabled = false)
        stop.step(listOf(page))
        assertEquals(listOf(true), results)
        assertEquals(0, (page.children[3] as FakeNode).clicks)
    }

    @Test
    fun aGiveUpReportsOnceAndPressesNothingAfter() {
        val results = mutableListOf<Boolean>()
        val stop = ForceStop(german) { results += it }
        stop.finish(false)
        val page = appInfo("Öffnen", "Deinstallieren", "Beenden erzwingen")
        stop.step(listOf(page))
        stop.finish(true)
        assertEquals(listOf(false), results)
        assertEquals(0, (page.children[3] as FakeNode).clicks)
    }
}
