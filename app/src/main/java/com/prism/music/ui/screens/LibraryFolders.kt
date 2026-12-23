package com.prism.music.ui.screens

import com.prism.music.R
import com.prism.music.tr
import com.prism.music.trp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.data.PlaylistFolder
import com.prism.music.data.PrismLibrary
import com.prism.music.data.model.BrowseItem
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.components.EmptyState
import com.prism.music.ui.components.PrismButton
import com.prism.music.ui.components.PrismOutlinedButton
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.components.RoundAction
import com.prism.music.ui.components.SubPage
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.launch

/**
 * Every playlist Library lists (Prism's own, saved ones signed out, the account's), by id: what a folder's ids point at.
 * Ids the library no longer has (a playlist deleted elsewhere) simply don't show.
 */
@Composable
internal fun rememberLibraryPlaylists(): List<BrowseItem> {
    val c = LocalContainer.current
    val settings = LocalAppSettings.current
    val playlists by c.library.playlists.collectAsState()
    val prismLists by c.prismLibrary.lists.collectAsState()
    val saved by c.prismLibrary.playlists.collectAsState()
    val profile by c.account.profile.collectAsState()
    val shadowed = remember(profile, playlists, settings.isLoggedIn) {
        com.prism.music.data.PrismAccount.shadowedCopies(profile?.brought.orEmpty(), playlists.mapTo(HashSet()) { it.id }, settings.isLoggedIn)
    }
    return remember(playlists, prismLists, saved, shadowed, settings.isLoggedIn) {
        prismLists.filterNot { it.id in shadowed }.map { it.item() } + (if (settings.isLoggedIn) emptyList() else saved.map { it.item() }) + playlists.filter { it.id != "LM" }
    }
}

/**
 * All songs of a folder's playlists in folder order, each song once (I170, #713).
 * [loadSongs] resolves each playlist id's songs (Prism's own lists or YouTube's via [com.prism.music.data.PlaylistSongs]).
 */
internal suspend fun loadFolderSongs(
    playlists: List<BrowseItem>,
    max: Int = com.prism.music.data.PlaylistSongs.MAX,
    loadSongs: suspend (String) -> List<Song>?,
): List<Song> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    // Off the main thread (saved pages are read from disk), and no more than one playlist's queue takes.
    val seen = HashSet<String>()
    val out = ArrayList<Song>()
    for (p in playlists) {
        if (out.size >= max) break
        for (s in loadSongs(p.id).orEmpty()) {
            if (out.size >= max) break
            if (seen.add(s.id)) out += s
        }
    }
    out
}

