package desktop.signin

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import java.io.File

/**
 * Where the sign-in lives: the data folder `%LOCALAPPDATA%\Prism`, or `-Dprism.data=<folder>` (tests, checks).
 * A tiny resolver of this branch's own; the orchestrator merges it with the shared `DesktopPaths` (same rule).
 */
internal object SignInPaths {
    fun dataDir(
        property: String? = System.getProperty(desktop.data.DesktopPaths.DATA_PROPERTY),
        localAppData: String? = System.getenv("LOCALAPPDATA"),
        home: String = System.getProperty("user.home", "."),
        osName: String = System.getProperty("os.name"),
    ): File {
        // Windows without LOCALAPPDATA keeps the folder it always had here: AppData/Local, not DesktopPaths' last resort.
        val local = localAppData?.takeIf { it.isNotBlank() }
            ?: if (osName.startsWith("Windows")) File(home, "AppData/Local").path else null
        return desktop.data.DesktopPaths.resolve(property, local, home, osName).apply { mkdirs() }
    }
}

/** Seals bytes so only this user can open them again. */
interface Protector {
    fun protect(plain: ByteArray): ByteArray
    /** The plain bytes, or null when [sealed] isn't ours (another user's, another PC's, altered or not sealed at all). */
    fun unprotect(sealed: ByteArray): ByteArray?
}

/**
 * Windows' own per-user protection (DPAPI, `CryptProtectData` in the current user's scope) through JNA. [purpose] is
 * mixed in as extra entropy, so a blob sealed for one Prism file can't be passed off as another.
 * On Linux the same files are sealed with a key kept in the keyring ([LinuxKeyring]).
 */
class Dpapi internal constructor(private val purpose: String, private val linux: Boolean, private val keyring: LinuxKeyring) : Protector {
    constructor(purpose: String) : this(purpose, desktop.app.Os.isLinux, LinuxKeyring.system)

    private val entropy = "Prism desktop · $purpose".toByteArray()

    override fun protect(plain: ByteArray): ByteArray = if (linux) keyring.protect(purpose, plain) else
        Crypt32Util.cryptProtectData(plain, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "Prism", null)

    /** Throws [KeyringUnavailable] when the keyring can't say now: what's sealed may well open later. */
    override fun unprotect(sealed: ByteArray): ByteArray? {
        if (!linux) return runCatching { Crypt32Util.cryptUnprotectData(sealed, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null) }.getOrNull()
        return try {
            keyring.unprotect(purpose, sealed)
        } catch (e: KeyringUnavailable) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * A small file sealed with a [Protector]: a fixed header ([magic] and a version byte) and the sealed bytes. Written
 * to a side file and moved into place, so a crash never leaves half a file.
 */
internal class SealedFile(val file: File, private val magic: String, private val protector: Protector) {
    private val header = magic.toByteArray() + byteArrayOf(VERSION)

    fun write(plain: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(header + protector.protect(plain))
        unread = false
        runCatching {
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }.getOrElse {
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * The last [read] found the file but the keyring couldn't say now (Linux): what's in it isn't lost, so nothing
     * made from the empty answer may replace or delete it by itself.
     */
    @Volatile var unread = false
        private set

    /** The plain bytes; null when there's no file, or it isn't one of ours that opens for this user (now: [unread]). */
    fun read(): ByteArray? {
        unread = false
        if (!file.isFile || file.length() > MAX_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.size <= header.size || !bytes.copyOfRange(0, header.size).contentEquals(header)) return null
        return try {
            protector.unprotect(bytes.copyOfRange(header.size, bytes.size))
        } catch (e: KeyringUnavailable) {
            unread = true
            null
        }
    }

    /** Gone, the side file too. True when nothing is left. */
    fun delete(): Boolean {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.delete()
        file.delete()
        return !file.exists() && !tmp.exists()
    }

    companion object {
        const val VERSION: Byte = 1
        /** Far over what a sign-in or a list of pairings takes. */
        const val MAX_BYTES = 1L shl 20
    }
}
