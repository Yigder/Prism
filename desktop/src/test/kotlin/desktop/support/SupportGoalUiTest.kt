package desktop.support

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.support.SupportGoal
import desktop.ui.settings.Group
import desktop.ui.settings.pages.SupportRows
import desktop.ui.theme.PrismDesktopTheme
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * 1.9.2, the support goal on Windows: the phone's file and rules, drawn under Support Prism. Amounts are made up (the
 * phone tests' resources). Pictures go to `desktop/build/shots/support/`.
 */
class SupportGoalUiTest {
    private fun made() = SupportGoal.parse(File("../app/src/test/resources/support/goal.json").readText())!!

    /** The file the Windows app packs is the phone's: it reads the same. */
    @Test fun theShippedGoalIsThePhonesFile() {
        val phone = SupportGoal.parse(File("../app/src/main/assets/${SupportGoal.ASSET}").readText())
        assertEquals(phone, DesktopSupport.supportGoal())
        assertNull(SupportGoal.parse("{}"))
    }

    private fun draw(name: String, goal: SupportGoal?, dark: Boolean, scale: Float): ByteArray {
        val s = AppSettings().copy(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
        val scene = ImageComposeScene(width = 640, height = if (scale > 1f) 320 else 200, density = Density(1f, scale)) {
            PrismDesktopTheme(settings = s, systemDark = dark) {
                Box(Modifier.background(PrismDesktopTheme.colors.material.background).padding(16.dp)) {
                    Group("About") { SupportRows(goal = goal, open = {}) }
                }
            }
        }
        try {
            var t = 0L
            repeat(10) { scene.render(t); t += 50_000_000L }
            val bytes = scene.render(t).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("no PNG for $name")
            File("build/shots/support").apply { mkdirs() }.resolve("windows-$name.png").writeBytes(bytes)
            return bytes
        } finally {
            scene.close()
        }
    }

    @Test fun drawnLightAndDarkAndWithLargeText() {
        for ((name, dark, scale) in listOf(Triple("light", false, 1f), Triple("dark", true, 1f), Triple("light-large", false, 2f), Triple("dark-large", true, 2f))) {
            val with = draw(name, made(), dark, scale)
            val without = draw("$name-none", null, dark, scale)
            assertTrue("the goal is drawn ($name)", !with.contentEquals(without))
        }
    }

    /** GitHub Sponsors: nothing with no address; with a made-up one, another row. */
    @Test fun sponsorsShowsOnlyWithAnAddress() {
        fun rows(sponsors: String): ByteArray {
            val scene = ImageComposeScene(width = 640, height = 220, density = Density(1f)) {
                PrismDesktopTheme(settings = AppSettings(), systemDark = true) { Group("About") { SupportRows(goal = null, open = {}, sponsors = sponsors) } }
            }
            try {
                scene.render(0L)
                return scene.render(500_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            } finally {
                scene.close()
            }
        }
        assertEquals("", com.prism.music.ui.support.SupportAsks.SPONSORS_URL)
        assertTrue(rows("").contentEquals(rows(com.prism.music.ui.support.SupportAsks.SPONSORS_URL)))
        assertTrue(!rows("").contentEquals(rows("https://example.invalid/sponsors")))
    }

    @Test fun theLineInEnglish() {
        com.prism.music.Strings.withLanguage("en") {
            assertEquals("Test phone: \$40 of \$200, as of Mar 5, 2026", made().line(Locale.US))
        }
    }
}
