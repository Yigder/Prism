package desktop.os

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Rectangle
import java.awt.Window
import java.io.File
import javax.swing.filechooser.FileSystemView
import kotlin.concurrent.thread

/**
 * Windows' own windows for opening and saving files. Java hands Windows a hidden window of its own as their owner, so
 * they opened in the screen's top left corner whatever window they came from; [showOverApp] puts them over Prism Music's.
 */
object FileWindows {
    private const val DIALOG_CLASS = "#32770"
    private const val LOOK_MS = 4_000L

    /** The window a file dialog belongs to: the one in use, else one that is open. */
    fun owner(): Frame? {
        fun frameOf(w: Window?): Frame? = generateSequence(w) { it.owner }.filterIsInstance<Frame>().firstOrNull { it.isShowing }
        return frameOf(KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow) ?: Frame.getFrames().firstOrNull { it.isShowing }
    }

    /** Where a dialog of [size] goes: the middle of [over], but whole on the screen's free [area] where it fits. */
    internal fun placeOver(over: Rectangle, size: java.awt.Dimension, area: Rectangle): java.awt.Point {
        fun fit(at: Int, long: Int, from: Int, room: Int) = at.coerceAtMost(from + room - long).coerceAtLeast(from)
        return java.awt.Point(
            fit(over.x + (over.width - size.width) / 2, size.width, area.x, area.width),
            fit(over.y + (over.height - size.height) / 2, size.height, area.y, area.height),
        )
    }

    /** Shows the dialog and waits for the answer, as `isVisible = true` does. Where it can't be moved it opens as before. */
    fun FileDialog.showOverApp() {
        startIn(this)
        val frame = owner as? Frame
        if (frame != null && System.getProperty("os.name").orEmpty().startsWith("Windows")) runCatching {
            val app = HWND(com.sun.jna.Native.getWindowPointer(frame))
            val before = ownDialogs()
            thread(isDaemon = true, name = "file-window-place") { runCatching { place(app, before) } }
        }
        isVisible = true
    }

    /**
     * A dialog with no folder of its own starts in Documents (from then on Windows opens it where it was last used).
     * Without one it starts in the program's working folder: Windows' System32 when Prism Music starts with Windows.
     */
    internal fun startIn(dialog: FileDialog, documents: () -> File? = { FileSystemView.getFileSystemView().defaultDirectory }) {
        if (dialog.directory != null) return
        runCatching(documents).getOrNull()?.takeIf { it.isDirectory }?.let { dialog.directory = it.path }
    }

    private fun place(app: HWND, before: Set<HWND>) {
        val end = System.currentTimeMillis() + LOOK_MS
        while (System.currentTimeMillis() < end) {
            val w = ownDialogs().firstOrNull { it !in before && User32.INSTANCE.IsWindowVisible(it) }
            if (w != null) {
                // Windows may size it once more as it opens: put right a few times, then the listener's to move.
                repeat(3) { move(w, app); Thread.sleep(40) }
                return
            }
            Thread.sleep(5)
        }
    }

    private fun move(w: HWND, app: HWND) {
        val u = User32.INSTANCE
        val over = RECT(); val own = RECT()
        if (!u.GetWindowRect(app, over) || !u.GetWindowRect(w, own)) return
        val info = WinUser.MONITORINFO()
        if (!u.GetMonitorInfo(u.MonitorFromWindow(app, WinUser.MONITOR_DEFAULTTONEAREST), info).booleanValue()) return
        val at = placeOver(over.toRectangle(), own.toRectangle().size, info.rcWork.toRectangle())
        if (at.x != own.left || at.y != own.top) {
            u.SetWindowPos(w, null, at.x, at.y, 0, 0, WinUser.SWP_NOSIZE or WinUser.SWP_NOZORDER or WinUser.SWP_NOACTIVATE)
        }
    }

    /** This program's dialog windows (Windows' own kind) that are open now. */
    private fun ownDialogs(): Set<HWND> {
        val me = Kernel32.INSTANCE.GetCurrentProcessId()
        val found = LinkedHashSet<HWND>()
        User32.INSTANCE.EnumWindows({ w, _ ->
            val pid = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(w, pid)
            if (pid.value == me) {
                val name = CharArray(32)
                val n = User32.INSTANCE.GetClassName(w, name, name.size)
                if (String(name, 0, n) == DIALOG_CLASS) found += w
            }
            true
        }, null)
        return found
    }
}
