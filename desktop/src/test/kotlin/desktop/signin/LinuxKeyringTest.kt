package desktop.signin

import desktop.services.SealedPrefs
import desktop.signin.connect.PairingStore
import desktop.test.TestSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** `secret-tool` in memory, saying what the real one says (nothing at all for a key it can't open or doesn't have). */
private class FakeKeyring : SecretTool {
    var key: String? = null
    var locked = false
    var missing = false
    var stores = 0

    override fun run(args: List<String>, input: String?): ToolResult {
        if (missing) throw IOException("Cannot run program")
        return when (args.first()) {
            "lookup" -> key?.takeIf { !locked }?.let { ToolResult(0, it, "") } ?: ToolResult(1, "", "")
            // A search lists a locked key too (without its secret).
            "search" -> if (key == null) ToolResult(0, "", "") else ToolResult(0, "[/org/freedesktop/secrets/collection/login/1]", "attribute.application = prism-desktop")
            "store" -> if (locked) ToolResult(1, "", "Cannot create an item in a locked collection") else {
                stores++
                key = input
                ToolResult(0, "", "")
            }
            else -> error("not used: ${args.first()}")
        }
    }
}

class LinuxKeyringTest {
    @get:Rule val tmp = TemporaryFolder()

    private val fake = FakeKeyring()
    private val keyring = LinuxKeyring(fake)
    private val secret = "made-up secret".toByteArray()

    private fun protector(purpose: String = "sign-in") = Dpapi(purpose, linux = true, keyring = keyring)

    @Test fun withItsKeyThereItSealsAndOpens() {
        val sealed = keyring.protect("sign-in", secret)
        assertArrayEquals(secret, keyring.unprotect("sign-in", sealed))
        assertNull("sealed for another file", keyring.unprotect("connect-pairings", sealed))
        keyring.protect("sign-in", secret)
        assertEquals("one key for everything", 1, fake.stores)
    }

    @Test fun aKeyGoneFromTheKeyringReadsAsSignedOutAndTheNextSignInMakesANewOne() {
        val file = SealedFile(File(tmp.root, "sign-in.bin"), "PRSI", protector())
        file.write(secret)
        fake.key = null

        assertNull(file.read())
        assertEquals(false, file.unread)

        file.write(secret)
        assertEquals(2, fake.stores)
        assertArrayEquals(secret, file.read())
    }

    @Test fun aLockedKeyringOrAMissingToolKeepsEverything() {
        val path = File(tmp.root, "sign-in.bin")
        val file = SealedFile(path, "PRSI", protector())
        file.write(secret)
        val before = path.readBytes()

        for (broken in listOf<(Boolean) -> Unit>({ fake.locked = it }, { fake.missing = it })) {
            broken(true)
            assertNull(file.read())
            assertTrue(file.unread)
            assertThrows(KeyringUnavailable::class.java) { file.write("another".toByteArray()) }
            assertArrayEquals(before, path.readBytes())
            broken(false)
        }
        assertEquals("never a second key", 1, fake.stores)
        assertArrayEquals(secret, file.read())
    }

    @Test fun aLockedKeyringDoesNotReplaceThePairingsOrDeleteSealedPrefs() {
        val pairings = PairingStore(tmp.root, protector("connect-pairings"))
        pairings.save("phone-1", "A phone", "made-up key")
        val prefsFile = File(tmp.root, "lastfm.bin")
        SealedPrefs(prefsFile, protector("lastfm")).edit().putString("session", "made-up").commit()

        fake.locked = true
        PairingStore(tmp.root, protector("connect-pairings"))
        SealedPrefs(prefsFile, protector("lastfm")).edit().remove("session").commit()
        fake.locked = false

        assertEquals(mapOf("phone-1" to "A phone"), PairingStore(tmp.root, protector("connect-pairings")).paired())
        assertEquals("made-up", SealedPrefs(prefsFile, protector("lastfm")).getString("session", null))
    }

    @Test fun theSignInSaysTheKeyringCantBeRead() {
        fun store() = SignInStore(TestSettings.fresh(), tmp.root, protector())
        assertNotNull(store().signInFrom(FakeSignIn.plain) as? SignInResult.Done)

        fake.locked = true
        val locked = store()
        assertEquals(false, locked.load())
        assertTrue(locked.keyringUnreadable)
        assertEquals(SignInResult.Refused(SignInStrings.COULD_NOT_SAVE), locked.signInFrom(FakeSignIn.plain))

        fake.locked = false
        assertTrue(store().load())
    }

    @Test fun theProgramIsFoundByItsFullPath() {
        val usual = File(tmp.newFolder("usr-bin"), "secret-tool")
        val other = File(tmp.newFolder("on-path"), "secret-tool").apply { writeText("x"); setExecutable(true) }
        assertEquals(other, LinuxKeyring.find(usual = listOf(usual), path = "relative${File.pathSeparator}${other.parent}"))
        usual.writeText("x"); usual.setExecutable(true)
        assertEquals(usual, LinuxKeyring.find(usual = listOf(usual), path = other.parent))
        assertThrows(KeyringUnavailable::class.java) { LinuxKeyring.find(usual = emptyList(), path = "") }
    }

    @Test fun theSignInFolderOnWindowsIsAsItWas() {
        val home = tmp.newFolder("home").path
        val local = tmp.newFolder("local").path
        assertEquals(File(local, "Prism"), SignInPaths.dataDir(null, local, home, "Windows 11"))
        assertEquals(File(File(home, "AppData/Local"), "Prism"), SignInPaths.dataDir(null, null, home, "Windows 11"))
        assertEquals(File(File(home, "AppData/Local"), "Prism"), SignInPaths.dataDir(null, " ", home, "Windows 11"))
    }
}
