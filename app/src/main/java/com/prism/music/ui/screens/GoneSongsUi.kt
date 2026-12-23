package com.prism.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.GoneSongs
import com.prism.music.data.SongVersions
import com.prism.music.data.friendlyMessage
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.model.Song
import com.prism.music.data.model.SongItem
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.tr
import com.prism.music.trp
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.components.PrismOutlinedButton
import com.prism.music.ui.components.PrismSheet
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.components.versionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F13 (1.9.2): one quiet line on a list with songs that can't be played here, and the sheet "Find them" opens. In the
 * listener's own playlist a picked song takes the old one's place; anywhere else it plays as that song's version
 * ([SongVersions]). Nothing changes until the button at the end.
 */
@Composable
internal fun GoneSongsLine(type: CollectionType, live: LiveCollection, gone: List<Song>, smart: Boolean) {
    var finding by remember { mutableStateOf<List<Song>?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            trp(R.plurals.gone_songs, gone.size, gone.size),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
        PrismTextButton(onClick = { finding = gone }, modifier = Modifier.testTag("goneFind")) { Text(trp(R.plurals.gone_find, gone.size, gone.size)) }
    }
    finding?.let { GoneSongsSheet(type, live, it, smart) { finding = null } }
}

@Composable
private fun GoneSongsSheet(type: CollectionType, live: LiveCollection, songs: List<Song>, smart: Boolean, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val page = live.page
    // Only the listener's own playlist is changed; anywhere else the pick plays in the old song's place.
    val prismList = type == CollectionType.PRISM && !smart
    val youTubeList = type == CollectionType.PLAYLIST && page.owned && page.id.removePrefix("VL").let { it != "LM" && it != "SE" }
    val found = remember { mutableStateListOf<GoneSongs.Found>() }
    val picked = remember { mutableStateMapOf<String, Song>() }
    var searching by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(searching) {
        if (!searching) return@LaunchedEffect
        if (!c.network.online.value) problem = tr(R.string.you_re_offline_check_your_connection)
        else try {
            // One search at a time, so YouTube isn't flooded.
            for (old in songs) {
                val result = withContext(Dispatchers.IO) {
                    GoneSongs.find(
                        old,
                        songs = { q -> c.ytm.search(q, SearchFilter.SONGS).items.filterIsInstance<SongItem>().map { it.song } },
                        videos = { q -> c.ytm.search(q, SearchFilter.VIDEOS).items.filterIsInstance<SongItem>().map { it.song } },
                    )
                }
                found += result
                result.sure?.let { picked[old.id] = it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.friendlyMessage()
        }
        searching = false
    }

    fun apply() {
        val pairs = songs.mapNotNull { old -> picked[old.id]?.let { old to it } }
        val app = context.applicationContext
        fun say(text: String) = Toast.makeText(app, text, Toast.LENGTH_LONG).show()
        fun replacedText(n: Int) = trp(R.plurals.gone_replaced, n, n)
        when {
            prismList -> {
                val (list, done) = GoneSongs.replaced(live.songs.value, pairs.associate { it.first.id to it.second })
                live.songs.value = list
                c.prismLibrary.replace(page.id, list)
                val kept = pairs.size - done.size
                say(listOfNotNull(replacedText(done.size), trp(R.plurals.gone_kept, kept, kept).takeIf { kept > 0 }).joinToString(". "))
            }
            youTubeList -> c.scope.launch(Dispatchers.Main) {
                val out = GoneSongs.replaceInPlaylist(pairs, object : GoneSongs.Playlist {
                    override suspend fun slots() = c.ytm.playlistSlots(page.id)
                    override suspend fun add(ids: List<String>) { c.ytm.addSongsToPlaylist(page.id, ids) }
                    override suspend fun move(slot: String, before: String) = c.ytm.movePlaylistItem(page.id, slot, before)
                    override suspend fun remove(videoId: String, slot: String) = c.ytm.removeFromPlaylist(page.id, videoId, slot)
                })
                showOutcome(live, out)
                val lines = ArrayList<String>()
                if (out.done.isNotEmpty()) lines += replacedText(out.done.size)
                if (out.atEnd.isNotEmpty()) lines += trp(R.plurals.gone_at_end, out.atEnd.size, out.atEnd.size)
                if (out.bothThere.isNotEmpty()) lines += trp(R.plurals.gone_both, out.bothThere.size, out.bothThere.size)
                if (out.unread) lines += tr(R.string.gone_unread)
                if (out.notAdded.isNotEmpty()) lines += trp(R.plurals.gone_kept, out.notAdded.size, out.notAdded.size)
                out.error?.let { lines += it.friendlyMessage() }
                say(lines.joinToString(". "))
            }
            else -> {
                pairs.forEach { (old, new) -> c.versions.set(old.id, SongVersions.Pick(new.id, versionLabel(new), new)) }
                say(replacedText(pairs.size))
            }
        }
    }

    PrismSheet(onDismiss) { close ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp).navigationBarsPadding().testTag("goneSheet"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 8.dp)) {
                Text(trp(R.plurals.gone_songs, songs.size, songs.size), style = MaterialTheme.typography.titleLarge)
                Text(
                    tr(if (prismList || youTubeList) R.string.gone_own_hint else R.string.gone_other_hint),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (searching) Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.gone_searching, minOf(found.size + 1, songs.size), songs.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                PrismTextButton(onClick = { searching = false }, modifier = Modifier.testTag("goneStop")) { Text(tr(R.string.stop)) }
            }
            problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)) }
            // The sure ones first, then those that need a look.
            val sorted = found.sortedBy { if (it.sure != null) 0 else if (it.choices.isNotEmpty()) 1 else 2 }
            var lookTitled = false
            sorted.forEach { f ->
                if (f.sure == null && f.choices.isNotEmpty() && !lookTitled) {
                    lookTitled = true
                    Text(tr(R.string.imp_needs_a_look), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 22.dp, top = 12.dp))
                }
                Text(
                    "${f.old.title} · ${f.old.artistText}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    maxLines = 2, modifier = Modifier.padding(horizontal = 22.dp).padding(top = 10.dp),
                )
                val choices = f.sure?.let { listOf(it) } ?: f.choices
                if (choices.isEmpty()) Text(tr(R.string.gone_no_match), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
                choices.forEach { s ->
                    GoneChoice(
                        s, picked[f.old.id]?.id == s.id,
                        onPlay = { c.player.playQueue(listOf(s), 0, QueueSource(QueueKind.SINGLE, s.title)) },
                        onPick = { if (picked[f.old.id]?.id == s.id) picked.remove(f.old.id) else picked[f.old.id] = s },
                    )
                }
            }
            if (!searching && picked.isNotEmpty()) PrismOutlinedButton(
                onClick = { close { apply() } },
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp).testTag("goneApply"),
            ) { Text(trp(R.plurals.gone_apply, picked.size, picked.size)) }
        }
    }
}

