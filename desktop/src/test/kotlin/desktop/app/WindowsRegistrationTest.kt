package desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B49: what the installed app registers. Nothing here touches Prism's own keys. */
class WindowsRegistrationTest {
    private val exe = "C:\\Users\\Test\\AppData\\Local\\Prism\\Prism.exe"

    @Test fun prismLinksOpenTheInstalledApp() {
        val v = WindowsRegistration.values(exe)
        assertTrue(v.contains(WindowsRegistration.RegValue("HKCU\\Software\\Classes\\prism", "URL Protocol", "")))
        assertTrue(v.contains(WindowsRegistration.RegValue("HKCU\\Software\\Classes\\prism\\shell\\open\\command", null, "\"$exe\" \"%1\"")))
    }

    @Test fun musicTypesOnlyGetPrismInOpenWithNeverTheirDefault() {
        val v = WindowsRegistration.values(exe)
        for (ext in SUPPORTED_AUDIO_EXTENSIONS) {
            assertTrue(ext, v.contains(WindowsRegistration.RegValue("HKCU\\Software\\Classes\\.$ext\\OpenWithProgids", WindowsRegistration.PROG_ID, "")))
            // A type's own default value (its handler) is never written.
            assertFalse(ext, v.any { it.key == "HKCU\\Software\\Classes\\.$ext" })
        }
        // Everything stays under the current user.
        assertTrue(v.all { it.key.startsWith("HKCU\\Software\\Classes\\") })
    }

    @Test fun regArgumentsForDefaultAndNamedValues() {
        assertEquals(listOf("reg", "add", "K", "/ve", "/t", "REG_SZ", "/d", "x", "/f"), WindowsRegistration.addArgs(WindowsRegistration.RegValue("K", null, "x")))
        assertEquals(listOf("reg", "add", "K", "/v", "N", "/t", "REG_SZ", "/d", "", "/f"), WindowsRegistration.addArgs(WindowsRegistration.RegValue("K", "N", "")))
    }

    @Test fun writesOnlyWhenSomethingDiffers() {
        val current = "    (Default)    REG_SZ    \"$exe\" \"%1\""
        val name = "    (Default)    REG_SZ    Prism Music"
        assertFalse(WindowsRegistration.needsWrite(current, openWithQuery = "Prism.AudioFile REG_SZ", nameQuery = name, exe = exe))
        assertTrue(WindowsRegistration.needsWrite("", openWithQuery = "x", nameQuery = name, exe = exe))
        assertTrue(WindowsRegistration.needsWrite(current.replace("Prism.exe", "Old.exe"), "x", name, exe))
        assertTrue(WindowsRegistration.needsWrite(current, openWithQuery = null, nameQuery = name, exe = exe))
        // Registered by 1.9.1 or before, under the old name: written again.
        assertTrue(WindowsRegistration.needsWrite(current, "x", "    (Default)    REG_SZ    Prism", exe))
    }

    @Test fun aDevelopmentRunRegistersNothing() {
        // Not the installed app (no jpackage.app-path): reg.exe is never run.
        var ran = false
        WindowsRegistration.registerIfInstalled { ran = true; null }
        Thread.sleep(50)
        assertFalse(ran)
    }

    @Test fun aTestCopyWithItsOwnDataFolderLeavesTheLinksAlone() {
        val app = java.io.File.createTempFile("Prism", ".exe")
        val before = listOf("jpackage.app-path", "prism.data").associateWith { System.getProperty(it) }
        try {
            System.setProperty("jpackage.app-path", app.path)
            System.setProperty("prism.data", app.parent)
            var ran = false
            WindowsRegistration.registerIfInstalled { ran = true; null }
            Thread.sleep(100)
            assertFalse(ran)
        } finally {
            before.forEach { (k, v) -> if (v == null) System.clearProperty(k) else System.setProperty(k, v) }
            app.delete()
        }
    }

