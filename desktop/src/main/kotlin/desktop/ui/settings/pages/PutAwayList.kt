package desktop.ui.settings.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.Exclusions
import com.prism.music.data.model.Song
import com.prism.music.tr
import desktop.foryou.PutAway

/** The phone's Exclusions page, with "Not for me" (the phone lists those in Your taste): each with a way to bring it back. */
@Composable
internal fun ExclusionsDialog(putAway: PutAway, onDismiss: () -> Unit) {
    val ex = putAway.exclusions
    val artists by ex.artists.collectAsState()
    val playlists by ex.playlists.collectAsState()
    val songs by ex.songs.collectAsState()
    val notNowSongs by ex.notNowSongs.collectAsState()
    val notNowArtists by ex.notNowArtists.collectAsState()
    val changes by putAway.changes.collectAsState()
    val disliked by produceState(emptyList<Excluded>(), changes) {
        value = putAway.namesOf(putAway.dislikedIds()).map { (id, name) -> Excluded(id, name) }.sortedBy { it.name.lowercase() }
    }
    val awayArtists = notNowArtists.filter { ex.daysLeft(it) > 0 }
    val away = awayArtists + notNowSongs.filter { ex.daysLeft(it) > 0 }
    fun back(change: () -> Unit) { change(); Exclusions.reloadAll() }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dialog_exclusions"),
        title = { Text(tr(R.string.exclusions), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                @Composable
                fun section(title: String, note: String?, list: List<Excluded>, bring: (Excluded) -> Unit) {
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (list.isEmpty()) Text(tr(R.string.none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list.forEach { e ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val days = ex.daysLeft(e)
                                if (days > 0) Text(com.prism.music.trp(R.plurals.n_days_left, days, days), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { bring(e) }, modifier = Modifier.testTag("bring_back_${e.id}")) { Text(tr(R.string.bring_back)) }
                        }
                    }
                }
                section(tr(R.string.not_for_me), null, disliked) { putAway.setDisliked(Song(it.id, it.name), false) }
                section(tr(R.string.not_now_30_days), tr(R.string.not_now_note), away) { e ->
                    back { if (e in awayArtists) ex.setArtistNotNow(e, false) else ex.setSongNotNow(e, false) }
                }
                section(tr(R.string.artists_not_to_play), tr(R.string.never_in_radios_autoplay_smart_shuffle), artists) { back { ex.setArtist(it, false) } }
                section(tr(R.string.playlists_left_out_of_your_taste), tr(R.string.they_play_as_usual_but_don), playlists) { back { ex.setPlaylist(it, false) } }
                section(tr(R.string.songs_left_out_of_your_taste), tr(R.string.the_same_for_single_songs), songs) { back { ex.setSong(it, false) } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.close)) } },
    )
}
