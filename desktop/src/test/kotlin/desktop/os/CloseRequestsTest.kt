package desktop.os

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Windows' questions sent to Prism's own unseen window, as an installer and a sign-out send them. Nothing else gets them. */
class CloseRequestsTest {
    private fun send(w: WinDef.HWND, message: Int, ending: Long, why: Long) =
        User32.INSTANCE.SendMessage(w, message, WinDef.WPARAM(ending), WinDef.LPARAM(why)).toLong()

    @Test fun anInstallerOrASignOutEndsPrismOnce() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val asked = AtomicInteger()
        val c = CloseRequests.listen(holdMs = 300) { asked.incrementAndGet() }
        assertNotNull(c)
        c!!.awaitReady()
        val w = c.window!!
        assertFalse("never seen", User32.INSTANCE.IsWindowVisible(w))
        assertNull("a window of its own, or Windows wouldn't ask it", User32.INSTANCE.GetParent(w))
        assertEquals("Prism may be closed", 1L, send(w, CloseRequests.WM_QUERYENDSESSION, 0, CloseRequests.ENDSESSION_CLOSEAPP))
        assertEquals("only a question so far", 0, asked.get())
        send(w, CloseRequests.WM_ENDSESSION, 0, CloseRequests.ENDSESSION_CLOSEAPP)
        assertEquals("another program said no: nothing ends", 0, asked.get())
        send(w, CloseRequests.WM_ENDSESSION, 1, CloseRequests.ENDSESSION_CLOSEAPP)
        assertEquals(1, asked.get())
        send(w, CloseRequests.WM_ENDSESSION, 1, CloseRequests.ENDSESSION_CLOSEAPP)
        assertEquals("once", 1, asked.get())
        c.close()
        val until = System.currentTimeMillis() + 5_000
        while (c.window != null && System.currentTimeMillis() < until) Thread.sleep(20)
        assertNull(c.window)
    }

    @Test fun aSignOutIsHeldUntilPrismHasWrittenItsThings() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        CloseRequests.listen(holdMs = 300) {}!!.use { c ->
            c.awaitReady()
            val before = System.nanoTime()
            send(c.window!!, CloseRequests.WM_ENDSESSION, 1, 0)
            assertTrue((System.nanoTime() - before) / 1_000_000 >= 290)
        }
    }
}
