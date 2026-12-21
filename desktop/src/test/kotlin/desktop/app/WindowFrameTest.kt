package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Dimension
import java.awt.Insets
import java.awt.Point
import java.awt.Rectangle

/** #875: maximize keeps off the taskbar, on whichever screen; dragging and resizing a window with no frame. */
class WindowFrameTest {
    // Taskbar at the bottom, at the left (a screen left of the first, so negative places), at the top (a scaled screen).
    private val main = Screen(Rectangle(0, 0, 1920, 1080), Insets(0, 0, 48, 0))
    private val left = Screen(Rectangle(-1600, 100, 1600, 900), Insets(0, 62, 0, 0))
    private val scaled = Screen(Rectangle(1920, 0, 2560, 1440), Insets(40, 0, 0, 0))
    private val screens = listOf(main, left, scaled)

    @Test fun maximizedFillsTheWorkAreaOfTheScreenItIsOn() {
        fun on(x: Int, y: Int) = WindowMaximizer().toggle(Rectangle(x, y, 800, 600), screens)
        assertEquals(Rectangle(0, 0, 1920, 1032), on(100, 100))
        assertEquals(Rectangle(-1538, 100, 1538, 900), on(-1200, 200))
        assertEquals(Rectangle(1920, 40, 2560, 1400), on(2200, 100))
        // Across two screens: the one with most of it.
        assertEquals(Rectangle(1920, 40, 2560, 1400), on(1620, 100))
        val right = Screen(Rectangle(0, 0, 1920, 1080), Insets(0, 0, 0, 70))
        assertEquals(Rectangle(0, 0, 1850, 1080), workArea(right))
    }

    @Test fun aTaskbarThatHidesItselfKeepsAPixel() {
        val bare = Screen(Rectangle(0, 0, 1920, 1080))
        assertEquals(Rectangle(0, 0, 1920, 1079), workArea(bare, ScreenSide.BOTTOM))
        assertEquals(Rectangle(1, 0, 1919, 1080), workArea(bare, ScreenSide.LEFT))
        assertEquals(Rectangle(0, 0, 1920, 1080), workArea(bare))
        // One that's shown already takes its own space.
        assertEquals(Rectangle(0, 0, 1920, 1032), workArea(main, ScreenSide.BOTTOM))
    }

    @Test fun backToTheOldSizeAndPlace() {
        val max = WindowMaximizer()
        val start = Rectangle(300, 200, 1200, 760)
        val full = max.toggle(start, screens)
        assertTrue(max.isMaximized(full))
        // Scaling may be a pixel off.
        assertTrue(max.isMaximized(Rectangle(full.x, full.y, full.width - 1, full.height + 1)))
        // Maximized again (Windows' own): the way back is still the first place.
        assertEquals(full, max.maximize(full, screens))
        assertEquals(start, max.toggle(full, screens))
        assertFalse(max.isMaximized(start))
        // Its screen unplugged meanwhile: centered on the one left.
        val away = WindowMaximizer()
        val there = away.toggle(Rectangle(2200, 100, 800, 600), screens)
        assertEquals(Rectangle(560, 216, 800, 600), away.toggle(there, listOf(main)))
    }

    @Test fun aWholeScreenIsNotAPlaceToGoBackTo() {
        // Windows maximized it itself, and its bounds already cover the taskbar.
        val max = WindowMaximizer()
        val start = Rectangle(300, 200, 1200, 760)
        max.toggle(max.toggle(start, screens), screens)
        val full = max.maximize(Rectangle(main.bounds), screens)
        assertEquals(Rectangle(0, 0, 1920, 1032), full)
        assertEquals(start, max.toggle(full, screens))
        // Never seen at another size: smaller, in the middle.
        val fresh = WindowMaximizer()
        assertEquals(Rectangle(240, 129, 1440, 774), fresh.toggle(fresh.maximize(Rectangle(main.bounds), screens), screens))
    }

    @Test fun withNoScreenForAMomentItStaysAsItIs() {
        val max = WindowMaximizer()
        val start = Rectangle(300, 200, 1200, 760)
        assertEquals(start, max.toggle(start, emptyList()))
        val full = max.toggle(start, screens)
        assertEquals(full, max.toggle(full, emptyList()))
        assertEquals(start, max.toggle(full, screens))
    }

    @Test fun draggedDownItComesAwayUnderThePointer() {
        val max = WindowMaximizer()
        assertNull(max.dragOut(Rectangle(10, 10, 800, 600), Point(20, 20)))
        val full = max.toggle(Rectangle(300, 200, 1200, 760), screens)
        assertEquals(Rectangle(1440 - 900, 0, 1200, 760), max.dragOut(full, Point(1440, 12)))
        assertFalse(max.isMaximized(full))
    }

    @Test fun edgesAndCornersTakeNoMoreThanTheStripsDid() {
        val zones = gripZones(1200, 760)
        assertEquals(Grip.entries.toSet(), zones.map { it.first }.toSet())
        for ((grip, z) in zones) {
            val inStrip = z.x + z.width <= GRIP_DEPTH || z.x >= 1200 - GRIP_DEPTH || z.y + z.height <= GRIP_TOP || z.y >= 760 - GRIP_DEPTH
            assertTrue("$grip $z reaches into the page", inStrip)
        }
        fun at(x: Int, y: Int) = zones.firstOrNull { it.second.contains(x, y) }?.first
        // A corner is hit well along both of its edges.
        assertEquals(Grip.BOTTOM_RIGHT, at(1185, 756))
        assertEquals(Grip.BOTTOM_RIGHT, at(1196, 745))
        assertEquals(Grip.TOP_LEFT, at(3, 15))
        assertEquals(Grip.RIGHT, at(1195, 300))
        // Under the top strip the title bar's buttons are free.
        assertNull(at(1150, 6))
        assertNull(at(1186, 10))
    }

    @Test fun resizingKeepsTheOtherSidesPut() {
        val start = Rectangle(100, 100, 800, 600)
        val small = Dimension(200, 200)
        assertEquals(Rectangle(100, 100, 850, 570), resized(start, Grip.BOTTOM_RIGHT, 50, -30, small))
        assertEquals(Rectangle(60, 100, 840, 600), resized(start, Grip.LEFT, -40, 99, small))
        assertEquals(Rectangle(700, 500, 200, 200), resized(start, Grip.TOP_LEFT, 5000, 5000, small))
    }

    @Test fun theLeastSizeIs900x600OrTheScreensWorkAreaIfThatIsSmaller() {
        // 1920 × 1080 with a 48 px taskbar (the work area is 1920 × 1032), and a small screen: 1093 × 614 dp and one of 800 × 480.
        assertEquals(Dimension(900, 600), minimumWindowSize(main))
        assertEquals(Dimension(900, 566), minimumWindowSize(Screen(Rectangle(0, 0, 1093, 614), Insets(0, 0, 48, 0))))
        assertEquals(Dimension(800, 480), minimumWindowSize(Screen(Rectangle(0, 0, 800, 480))))
        assertEquals(Dimension(900, 600), minimumWindowSize(null))
        // The screen the window is on: the scaled one beside the first.
        assertEquals(Dimension(900, 600), minimumWindowSize(Rectangle(2200, 100, 1000, 700), screens))
        assertEquals(Dimension(900, 600), minimumWindowSize(Rectangle(10, 10, 1000, 700), emptyList()))
    }
}
