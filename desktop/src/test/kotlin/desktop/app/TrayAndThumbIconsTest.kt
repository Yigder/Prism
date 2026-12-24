package desktop.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.test.junit4.createComposeRule
import com.prism.music.R
import com.prism.music.tr
import desktop.os.ThumbIcon
import desktop.ui.chrome.ChromeIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TrayAndThumbIconsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theTraysRowsArePreviousPlayOrPauseAndNext() {
        val pressed = mutableListOf<String>()
        val rows = trayTransport(false, { pressed += "previous" }, { pressed += "play" }, { pressed += "next" })
        assertEquals(listOf(tr(R.string.widget_previous), tr(R.string.widget_play), tr(R.string.widget_next)), rows.map { it.label })
        rows.forEach { it.onClick() }
        assertEquals(listOf("previous", "play", "next"), pressed)
        assertEquals(tr(R.string.widget_pause), trayTransport(true, {}, {}, {})[1].label)
    }

    @Test
    fun theAppsIconsAreDrawnAtTheScreensSize() {
        assertEquals(16, thumbIconSize(1.0))
        assertEquals(24, thumbIconSize(1.5))
        var drawn: ThumbIcon? = null
        compose.setContent { drawn = drawThumbIcon(rememberVectorPainter(ChromeIcons.Next), 24, Color.White) }
        compose.runOnIdle {
            val icon = drawn!!
            assertEquals(24 * 24, icon.pixels.size)
            assertTrue("something is drawn", icon.pixels.any { it == -1 })
            assertTrue("on nothing", icon.pixels.any { it ushr 24 == 0 })
        }
    }
}
