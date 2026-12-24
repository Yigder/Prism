package desktop.os

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Windows asking Prism to close (1.9.2): an installer that finds Prism open (its update, run by hand), or the listener
 * signing out or shutting the PC down. Java's own windows let that pass, so the installer waited half a minute and then
 * said it couldn't close Prism. An unseen window of Prism's own takes the question, whether the main window is open or
 * Prism is in the tray, and [onEnd] quits as the tray's Quit does: the queue, the history and the database are written.
 *
 * Windows ends the process as soon as the answer to a sign-out is given, so that one is held back for [holdMs] at most
 * (Prism is gone before that); an installer waits for the process itself.
 */
internal class CloseRequests private constructor(private val holdMs: Long, private val onEnd: () -> Unit) : AutoCloseable {
    private val ready = CountDownLatch(1)
    @Volatile private var threadId = 0
    /** The unseen window, for a test. */
    @Volatile internal var window: WinDef.HWND? = null
        private set
    private var asked = false

    // Kept as long as this is: Windows must never call into freed memory.
    private val proc = object : WinUser.WindowProc {
        override fun callback(hwnd: WinDef.HWND?, message: Int, wParam: WinDef.WPARAM, lParam: WinDef.LPARAM): WinDef.LRESULT {
            when (message) {
                WM_QUERYENDSESSION -> return WinDef.LRESULT(1)
                // wParam 0: another program said no, and nothing ends.
                WM_ENDSESSION -> {
                    if (wParam.toInt() != 0 && !asked) {
                        asked = true
                        runCatching(onEnd).onFailure { System.err.println("closing for Windows: $it") }
                        if (lParam.toLong() and ENDSESSION_CLOSEAPP == 0L) runCatching { Thread.sleep(holdMs) }
                    }
                    return WinDef.LRESULT(0)
                }
            }
            return User32.INSTANCE.DefWindowProc(hwnd, message, wParam, lParam)
        }
    }

    private fun start() {
        Thread({
            try {
                runCatching(::listen).onFailure { System.err.println("close requests: $it") }
            } finally {
                window = null
                ready.countDown()
            }
        }, "prism-close-requests").apply { isDaemon = true }.start()
    }

    private fun listen() {
        val user = User32.INSTANCE
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()
        val module = Kernel32.INSTANCE.GetModuleHandle(null)
        // A name of its own for each: a class stays bound to the procedure it was registered with.
        val name = "PrismCloseRequests${System.identityHashCode(this)}"
        val kind = WinUser.WNDCLASSEX().apply { hInstance = module; lpfnWndProc = proc; lpszClassName = name }
        check(user.RegisterClassEx(kind).toInt() != 0) { "no window class" }
        try {
            // A top-level window, never shown: a message-only one isn't asked.
            val made = user.CreateWindowEx(WS_EX_TOOLWINDOW, name, "", 0, 0, 0, 0, 0, null, null, module, null) ?: error("no window")
            window = made
            ready.countDown()
            val msg = WinUser.MSG()
            while (user.GetMessage(msg, null, 0, 0) > 0) {
                user.TranslateMessage(msg)
                user.DispatchMessage(msg)
            }
            user.DestroyWindow(made)
        } finally {
            user.UnregisterClass(name, module)
        }
    }

    internal fun awaitReady() = ready.await(5, TimeUnit.SECONDS)

    override fun close() {
        awaitReady()
        if (window != null) User32.INSTANCE.PostThreadMessage(threadId, WinUser.WM_QUIT, WinDef.WPARAM(0), WinDef.LPARAM(0))
    }

    companion object {
        const val WM_QUERYENDSESSION = 0x0011
        const val WM_ENDSESSION = 0x0016
        /** An installer needs Prism's files; the listener stays signed in. */
        const val ENDSESSION_CLOSEAPP = 1L
        private const val WS_EX_TOOLWINDOW = 0x00000080
        private const val HOLD_MS = 4_000L

        /** Listens from now on; null anywhere but on Windows. [onEnd] is called on a thread of its own, once. */
        fun listen(holdMs: Long = HOLD_MS, onEnd: () -> Unit): CloseRequests? =
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null else CloseRequests(holdMs, onEnd).also { it.start() }
    }
}
