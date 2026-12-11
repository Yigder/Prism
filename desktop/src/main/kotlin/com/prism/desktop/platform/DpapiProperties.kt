package com.prism.desktop.platform

import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

open class DpapiProperties(private val file: File, maxBytes: Long = 1_048_576L) {
    protected val lock = Any()
    protected val data = Properties().apply {
        if (file.isFile) {
            require(file.length() in 1L..maxBytes) { "Invalid credential storage" }
            val plain = Crypt32Util.cryptUnprotectData(file.readBytes())
            try { plain.inputStream().use { load(it) } } finally { plain.fill(0) }
        }
    }
    protected fun edit(block: Properties.() -> Unit) = synchronized(lock) {
        val next = Properties().apply { putAll(data); block() }
        val plain = java.io.ByteArrayOutputStream().use { out -> next.store(out, null); out.toByteArray() }
        val encrypted = try { Crypt32Util.cryptProtectData(plain) } finally { plain.fill(0) }
        val parent = requireNotNull(file.absoluteFile.parentFile)
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory)
        val temp = Files.createTempFile(parent.toPath(), "prism-auth-", ".tmp")
        try {
            Files.write(temp, encrypted)
            try { Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            data.clear(); data.putAll(next)
        } finally { encrypted.fill(0); Files.deleteIfExists(temp) }
    }
}
