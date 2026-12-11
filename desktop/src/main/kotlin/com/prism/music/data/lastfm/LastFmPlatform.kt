package com.prism.music.data.lastfm

import com.prism.desktop.platform.DpapiProperties
import java.io.File

class LastFmContext(file: File) : DpapiProperties(file, 16L * 1024 * 1024) {
    fun getString(key: String, fallback: String?) = synchronized(lock) { data.getProperty(key, fallback) }
    fun getBoolean(key: String, fallback: Boolean) = getString(key, null)?.toBooleanStrictOrNull() ?: fallback
    fun edit() = Editor()
    inner class Editor {
        private val changes = linkedMapOf<String, String?>()
        fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
        fun putString(key: String, value: String) = apply { changes[key] = value }
        fun remove(key: String) = apply { changes[key] = null }
        fun apply() = this@LastFmContext.edit {
            changes.forEach { (key, value) -> if (value == null) remove(key) else setProperty(key, value) }
        }
    }
}

internal fun lastFmPreferences(context: LastFmContext) = context
internal val lastFmVersion = "1.0.6"
internal val lastFmApiKey get() = System.getenv("LASTFM_API_KEY").orEmpty()
internal val lastFmSecret get() = System.getenv("LASTFM_SECRET").orEmpty()
internal fun lastFmLog(message: String) = Unit
internal fun lastFmHttpMessage(code: Int) = "Last.fm returned HTTP $code"
internal fun lastFmErrorMessage(message: String, code: Int) = "Last.fm ($code): $message"
