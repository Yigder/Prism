package desktop.app

import com.prism.music.R
import com.prism.music.tr
import desktop.data.DesktopPaths
import desktop.ui.about.AboutStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Prism for Windows is named "Prism Music" (1.9.2) where it is a title; what updates, pins and registrations hang on
 * keeps the short name. Reads the build file and the window's sources.
 */
class AppNameTest {
    private fun source(path: String) = listOf(File(path), File("desktop", path)).first { it.isFile }.readText()

    @Test fun whatUpdatesDependOnKeepsItsName() {
        val build = source("build.gradle.kts")
        for (line in listOf(
            "packageName = \"Prism\"",
            "installationPath = \"PrismApp\"",
            "upgradeUuid = \"6f1b8c1e-3d0a-4c55-9a77-2b0b3f8e9a10\"",
            "perUserInstall = true",
            "rename { \"Prism-Setup-\$prismVersion",
            "include(\"Prism-\${msiVersionOf(prismVersion)}.msi\")",
        )) assertTrue(line, line in build)
        assertEquals(File("C:\\local", "Prism"), DesktopPaths.resolve(property = null, localAppData = "C:\\local", home = "C:\\home"))
        assertEquals("Prism.AudioFile", WindowsRegistration.PROG_ID)
        assertTrue(WindowsRegistration.values("C:\\x\\Prism.exe").any { it.key == "HKCU\\Software\\Classes\\prism\\shell\\open\\command" })
    }

    @Test fun theTitlesSayPrismMusic() {
        assertEquals("Prism Music", AboutStrings.APP_NAME)
        assertEquals("Prism Music", tr(R.string.app_name))
        assertTrue("title = desktop.ui.about.AboutStrings.APP_NAME" in source("src/main/kotlin/desktop/app/Main.kt"))
        assertTrue("text = desktop.ui.about.AboutStrings.APP_NAME" in source("src/main/kotlin/desktop/ui/chrome/WindowChrome.kt"))
        assertEquals("Prism Music", WindowsRegistration.values("C:\\x\\Prism.exe").first { it.key.endsWith(WindowsRegistration.PROG_ID) }.data)
    }

    @Test fun theInstallerSaysPrismMusic() {
        val build = source("build.gradle.kts")
        for (line in listOf("val appTitle = \"Prism Music\"", "description = appTitle", "menuGroup = appTitle", "installer/name-msi.ps1")) {
            assertTrue(line, line in build)
        }
    }

    /** Run by hand while Prism is open: without this Windows can't close the launcher, and gives up on both processes. */
    @Test fun theInstallerMayCloseAnOpenPrism() {
        assertTrue("VALUES ('MSIRMSHUTDOWN', '1')" in source("installer/name-msi.ps1"))
    }
}
