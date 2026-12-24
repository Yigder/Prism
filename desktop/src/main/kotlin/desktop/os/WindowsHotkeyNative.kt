package desktop.os

import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser

private const val WM_HOTKEY = 0x0312
/** WM_APP + 1: ours, to have the loop read what's wanted again. */
private const val WM_WAKE = 0x8001
private const val MOD_NOREPEAT = 0x4000

/** RegisterHotKey with no window: the presses arrive as messages of the registering thread. */
internal class WindowsHotkeyNative : HotkeyNative {
    private val user = User32.INSTANCE
    private val msg = WinUser.MSG()
    @Volatile private var threadId = 0

    override fun prepare() {
        // A thread has no message queue until it first looks for a message.
        user.PeekMessage(msg, null, 0, 0, 0)
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()
    }

    override fun register(id: Int, modifiers: Int, key: Int): Int =
        if (user.RegisterHotKey(null, id, modifiers or MOD_NOREPEAT, key)) 0
        else Native.getLastError().takeIf { it != 0 } ?: -1

    override fun unregister(id: Int) {
        user.UnregisterHotKey(null, id)
    }

    override fun take(): HotkeyEvent {
        while (true) {
            if (user.GetMessage(msg, null, 0, 0) <= 0) return HotkeyEvent.Quit
            when (msg.message) {
                WM_HOTKEY -> return HotkeyEvent.Pressed(msg.wParam.toInt())
                WM_WAKE -> return HotkeyEvent.Wake
            }
        }
    }

    override fun wake() {
        val id = threadId
        if (id != 0) user.PostThreadMessage(id, WM_WAKE, WinDef.WPARAM(0), WinDef.LPARAM(0))
    }
}
