package com.prism.music.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.friendlyMessage
import com.prism.music.data.model.songCount
import com.prism.music.tr
import com.prism.music.trp
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.theme.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** After a playlist was deleted: the Undo bar, while its copy is kept (saying so when that copy isn't the whole playlist). */
internal fun offerDeleteUndo(c: AppContainer, context: Context, id: String) {
    val copy = c.prismLibrary.deletedCopy(id) ?: return
    val app = context.applicationContext
    c.looks.offerUndo(tr(R.string.deleted_playlist_named, copy.title)) { restoreDeletedPlaylist(c, app, copy.id) }
    if (copy.short) Toast.makeText(app, tr(R.string.list_cut_at, copy.title, songCount(copy.songs.size)), Toast.LENGTH_LONG).show()
}

/** Brings a kept copy back, saying so when it couldn't be, or when YouTube got a new playlist for it. */
internal fun restoreDeletedPlaylist(c: AppContainer, context: Context, id: String) {
    val app = context.applicationContext
    c.scope.launch(Dispatchers.Main) {
        c.library.restoreDeleted(id)
            .onSuccess { say -> if (say != null) Toast.makeText(app, say, Toast.LENGTH_LONG).show() }
            .onFailure { Toast.makeText(app, tr(R.string.couldn_t_restore, it.friendlyMessage()), Toast.LENGTH_LONG).show() }
    }
}

/** Library's "Recently deleted": each kept copy with Restore and Delete now. */
@Composable
internal fun RecentlyDeletedSheet(onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val deleted by c.prismLibrary.deleted.collectAsState()
    LaunchedEffect(Unit) { c.prismLibrary.purgeDeleted() }
    LaunchedEffect(deleted.isEmpty()) { if (deleted.isEmpty()) onDismiss() }
    com.prism.music.ui.components.PrismSheet(onDismiss = onDismiss) {
        Text(
            tr(R.string.recently_deleted), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        val now = System.currentTimeMillis()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            items(deleted, key = { it.id }) { copy ->
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp).testTag("deleted:${copy.id}")) {
                    Text(copy.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            trp(R.plurals.n_days_left, copy.daysLeft(now).coerceAtLeast(1)), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PrismTextButton({ restoreDeletedPlaylist(c, context, copy.id) }) { Text(tr(R.string.restore)) }
                        PrismTextButton({ c.prismLibrary.deleteForever(copy.id) }) { Text(tr(R.string.delete_now), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
