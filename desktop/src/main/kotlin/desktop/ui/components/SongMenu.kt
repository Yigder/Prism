package desktop.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.ownedFirst
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.tr
import desktop.foryou.PutAway
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import desktop.ui.theme.PrismDesktopTheme
import desktop.ui.theme.PrismIcons

/**
 * Shared callbacks for song-row context / overflow menus across Search, Library, Album, Artist,
 * and Playlist screens.
 */
data class SongActions(
    val enabled: Boolean = false,
    val signedIn: Boolean = false,
    val likedIds: Set<String> = emptySet(),
    val onPlayNext: (Song) -> Unit = {},
    val onAddToQueue: (Song) -> Unit = {},
    val onToggleLike: (Song) -> Unit = {},
    val onAddToPlaylist: (Song) -> Unit = {},
    val onEditTags: ((Song) -> Unit)? = null,
    val onSignIn: () -> Unit = {},
    /** Where "Copy link" puts the song's link (the system clipboard; tests catch it). */
    val copyText: (String) -> Unit = SongLinks::toClipboard,
    /** What a song extra changed ("Cover changed"), for the window's status line. */
    val onMessage: (String) -> Unit = {},
    /** Start radio, Go to artist and Go to album; null leaves the row out. */
    val onStartRadio: ((Song) -> Unit)? = null,
    val onOpenArtist: ((ArtistRef) -> Unit)? = null,
    val onOpenAlbum: ((AlbumRef) -> Unit)? = null,
    /** "Not for me" and "Not now"; null leaves them out. */
    val putAway: PutAway? = null,
    /** A line with Undo, after something was put away. */
    val onUndo: (String, () -> Unit) -> Unit = { _, _ -> },
) {
    companion object {
        val None = SongActions(enabled = false)
    }
}

/**
 * A song's link to share, as the phone's ShareLinks makes it: music.youtube.com, or with Settings → Accounts & sharing
 * → "Links you share" on YouTube ([youtube], `share_youtube_links`), a youtu.be link (the phone's `asYouTube`).
 */
object SongLinks {
    /** Whether [song] has a link at all: a file of your own and an episode from an RSS address have none on YouTube. */
    fun has(song: Song): Boolean = !song.isLocal && !song.isRss

    fun of(videoId: String, youtube: Boolean): String =
        if (youtube) "https://youtu.be/$videoId" else "https://music.youtube.com/watch?v=$videoId"

    fun toClipboard(text: String) {
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
        }
    }
}

/** Triggers [onClick] on a right-click (secondary mouse button press). */
fun Modifier.onSecondaryClick(onClick: () -> Unit): Modifier = pointerInput(onClick) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onClick()
            }
        }
    }
}

/**
 * Overflow "⋮" button and anchored [DropdownMenu] for a song row.
 * Callers can also pass [expanded] / [onExpandedChange] so a right-click on the row opens the same menu.
 */
