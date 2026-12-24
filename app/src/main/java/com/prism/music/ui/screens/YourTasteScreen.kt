package com.prism.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.FavoriteArtist
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.ForYou
import com.prism.music.data.meta.Genres
import com.prism.music.data.model.Song
import com.prism.music.tr
import com.prism.music.trp
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Routes
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.components.LoadingState
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.components.SubPage
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalUi
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something Prism is leaving out or holding back, and how to bring it back. */
private class Held(
    val key: String,
    val name: String,
    val thumbnail: String?,
    val artist: Boolean,
    val status: String,
    val bring: () -> Unit,
)

private class Loaded(val taste: ForYou.Weighed?, val genres: List<String>)

/**
 * "Your taste" (from Replay and Settings → Recommendations): what Prism leans on when it picks, in the order the mixes
 * weigh it, and what it holds back. No memory of its own: every switch writes where the same switch elsewhere does.
 */
@Composable
fun YourTasteScreen(bottomPadding: Dp) {
    val c = LocalContainer.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    // Read once a visit: a list that reorders under the finger would be worse than one a few minutes old.
    val loaded by produceState<Loaded?>(null) {
        value = Loaded(c.forYou.weighedArtists(), runCatching { c.yourMusic.topGenres() }.getOrDefault(emptyList()))
    }
    val favorites by c.artistPrefs.favorites.collectAsState()
    val off by c.exclusions.artists.collectAsState()
    val notNowArtists by c.exclusions.notNowArtists.collectAsState()
    val notNowSongs by c.exclusions.notNowSongs.collectAsState()
    val disliked by c.library.dislikedIds.collectAsState()
    val thumbs by c.library.artistThumbs.collectAsState()
    // What R1 and RecFeedback learned isn't observable: read again after a change made here.
    var learned by remember { mutableIntStateOf(0) }
    val skipped = remember(learned) { c.recFeedback.skippedSongs() }
    val heldBack = remember(learned) { (c.recFeedback.doubtedArtists() + c.sessionTaste.pushedArtists()).distinct() }
    val named by produceState(emptyMap<String, Song>(), skipped, disliked) {
        value = withContext(Dispatchers.IO) {
            (skipped + disliked).toList().chunked(500).flatMap { c.db.songs().getAll(it) }.associate { it.id to it.toSong() }
        }
    }
    val taste = loaded?.taste
    val artists = taste?.artists.orEmpty()
    LaunchedEffect(artists) { if (artists.isNotEmpty()) c.library.fetchArtistPhotos(artists.map { it.id to it.name }) }

    // Everything held back, strongest reason first: one row for each artist or song, with that reason's words.
    val holds = buildList {
        fun artist(name: String) = "artist:" + name.trim().lowercase()
        fun away(e: Excluded) = c.exclusions.daysLeft(e).let { "${tr(R.string.not_now)} · ${trp(R.plurals.n_days_left, it, it)}" }
        fun photo(e: Excluded) = e.thumbnail ?: c.library.artistPhoto(thumbs, e.id, e.name)
        off.forEach { e ->
            add(Held(artist(e.name), e.name, photo(e), true, tr(R.string.don_t_play_this_artist)) { c.exclusions.setArtist(e, false) })
        }
        notNowArtists.filter { c.exclusions.daysLeft(it) > 0 }.forEach { e ->
            add(Held(artist(e.name), e.name, photo(e), true, away(e)) { c.exclusions.setArtistNotNow(e, false) })
        }
        disliked.forEach { id ->
            named[id]?.let { s -> add(Held("song:$id", s.title, s.thumbnail, false, tr(R.string.not_for_me)) { c.library.setDisliked(s, false) }) }
        }
        notNowSongs.filter { c.exclusions.daysLeft(it) > 0 }.forEach { e ->
            add(Held("song:${e.id}", e.name, e.thumbnail, false, away(e)) { c.exclusions.setSongNotNow(e, false) })
        }
        // Only what the pickers leave out, asked as radio and Autoplay ask.
        skipped.filter { c.recFeedback.turnedDown(it, known = false) }.forEach { id ->
            named[id]?.let { s ->
                add(Held("song:$id", s.title, s.thumbnail, false, tr(R.string.taste_skipped)) { c.recFeedback.forgiveSong(id); learned++ })
            }
        }
        if (heldBack.isNotEmpty()) {
            // Kept in lower case: the name as the songs write it.
            val written = (taste?.songs?.values.orEmpty() + named.values).flatMap { it.artists }.associateBy({ it.name.lowercase() }, { it })
            heldBack.forEach { key ->
                val a = written[key]
                val name = a?.name ?: key.split(' ').joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
                add(
                    Held(artist(key), name, c.library.artistPhoto(thumbs, a?.id, name), true, tr(R.string.taste_skipped_artist)) {
                        c.recFeedback.forgiveArtist(key)
                        c.sessionTaste.bringBack(key)
                        learned++
                    },
                )
            }
        }
    }
    // Bringing a row back clears every reason it stood for.
    val turnedDown = holds.groupBy { it.key }.values.map { same ->
        val top = same.first()
        Held(top.key, top.name, same.firstNotNullOfOrNull { it.thumbnail }, top.artist, top.status) { same.forEach { it.bring() } }
    }
    var all by rememberSaveable { mutableStateOf(false) }

    var asking by remember { mutableStateOf(false) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(tr(R.string.taste_start_fresh_ask)) },
            text = { Text(tr(R.string.taste_start_fresh_text)) },
            confirmButton = {
                PrismTextButton({
                    c.recFeedback.clear()
                    c.sessionTaste.startFresh()
                    learned++
                    asking = false
                    Toast.makeText(context, tr(R.string.suggestions_start_fresh), Toast.LENGTH_SHORT).show()
                }) { Text(tr(R.string.taste_start_fresh)) }
            },
            dismissButton = { PrismTextButton({ asking = false }) { Text(tr(R.string.cancel)) } },
        )
    }

    SubPage(tr(R.string.taste_title), bottomPadding, subtitle = tr(R.string.taste_intro)) {
        if (loaded == null) {
            item("loading") { LoadingState() }
            return@SubPage
        }
        if (taste == null && turnedDown.isEmpty()) {
            item("empty") {
                Text(tr(R.string.taste_empty), Modifier.padding(horizontal = 20.dp, vertical = 24.dp), style = MaterialTheme.typography.bodyLarge)
            }
            return@SubPage
        }
        fun title(key: String, title: String, note: String? = null) = item(key) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (artists.isNotEmpty()) {
            title("artists", tr(R.string.top_artists), tr(R.string.taste_artists_note))
            items(artists, key = { "a:${it.name}" }) { a ->
                val photo = c.library.artistPhoto(thumbs, a.id, a.name)
                // The same entry everywhere: by id where known, else by name.
                val entry = Excluded(a.id ?: a.name, a.name, photo)
                fun same(e: Excluded) = e.id == entry.id || e.name.equals(a.name, ignoreCase = true)
                val favorite = a.id != null && favorites.any { it.id == a.id }
                val notNow = notNowArtists.any { same(it) && c.exclusions.daysLeft(it) > 0 }
                val never = off.any(::same)
                val held = notNowArtists.firstOrNull { same(it) && c.exclusions.daysLeft(it) > 0 }
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${artists.indexOf(a) + 1}", Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Artwork(photo, Modifier.size(48.dp), LocalUi.current.artistArt, placeholderIcon = PrismIcons.Song)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium)
                        val note = when {
                            never -> tr(R.string.don_t_play_this_artist)
                            held != null -> c.exclusions.daysLeft(held).let { "${tr(R.string.not_now)} · ${trp(R.plurals.n_days_left, it, it)}" }
                            else -> null
                        }
                        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (a.id != null) {
                        val label = "${a.name}: ${tr(R.string.favorite).replace("★", "").trim()}"
                        IconToggleButton(
                            favorite, { c.library.setFavoriteArtist(FavoriteArtist(a.id, a.name, photo), null, it) },
                            Modifier.size(48.dp).semantics { contentDescription = label },
                        ) {
                            Icon(if (favorite) PrismIcons.StarFilled else PrismIcons.Star, null, tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    ArtistMore(
                        a.name, notNow, never,
                        onNotNow = { c.exclusions.setArtistNotNow(entry, !notNow) },
                        onNever = { c.exclusions.setArtist(entry, !never) },
                    )
                }
            }
        }
        val genres = loaded?.genres.orEmpty().take(6)
        if (genres.isNotEmpty()) {
            title("genres", tr(R.string.top_genres), tr(R.string.taste_genres_note))
            items(genres, key = { "g:$it" }) { g ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("${genres.indexOf(g) + 1}", Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Genres.shown(g), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        title("down", tr(R.string.taste_turned_down))
        if (turnedDown.isEmpty()) {
            item("nothing") {
                Text(tr(R.string.none), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(if (all) turnedDown else turnedDown.take(SHOWN), key = { it.key }) { held ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(held.thumbnail, Modifier.size(44.dp), if (held.artist) LocalUi.current.artistArt else LocalUi.current.songArt, placeholderIcon = PrismIcons.Song)
                Spacer(Modifier.width(12.dp))
                // At large text sizes the button goes under the words, so neither is cut.
                val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f
                val words: @Composable (Modifier) -> Unit = { m ->
                    Column(m) {
                        Text(held.name, style = MaterialTheme.typography.bodyLarge)
                        Text(held.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val button: @Composable () -> Unit = {
                    val label = "${tr(R.string.bring_back)}: ${held.name}"
                    PrismTextButton(held.bring, Modifier.heightIn(min = 48.dp).semantics { contentDescription = label }) { Text(tr(R.string.bring_back)) }
                }
                if (stacked) {
                    Column(Modifier.weight(1f)) {
                        words(Modifier)
                        button()
                    }
                } else {
                    words(Modifier.weight(1f))
                    button()
                }
            }
        }
        if (!all && turnedDown.size > SHOWN) {
            item("all") {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { all = true }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr(R.string.show_all), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item("exclusions") {
            Row(
                Modifier.fillMaxWidth().clickable { nav.go(Routes.EXCLUSIONS) }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr(R.string.exclusions), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(PrismIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item("fresh") {
            // Material's outline, not the glass one: that one's edge is white, so on the light page it didn't read as a button.
            OutlinedButton(
                onClick = { asking = true },
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp).fillMaxWidth().heightIn(min = 48.dp),
                shape = LocalUi.current.button,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                Text(tr(R.string.taste_start_fresh))
            }
        }
    }
}

/** An artist's ⋮: "Not now" and "Don't play this artist", ticked when on; the same tap turns either off again. */
@Composable
private fun ArtistMore(artist: String, notNow: Boolean, never: Boolean, onNotNow: () -> Unit, onNever: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val label = tr(R.string.more_for, artist)
        IconButton({ open = true }, Modifier.size(48.dp).semantics { contentDescription = label }) {
            Icon(PrismIcons.MoreVertical, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            listOf(Triple(tr(R.string.not_now), notNow, onNotNow), Triple(tr(R.string.don_t_play_this_artist), never, onNever)).forEach { (text, on, toggle) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = { open = false; toggle() },
                    modifier = Modifier.semantics {
                        contentDescription = "$artist: $text"
                        toggleableState = ToggleableState(on)
                    },
                    trailingIcon = if (on) ({ Icon(PrismIcons.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
                )
            }
        }
    }
}

/** How many of "Turned down now" show before "Show all". */
private const val SHOWN = 8

/** Replay's way to the page. */
@Composable
internal fun YourTasteCard(onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr(R.string.taste_title), style = MaterialTheme.typography.titleMedium)
            Text(tr(R.string.taste_intro), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Icon(PrismIcons.ChevronRight, null, tint = scheme.onSurfaceVariant)
    }
}
