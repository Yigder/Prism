package com.prism.music.data.lastfm

import android.content.Context
import com.prism.music.BuildConfig
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.playback.AudioDiagnostics

typealias LastFmContext = Context
internal fun lastFmPreferences(context: Context) = context.getSharedPreferences("lastfm", Context.MODE_PRIVATE)
internal val lastFmVersion get() = BuildConfig.VERSION_NAME
internal val lastFmApiKey get() = BuildConfig.LASTFM_API_KEY
internal val lastFmSecret get() = BuildConfig.LASTFM_SECRET
internal fun lastFmLog(message: String) = AudioDiagnostics.log("lastfm", message)
internal fun lastFmHttpMessage(code: Int) = tr(R.string.last_fm_answered_http, code)
internal fun lastFmErrorMessage(message: String, code: Int) = tr(R.string.last_fm, message, code)
