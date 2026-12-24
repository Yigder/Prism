package desktop.app

import com.prism.music.R
import com.prism.music.tr
import desktop.ui.settings.DesktopWords
import desktop.ui.settings.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a Linux computer leaves out of Settings, and when Prism may keep playing in a tray. */
class LinuxRowsTest {
    @Test fun aTrayIsOnlyAskedAboutOnLinux() {
        assertTrue(Os.trayWorks(linux = false) { false })
        assertTrue(Os.trayWorks(linux = true) { true })
        assertFalse(Os.trayWorks(linux = true) { false })
        assertFalse(Os.trayWorks(linux = true) { error("no display") })
    }

    @Test fun windowsHidesNothing() {
        assertEquals(emptySet<String>(), SettingsSearch.hiddenHere(linux = false, tray = true))
    }

    @Test fun linuxHidesWhatOnlyWindowsCanDo() {
        val withTray = SettingsSearch.hiddenHere(linux = true, tray = true)
        assertEquals(setOf(tr(R.string.cn_discord_show), DesktopWords.KEEP_SCREEN_ON, tr(R.string.output_device), tr(R.string.d_hotkeys), tr(R.string.d_hotkeys_switch)), withTray)
        val without = SettingsSearch.hiddenHere(linux = true, tray = false)
        assertTrue(without.containsAll(withTray + DesktopWords.CLOSE_BUTTON + DesktopWords.WINDOWS_NOTIFICATION + tr(R.string.milestone_notification)))
    }

    /** Every name hidden is a row search knows, or hiding it would do nothing. */
    @Test fun theHiddenNamesAreRealRows() {
        val titles = SettingsSearch.all.map { it.title }.toSet()
        assertEquals(emptySet<String>(), SettingsSearch.hiddenHere(linux = true, tray = false) - titles)
    }
}
