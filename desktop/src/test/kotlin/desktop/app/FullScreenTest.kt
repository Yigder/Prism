package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Insets
import java.awt.Rectangle

/** #901: full screen covers the whole screen the window is on and goes back to exactly where it was. */
class FullScreenTest {
    private val main = Screen(Rectangle(0, 0, 1920, 1080), Insets(0, 0, 48, 0))
    private val left = Screen(Rectangle(-1600, 100, 1600, 900), Insets(0, 62, 0, 0))
    private var screens = listOf(main, left)
    private var at = Rectangle(300, 200, 1200, 760)
    private val full = FullScreen(now = { Rectangle(at) }, move = { at = it }, screens = { screens })

    @Test fun fillsTheScreenItIsOnAndGoesBack() {
        full.toggle()
        assertTrue(full.on)
        assertEquals(Rectangle(0, 0, 1920, 1080), at)
        full.toggle()
        assertFalse(full.on)
        assertEquals(Rectangle(300, 200, 1200, 760), at)
        at = Rectangle(-1200, 250, 800, 600)
        full.toggle()
        assertEquals(Rectangle(-1600, 100, 1600, 900), at)
        full.leave()
        assertEquals(Rectangle(-1200, 250, 800, 600), at)
    }

    @Test fun aMaximizedWindowComesBackMaximized() {
        val max = WindowMaximizer()
        val start = Rectangle(at)
        at = max.toggle(at, screens)
        full.toggle()
        assertEquals(main.bounds, at)
        full.toggle()
        assertTrue(max.isMaximized(at))
        assertEquals(start, max.toggle(at, screens))
    }

    @Test fun theVideoPutsTheWindowBackOnlyIfItFilledIt() {
        full.enterForVideo()
        full.videoLeft()
        assertFalse(full.on)
        assertEquals(Rectangle(300, 200, 1200, 760), at)
        // F11 first: leaving the video leaves the window full.
        full.toggle()
        full.enterForVideo()
        full.videoLeft()
        assertTrue(full.on)
        full.toggle()
        // The video made it full screen, the listener took it back and asked again: now it is theirs.
        full.enterForVideo()
        full.toggle()
        full.toggle()
        full.videoLeft()
        assertTrue(full.on)
    }

    @Test fun aScreenRemovedMeanwhileCentersTheOldSize() {
        at = Rectangle(-1200, 250, 800, 600)
        full.toggle()
        screens = listOf(main)
        at = Rectangle(main.bounds)
        full.leave()
        assertEquals(Rectangle(560, 216, 800, 600), at)
    }

    @Test fun withNoWindowNothingHappens() {
        val none = FullScreen(now = { null }, move = { error("no window") }, screens = { screens })
        none.toggle()
        assertFalse(none.on)
        assertNull(none.wholeScreen())
    }

    @Test fun escTakesTheTopmostThingFirst() {
        assertEquals(EscapeStep.TOUR, escapeStep(true, true, true, true, true))
        assertEquals(EscapeStep.AMBIENT, escapeStep(false, true, true, true, true))
        assertEquals(EscapeStep.VIDEO, escapeStep(false, false, true, true, true))
        assertEquals(EscapeStep.FULL_SCREEN, escapeStep(false, false, false, true, true))
        assertEquals(EscapeStep.PLAYER, escapeStep(false, false, false, false, true))
        assertEquals(EscapeStep.NOTHING, escapeStep(false, false, false, false, false))
    }
}
