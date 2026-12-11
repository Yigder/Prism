package com.prism.music.data.lyrics

import com.prism.music.data.db.DesktopLyricDatabase

/** Same tiny preference contract used by the shared repository, backed by Windows SQLite. */
class LyricPreferences internal constructor(private val database:DesktopLyricDatabase,private val namespace:String) {
    fun getString(key:String,fallback:String?):String?=database.pref(namespace,key)?:fallback
    fun edit()=Editor()
    inner class Editor {
        private val values=linkedMapOf<String,String?>()
        fun putString(key:String,value:String):Editor {values[key]=value;return this}
        fun remove(key:String):Editor {values[key]=null;return this}
        fun apply(){database.preferences(namespace,values.toMap());values.clear()}
    }
}
internal fun lyricsCacheVersion():Int=7
internal fun lyricDiagnostic(message:()->String){ /* Do not emit track IDs or provider response content on desktop. */ }

internal fun translationUnavailableMessage() = "Google Translate is temporarily unavailable"
internal fun translationHttpMessage(code: Int) = "Translation returned HTTP $code"
internal fun translationDiagnostic(message: String) = java.util.logging.Logger.getLogger("prism.translation").fine(message)
