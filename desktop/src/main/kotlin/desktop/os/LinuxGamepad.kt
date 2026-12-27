package desktop.os

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import desktop.ui.input.PadAction
import desktop.ui.input.PadRepeat
import desktop.ui.input.rightStickAction
import desktop.ui.input.stickDirection
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.util.EnumSet
import javax.swing.Timer

/** SDL's standard gamepad layout covers physical pads and the virtual Xbox pad supplied by Steam Input. */
internal class LinuxGamepad private constructor(private val sdl: Sdl) : AutoCloseable {
    private val timer = Timer(16, null)
    private val pads = mutableMapOf<Int, Pointer>()
    private var nextScan = Long.MIN_VALUE

    // SDL is optional. Only initialize its gamepad subsystem, never a second video or audio backend.
    private interface Sdl : Library {
        fun SDL_InitSubSystem(flags: Int): Byte
        fun SDL_QuitSubSystem(flags: Int)
        fun SDL_SetGamepadEventsEnabled(enabled: Byte)
        fun SDL_SetJoystickEventsEnabled(enabled: Byte)
        fun SDL_UpdateGamepads()
        fun SDL_GetGamepads(count: IntByReference): Pointer?
        fun SDL_free(memory: Pointer)
        fun SDL_OpenGamepad(id: Int): Pointer?
        fun SDL_CloseGamepad(pad: Pointer)
        fun SDL_GamepadConnected(pad: Pointer): Byte
        fun SDL_GetGamepadButton(pad: Pointer, button: Int): Byte
        fun SDL_GetGamepadAxis(pad: Pointer, axis: Int): Short
    }

    private fun scan() {
        val count = IntByReference()
        val ids = sdl.SDL_GetGamepads(count) ?: return
        try {
            for (id in ids.getIntArray(0, count.value)) {
                if (id !in pads) sdl.SDL_OpenGamepad(id)?.let { pads[id] = it }
            }
        } finally {
            sdl.SDL_free(ids)
        }
    }

    private fun read(now: Long): Set<PadAction> {
        sdl.SDL_UpdateGamepads()
        if (now >= nextScan) {
            scan()
            nextScan = now + 1000
        }
        pads.values.removeIf { pad ->
            val detached = sdl.SDL_GamepadConnected(pad).toInt() == 0
            if (detached) sdl.SDL_CloseGamepad(pad)
            detached
        }
        val down = EnumSet.noneOf(PadAction::class.java)
        for (pad in pads.values) {
            fun pressed(button: Int) = sdl.SDL_GetGamepadButton(pad, button).toInt() != 0
            for ((button, action) in buttons) if (pressed(button)) down.add(action)
            val stickClick = pressed(RIGHT_STICK)
            if (stickClick) down.add(PadAction.PLAYER)
            fun axis(index: Int) = sdl.SDL_GetGamepadAxis(pad, index).toInt()
            stickDirection(axis(0), axis(1))?.let(down::add)
            // Tab order also gets past text fields and sliders, which handle arrow keys themselves.
            rightStickAction(axis(2), axis(3), stickClick)?.let(down::add)
            if (axis(4) > 16000) down.add(PadAction.QUIETER)
            if (axis(5) > 16000) down.add(PadAction.LOUDER)
        }
        return down
    }

    /** Dispatch only inside the focused Prism window or one of its dialogs. No system-wide key injection. */
    private fun start(window: Window, connected: (Boolean) -> Unit) {
        val repeat = PadRepeat()
        val focus = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        timer.addActionListener {
            val target = focus.focusOwner
            val active = target != null && generateSequence(focus.focusedWindow) { it.owner }.any { it == window }
            if (!active) {
                repeat.reset()
                timer.delay = 150
            } else {
                val now = System.nanoTime() / 1_000_000
                val wasConnected = pads.isNotEmpty()
                val held = read(now)
                if (wasConnected != pads.isNotEmpty()) {
                    repeat.reset()
                    connected(pads.isNotEmpty())
                }
                timer.delay = if (pads.isEmpty()) 250 else 16
                repeat.update(held, now) { action -> action.sendTo(target) }
            }
        }
        timer.start()
    }

    override fun close() {
        timer.stop()
        pads.values.forEach(sdl::SDL_CloseGamepad)
        pads.clear()
        sdl.SDL_QuitSubSystem(INIT_GAMEPAD)
    }

    companion object {
        private const val INIT_GAMEPAD = 0x2000
        private const val RIGHT_STICK = 8
        // SDL_GamepadButton indices. Leave Guide to Steam.
        private val buttons = mapOf(
            0 to PadAction.ACCEPT, 1 to PadAction.BACK, 2 to PadAction.PLAY, 3 to PadAction.SEARCH,
            4 to PadAction.SETTINGS, 6 to PadAction.PLAYER,
            9 to PadAction.PREVIOUS, 10 to PadAction.NEXT,
            11 to PadAction.UP, 12 to PadAction.DOWN, 13 to PadAction.LEFT, 14 to PadAction.RIGHT,
        )

        fun listen(window: Window, connected: (Boolean) -> Unit): LinuxGamepad? {
            if (System.getProperty("os.name") != "Linux" || System.getenv("PRISM_GAMEPAD") == "0") return null
            return runCatching {
                val sdl = Native.load("libSDL3.so.0", Sdl::class.java)
                if (sdl.SDL_InitSubSystem(INIT_GAMEPAD).toInt() == 0) return null
                try {
                    sdl.SDL_SetGamepadEventsEnabled(0)
                    sdl.SDL_SetJoystickEventsEnabled(0)
                    LinuxGamepad(sdl).also { it.start(window, connected) }
                } catch (e: Throwable) {
                    sdl.SDL_QuitSubSystem(INIT_GAMEPAD)
                    throw e
                }
            }.getOrNull()
        }
    }
}
