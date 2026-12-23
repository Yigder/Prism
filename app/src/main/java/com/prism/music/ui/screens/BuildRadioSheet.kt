package com.prism.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.foryou.PickKind
import com.prism.music.data.foryou.RadioChip
import com.prism.music.data.foryou.RadioPick
import com.prism.music.data.foryou.RadioRecipe
import com.prism.music.data.foryou.STARTER_GENRES
import com.prism.music.data.foryou.radioPick
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.meta.Genres
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.SongItem
import com.prism.music.tr
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.components.KeepUpwardScroll
import com.prism.music.ui.components.PrismButton
import com.prism.music.ui.components.PrismChip
import com.prism.music.ui.components.PrismSheet
import com.prism.music.ui.components.PrismTextButton
import com.prism.music.ui.components.SearchField
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The builder's sheet over whatever is showing, while something has asked for it ([com.prism.music.playback.RadioBuilder.open]). */
@Composable
fun BuildRadioHost() {
    val c = LocalContainer.current
    val opened by c.radios.opened.collectAsState()
    opened?.let { BuildRadioSheet(it) { c.radios.close() } }
}

@Composable
private fun BuildRadioSheet(initial: RadioRecipe, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    var recipe by remember(initial) { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<RadioPick>?>(null) }
    var saved by remember { mutableStateOf<RadioRecipe?>(null) }
    LaunchedEffect(query) {
        found = null
        if (query.isBlank()) return@LaunchedEffect
        // One asking once the typing pauses, not one a letter.
        delay(600)
        found = searchPicks(c, query.trim())
    }
    val genres by produceState(emptyList<String>()) {
        val mine = runCatching { c.yourMusic.topGenres() }.getOrDefault(emptyList())
        value = (mine + STARTER_GENRES).distinct().take(6).map { Genres.shown(it) }
    }
    PrismSheet(onDismiss) { close ->
        BuildRadioContent(
            recipe = recipe, query = query, found = found, genres = genres, blocked = c.radios.blocked(), saved = saved == recipe,
            onQuery = { query = it },
            onRecipe = { recipe = it; if (it.picks.size != recipe.picks.size) query = "" },
            onAdd = { recipe = recipe.copy(picks = RadioRecipe.added(recipe.picks, it)); query = "" },
            onStart = { val r = recipe; close { c.radios.start(r) } },
            onSave = { c.radios.save(recipe); saved = recipe },
        )
    }
}

/**
 * What the search box finds: artists, songs and, last, the words as a genre. Two searches, one after the other, and none
 * while YouTube is refusing them.
 */
internal suspend fun searchPicks(c: AppContainer, query: String): List<RadioPick> {
    var artists = emptyList<RadioPick>()
    var songs = emptyList<RadioPick>()
    if (c.ytm.refusal("search") == null) withContext(Dispatchers.IO) {
        val a = runCatching { c.ytm.search(query, SearchFilter.ARTISTS) }
        artists = a.getOrNull()?.items.orEmpty().filterIsInstance<ArtistItem>().take(2)
            .map { RadioPick(PickKind.ARTIST, it.id, it.title, thumbnail = it.thumbnail) }
        if (c.ytm.refusal("search") == null) {
            songs = runCatching { c.ytm.search(query, SearchFilter.SONGS) }.getOrNull()?.items.orEmpty()
                .filterIsInstance<SongItem>().take(4).map { it.song.radioPick() }
        }
    }
    return artists + songs + RadioPick(PickKind.GENRE, query, query)
}

