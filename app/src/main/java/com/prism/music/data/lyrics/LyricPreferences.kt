package com.prism.music.data.lyrics

typealias LyricPreferences = android.content.SharedPreferences
internal fun lyricsCacheVersion() = com.prism.music.BuildConfig.VERSION_CODE
internal fun lyricDiagnostic(message:()->String) = com.prism.music.playback.AudioDiagnostics.log("lyrics",message())

internal fun translationUnavailableMessage() = com.prism.music.tr(com.prism.music.R.string.google_translate_isn_t_answering_right)
internal fun translationHttpMessage(code: Int) = com.prism.music.tr(com.prism.music.R.string.translate_returned_http, code)
internal fun translationDiagnostic(message: String) = com.prism.music.playback.AudioDiagnostics.log("translate", message)
