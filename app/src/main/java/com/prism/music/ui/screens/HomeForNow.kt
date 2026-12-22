package com.prism.music.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.prism.music.data.HistoryPause
import com.prism.music.data.foryou.ForNow
import com.prism.music.data.model.Song
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** The last row worked out, and what it was worked out from: Home come back to in the same hour asks nothing again. */
private var lastForNow: Pair<List<Any?>, List<Song>>? = null

private fun hourNow(): ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault()).truncatedTo(ChronoUnit.HOURS)

/**
 * 1.9.2: the "For now" row's songs, empty while the section is off ([on]) or there's too little to go on. Worked out as
 * Home loads, on a refresh, when something it leaves out changes, and when Home is shown again in a later hour; never
 * on a timer. [noHistory]: nothing has been played (with history paused too, there is nothing to read).
 */
@Composable
internal fun rememberForNow(on: Boolean, refreshes: Int, online: Boolean, noHistory: Boolean): List<Song> {
    if (!on) return emptyList()
    val c = LocalContainer.current
    val behavior = LocalAppSettings.current.behavior
    if (noHistory && HistoryPause.paused(behavior, System.currentTimeMillis())) return emptyList()
    var hour by remember { mutableStateOf(hourNow()) }
    LifecycleResumeEffect(Unit) {
        hour = hourNow()
        onPauseOrDispose {}
    }
    val disliked by c.library.dislikedIds.collectAsState()
    val songs by c.exclusions.songs.collectAsState()
    val artists by c.exclusions.artists.collectAsState()
    val notNowSongs by c.exclusions.notNowSongs.collectAsState()
    val notNowArtists by c.exclusions.notNowArtists.collectAsState()
    val key = listOf(
        c, refreshes, hour, online, noHistory, disliked, songs, artists, notNowSongs, notNowArtists,
        behavior.explicitContent, behavior.playCountSeconds,
    )
    val row by produceState(lastForNow?.takeIf { it.first.first() === c }?.second.orEmpty(), key) {
        lastForNow?.takeIf { it.first == key }?.let { value = it.second; return@produceState }
        value = runCatching { ForNow.load(c, online) }.getOrNull()?.also { lastForNow = key to it } ?: value
    }
    return row
}