/** What the sheet shows under its handle (apart, so it's tested and drawn without a sheet's window). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BuildRadioContent(
    recipe: RadioRecipe,
    query: String,
    /** What [query] found; null while it's being looked for. */
    found: List<RadioPick>?,
    genres: List<String>,
    /** Why it can't start now, if it can't. */
    blocked: String?,
    saved: Boolean,
    onQuery: (String) -> Unit,
    onRecipe: (RadioRecipe) -> Unit,
    onAdd: (RadioPick) -> Unit,
    onStart: () -> Unit,
    onSave: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val picks = recipe.picks
    Column(Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.88f).testTag("buildRadio")) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).nestedScroll(KeepUpwardScroll).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(tr(R.string.build_radio), style = MaterialTheme.typography.headlineSmall)
            Text(tr(R.string.build_radio_hint), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            if (picks.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                picks.forEach { p ->
                    val remove = tr(R.string.build_radio_remove, p.title)
                    PrismChip(
                        true, { onRecipe(recipe.copy(picks = picks - p)) }, p.title,
                        Modifier.heightIn(min = 48.dp).semantics { contentDescription = remove }.testTag("pick"), trailing = PrismIcons.Close,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (picks.size < RadioRecipe.MAX) {
                SearchField(query, tr(R.string.build_radio_search), onQuery, Modifier.testTag("radioSearch"))
                when {
                    query.isBlank() -> {
                        val left = genres.filter { g -> picks.none { it.key == RadioPick(PickKind.GENRE, g, g).key } }
                        FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            left.forEach { g ->
                                PrismChip(false, { onAdd(RadioPick(PickKind.GENRE, g, g)) }, g, Modifier.heightIn(min = 48.dp), icon = PrismIcons.Add)
                            }
                        }
                    }
                    found == null -> Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    else -> found.forEach { p -> FoundRow(p) { onAdd(p) } }
                }
            } else {
                Text(tr(R.string.build_radio_full), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            Text(tr(R.string.build_radio_feel), style = MaterialTheme.typography.titleSmall)
            FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RadioChip.entries.forEach { chip ->
                    PrismChip(
                        chip in recipe.chips, { onRecipe(recipe.copy(chips = RadioRecipe.toggled(recipe.chips, chip))) },
                        chipName(chip), Modifier.heightIn(min = 48.dp).testTag("chip:${chip.name}"),
                    )
                }
            }
            Text(tr(R.string.build_radio_scanned), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (blocked != null) Text(
                blocked, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = scheme.error,
            )
            PrismButton(onStart, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("radioStart"), enabled = picks.isNotEmpty() && blocked == null) {
                Icon(PrismIcons.Radio, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.start_radio))
            }
            PrismTextButton(onSave, Modifier.heightIn(min = 48.dp).testTag("radioSave"), enabled = picks.isNotEmpty() && !saved) {
                Text(tr(if (saved) R.string.build_radio_saved else R.string.build_radio_save), textAlign = TextAlign.Center)
            }
        }
    }
}

internal fun chipName(chip: RadioChip): String = tr(
    when (chip) {
        RadioChip.FAMILIAR -> R.string.tune_familiar
        RadioChip.NEW -> R.string.build_radio_new
        RadioChip.DEEP -> R.string.tune_deep
        RadioChip.CALM -> R.string.tune_calm
        RadioChip.ENERGETIC -> R.string.tune_energetic
    },
)

internal fun pickKindName(pick: RadioPick): String = tr(
    when (pick.kind) {
        PickKind.SONG -> R.string.song
        PickKind.ARTIST -> R.string.artist
        PickKind.GENRE -> R.string.genre
    },
)

@Composable
private fun FoundRow(pick: RadioPick, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 6.dp).testTag("found"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            pick.thumbnail, Modifier.size(44.dp),
            if (pick.kind == PickKind.ARTIST) CircleShape else com.prism.music.ui.theme.LocalUi.current.art,
            size = 120, placeholderIcon = when (pick.kind) {
                PickKind.ARTIST -> PrismIcons.Person
                PickKind.GENRE -> PrismIcons.Category
                PickKind.SONG -> PrismIcons.Song
            },
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(pick.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(pickKindName(pick), pick.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(PrismIcons.Add, null, Modifier.size(22.dp), tint = scheme.onSurfaceVariant)
    }
}
