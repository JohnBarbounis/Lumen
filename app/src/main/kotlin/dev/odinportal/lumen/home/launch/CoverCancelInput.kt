package dev.odinportal.lumen.home.launch

import android.view.KeyEvent

internal class CoverCancelInput {
    private var pressed: Int? = null

    fun onKey(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        swapConfirmBack: Boolean,
        canceled: Boolean = false,
        onCancel: () -> Unit,
    ) {
        val back = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE ||
            keyCode == if (swapConfirmBack) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        if (!back) return
        when (action) {
            KeyEvent.ACTION_DOWN -> if (repeatCount == 0) pressed = keyCode
            KeyEvent.ACTION_UP -> if (pressed == keyCode) {
                pressed = null
                if (!canceled) onCancel()
            }
        }
    }
}
