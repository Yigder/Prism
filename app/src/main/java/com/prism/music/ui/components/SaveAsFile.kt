package com.prism.music.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.PlaylistFile
import com.prism.music.data.model.Song
import com.prism.music.data.model.songCount
import com.prism.music.tr
import com.prism.music.ui.theme.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Save as a file" (1.9.2): asks which kind, then where with Android's save dialog. Returns what starts it. */
@Composable
fun rememberSaveAsFile(name: String, songs: suspend () -> List<Song>): () -> Unit {
    val c = LocalContainer.current
    val context = LocalContext.current.applicationContext
    var asking by remember { mutableStateOf(false) }
    // The one asked for, still known if Android rebuilt the page behind its dialog.
    var chosen by rememberSaveable { mutableStateOf(PlaylistFile.Format.M3U8) }
    fun save(uri: android.net.Uri?) {
        if (uri == null) return
        val format = chosen
        c.scope.launch(Dispatchers.Main) {
            val saved = runCatching {
                val all = songs()
                withContext(Dispatchers.IO) {
                    val paths = if (format == PlaylistFile.Format.M3U8) c.localMusic.paths(all) else emptyMap()
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { PlaylistFile.write(it, format, name, all, paths) }
                }
            }
            val said = saved.fold({ tr(R.string.saved_2) + " · " + songCount(it) }, { tr(R.string.couldn_t_save, it.message) })
            Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
        }
    }
    val m3u8 = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PlaylistFile.Format.M3U8.mime), ::save)
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PlaylistFile.Format.CSV.mime), ::save)
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(tr(R.string.save_as_a_file)) },
        text = {
            Column {
                PlaylistFile.Format.entries.forEach { format ->
                    Text(
                        tr(if (format == PlaylistFile.Format.M3U8) R.string.m3u8_playlist else R.string.csv_spreadsheet),
                        Modifier.fillMaxWidth().clickable {
                            asking = false
                            chosen = format
                            (if (format == PlaylistFile.Format.M3U8) m3u8 else csv).launch(PlaylistFile.fileName(name, format))
                        }.padding(vertical = 14.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { asking = false }) { Text(tr(R.string.cancel)) } },
    )
    return { asking = true }
}
