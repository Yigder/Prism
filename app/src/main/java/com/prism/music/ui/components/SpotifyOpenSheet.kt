package com.prism.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.OfflineMode
import com.prism.music.data.imports.LinkItem
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.Song
import com.prism.music.data.model.SongItem
import com.prism.music.tr
import com.prism.music.ui.theme.LocalContainer

/**
 * A song or album link from Spotify, Apple Music, Deezer or TIDAL on its way (#800): nothing until one is waiting in `imports.pendingItem`. A sure match
 * plays or opens and the sheet goes; otherwise it shows the near matches to pick from, or says plainly what went wrong.
 */
@Composable
fun SpotifyItemOpener(onPlay: (Song) -> Unit, onAlbum: (String) -> Unit, onImport: (String) -> Unit) {
    val c = LocalContainer.current
    val pending by c.imports.pendingItem.collectAsState()
    val link = pending ?: return
    var outcome by remember(link) { mutableStateOf<LinkItem.Outcome?>(null) }
    fun done() {
        c.imports.pendingItem.compareAndSet(link, null)
    }

    LaunchedEffect(link) {
        val found = if (c.network.isOfflineMode()) LinkItem.Outcome.Offline else LinkItem.find(
            link, c.http,
            searchSongs = { q -> c.ytm.search(q, SearchFilter.SONGS).items.filterIsInstance<SongItem>().map { it.song } },
            searchAlbums = { q -> c.ytm.search(q, SearchFilter.ALBUMS).items.filterIsInstance<AlbumItem>() },
        )
        when (found) {
            is LinkItem.Outcome.PlaySong -> { onPlay(found.song); done() }
            is LinkItem.Outcome.OpenAlbum -> { onAlbum(found.album.id); done() }
            is LinkItem.Outcome.Playlist -> { onImport(found.link); done() }
            else -> outcome = found
        }
    }

    PrismSheet(onDismiss = { done() }) { close ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp).testTag("spotifyItem")) {
            when (val o = outcome) {
                null -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismSpinner(Modifier.size(24.dp))
                    Text(tr(R.string.sp_item_opening), style = MaterialTheme.typography.bodyLarge)
                }
                is LinkItem.Outcome.Songs -> {
                    Choose(o.info)
                    o.songs.forEach { song -> SongRow(song, onClick = { close { onPlay(song) } }) }
                }
                is LinkItem.Outcome.Albums -> {
                    Choose(o.info)
                    o.albums.forEach { album ->
                        Row(
                            Modifier.fillMaxWidth().clickable { close { onAlbum(album.id) } }.padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(album.thumbnail, Modifier.size(52.dp), size = 226)
                            Column(Modifier.weight(1f)) {
                                Text(album.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(album.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        when (o) {
                            is LinkItem.Outcome.NotFound -> tr(R.string.sp_item_not_found, o.info.title, o.info.artistText)
                            LinkItem.Outcome.Dead -> tr(R.string.sp_item_dead, LinkItem.serviceOf(link).label)
                            LinkItem.Outcome.Offline -> OfflineMode.message(c.network.isOfflineMode())
                            LinkItem.Outcome.SearchFailed -> tr(R.string.couldn_t_reach_youtube_music_try)
                            else -> tr(R.string.sp_item_failed, LinkItem.serviceOf(link).label)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                    PrismTextButton(onClick = { close {} }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) { Text(tr(R.string.close)) }
                }
            }
        }
    }
}

@Composable
private fun Choose(info: LinkItem.Info) {
    Text(tr(R.string.sp_item_choose), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp))
    Text(
        "${info.title} · ${info.artistText}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
    )
}
