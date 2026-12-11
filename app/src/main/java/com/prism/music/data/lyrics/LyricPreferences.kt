package com.prism.music.data.lyrics

typealias LyricPreferences = android.content.SharedPreferences
internal fun lyricsCacheVersion() = com.prism.music.BuildConfig.VERSION_CODE
internal fun lyricDiagnostic(message:()->String) = com.prism.music.playback.AudioDiagnostics.log("lyrics",message())
