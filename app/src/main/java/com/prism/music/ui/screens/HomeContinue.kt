package com.prism.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.ContinueCard
import com.prism.music.data.ContinueRow
import com.prism.music.data.ExplicitFilter
import com.prism.music.data.PrismLibrary
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.BrowseItem
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.SongItem
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.SectionStyle
import com.prism.music.tr
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.components.ItemCard
import com.prism.music.ui.components.SectionHeader
import com.prism.music.ui.components.continueList
import com.prism.music.ui.components.pane
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons

/**
 * Home's Continue row (1.9.2): the albums, playlists and podcasts left half-way. All of it is read from the phone as Home
 * is drawn, so it is there offline and nothing pops in later.
 */
@Composable
internal fun rememberContinueCards(): List<ContinueCard> {
    val c = LocalContainer.current
    val recent by c.recentCollections.items.collectAsState()
    val places by c.continuePlaces.places.collectAsState()
    val episodes by c.episodes.inProgress.collectAsState()
    val hidden by c.continuePlaces.hiddenEpisodes.collectAsState()
    val explicit = LocalAppSettings.current.behavior.explicitContent
    return remember(recent, places, episodes, hidden, explicit) {
        ContinueRow.cards(recent, places, episodes.filter { ExplicitFilter.shows(explicit, it.song) }, hidden) {
            // A Prism playlist since deleted has nothing to go back to.
            !PrismLibrary.isPrismList(it.id) || c.prismLibrary.list(it.id) != null
        }
    }
}

/** The card's picture and name, with where it stopped as its second line. */
private fun ContinueCard.shown(): BrowseItem {
    val where = episode?.let { tr(R.string.continue_min_left, ContinueRow.minutesLeft(it)) }
        ?: place?.let { tr(R.string.continue_song_of, it.index + 1, it.total) }.orEmpty()
    return when (item) {
        is AlbumItem -> item.copy(subtitle = where)
        is PlaylistItem -> item.copy(subtitle = where)
        is SongItem -> SongItem(item.song.copy(artists = listOf(ArtistRef(where))))
        else -> item
    }
}

/** A tap carries on; holding a card takes it off the row. Drawn in the style picked for it in Customize Home. */
@Composable
internal fun ContinueSection(cfg: HomeSectionConfig, cards: List<ContinueCard>) {
    val c = LocalContainer.current
    val context = LocalContext.current
    if (cards.isEmpty()) return
    var held by remember { mutableStateOf<String?>(null) }
    fun carryOn(card: ContinueCard) {
        val episode = card.episode
        val place = card.place
        if (episode != null) playEpisode(c, episode.song, tr(R.string.podcasts))
        else if (place != null) continueList(c, context, card.item, place)
    }
    SectionHeader(cfg.name ?: tr(R.string.section_continue))
    if (cfg.style != SectionStyle.CAROUSEL) {
        StyledEntries(cfg.style, cards.map { card ->
            val shown = card.shown()
            HomeEntry(
                shown.id, shown.title, shown.subtitle,
                art = { modifier ->
                    Box {
                        Artwork(shown.thumbnail, modifier, RectangleShape)
                        RemoveMenu(card, held == shown.id) { held = null }
                    }
                },
                onLongClick = { held = shown.id },
            ) { carryOn(card) }
        })
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(cards, key = { it.item.id }) { card ->
            Box {
                ItemCard(card.shown(), onLongClick = { held = card.item.id }) { carryOn(card) }
                RemoveMenu(card, held == card.item.id) { held = null }
            }
        }
    }
}

@Composable
private fun RemoveMenu(card: ContinueCard, open: Boolean, close: () -> Unit) {
    val c = LocalContainer.current
    DropdownMenu(open, close) {
        DropdownMenuItem(
            text = { Text(tr(R.string.continue_remove)) },
            onClick = {
                close()
                card.episode?.let { c.continuePlaces.hideEpisode(it.song.id, it.updatedAt) }
                card.place?.let { c.continuePlaces.remove(it.id) }
            },
        )
    }
}

/** Once, to someone whose Home was there before the row: it's added only if they say so. */
@Composable
internal fun ContinueOffer() {
    val c = LocalContainer.current
    val ui = com.prism.music.ui.theme.LocalUi.current
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = ui.gap(14.dp)).fillMaxWidth().pane(ui.shape(16.dp)).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(PrismIcons.History, null, tint = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(R.string.continue_line), style = MaterialTheme.typography.titleSmall)
                Text(tr(R.string.continue_offer_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.align(Alignment.End)) {
            com.prism.music.ui.components.PrismTextButton(onClick = { c.settings.setContinueOffered(false) }) { Text(tr(R.string.no_thanks)) }
            com.prism.music.ui.components.PrismTextButton(onClick = { c.settings.setContinueOffered(true) }) { Text(tr(R.string.add)) }
        }
    }
}
