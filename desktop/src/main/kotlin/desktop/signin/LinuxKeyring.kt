package desktop.signin

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The keyring can't say now (locked, not running, `secret-tool` missing): nothing saved is lost or replaced. */
class KeyringUnavailable(why: String) : RuntimeException(why)

/** What a run of `secret-tool` said. [out] can hold the key: it never goes into a log or a message. */
internal class ToolResult(val status: Int, val out: String, val err: String)

/** Runs `secret-tool` with these arguments; tests put their own in its place. Throws when it can't be run. */
internal fun interface SecretTool {
    fun run(args: List<String>, input: String?): ToolResult
}

/**
 * Linux Secret Service via libsecret's secret-tool. A random AES-256 key stays in the user's keyring; credentials are
 * never written to a plaintext file. A missing or locked keyring fails closed ([KeyringUnavailable]). A key that is
 * gone from the keyring leaves the files sealed with it unreadable (signed out), and the next sign-in makes a new one.
 * The purpose is authenticated to prevent cross-file substitution.
 */
internal class LinuxKeyring(private val tool: SecretTool) {
    private val random = SecureRandom()

    /** The kept key, or null when the keyring answered and has none. Anything less certain throws. */
    private fun lookup(): SecretKeySpec? {
        val found = run(listOf("lookup") + LABEL)
        if (found.status == 0 && found.out.isNotEmpty()) {
            // Something else under Prism's name is as good as no key.
            val bytes = runCatching { Base64.getDecoder().decode(found.out) }.getOrNull()?.takeIf { it.size == 32 }
            return bytes?.let { SecretKeySpec(it, "AES") }
        }
        // lookup says nothing both for "no such key" and for a locked one nobody unlocked. A search lists locked keys
        // too, so only a search that also finds nothing, with no complaint, means the key is gone.
        if (found.status == 1 && found.out.isEmpty() && found.err.isEmpty()) {
            val any = run(listOf("search", "--all") + LABEL)
            if (any.status == 0 && any.out.isEmpty() && any.err.isEmpty()) return null
        }
        throw KeyringUnavailable("the keyring can't be read now")
    }

    private fun run(args: List<String>, input: String? = null): ToolResult = try {
        tool.run(args, input)
    } catch (e: KeyringUnavailable) {
        throw e
    } catch (e: Exception) {
        throw KeyringUnavailable("secret-tool didn't run: ${e.javaClass.simpleName}")
    }

    @Synchronized private fun keyToSeal(): SecretKeySpec {
        lookup()?.let { return it }
        val bytes = ByteArray(32).also(random::nextBytes)
        val stored = run(listOf("store", "--label=Prism Desktop encryption key") + LABEL, Base64.getEncoder().encodeToString(bytes))
        if (stored.status != 0) throw KeyringUnavailable("the key couldn't be saved in the keyring")
        // Retrievable before any file depends on it.
        return lookup()?.takeIf { it.encoded.contentEquals(bytes) } ?: throw KeyringUnavailable("the keyring didn't give the key back")
    }

    fun protect(purpose: String, plain: ByteArray): ByteArray {
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyToSeal(), GCMParameterSpec(128, nonce))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        return MAGIC + nonce + cipher.doFinal(plain)
    }

    /** Null when the key is gone or [sealed] isn't ours; throws [KeyringUnavailable] when that can't be known now. */
    fun unprotect(purpose: String, sealed: ByteArray): ByteArray? {
        if (sealed.size < MAGIC.size + 12 + 16 || !sealed.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val key = synchronized(this) { lookup() } ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed.copyOfRange(4, 16)))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        return runCatching { cipher.doFinal(sealed.copyOfRange(16, sealed.size)) }.getOrNull()
    }

    companion object {
        private val LABEL = listOf("application", "prism-desktop", "type", "account-encryption-v1")
        private val MAGIC = byteArrayOf(0x50, 0x4c, 0x4b, 0x01)

        val system = LinuxKeyring { args, input -> runProgram(find(), args, input) }

        /** `secret-tool` by its full path: the usual places first, then PATH's full folders. */
        fun find(
            usual: List<File> = listOf(File("/usr/bin/secret-tool"), File("/bin/secret-tool")),
            path: String = System.getenv("PATH").orEmpty(),
        ): File {
            val onPath = path.split(File.pathSeparator).asSequence().map(::File).filter { it.isAbsolute }.map { File(it, "secret-tool") }
            return (usual.asSequence() + onPath).firstOrNull { it.isFile && it.canExecute() }
                ?: throw KeyringUnavailable("secret-tool isn't installed")
        }

        private fun runProgram(program: File, args: List<String>, input: String?): ToolResult {
            val process = ProcessBuilder(listOf(program.path) + args).start()
            try {
                process.outputStream.use { if (input != null) it.write(input.toByteArray(Charsets.UTF_8)) }
                // (What it prints is a few lines, far under a pipe's room: it can finish before it's read.)
                if (!process.waitFor(15, TimeUnit.SECONDS)) throw KeyringUnavailable("the keyring did not answer")
                fun text(stream: java.io.InputStream) = stream.bufferedReader().use { it.readText().trim() }
                return ToolResult(process.exitValue(), text(process.inputStream), text(process.errorStream))
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }
    }
}