    /**
     * W3 (1.9.0 check): what reg.exe really writes. The open command holds quotes; passed as they were, Java let them end
     * the argument, reg.exe refused the call and prism:// links opened nothing. Writes one key of its own and removes it.
     */
    @Test fun theOpenCommandReachesTheRegistryWhole() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val mine = "HKCU\\Software\\PrismRegistrationTest-${ProcessHandle.current().pid()}"
        try {
            // A folder with a space too: a Windows user name can have one.
            for (path in listOf(exe, "C:\\Users\\Test Name\\AppData\\Local\\Prism\\Prism.exe")) {
                val values = WindowsRegistration.values(path).map { it.copy(key = it.key.replace("HKCU\\Software\\Classes", mine)) }
                assertTrue(values.all { it.key.startsWith(mine) })
                for (v in values) assertTrue("$v", WindowsRegistration.runReg(WindowsRegistration.addArgs(v)) != null)
                for (v in values.filter { it.data.isNotEmpty() }) {
                    val read = WindowsRegistration.runReg(listOf("reg", "query", v.key) + if (v.name == null) listOf("/ve") else listOf("/v", v.name!!)).orEmpty()
                    assertTrue("${v.key}: $read", read.contains("REG_SZ    ${v.data}"))
                }
                assertFalse(WindowsRegistration.needsWrite(
                    WindowsRegistration.runReg(listOf("reg", "query", "$mine\\prism\\shell\\open\\command", "/ve")).orEmpty(),
                    WindowsRegistration.runReg(listOf("reg", "query", "$mine\\.mp3\\OpenWithProgids", "/v", WindowsRegistration.PROG_ID)),
                    WindowsRegistration.runReg(listOf("reg", "query", "$mine\\${WindowsRegistration.PROG_ID}", "/ve")).orEmpty(), path,
                ))
            }
        } finally {
            WindowsRegistration.runReg(listOf("reg", "delete", mine, "/f"))
        }
    }

    @Test fun aPathWithLettersRegExeGarblesIsNotWrittenAgain() {
        val exe = "C:\\Users\\Jos\u00e9\\AppData\\Local\\Prism\\Prism.exe"
        val printed = "    (Default)    REG_SZ    \"C:\\Users\\Jos\u00c3\u00a9\\AppData\\Local\\Prism\\Prism.exe\" \"%1\""
        val named = "    (Default)    REG_SZ    Prism Music"
        assertFalse(WindowsRegistration.needsWrite(printed, openWithQuery = "x", nameQuery = named, exe = exe))
        assertTrue(WindowsRegistration.needsWrite(printed.replace("Prism.exe", "Old.exe"), "x", named, exe))
    }

    // The installer writes the same entries (so that uninstalling takes them away): both lists have to say the same.
    @Test fun theInstallerKeepsTheSameEntries() {
        val script = listOf(java.io.File("installer/name-msi.ps1"), java.io.File("desktop/installer/name-msi.ps1")).first { it.isFile }.readText()
        val types = Regex("""[$]audio = '([^']+)'""").find(script)!!.groupValues[1].split(' ')
        assertEquals(SUPPORTED_AUDIO_EXTENSIONS.sorted(), types)
        // Each key and value's name, as the script has them.
        val root = "HKCU\\Software\\Classes\\"
        val kinds = Regex("""@\('(prism|Prism\.AudioFile)', """).findAll(script).map { it.groupValues[1] }.toList()
        assertEquals(listOf("prism", WindowsRegistration.PROG_ID), kinds)
        val perKind = Regex("""Add-Reg "?\$\(?\$?kind\[0\]\)?(\S*?)"? [$]null""").findAll(script).map { it.groupValues[1] }.toList()
        val installer = kinds.flatMap { k -> perKind.map { root + k + it to null } } + (root + "prism" to "URL Protocol") +
            types.map { root + ".$it\\OpenWithProgids" to WindowsRegistration.PROG_ID }
        assertEquals(WindowsRegistration.values("C:\\Prism.exe").map { it.key to it.name }.toSet(), installer.toSet())
    }
}
