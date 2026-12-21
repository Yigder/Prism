package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.Rectangle

/** The window's least size (1.9.1): 900 × 600 dp, not the 200 × 200 pixels it was, however an edge or a corner is pulled. */
class WindowLeastSizeTest {
    @Test fun theWindowIsNeverDraggedBelow900x600() {
        val start = Rectangle(100, 100, 1200, 760)
        // Pulled in from the right and the bottom: it stops at 900 × 600, the top left staying put.
        assertEquals(Rectangle(100, 100, 900, 600), resized(start, Grip.BOTTOM_RIGHT, -5000, -5000))
        // From the left and the top: the far (right, bottom) sides stay put.
        assertEquals(Rectangle(400, 260, 900, 600), resized(start, Grip.TOP_LEFT, 5000, 5000))
        // Along one edge only that side is held; a side already smaller (an old window) isn't pulled out by an edge it didn't touch.
        assertEquals(Rectangle(100, 100, 900, 500), resized(Rectangle(100, 100, 1200, 500), Grip.RIGHT, -999, 40))
        // The default: no more a 200 × 200 window.
        assertEquals(900, resized(start, Grip.RIGHT, -10_000, 0).width)
    }
}
