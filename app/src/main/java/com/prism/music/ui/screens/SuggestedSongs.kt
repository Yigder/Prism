package com.prism.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.foryou.LocalRadio
import com.prism.music.data.foryou.PlaylistSuggestions
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.ExplicitContent
import com.prism.music.tr
import com.prism.music.ui.components.LocalSelectScope
import com.prism.music.ui.components.SectionHeader
import com.prism.music.ui.components.SongRow
import com.prism.music.ui.components.SwipeToQueue
import com.prism.music.ui.components.addToYouTubePlaylist
import com.prism.music.ui.components.leftOutSongs
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The suggested songs' item in a playlist's list. */
internal const val SUGGESTED_KEY = "suggested-songs"

/** #880: what the playlist page draws under its songs: [rows], empty while there's nothing to show. */
@Stable
internal class SuggestedSongs(val rows: List<Song>, val busy: Boolean, val add: (Song) -> Unit, val refresh: () -> Unit)

/**
 * The state behind "Suggested songs" (#880). Nothing is asked for until the end of the list is nearly in view; leaving
 * the page stops the asking. [songs] is the list as the page shows it, all of the playlist being in [live].
 */
@Composable
internal fun rememberSuggestedSongs(
    type: CollectionType, live: LiveCollection, songs: List<Song>, listState: LazyListState,
    editable: Boolean, selecting: Boolean, rearranging: Boolean, narrowed: Boolean,
): SuggestedSongs {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = LocalAppSettings.current
    val id = live.page.id
    val online by c.network.online.collectAsState()
    val loadingMore by live.loadingMore.collectAsState()
    val leftOut = leftOutSongs()
    // (Followed for an artist left out from a row's own menu.)
    val artistsOut by c.exclusions.notNowArtists.collectAsState()
    val artistsNever by c.exclusions.artists.collectAsState()
    val belongs = PlaylistSuggestions.belongs(
        on = settings.behavior.playlistSuggestions, editable = editable, whole = !loadingMore && !live.cutShort,
        empty = songs.isEmpty(), online = online, offlineCopy = live.offline, tv = c.isTv,
        selecting = selecting, rearranging = rearranging, narrowed = narrowed,
    )
    // Switched off (as it comes), nothing below is even made.
    val store = if (settings.behavior.playlistSuggestions) c.forYou.suggestions else null
    var answer by remember(id) { mutableStateOf(store?.kept(id)) }
    var busy by remember(id) { mutableStateOf(false) }
    val now by rememberUpdatedState(live)

    LaunchedEffect(id, belongs) {
        if (!belongs || store == null || answer != null) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && last >= info.totalItemsCount - 4
        }.first { it }
        answer = store.ask(id, now.songs.value, 0)
    }

    // An added song goes into the list above: the suggestions stay where they were under the finger.
    val anchor = remember(id) { arrayOfNulls<IntArray>(1) }
    SideEffect {
        val (index, offset, size) = anchor[0] ?: return@SideEffect
        if (songs.size > size) {
            val to = index + (songs.size - size)
            listState.requestScrollToItem(to, -offset)
            anchor[0] = null
            // More than the song may have come in above with it (the genre chips, a group's title): its real place is known
            // once the list is laid out.
            scope.launch {
                withFrameNanos {}
                val part = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == SUGGESTED_KEY }
                if (part != null && part.index != to) listState.requestScrollToItem(part.index, -offset)
            }
        }
    }

    val rows = if (!belongs || store == null) emptyList() else {
        // The whole playlist, not only what the page shows of it.
        val out = remember(answer, songs, live) { store.leftOutOf(id, live.songs.value) }
        val cleanOnly = settings.behavior.explicitContent != ExplicitContent.SHOW
        remember(answer, out, leftOut, artistsOut, artistsNever, cleanOnly) { answer?.rows.orEmpty().filter {
            it.id !in out && LocalRadio.sameSong(it) !in out && it.id !in leftOut && !c.exclusions.blocks(it) && !(cleanOnly && it.explicit)
        } }
    }

    fun toast(text: String) = Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()
    val adding = remember(id) { HashSet<String>() }
    fun add(song: Song) {
        if (store == null || !adding.add(song.id)) return
        val title = live.page.title
        val at = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == SUGGESTED_KEY }
        val size = songs.size
        fun replaced() {
            anchor[0] = at?.let { intArrayOf(it.index, it.offset, size) }
            answer = store.added(id, song)
        }
        if (type == CollectionType.PRISM) {
            val added = c.prismLibrary.add(id, listOf(song)) > 0
            toast(if (added) tr(R.string.added_to, title) else tr(R.string.already_in, title))
            replaced()
            adding.remove(song.id)
            return
        }
        c.scope.launch(Dispatchers.Main) {
            val result = addToYouTubePlaylist(c, id, title, listOf(song), ::toast)
            adding.remove(song.id)
            if (result == null || result.added + result.alreadyThere == 0) return@launch
            val page = now
            if (result.added > 0) {
                // Shown at the end at once, so a long playlist isn't loaded again under the listener's finger.
                page.changedHere = true
                if (page.songs.value.none { it.id == song.id }) page.songs.value = page.songs.value + song
                // Its place in the playlist, for "Remove from this playlist".
                page.slotsJob?.cancel()
                page.slotsJob = c.scope.launch(Dispatchers.IO) {
                    runCatching { c.ytm.playlistSlots(id) }.onSuccess { page.setVideoIds.value = page.setVideoIds.value + it }
                    c.offline.savePage(id, page.page.copy(songs = page.songs.value))
                }
            }
            replaced()
        }
    }

    fun refresh() {
        val shown = answer ?: return
        if (store == null || busy) return
        busy = true
        scope.launch {
            try {
                store.ask(id, now.songs.value, shown.round + 1)?.let { answer = it }
            } finally {
                busy = false
            }
        }
    }

    return SuggestedSongs(rows, busy, ::add, ::refresh)
}

/** The header with its refresh, then a row for each song: a tap plays it, the button adds it. */
@Composable
internal fun SuggestedSongsPart(state: SuggestedSongs) {
    val c = LocalContainer.current
    val current by c.player.currentSong.collectAsState()
    val ui = com.prism.music.ui.theme.LocalUi.current
    // Not part of Select many: they aren't in the list yet.
    CompositionLocalProvider(LocalSelectScope provides null) {
        Column(Modifier.fillMaxWidth().testTag("suggestedSongs")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(tr(R.string.suggested_songs), Modifier.weight(1f))
                // The header has more space above than below: the button sits level with its words.
                IconButton(state.refresh, Modifier.padding(top = ui.gap(16.dp), end = 8.dp).testTag("suggestedRefresh"), enabled = !state.busy) {
                    Icon(PrismIcons.Refresh, tr(R.string.suggested_songs_refresh))
                }
            }
            state.rows.forEach { song ->
                key(song.id) {
                    SwipeToQueue(song) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SongRow(song, Modifier.weight(1f), playing = current?.id == song.id) { c.player.playTappedSingle(song) }
                            IconButton({ state.add(song) }, Modifier.padding(end = 8.dp).testTag("suggestedAdd:${song.id}")) {
                                Icon(PrismIcons.PlaylistAdd, tr(R.string.add_to_playlist))
                            }
                        }
                    }
                }
            }
        }
    }
}