@Composable
fun SongMenuButton(
    song: Song,
    actions: SongActions,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** desktop/sound (B21): "Transition to the next song" in a playlist (Mix it yourself); null hides it. */
    onTransition: (() -> Unit)? = null,
) {
    val colors = PrismDesktopTheme.colors
    val shapes = PrismDesktopTheme.shapes
    val isLiked = song.id in actions.likedIds
    // Song extras (milestone 4, B12): credits, details, versions and cover, where this run has them.
    val extras = desktop.data.extras.LocalSongExtras.current
    var extraOpen by remember { mutableStateOf<desktop.ui.extras.SongExtra?>(null) }
    if (extras != null) extraOpen?.let { e -> desktop.ui.extras.SongExtraDialog(e, song, extras, actions.onMessage) { extraOpen = null } }

    var pickArtist by remember { mutableStateOf<Pair<String, List<Pair<String, () -> Unit>>>?>(null) }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(shapes.pill)
                .clickable { onExpandedChange(true) }
                .testTag("song_menu_${song.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = PrismIcons.MoreVert,
                contentDescription = com.prism.music.tr(com.prism.music.R.string.d_song_menu_more_options, song.title),
                tint = colors.material.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.testTag("song_menu_popup_${song.id}"),
        ) {
            DropdownMenuItem(
                text = { Text(com.prism.music.tr(com.prism.music.R.string.play_next)) },
                onClick = {
                    onExpandedChange(false)
                    actions.onPlayNext(song)
                },
                modifier = Modifier.testTag("song_menu_play_next"),
                leadingIcon = { MenuIcon("PlaylistPlay") },
            )
            DropdownMenuItem(
                text = { Text(com.prism.music.tr(com.prism.music.R.string.add_to_queue)) },
                onClick = {
                    onExpandedChange(false)
                    actions.onAddToQueue(song)
                },
                modifier = Modifier.testTag("song_menu_add_queue"),
                leadingIcon = { MenuIcon("QueueMusic") },
            )
            // A radio of a podcast episode is music radio, and a file on this computer isn't on YouTube.
            val startRadio = actions.onStartRadio
            if (startRadio != null && !song.isLocal && !song.isEpisode) DropdownMenuItem(
                text = { Text(tr(R.string.start_radio)) },
                onClick = { onExpandedChange(false); startRadio(song) },
                modifier = Modifier.testTag("song_menu_radio"),
                leadingIcon = { MenuIcon("Radio") },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    Text(
                        when {
                            isLiked -> com.prism.music.tr(com.prism.music.R.string.unlike)
                            else -> com.prism.music.tr(com.prism.music.R.string.widget_like)
                        },
                    )
                },
                onClick = {
                    onExpandedChange(false)
                    actions.onToggleLike(song)
                },
                modifier = Modifier.testTag("song_menu_like"),
                leadingIcon = { MenuIcon("Heart", filled = isLiked) },
            )
            DropdownMenuItem(
                text = {
                    Text(if (actions.signedIn) com.prism.music.tr(com.prism.music.R.string.d_song_menu_add_to_playlist_ellipsis) else com.prism.music.tr(com.prism.music.R.string.d_song_menu_sign_in_to_add))
                },
                onClick = {
                    onExpandedChange(false)
                    if (actions.signedIn) actions.onAddToPlaylist(song) else actions.onSignIn()
                },
                modifier = Modifier.testTag("song_menu_add_playlist"),
                leadingIcon = { MenuIcon("PlaylistAdd") },
            )
            // Download, or Remove download (desktop/offline, B22).
            desktop.ui.offline.DownloadMenuItem(song) { onExpandedChange(false) }
            if (actions.onEditTags != null && com.prism.music.data.TagStore.taggable(song)) {
                DropdownMenuItem(
                    text = { Text(com.prism.music.tr(com.prism.music.R.string.tags)) },
                    onClick = {
                        onExpandedChange(false)
                        actions.onEditTags.invoke(song)
                    },
                    modifier = Modifier.testTag("song_menu_tags"),
                    leadingIcon = { MenuIcon("Tag") },
                )
            }
            // As the phone: a picked version's album and artists (it plays as that recording).
            val shown = com.prism.music.data.SongVersions.shownOf(song)
            val album = shown.album?.takeIf { !song.isLocal && !it.id.isNullOrBlank() }
            val openAlbum = actions.onOpenAlbum
            if (album != null && openAlbum != null) DropdownMenuItem(
                text = { Text(tr(R.string.go_to_album)) },
                onClick = { onExpandedChange(false); openAlbum(album) },
                modifier = Modifier.testTag("song_menu_album"),
                leadingIcon = { MenuIcon("Album") },
            )
            val linked = if (song.isLocal || song.isRss) emptyList() else shown.artists.filter { !it.id.isNullOrBlank() && it.name.isNotBlank() }.distinctBy { it.id }
            val openArtist = actions.onOpenArtist
            if (linked.isNotEmpty() && openArtist != null) DropdownMenuItem(
                text = { Text(tr(R.string.go_to_artist)) },
                onClick = { onExpandedChange(false); if (linked.size == 1) openArtist(linked[0]) else pickArtist = tr(R.string.go_to_artist) to linked.map { a -> a.name to { openArtist(a) } } },
                modifier = Modifier.testTag("song_menu_artist"),
                leadingIcon = { MenuIcon("Person") },
            )
            // The song's link, in Settings → Accounts & sharing's kind (YouTube Music or YouTube).
            val youtubeLinks = PrismDesktopTheme.settings.shareYoutubeLinks
            // I449: its Spotify link instead, when that's on and Spotify is connected.
            val spotify = desktop.spotify.spotifyShareFor(song, PrismDesktopTheme.settings.behavior.shareSpotifyLinks)
            if (SongLinks.has(song)) DropdownMenuItem(
                text = { Text(com.prism.music.tr(com.prism.music.R.string.copy_link)) },
                onClick = {
                    onExpandedChange(false)
                    val usual = SongLinks.of(song.id, youtubeLinks)
                    if (spotify != null) spotify.copyLink(song, usual, actions.copyText, actions.onMessage) else actions.copyText(usual)
                },
                modifier = Modifier.testTag("song_menu_copy_link"),
                leadingIcon = { MenuIcon("Link") },
            )
            if (extras != null) {
                HorizontalDivider()
                val pick = extras.versions.picks.collectAsState().value[song.id]
                listOfNotNull(
                    desktop.ui.extras.SongExtra.CREDITS to com.prism.music.tr(com.prism.music.R.string.song_credits),
                    desktop.ui.extras.SongExtra.DETAILS to com.prism.music.tr(com.prism.music.R.string.song_details),
                    (desktop.ui.extras.SongExtra.VERSIONS to com.prism.music.tr(com.prism.music.R.string.play_a_different_version)).takeIf { !song.isLocal && !song.isEpisode },
                    desktop.ui.extras.SongExtra.COVER to com.prism.music.tr(com.prism.music.R.string.change_cover),
                ).forEach { (extra, label) ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(label)
                                // The version that plays now, under its row (the phone's menu shows it the same way).
                                if (extra == desktop.ui.extras.SongExtra.VERSIONS && pick != null && pick.label.isNotBlank()) Text(
                                    pick.label, style = MaterialTheme.typography.bodySmall, color = colors.material.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        onClick = { onExpandedChange(false); extraOpen = extra },
                        modifier = Modifier.testTag("song_menu_${extra.name.lowercase()}"),
                        leadingIcon = {
                            MenuIcon(
                                when (extra) {
                                    desktop.ui.extras.SongExtra.CREDITS -> "Info"
                                    desktop.ui.extras.SongExtra.DETAILS -> "Replay"
                                    desktop.ui.extras.SongExtra.VERSIONS -> "SwapVertical"
                                    desktop.ui.extras.SongExtra.COVER -> "Photo"
                                },
                            )
                        },
                    )
                }
            }
            val putAway = actions.putAway
            if (putAway != null && !song.isEpisode) PutAwayRows(song, actions, putAway, { onExpandedChange(false) }) { title, choices -> pickArtist = title to choices }
            if (onTransition != null) {
                DropdownMenuItem(
                    text = { Text(com.prism.music.tr(com.prism.music.R.string.transition_to_the_next_song)) },
                    onClick = { onExpandedChange(false); onTransition() },
                    modifier = Modifier.testTag("song_menu_transition"),
                    leadingIcon = { MenuIcon("Sync") },
                )
            }
            if (onRemoveFromPlaylist != null) {
                DropdownMenuItem(
                    text = {
                        Text(if (actions.signedIn) com.prism.music.tr(com.prism.music.R.string.d_song_menu_remove_from_playlist) else com.prism.music.tr(com.prism.music.R.string.d_song_menu_sign_in_to_remove))
                    },
                    onClick = {
                        onExpandedChange(false)
                        if (actions.signedIn) onRemoveFromPlaylist() else actions.onSignIn()
                    },
                    modifier = Modifier.testTag("song_menu_remove_playlist"),
                    leadingIcon = { MenuIcon("PlaylistRemove") },
                )
            }
        }
        // Several artists: which one.
        DropdownMenu(pickArtist != null, { pickArtist = null }, modifier = Modifier.testTag("song_menu_which_artist")) {
            pickArtist?.let { (title, choices) ->
                Text(title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                choices.forEachIndexed { i, (name, act) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { pickArtist = null; act() }, modifier = Modifier.testTag("song_menu_which_artist_$i"))
                }
            }
        }
    }
}

