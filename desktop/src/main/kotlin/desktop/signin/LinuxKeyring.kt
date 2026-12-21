package desktop.signin

import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Linux Secret Service via libsecret's secret-tool. A random AES-256 key stays in the
 * user's keyring; credentials are never written to a plaintext file. Missing or locked
 * keyrings fail closed. The purpose is authenticated to prevent cross-file substitution.
 */
internal object LinuxKeyring {
    private val random = SecureRandom()
    private val label = arrayOf("application", "prism-desktop", "type", "account-encryption-v1")
    private val magic = byteArrayOf(0x50, 0x4c, 0x4b, 0x01)

    private fun command(args: List<String>, input: String? = null): Pair<Int, String> {
        val process = ProcessBuilder(listOf("secret-tool") + args)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.use { if (input != null) it.write(input.toByteArray(Charsets.UTF_8)) }
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Linux keyring did not respond")
            }
            return process.exitValue() to process.inputStream.bufferedReader().use { it.readText().trim() }
        } finally { if (process.isAlive) process.destroyForcibly() }
    }

    @Synchronized private fun key(create: Boolean): SecretKeySpec {
        val marker = java.io.File(desktop.data.DesktopPaths.dataDir, "linux-keyring-created")
        val (status, value) = command(listOf("lookup") + label)
        if (status == 0 && value.isNotEmpty()) {
            val bytes = Base64.getDecoder().decode(value)
            require(bytes.size == 32) { "Invalid Prism keyring key" }
            if (create && !marker.exists()) marker.createNewFile()
            return SecretKeySpec(bytes, "AES")
        }
        check(create && !marker.exists() && status == 1 && value.isEmpty()) { "Linux keyring unavailable" }
        val bytes = ByteArray(32).also(random::nextBytes)
        val (stored, _) = command(listOf("store", "--label=Prism Desktop encryption key") + label,
            Base64.getEncoder().encodeToString(bytes))
        check(stored == 0) { "Cannot save Prism key in the Linux keyring" }
        // Confirm the secret is retrievable before committing a credential file.
        val checked = key(false)
        check(checked.encoded.contentEquals(bytes)) { "Linux keyring verification failed" }
        marker.createNewFile()
        return checked
    }

    fun protect(purpose: String, plain: ByteArray): ByteArray {
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true), GCMParameterSpec(128, nonce))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        return magic + nonce + cipher.doFinal(plain)
    }

    fun unprotect(purpose: String, sealed: ByteArray): ByteArray? {
        if (sealed.size < magic.size + 12 + 16 || !sealed.copyOfRange(0, magic.size).contentEquals(magic)) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, sealed.copyOfRange(4, 16)))
        cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(sealed.copyOfRange(16, sealed.size))
    }
}
