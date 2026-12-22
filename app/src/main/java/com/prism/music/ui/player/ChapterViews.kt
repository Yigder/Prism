package com.prism.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.Chapter
import com.prism.music.data.Chapters
import com.prism.music.data.Descriptions
import com.prism.music.data.OfflineMode
import com.prism.music.data.model.Song
import com.prism.music.tr
import com.prism.music.ui.components.PrismSheet
import com.prism.music.ui.theme.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** A video this long (10 minutes) may be an album or a set with chapters; a shorter one that isn't an episode never is. */
private const val LONG_SEC = 600L

/** How long the answer that brings the stream has to bring the description too, before it's asked for by itself. */
internal const val DESCRIPTION_WAIT_MS = 4_000L

/** Videos whose description was asked for by itself this run. */
private val askedFor = ConcurrentHashMap.newKeySet<String>()

/** That one request (a test sets its own). */
internal var askDescription: suspend (AppContainer, String) -> String? = { c, id -> c.ytm.description(id) }

/**
 * The chapters of [song] (#168), the item the player shows, [durationMs] long; empty for everything without any, which is
 * every ordinary song. An RSS episode's come from its feed. A YouTube episode's or a long video's come from its
 * description, which the player answer usually brought already; only when it didn't (a download) is it asked for, once,
 * while the player is open and not in Offline or Performance mode. None while its sound is another video's (a picked
 * version, a stand-in for a blocked one): the times would be for a different cut.
 */
@Composable
fun rememberChapters(song: Song?, durationMs: Long): List<Chapter> {
    if (song == null || song.isLive || song.isLocal) return emptyList()
    val c = LocalContainer.current
    if (song.isRss) {
        val shows by c.rssPodcasts.shows.collectAsState()
        // (Kept with its id: the one before's must not show for the next episode while its own are read.)
        val read by produceState("" to emptyList<Chapter>(), song.id, shows) { value = song.id to c.rssPodcasts.chapters(song.id) }
        return if (read.first == song.id) read.second else emptyList()
    }
    val lengthSec = song.durationSec.takeIf { it > 0 }?.toLong() ?: (durationMs / 1000)
    if (!song.isEpisode && lengthSec < LONG_SEC) return emptyList()
    val picks by c.versions.picks.collectAsState()
    if (picks[song.id] != null || c.soundFrom[song.id] != null) return emptyList()
    val changes by Descriptions.changes.collectAsState()
    val description = remember(song.id, changes) { Descriptions.of(song.id) }
    val settings by c.settings.flow.collectAsState()
    val mayAsk = description == null && lengthSec >= LONG_SEC && !OfflineMode.active && !settings.performanceMode
    LaunchedEffect(song.id, mayAsk) {
        if (!mayAsk) return@LaunchedEffect
        delay(DESCRIPTION_WAIT_MS)
        if (Descriptions.of(song.id) != null || OfflineMode.active || !askedFor.add(song.id)) return@LaunchedEffect
        var answered = false
        try {
            val text = withContext(Dispatchers.IO) { runCatching { askDescription(c, song.id) } }
            text.onSuccess { Descriptions.put(song.id, it.orEmpty()); answered = true }
        } finally {
            // Not reached, or the player closed first: it can be asked the next time.
            if (!answered) askedFor.remove(song.id)
        }
    }
    return remember(description, lengthSec) { Chapters.parse(description, lengthSec) }
}

/** How often the line was drawn: it must be once a chapter, not once a tick (read by its test). */
internal var chapterLineDraws = 0

/** The chapter playing, small, between the times under the seek bar; a tap lists them all. Left out where there's no room. */
@Composable
internal fun ChapterLine(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SideEffect { chapterLineDraws++ }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (maxWidth < 64.dp) return@BoxWithConstraints
        val spoken = tr(R.string.chapter_named, title)
        Box(
            Modifier.clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClickLabel = tr(R.string.chapters), onClick = onClick)
                .testTag("chapterLine")
                .semantics { contentDescription = spoken }
                .padding(horizontal = 6.dp),
        ) {
            Text(
                title, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

/** All the chapters: start and name, the one playing marked; a tap goes there. */
@Composable
internal fun ChaptersSheet(chapters: List<Chapter>, playing: Int, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    PrismSheet(onDismiss) { close ->
        Text(tr(R.string.chapters), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val list = rememberLazyListState((playing - 2).coerceAtLeast(0))
        LazyColumn(Modifier.weight(1f, fill = false).testTag("chapterList"), state = list) {
            itemsIndexed(chapters) { i, chapter ->
                val now = i == playing
                val color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (now) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(role = Role.Button) { close { onSeek(chapter.startMs) } }
                        .semantics { selected = now }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        formatTime(chapter.startMs), Modifier.widthIn(min = 64.dp).padding(end = 12.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = if (now) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(chapter.title, style = MaterialTheme.typography.bodyLarge, color = color, fontWeight = if (now) FontWeight.SemiBold else null, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
