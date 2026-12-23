package com.prism.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.SmartMeasure
import com.prism.music.data.SmoothOrder
import com.prism.music.data.model.Song
import com.prism.music.playback.DjFlow
import com.prism.music.playback.DjTrack
import com.prism.music.tr
import com.prism.music.trp
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.components.PrismChip
import com.prism.music.ui.components.PrismOutlinedButton
import com.prism.music.ui.components.PrismSheet
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.theme.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * F15 (1.9.2): "Smooth order" from the sort menu. The new order is only shown; it can then be saved as a new playlist,
 * or, for one of Prism's own playlists ([onKeep]), kept as that playlist's order.
 */
@Composable
internal fun SmoothOrderSheet(title: String, songs: List<Song>, loading: Boolean, onKeep: ((List<Song>) -> Unit)?, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    var flow by remember { mutableStateOf(DjFlow.STEADY) }
    val scan by c.smartMeasure.progress.collectAsState()
    // Worked out again when a scan ends; left behind when the sheet closes.
    val made by produceState<Pair<List<Song>, List<String>>?>(null, songs, flow, scan == null) {
        value = null
        value = withContext(Dispatchers.Default) {
            val unscanned = songs.filter { !it.isLive && !it.isEpisode && !c.mixTempo.keyed(it.id) }.map { it.id }
            SmoothOrder.order(songs, flow) { s ->
                if (s.isLive || s.isEpisode || !c.mixTempo.keyed(s.id)) null
                else DjTrack(s.id, c.mixTempo.key(s.id), c.mixTempo.djBpm(s.id), c.mixTempo.djLoudness(s.id), s.artists.firstOrNull()?.name)
            } to unscanned
        }
    }
    PrismSheet(onDismiss) { close ->
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp).testTag("smoothSheet")) {
            Text(tr(R.string.smooth_order), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 22.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DjFlow.entries.forEach { f -> PrismChip(flow == f, { flow = f }, f.label, Modifier.testTag("smoothFlow:${f.name}")) }
            }
            val unscanned = made?.second.orEmpty()
            val progress = scan
            if (progress != null || unscanned.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (progress != null) tr(R.string.measuring_n_of_n, progress.first, progress.second) else trp(R.plurals.n_songs_aren_t_measured_yet, unscanned.size, unscanned.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (progress != null) PrismTextButton(onClick = { c.smartMeasure.stop() }) { Text(tr(R.string.stop)) }
                else PrismTextButton(onClick = {
                    if (!c.smartMeasure.start(unscanned.take(SmartMeasure.AT_ONCE))) Toast.makeText(context, tr(R.string.on_wi_fi_songs_not_on_the_phone_are_measured_too), Toast.LENGTH_LONG).show()
                }, modifier = Modifier.testTag("smoothScan")) { Text(tr(R.string.measure_now)) }
            }
            val order = made?.first
            if (order == null) Column(Modifier.fillMaxWidth().padding(24.dp)) { com.prism.music.ui.components.LoadingState() }
            else LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(order) { i, s ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(40.dp))
                        Artwork(s.thumbnail, Modifier.size(40.dp), size = 120)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(s.artistText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismOutlinedButton(
                    onClick = {
                        val list = order ?: return@PrismOutlinedButton
                        val name = tr(R.string.smooth_order_name, title)
                        close {
                            c.prismLibrary.create(name, list)
                            Toast.makeText(context, tr(R.string.smooth_order_saved, name), Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.testTag("smoothSaveNew"), enabled = order != null && !loading,
                ) { Text(tr(R.string.smooth_order_save_new)) }
                if (onKeep != null) PrismTextButton(
                    onClick = { val list = order ?: return@PrismTextButton; close { onKeep(list) } },
                    modifier = Modifier.testTag("smoothKeep"), enabled = order != null && !loading,
                ) { Text(tr(R.string.smooth_order_keep)) }
            }
        }
    }
}
