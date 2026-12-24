package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Frame
import java.awt.Insets
import java.awt.Rectangle
import java.io.File

/** #901: the window remembers its size, place and whether it was maximized. Only temporary folders are written. */
class WindowPlacementTest {
    @get:Rule val tmp = TemporaryFolder()

    private val main = Screen(Rectangle(0, 0, 1920, 1080), Insets(0, 0, 48, 0))
    private val left = Screen(Rectangle(-1600, 100, 1600, 900), Insets(0, 62, 0, 0))
    private val screens = listOf(main, left)

    private fun opens(r: Rectangle, on: List<Screen> = screens) = openingPlacement(SavedWindow(r, false), on)?.bounds

    @Test fun opensWhereItWasIfTheTitleBarCanBeReached() {
        assertEquals(Rectangle(300, 200, 1200, 760), opens(Rectangle(300, 200, 1200, 760)))
        // A screen to the left: negative places.
        assertEquals(Rectangle(-1500, 150, 900, 600), opens(Rectangle(-1500, 150, 900, 600)))
        // Partly off the side, but 200 of the title bar are left.
        assertEquals(Rectangle(1700, 200, 900, 600), opens(Rectangle(1700, 200, 900, 600)))
        assertNull(opens(Rectangle(1800, 200, 900, 600)))
        // That monitor is gone; above the screen; under the taskbar.
        assertNull(opens(Rectangle(-1500, 150, 900, 600), listOf(main)))
        assertNull(opens(Rectangle(300, -40, 900, 600)))
        assertNull(opens(Rectangle(300, 1040, 900, 600)))
        assertNull(openingPlacement(null, screens))
        assertNull(openingPlacement(SavedWindow(Rectangle(0, 0, 900, 600), true), emptyList()))
    }

    @Test fun theSizeIsKeptSensible() {
        assertEquals(Rectangle(10, 10, 640, 500), opens(Rectangle(10, 10, 200, 1)))
        assertEquals(Rectangle(10, 10, 3520, 1080), opens(Rectangle(10, 10, 90_000, 90_000)))
    }

    @Test fun whatIsRemembered() {
        val max = WindowMaximizer()
        val start = Rectangle(300, 200, 1200, 760)
        assertEquals(SavedWindow(start, false), placementToSave(start, Frame.NORMAL, null, max))
        assertNull(placementToSave(start, Frame.ICONIFIED, null, max))
        assertNull(placementToSave(start, Frame.MAXIMIZED_BOTH, null, max))
        assertNull(placementToSave(Rectangle(-32000, -32000, 160, 28), Frame.NORMAL, null, max))
        val filled = max.toggle(start, screens)
        assertEquals(SavedWindow(start, true), placementToSave(filled, Frame.NORMAL, null, max))
        // Full screen: never the screen itself.
        assertEquals(SavedWindow(start, true), placementToSave(main.bounds, Frame.NORMAL, filled, max))
        max.toggle(filled, screens)
        assertEquals(SavedWindow(start, false), placementToSave(main.bounds, Frame.NORMAL, start, max))
    }

    @Test fun maximizedOpensMaximizedAndRestoresToItsOldBounds() {
        val start = Rectangle(300, 200, 1200, 760)
        val saved = openingPlacement(SavedWindow(start, true), screens)!!
        val max = WindowMaximizer()
        val filled = max.maximize(saved.bounds, screens)
        assertEquals(Rectangle(0, 0, 1920, 1032), filled)
        assertEquals(start, max.toggle(filled, screens))
    }

    @Test fun writtenAndReadBack() {
        val file = File(tmp.root, WindowPlacementStore.FILE)
        val store = WindowPlacementStore(file)
        assertNull(store.load())
        store.flush()
        assertEquals(false, file.exists())
        val window = SavedWindow(Rectangle(-1500, 150, 900, 600), true)
        store.note(window)
        store.note(null)
        store.flush()
        assertEquals(window, WindowPlacementStore(file).load())
        // The same again isn't written again.
        file.delete()
        store.flush()
        assertEquals(false, file.exists())
    }

    @Test fun aBrokenFileIsNoFile() {
        val file = tmp.newFile()
        val store = WindowPlacementStore(file)
        listOf(
            "", "rubbish", "x=1\ny=2\nwidth=3", "x=a\ny=2\nwidth=3\nheight=4", "x=999999999\ny=2\nwidth=3\nheight=4",
            "x=1\ny=2\nwidth=-5\nheight=4", "x=99999999999999\ny=2\nwidth=3\nheight=4", "x=\\uZZZZ", "x".repeat(10_000),
        ).forEach {
            file.writeText(it)
            assertNull(it.take(40), store.load())
        }
        assertNull(WindowPlacementStore(tmp.newFolder()).load())
    }
}
