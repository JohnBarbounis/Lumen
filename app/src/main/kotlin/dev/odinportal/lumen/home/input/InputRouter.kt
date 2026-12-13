package dev.odinportal.lumen.home.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

enum class InputAction {
    UP, DOWN, LEFT, RIGHT,
    CONFIRM, BACK,
    MENU, OPTIONS,
    PREV_TAB, NEXT_TAB,
    INFO, ALT,


    /** L3: the Library layout's sort (user, 2026-12-07: a button in the guide, one no screen used yet). */
    LEFT_STICK_PRESS,

    /** L2 / R2: the home row's filter (Selene's All games, Installed, Recently played, Favorites, Not played yet). */
    PREV_FILTER, NEXT_FILTER,

    /** View held (Selene's "hold View"): find a game. A short press of View stays [OPTIONS]. */
    SEARCH,

    /** Start held (Selene's "Hold: Settings"): straight to Settings. A short press of Start stays [MENU]. */
    SETTINGS;

    val isMove: Boolean get() = this == UP || this == DOWN || this == LEFT || this == RIGHT
}

fun interface InputSink {
    fun onAction(action: InputAction, isRepeat: Boolean)
}

data class RepeatPolicy(
    val initialDelayMillis: Long = 250,
    val startIntervalMillis: Long = 110,
    val minIntervalMillis: Long = 50,
    val acceleration: Float = 0.85f,
)

data class StickPolicy(
    val engage: Float = 0.5f,
    val release: Float = 0.35f,
)

/** Physical button → printed letter, for hint glyphs. Follows the Xbox face layout. */
enum class FaceButton(val letter: String) { A("A"), B("B"), X("X"), Y("Y") }

object ControllerMap {
    fun keyToAction(keyCode: Int, swapConfirmBack: Boolean): InputAction? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> InputAction.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> InputAction.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> InputAction.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> InputAction.RIGHT
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> InputAction.CONFIRM
        KeyEvent.KEYCODE_BUTTON_A -> if (swapConfirmBack) InputAction.BACK else InputAction.CONFIRM
        KeyEvent.KEYCODE_BUTTON_B -> if (swapConfirmBack) InputAction.CONFIRM else InputAction.BACK
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> InputAction.BACK
        KeyEvent.KEYCODE_BUTTON_X -> InputAction.INFO
        KeyEvent.KEYCODE_BUTTON_Y -> InputAction.ALT
        KeyEvent.KEYCODE_BUTTON_L1 -> InputAction.PREV_TAB
        KeyEvent.KEYCODE_BUTTON_R1 -> InputAction.NEXT_TAB
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> InputAction.MENU
        KeyEvent.KEYCODE_BUTTON_SELECT -> InputAction.OPTIONS
        KeyEvent.KEYCODE_BUTTON_THUMBL -> InputAction.LEFT_STICK_PRESS
        KeyEvent.KEYCODE_BUTTON_L2 -> InputAction.PREV_FILTER
        KeyEvent.KEYCODE_BUTTON_R2 -> InputAction.NEXT_FILTER
        else -> null
    }

    /** A key the system keyboard sent (an IME's Delete, arrows or Enter), never a controller button. */
    fun isFromSoftKeyboard(flags: Int): Boolean = (flags and KeyEvent.FLAG_SOFT_KEYBOARD) != 0

    fun confirmButton(swapConfirmBack: Boolean): FaceButton = if (swapConfirmBack) FaceButton.B else FaceButton.A

    fun backButton(swapConfirmBack: Boolean): FaceButton = if (swapConfirmBack) FaceButton.A else FaceButton.B

    /** What holding [action]'s button does (View: Search, Start: Settings), or null when holding it means nothing more. */
    fun heldAction(action: InputAction): InputAction? = HELD[action]
}

/**
 * Normalizes key and joystick input into [InputAction]s. System key auto-repeat is ignored;
 * held directions (D-pad keys, hat or left stick) repeat on Lumen's own schedule with acceleration.
 * Each source is tracked separately and the most recently pressed one still held drives the repeat.
 * Must be driven from the main thread.
 */
