package com.prism.music.data.spotify

import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Windows counterpart to Android SpotifyStore. All account state is DPAPI-protected
 * for the current Windows user and is kept outside the general preferences/backup. */
class SpotifyStore(private val file: File) {
    private val lock = Any()
    private val data = Properties().apply {
        if (file.isFile) {
            require(file.length() in 1L..1_048_576L) { "Invalid credential storage" }
            val plain = Crypt32Util.cryptUnprotectData(file.readBytes())
            try { plain.inputStream().use { load(it) } } finally { plain.fill(0) }
        }
    }
    private fun edit(block: Properties.() -> Unit) = synchronized(lock) {
        val next = Properties().apply { putAll(data); block() }
        val plain = java.io.ByteArrayOutputStream().use { out -> next.store(out, null); out.toByteArray() }
        val encrypted = try { Crypt32Util.cryptProtectData(plain) } finally { plain.fill(0) }
        val parent = requireNotNull(file.absoluteFile.parentFile)
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory)
        val temp = Files.createTempFile(parent.toPath(), "spotify-auth-", ".tmp")
        try {
            Files.write(temp, encrypted)
            try { Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            data.clear(); data.putAll(next)
        } finally { encrypted.fill(0); Files.deleteIfExists(temp) }
    }
    var clientId: String
        get() = synchronized(lock) { data.getProperty("client_id", "") }
        set(value) = edit { if (getProperty("client_id") != value.trim()) clear(); setProperty("client_id",value.trim()) }
    var userId: String?
        get() = synchronized(lock) { data.getProperty("user_id") }
        set(value) = edit { if(value==null) remove("user_id") else setProperty("user_id",value) }
    var userName: String?
        get() = synchronized(lock) { data.getProperty("user_name") }
        set(value) = edit { if(value==null) remove("user_name") else setProperty("user_name",value) }
    var revoked: Boolean
        get() = synchronized(lock) { data.getProperty("revoked", "false").toBoolean() }
        set(value) = edit { setProperty("revoked",value.toString()) }
    fun tokens(): SpotifyTokens? = synchronized(lock) {
        val access = data.getProperty("access") ?: return@synchronized null
        SpotifyTokens(access, data.getProperty("refresh"), data.getProperty("expires_at")?.toLongOrNull() ?: 0L, data.getProperty("scope", ""))
    }
    fun saveTokens(t: SpotifyTokens) = edit {
        require(t.access.isNotBlank()); setProperty("access", t.access)
        if(t.refresh==null) remove("refresh") else setProperty("refresh",t.refresh)
        setProperty("expires_at",t.expiresAt.toString());setProperty("scope",t.scope);setProperty("revoked","false")
    }
    val connected: Boolean get() = synchronized(lock) { data.containsKey("access") && !revoked }
    fun clearTokens() = edit { val id=getProperty("client_id", "");clear();setProperty("client_id",id) }
}
