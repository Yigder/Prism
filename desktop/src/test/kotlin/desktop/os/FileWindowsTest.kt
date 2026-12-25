package desktop.os

import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where Windows' open and save windows go. That they move there is seen in Windows Sandbox. */
class FileWindowsTest {
    private val screen = Rectangle(0, 0, 1920, 1040)

    @Test fun aFileWindowOpensInTheMiddleOfTheApp() =
        assertEquals(Point(520, 240), FileWindows.placeOver(Rectangle(420, 90, 1200, 900), Dimension(1000, 600), screen))

    @Test fun itStaysWholeOnTheAppsScreen() {
        assertEquals("app at the right edge", Point(920, 440), FileWindows.placeOver(Rectangle(1500, 800, 900, 700), Dimension(1000, 600), screen))
        assertEquals("app at the left edge", Point(0, 0), FileWindows.placeOver(Rectangle(-600, -300, 900, 700), Dimension(1000, 600), screen))
        assertEquals("a screen left of the first", Point(-1460, 220), FileWindows.placeOver(Rectangle(-1920, 0, 1920, 1040), Dimension(1000, 600), Rectangle(-1920, 0, 1920, 1040)))
    }

    @Test fun aFileWindowStartsInDocumentsUnlessItHasAFolder() {
        org.junit.Assume.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        val documents = java.io.File("build").absoluteFile.apply { mkdirs() }
        val open = java.awt.FileDialog(null as java.awt.Frame?)
        FileWindows.startIn(open) { documents }
        assertEquals(documents, java.io.File(open.directory).absoluteFile)
        val pictures = java.awt.FileDialog(null as java.awt.Frame?).apply { directory = "C:/made-up/Pictures" }
        FileWindows.startIn(pictures) { documents }
        assertEquals(java.io.File("C:/made-up/Pictures"), java.io.File(pictures.directory))
    }

    @Test fun oneLargerThanTheScreenKeepsItsTitleInView() =
        assertEquals(Point(0, 0), FileWindows.placeOver(Rectangle(100, 100, 700, 500), Dimension(2200, 1300), screen))
}
