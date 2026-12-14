package dev.odinportal.lumen.home.launch

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverCancelInputTest {
    @Test
    fun backPressCancelsOnceOnReleaseEvenWithRepeats() {
        val input = CoverCancelInput()
        var cancels = 0
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_DOWN, 0, false) { cancels++ }
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_DOWN, 1, false) { cancels++ }
        assertEquals(0, cancels)
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP, 0, false) { cancels++ }
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP, 0, false) { cancels++ }
        assertEquals(1, cancels)
    }

    @Test
    fun swappedBackAndSystemBackAreAcceptedButConfirmIsNot() {
        val input = CoverCancelInput()
        var cancels = 0
        fun press(key: Int, swap: Boolean) {
            input.onKey(key, KeyEvent.ACTION_DOWN, 0, swap) { cancels++ }
            input.onKey(key, KeyEvent.ACTION_UP, 0, swap) { cancels++ }
        }
        press(KeyEvent.KEYCODE_BUTTON_A, false)
        press(KeyEvent.KEYCODE_BUTTON_B, true)
        assertEquals(0, cancels)
        press(KeyEvent.KEYCODE_BUTTON_A, true)
        press(KeyEvent.KEYCODE_BACK, false)
        assertEquals(2, cancels)
    }

    @Test
    fun canceledKeyReleaseDoesNotStopTheGame() {
        val input = CoverCancelInput()
        var cancels = 0
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_DOWN, 0, false) { cancels++ }
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP, 0, false, canceled = true) { cancels++ }
        input.onKey(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP, 0, false) { cancels++ }
        assertEquals(0, cancels)
    }
}