/** The phone's icon [name], beside a menu row's words. */
@Composable
internal fun MenuIcon(name: String, filled: Boolean = false) {
    Icon(com.prism.music.ui.theme.PrismIcons.named(name, filled), contentDescription = null, modifier = Modifier.size(18.dp))
}

/**
 * "Not for me" and "Not now (30 days)" (the song, then its artist), as the phone does them; while one is on, the row
 * takes it back.
 */
@Composable
private fun PutAwayRows(
    song: Song,
    actions: SongActions,
    putAway: PutAway,
    close: () -> Unit,
    /** Opens the which-artist list: its title, then each name and what picking it does. */
    pick: (String, List<Pair<String, () -> Unit>>) -> Unit,
) {
    val changes by putAway.changes.collectAsState()
    val awaySongs by putAway.exclusions.notNowSongs.collectAsState()
    val awayArtists by putAway.exclusions.notNowArtists.collectAsState()
    val disliked = remember(changes, song.id) { putAway.isDisliked(song.id) }
    val songAway = remember(awaySongs, song.id) { putAway.exclusions.isSongNotNow(song.id) }
    val notForMe = tr(R.string.not_for_me)
    val leftOut = tr(R.string.not_now_left_out)
    val got = tr(R.string.got_it_prism_will_steer_clear)
    val later = tr(R.string.not_now_30_days)
    val again = tr(R.string.recommend_again)

    HorizontalDivider()
    DropdownMenuItem(
        text = { Text(notForMe) },
        onClick = {
            close()
            if (disliked) putAway.setDisliked(song, false)
            else {
                // Undo puts back what marking it took away: the like and "Not now" (the phone's queue does the same).
                val liked = song.id in actions.likedIds
                val notNow = putAway.exclusions.notNowSongs.value.firstOrNull { it.id == song.id }
                putAway.setDisliked(song, true)
                actions.onUndo(got) {
                    putAway.setDisliked(song, false)
                    if (liked) actions.onToggleLike(song)
                    notNow?.let { putAway.exclusions.setSongNotNow(it, true); com.prism.music.data.foryou.Exclusions.reloadAll() }
                }
            }
        },
        modifier = Modifier.testTag("song_menu_not_for_me").semantics { selected = disliked },
        leadingIcon = { MenuIcon("ThumbDown", filled = disliked) },
    )
    DropdownMenuItem(
        text = { Text(if (songAway) again else later) },
        onClick = {
            close()
            if (songAway) putAway.recommendSongAgain(song) else actions.onUndo(leftOut, putAway.setSongNotNow(song))
        },
        modifier = Modifier.testTag("song_menu_not_now"),
        leadingIcon = { MenuIcon(if (songAway) "Undo" else "Timer") },
    )
    val artists = song.artists.filter { it.name.isNotBlank() }.distinctBy { it.id ?: it.name.lowercase() }
    if (artists.isEmpty()) return
    fun away(a: ArtistRef) = awayArtists.any { putAway.exclusions.daysLeft(it) > 0 && (it.id == a.id || it.name.equals(a.name, ignoreCase = true)) }
    fun toggle(a: ArtistRef) {
        if (away(a)) putAway.recommendArtistAgain(a) else actions.onUndo(leftOut, putAway.setArtistNotNow(a))
    }
    val only = artists.singleOrNull()
    val onlyAway = only != null && away(only)
    DropdownMenuItem(
        text = {
            // The artist's name under the words tells it from the song's row.
            Column {
                Text(if (onlyAway) again else later)
                Text(
                    only?.name ?: song.artistText, style = MaterialTheme.typography.bodySmall, color = PrismDesktopTheme.colors.material.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        },
        onClick = {
            close()
            if (only != null) toggle(only)
            else pick(later, artists.map { a -> (if (away(a)) "$again: ${a.name}" else a.name) to { toggle(a) } })
        },
        modifier = Modifier.testTag("song_menu_artist_not_now"),
        leadingIcon = { MenuIcon(if (onlyAway) "Undo" else "Timer") },
    )
}

/** Dialog listing the user's playlists plus a "New playlist" option for adding [song]. */
@Composable
fun AddToPlaylistDialog(
    song: Song,
    playlists: List<PlaylistItem>,
    onSelectPlaylist: (PlaylistItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = PrismDesktopTheme.colors
    val shapes = PrismDesktopTheme.shapes
    val editablePlaylists = remember(playlists) {
        playlists.filter { it.id != "LM" && !it.isMix }.ownedFirst()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dialog_add_to_playlist"),
        title = {
            Text(
                text = com.prism.music.tr(com.prism.music.R.string.add_to_playlist),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.material.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.rounded(10.dp))
                        .clickable(onClick = onNewPlaylist)
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                        .testTag("dialog_add_new_playlist"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = PrismIcons.Plus,
                        contentDescription = null,
                        tint = colors.material.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = com.prism.music.tr(com.prism.music.R.string.new_playlist),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.material.primary,
                    )
                }

                if (editablePlaylists.isEmpty()) {
                    Text(
                        text = com.prism.music.tr(com.prism.music.R.string.d_playlist_no_playlists_yet),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.material.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                } else {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    editablePlaylists.forEach { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.rounded(10.dp))
                                .clickable { onSelectPlaylist(playlist) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("dialog_playlist_${playlist.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CoverArt(
                                thumbnail = playlist.thumbnail,
                                seedKey = playlist.id.ifBlank { playlist.title },
                                shape = shapes.playlistArt,
                                modifier = Modifier.size(32.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = playlist.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.material.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (playlist.subtitle.isNotBlank()) {
                                    Text(
                                        text = playlist.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.material.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(com.prism.music.tr(com.prism.music.R.string.cancel))
            }
        },
    )
}

/** Dialog for creating a new playlist or renaming an existing one. */
@Composable
fun PlaylistNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    subtitle: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dialog_playlist_name"),
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = PrismDesktopTheme.colors.material.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(com.prism.music.tr(com.prism.music.R.string.d_playlist_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_playlist_name_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.testTag("dialog_playlist_name_confirm"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(com.prism.music.tr(com.prism.music.R.string.cancel))
            }
        },
    )
}

/** Confirmation dialog before deleting a playlist the user owns. */
@Composable
fun DeletePlaylistDialog(
    playlistTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dialog_delete_playlist"),
        title = {
            Text(text = com.prism.music.tr(com.prism.music.R.string.delete_playlist), style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Text(
                text = com.prism.music.tr(com.prism.music.R.string.d_playlist_delete_confirm, playlistTitle),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrismDesktopTheme.colors.material.error,
                    contentColor = PrismDesktopTheme.colors.material.onError,
                ),
                modifier = Modifier.testTag("dialog_delete_playlist_confirm"),
            ) {
                Text(com.prism.music.tr(com.prism.music.R.string.delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(com.prism.music.tr(com.prism.music.R.string.cancel))
            }
        },
    )
}