/** A folder of playlists in Library (1.7.6): its playlists as rows; play, shuffle, queue, rename or take apart. */
@Composable
fun FolderScreen(id: String, bottomPadding: Dp) {
    val c = LocalContainer.current
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val folders by c.prismLibrary.folders.collectAsState()
    val folder = folders.firstOrNull { it.id == id }
    val all = rememberLibraryPlaylists()
    var renaming by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<BrowseItem?>(null) }
    if (folder == null) {
        SubPage(tr(R.string.folder), bottomPadding) { item { EmptyState(PrismIcons.Folder, tr(R.string.this_folder_is_gone), tr(R.string.its_playlists_are_back_in_library)) } }
        return
    }
    val inside = folder.playlists.mapNotNull { pid -> all.firstOrNull { PrismLibrary.samePlaylist(it.id, pid) } }
    val innerFolders = PrismLibrary.insideOf(folder.id, folders)
    // The folder plays its own playlists, then those of the folders inside it.
    val playable = PrismLibrary.playlistsIn(folder, folders).mapNotNull { pid -> all.firstOrNull { PrismLibrary.samePlaylist(it.id, pid) } }
    var movingFolder by remember { mutableStateOf(false) }
    fun runFolder(action: (List<Song>, QueueSource) -> Unit) {
        if (loading || playable.isEmpty()) return
        loading = true
        scope.launch {
            try {
                val songs = loadFolderSongs(playable) { pid -> c.prismLibrary.list(pid)?.songs ?: c.playlistSongs.songs(pid) }
                if (songs.isEmpty()) android.widget.Toast.makeText(context, tr(R.string.nothing_to_play_in, folder.name), android.widget.Toast.LENGTH_SHORT).show()
                else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { action(songs, QueueSource(QueueKind.PLAYLIST, folder.name)) }
            } finally {
                loading = false
            }
        }
    }
    SubPage(folder.name, bottomPadding, subtitle = trp(R.plurals.n_playlists, playable.size), actions = {
        RoundAction(PrismIcons.Edit, tr(R.string.rename_folder)) { renaming = true }
        RoundAction(PrismIcons.Delete, tr(R.string.take_the_folder_apart)) { c.prismLibrary.deleteFolder(id); nav.back() }
        if (playable.isNotEmpty() || canMoveFolder(folder, folders)) RoundAction(PrismIcons.More, tr(R.string.more), Modifier.testTag("folderMore")) { menuOpen = true }
    }) {
        items(innerFolders, key = { it.id }) { f ->
            Box(Modifier.testTag("folder:${f.id}")) {
                FolderRow(PrismIcons.Folder, f.name, trp(R.plurals.n_playlists, f.playlists.size)) { nav.go(com.prism.music.ui.Routes.folder(f.id)) }
            }
        }
        if (playable.isEmpty()) { if (innerFolders.isEmpty()) item {
            EmptyState(PrismIcons.Folder, tr(R.string.nothing_in_here_yet), tr(R.string.hold_a_playlist_in_library_playlists))
        } } else item(key = "folder-actions") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismButton(
                    onClick = { runFolder { songs, source -> c.player.playQueue(songs, 0, source) } },
                    modifier = Modifier.weight(1f).testTag("folderPlay"),
                    enabled = !loading,
                ) {
                    Icon(PrismIcons.Play, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.widget_play))
                }
                PrismOutlinedButton(
                    onClick = { runFolder { songs, source -> c.player.playQueue(songs, 0, source, shuffle = true) } },
                    modifier = Modifier.weight(1f).testTag("folderShuffle"),
                    enabled = !loading,
                ) {
                    Icon(PrismIcons.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.shuffle))
                }
            }
        }
        items(inside, key = { it.id }) { p -> ResultRow(p, onLongClick = { menuFor = p }) { nav.open(p) {} } }
    }
    if (menuOpen) com.prism.music.ui.components.PrismSheet(onDismiss = { menuOpen = false }) { close ->
        Text(
            folder.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        if (playable.isNotEmpty()) com.prism.music.ui.components.SheetAction(PrismIcons.QueueMusic, tr(R.string.add_folder_to_queue)) {
            close { runFolder { songs, source -> c.player.addToQueue(songs, source) } }
        }
        if (canMoveFolder(folder, folders)) com.prism.music.ui.components.SheetAction(PrismIcons.Folder, tr(R.string.move_to_a_folder)) { close { movingFolder = true } }
        com.prism.music.ui.components.SheetAction(PrismIcons.Edit, tr(R.string.rename_folder)) { close { renaming = true } }
        com.prism.music.ui.components.SheetAction(PrismIcons.Delete, tr(R.string.take_the_folder_apart)) {
            close { c.prismLibrary.deleteFolder(id); nav.leave() }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (renaming) FolderNameDialog(tr(R.string.rename_folder), folder.name, { renaming = false }) { c.prismLibrary.renameFolder(id, it); renaming = false }
    if (movingFolder) MoveFolderSheet(folder) { movingFolder = false }
    menuFor?.let { p ->
        com.prism.music.ui.components.PlayActionsSheet(
            com.prism.music.ui.components.Playable.Of(p),
            extra = listOf(com.prism.music.ui.components.SheetItem(PrismIcons.Folder, tr(R.string.take_out_of, folder.name)) { c.prismLibrary.moveToFolder(p.id, null) }),
        ) { menuFor = null }
    }
}

/** Whether the folder can go anywhere (F12): into another folder, or out of the one it's in. */
internal fun canMoveFolder(folder: PlaylistFolder, all: List<PlaylistFolder>): Boolean =
    PrismLibrary.parentOf(folder, all) != null || all.any { PrismLibrary.canHold(it, folder, all) }

/** Where a folder goes: into one of the folders in Library's list, or back to that list. */
@Composable
internal fun MoveFolderSheet(folder: PlaylistFolder, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val folders by c.prismLibrary.folders.collectAsState()
    val current = PrismLibrary.parentOf(folder, folders)
    com.prism.music.ui.components.PrismSheet(onDismiss = onDismiss) { close ->
        Text(
            folder.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        folders.filter { it.id != current?.id && PrismLibrary.canHold(it, folder, folders) }.forEach { f ->
            FolderRow(PrismIcons.Folder, f.name, trp(R.plurals.n_playlists, f.playlists.size)) {
                c.prismLibrary.moveFolder(folder.id, f.id); close {}
            }
        }
        if (current != null) FolderRow(PrismIcons.Remove, tr(R.string.take_out_of, current.name), null) {
            c.prismLibrary.moveFolder(folder.id, null); close {}
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Where a playlist goes: one of the folders, a new one, or out of its folder. */
@Composable
internal fun MoveToFolderSheet(playlist: BrowseItem, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val folders by c.prismLibrary.folders.collectAsState()
    val current = folders.firstOrNull { f -> f.playlists.any { PrismLibrary.samePlaylist(it, playlist.id) } }
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        FolderNameDialog(tr(R.string.new_folder), "", { naming = false }) { c.prismLibrary.createFolder(it, playlist.id); naming = false; onDismiss() }
        return
    }
    com.prism.music.ui.components.ActionSheet(c.covers.art(playlist), onDismiss) { close ->
        com.prism.music.ui.components.ActionHeader(c.covers.art(playlist), playlist.title, current?.let { tr(R.string.in_text, it.name) } ?: tr(R.string.move_to_a_folder), placeholderIcon = PrismIcons.QueueMusic)
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            // As a tree: each folder, then the folders inside it, indented.
            val tree = folders.filter { PrismLibrary.parentOf(it, folders) == null }.flatMap { listOf(it) + PrismLibrary.insideOf(it.id, folders) }
            tree.filter { it.id != current?.id }.forEach { f ->
                FolderRow(PrismIcons.Folder, f.name, trp(R.plurals.n_playlists, f.playlists.size), inner = PrismLibrary.parentOf(f, folders) != null) {
                    c.prismLibrary.moveToFolder(playlist.id, f.id); close {}
                }
            }
            FolderRow(PrismIcons.Add, tr(R.string.new_folder), null) { naming = true }
            if (current != null) FolderRow(PrismIcons.Remove, tr(R.string.take_out_of, current.name), null) {
                c.prismLibrary.moveToFolder(playlist.id, null); close {}
            }
        }
    }
}

@Composable
private fun FolderRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, inner: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = if (inner) 52.dp else 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
internal fun FolderNameDialog(title: String, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            com.prism.music.ui.components.PrismTextField(
                text, { text = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(tr(R.string.folder_name)) },
            )
        },
        confirmButton = { PrismTextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text(tr(R.string.save)) } },
        dismissButton = { PrismTextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) } },
    )
}