/** The page after a YouTube playlist was changed: new songs in the old ones' places (or at the end), and their slots. */
private fun showOutcome(live: LiveCollection, out: GoneSongs.Outcome) {
    val done = out.done.associate { it.first.id to it.second }
    val both = out.bothThere.associate { it.first.id to it.second }
    val end = ArrayList<Song>()
    val list = live.songs.value.flatMap { old ->
        val new = done[old.id]
        when {
            new != null && old.id in out.atEnd -> { end += new; emptyList() }
            new != null -> listOf(new)
            old.id in both -> listOf(both.getValue(old.id), old)
            else -> listOf(old)
        }
    }
    live.songs.value = (list + end).distinctBy { it.id }
    live.setVideoIds.value = live.setVideoIds.value - done.keys + out.slots
}

@Composable
private fun GoneChoice(s: Song, picked: Boolean, onPlay: () -> Unit, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onPick).testTag("goneChoice:${s.id}").padding(horizontal = 22.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(s.thumbnail, Modifier.size(48.dp), size = 120)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            Text(versionLabel(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Icon(PrismIcons.Play, tr(R.string.play, s.title), Modifier.size(40.dp).clickable(onClick = onPlay).padding(8.dp), tint = MaterialTheme.colorScheme.onSurface)
        if (picked) Icon(PrismIcons.Check, tr(R.string.imp_this_one), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        else Spacer(Modifier.size(24.dp))
    }
}
