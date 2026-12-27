package desktop.ui.input

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent.CTRL_DOWN_MASK
import java.awt.event.InputEvent.SHIFT_DOWN_MASK
import java.awt.event.KeyEvent
import java.util.EnumMap
import kotlin.math.abs

internal val LocalGamepadConnected = compositionLocalOf { false }

// Distinguish the controller's shortcuts from a real Space or Shift+arrow typed into a text field.
internal class PadKeyEvent(target: Component, type: Int, val action: PadAction) :
    KeyEvent(target, type, System.currentTimeMillis(), action.modifiers, action.key, CHAR_UNDEFINED)

internal val androidx.compose.ui.input.key.KeyEvent.padPress: PadAction?
    get() = if (type == KeyEventType.KeyDown) (awtEventOrNull as? PadKeyEvent)?.action else null

/** Use the same shortcuts as a keyboard, including Compose's own navigation, text fields and popup handling. */
internal enum class PadAction(val key: Int, val modifiers: Int = 0, val repeats: Boolean = false) {
    UP(KeyEvent.VK_UP, repeats = true), DOWN(KeyEvent.VK_DOWN, repeats = true),
    LEFT(KeyEvent.VK_LEFT, repeats = true), RIGHT(KeyEvent.VK_RIGHT, repeats = true),
    PREVIOUS_FOCUS(KeyEvent.VK_TAB, SHIFT_DOWN_MASK, true), NEXT_FOCUS(KeyEvent.VK_TAB, repeats = true),
    ACCEPT(KeyEvent.VK_ENTER), BACK(KeyEvent.VK_ESCAPE), PLAY(KeyEvent.VK_SPACE),
    SEARCH(KeyEvent.VK_K, CTRL_DOWN_MASK), PLAYER(KeyEvent.VK_L, CTRL_DOWN_MASK),
    SETTINGS(KeyEvent.VK_COMMA, CTRL_DOWN_MASK),
    PREVIOUS(KeyEvent.VK_LEFT, CTRL_DOWN_MASK), NEXT(KeyEvent.VK_RIGHT, CTRL_DOWN_MASK),
    SEEK_BACK(KeyEvent.VK_LEFT, SHIFT_DOWN_MASK), SEEK_FORWARD(KeyEvent.VK_RIGHT, SHIFT_DOWN_MASK),
    QUIETER(KeyEvent.VK_DOWN, CTRL_DOWN_MASK, true), LOUDER(KeyEvent.VK_UP, CTRL_DOWN_MASK, true);

    fun sendTo(target: Component) {
        val focus = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        fun send(type: Int): Boolean {
            val event = PadKeyEvent(target, type, this)
            focus.redispatchEvent(target, event)
            return event.isConsumed
        }
        val handled = send(KeyEvent.KEY_PRESSED)
        send(KeyEvent.KEY_RELEASED)
        // Dialogs outside the main shell often support only Tab. Let menus and sliders use arrows first.
        if (!handled) when (this) {
            UP, LEFT -> PREVIOUS_FOCUS.sendTo(target)
            DOWN, RIGHT -> NEXT_FOCUS.sendTo(target)
            else -> Unit
        }
    }
}

/** Ignore drift and move along one axis even on a diagonal. */
internal fun stickDirection(x: Int, y: Int): PadAction? = when {
    maxOf(abs(x), abs(y)) < 16000 -> null
    abs(x) > abs(y) -> if (x > 0) PadAction.RIGHT else PadAction.LEFT
    else -> if (y > 0) PadAction.DOWN else PadAction.UP
}

/** A sideways flick seeks once. Keep diagonals and stick clicks from seeking while moving focus. */
internal fun rightStickAction(x: Int, y: Int, clicked: Boolean): PadAction? = when {
    clicked -> null
    abs(y) >= 16000 && abs(y) >= abs(x) -> if (y < 0) PadAction.PREVIOUS_FOCUS else PadAction.NEXT_FOCUS
    abs(x) >= 22000 && abs(y) < 12000 -> if (x < 0) PadAction.SEEK_BACK else PadAction.SEEK_FORWARD
    else -> null
}

internal class PadRepeat {
    private val next = EnumMap<PadAction, Long>(PadAction::class.java)
    private var armed = false

    /** A button held while switching back to Prism must be released before it does anything. */
    fun reset() {
        next.clear()
        armed = false
    }

    fun update(held: Set<PadAction>, now: Long, fire: (PadAction) -> Unit) {
        if (!armed) {
            armed = held.isEmpty()
            return
        }
        next.keys.retainAll(held)
        for (action in held) {
            val due = next[action]
            if (due == null || (action.repeats && now >= due)) {
                next[action] = now + if (due == null) 380 else 100
                fire(action)
            }
        }
    }
}
