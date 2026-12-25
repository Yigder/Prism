package desktop.ui.settings

import desktop.os.KeyCombo
import kotlinx.coroutines.flow.MutableStateFlow
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

/**
 * 1.9.2: keys another program already holds as its own shortcut. Windows gives that program the press and this window
 * only the release, which Compose drops because it saw no press. So while the dialog listens this looks at Java's own
 * key events and says which combination was let go without ever going down. It only watches: every key goes on as usual.
 */
internal object TakenKeys : KeyEventDispatcher {
    /** The last such combination; null after the next key that does arrive. */
    val seen = MutableStateFlow<KeyCombo?>(null)

    private val down = mutableSetOf<Int>()

    fun start() {
        forget()
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this)
    }

    fun stop() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this)
        forget()
    }

    /** The window lost the keyboard: releases from now on go elsewhere. */
    fun forget() {
        down.clear()
        seen.value = null
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val modifier = e.keyCode in MODIFIER_CODES || e.keyCode in WINDOWS_CODES
        when (e.id) {
            KeyEvent.KEY_PRESSED -> {
                down += e.keyCode
                if (!modifier) seen.value = null
            }
            KeyEvent.KEY_RELEASED -> if (!down.remove(e.keyCode) && !modifier) {
                val held = e.modifiersEx
                var mods = 0
                if (held and InputEvent.CTRL_DOWN_MASK != 0) mods = mods or KeyCombo.CTRL
                if (held and InputEvent.ALT_DOWN_MASK != 0) mods = mods or KeyCombo.ALT
                if (held and InputEvent.SHIFT_DOWN_MASK != 0) mods = mods or KeyCombo.SHIFT
                if (held and InputEvent.META_DOWN_MASK != 0 || down.any { it in WINDOWS_CODES }) mods = mods or KeyCombo.WIN
                // Without a modifier it is the end of a press from before the dialog, such as Enter on the row.
                KeyCombo.windowsKey(e.keyCode)?.let { KeyCombo(mods, it) }?.takeIf { it.refusal() == null }?.let { seen.value = it }
            }
        }
        return false
    }
}