class InputRouter(
    private val scope: CoroutineScope,
    private val swapConfirmBack: () -> Boolean,
    private val repeatPolicy: RepeatPolicy = RepeatPolicy(),
    private val stickPolicy: StickPolicy = StickPolicy(),
) {
    var sink: InputSink? = null

    /** The right stick's raw position (x, y), for analog scrolling; it never moves focus. */
    var onRightStick: ((Float, Float) -> Unit)? = null

    private sealed interface Source {
        data class Key(val keyCode: Int) : Source
        data object Hat : Source
        data object Stick : Source
    }

    /** Held directions in press order; the last entry is the effective direction. */
    private val held = LinkedHashMap<Source, InputAction>()

    /** Sources still physically held after [swallowHeld]; ignored until released. */
    private val suppressed = HashSet<Source>()

    private var stickDirection: InputAction? = null
    private var hatDirection: InputAction? = null
    private var repeatingAction: InputAction? = null
    private var repeatJob: Job? = null

    fun onKeyEvent(event: KeyEvent): Boolean = when {
        // the system keyboard's own keys (Delete, its arrows, Enter) are for the text field, not Lumen's navigation
        ControllerMap.isFromSoftKeyboard(event.flags) -> false
        event.action == KeyEvent.ACTION_DOWN -> onKeyDown(event.keyCode, event.repeatCount)
        event.action == KeyEvent.ACTION_UP -> onKeyUp(event.keyCode)
        else -> false
    }

    /** View or Start is down: released before [VIEW_HOLD_MILLIS] it's the short press, held past it the held action. */
    private var viewHold: Job? = null
    private var holding: InputAction? = null

    fun onKeyDown(keyCode: Int, repeatCount: Int = 0): Boolean {
        val action = ControllerMap.keyToAction(keyCode, swapConfirmBack()) ?: return false
        if (repeatCount > 0) return true
        val held = HELD[action]
        if (held != null) {
            viewHold?.cancel()
            holding = action
            viewHold = scope.launch {
                delay(VIEW_HOLD_MILLIS)
                viewHold = null
                emit(held, isRepeat = false)
            }
            return true
        }
        if (action.isMove) {
            press(Source.Key(keyCode), action)
        } else if (action == InputAction.PREV_FILTER || action == InputAction.NEXT_FILTER) {
            triggerKey(action, down = true)
        } else {
            emit(action, isRepeat = false)
        }
        return true
    }

    fun onKeyUp(keyCode: Int): Boolean {
        val action = ControllerMap.keyToAction(keyCode, swapConfirmBack()) ?: return false
        if (action in HELD) {
            val pending = viewHold
            if (holding != action) return true
            viewHold = null
            holding = null
            if (pending != null && pending.isActive) {
                pending.cancel()
                emit(action, isRepeat = false)
            }
            return true
        }
        if (action == InputAction.PREV_FILTER || action == InputAction.NEXT_FILTER) {
            triggerKey(action, down = false)
            return true
        }
        release(Source.Key(keyCode))
        return true
    }

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.isFromSource(InputDevice.SOURCE_GAMEPAD)
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return false
        onHat(event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y))
        onStick(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y))
        onRightStick?.invoke(event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ))
        onTriggers(
            max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
            max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
        )
        return true
    }

    /**
     * L2 / R2 act once per pull, however long they're held. The device reports one pull both as the L2 / R2 button and as
     * the analog axis, so a trigger counts as held while either says so, and acts only when it goes from fully let go
     * to held (the button's own repeats and the axis wobbling near its threshold never act again).
     */
    private class Trigger {
        var key = false
        var axis = false
        val held: Boolean get() = key || axis
    }

    private val triggers = mapOf(InputAction.PREV_FILTER to Trigger(), InputAction.NEXT_FILTER to Trigger())

    private fun updateTrigger(action: InputAction, change: Trigger.() -> Unit) {
        val trigger = triggers.getValue(action)
        val wasHeld = trigger.held
        trigger.change()
        if (!wasHeld && trigger.held) emit(action, isRepeat = false)
    }

    private fun triggerKey(action: InputAction, down: Boolean) = updateTrigger(action) { key = down }

    /** Analog triggers: past [TRIGGER_PRESS] held, below [TRIGGER_RELEASE] let go. */
    fun onTriggers(left: Float, right: Float) {
        axisTrigger(InputAction.PREV_FILTER, left)
        axisTrigger(InputAction.NEXT_FILTER, right)
    }

    private fun axisTrigger(action: InputAction, value: Float) {
        val trigger = triggers.getValue(action)
        when {
            !trigger.axis && value >= TRIGGER_PRESS -> updateTrigger(action) { axis = true }
            trigger.axis && value <= TRIGGER_RELEASE -> updateTrigger(action) { axis = false }
        }
    }

    fun onStick(x: Float, y: Float) {
        val next = resolveAxis(x, y, stickDirection)
        if (next == stickDirection) return
        stickDirection = next
        changeAxisDirection(Source.Stick, next)
    }

    fun onHat(x: Float, y: Float) {
        val next = resolveAxis(x, y, hatDirection)
        if (next == hatDirection) return
        hatDirection = next
        changeAxisDirection(Source.Hat, next)
    }

    /** Forgets every held direction and stops repeating. */
    fun reset() {
        held.clear()
        suppressed.clear()
        stickDirection = null
        hatDirection = null
        // a trigger let go while Lumen was away would otherwise stay held, and its next pull do nothing
        triggers.values.forEach { it.key = false; it.axis = false }
        stopRepeating()
    }

    /**
     * Stops repeating and ignores every direction held right now until it is released, so the input
     * that woke the screen does not go on to move focus.
     */
    fun swallowHeld() {
        suppressed += held.keys
        held.clear()
        stopRepeating()
    }

    private fun press(source: Source, action: InputAction) {
        suppressed -= source
        held.remove(source)
        held[source] = action
        startRepeating(action)
        emit(action, isRepeat = false)
    }

    private fun release(source: Source) {
        suppressed -= source
        held.remove(source) ?: return
        val effective = held.values.lastOrNull()
        when {
            effective == null -> stopRepeating()
            effective != repeatingAction -> startRepeating(effective)
        }
    }

    private fun changeAxisDirection(source: Source, direction: InputAction?) {
        when {
            direction == null -> release(source)
            source in suppressed -> Unit
            else -> press(source, direction)
        }
    }

    private fun resolveAxis(x: Float, y: Float, current: InputAction?): InputAction? {
        val ax = abs(x)
        val ay = abs(y)
        val magnitude = max(ax, ay)
        val threshold = if (current == null) stickPolicy.engage else stickPolicy.release
        if (magnitude < threshold) return null
        return if (ax >= ay) {
            if (x > 0) InputAction.RIGHT else InputAction.LEFT
        } else {
            if (y > 0) InputAction.DOWN else InputAction.UP
        }
    }

    private fun startRepeating(action: InputAction) {
        stopRepeating()
        repeatingAction = action
        repeatJob = scope.launch {
            delay(repeatPolicy.initialDelayMillis)
            var interval = repeatPolicy.startIntervalMillis.toFloat()
            while (true) {
                emit(action, isRepeat = true)
                delay(interval.toLong())
                interval = max(repeatPolicy.minIntervalMillis.toFloat(), interval * repeatPolicy.acceleration)
            }
        }
    }

    private fun stopRepeating() {
        repeatJob?.cancel()
        repeatJob = null
        repeatingAction = null
    }

    private fun emit(action: InputAction, isRepeat: Boolean) {
        sink?.onAction(action, isRepeat)
    }
}

private const val TRIGGER_PRESS = 0.6f
private const val VIEW_HOLD_MILLIS = 500L

/** The buttons with a held meaning, and what holding them does. */
private val HELD = mapOf(InputAction.OPTIONS to InputAction.SEARCH, InputAction.MENU to InputAction.SETTINGS)
private const val TRIGGER_RELEASE = 0.3f
