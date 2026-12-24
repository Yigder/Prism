package com.prism.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.playback.LoopBounds
import com.prism.music.tr
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons

/** Whether the "Loop a part" sheet is open (⋯ → Loop a part, or a tap on the player's loop tag). */
object LoopEditor {
    var open by mutableStateOf(false)
}

/**
 * Under the progress bar while a part loops: what repeats, and one tap to end it. A tap on the words changes the two ends.
 * Draws nothing otherwise.
 */
@Composable
fun LoopChip() {
    val pc = LocalContainer.current.player
    val song by pc.currentSong.collectAsState()
    val part by pc.loop.part.collectAsState()
    val loop = part?.takeIf { it.songId == song?.id } ?: return
    val words = tr(R.string.loop_chip, formatTime(loop.startMs), formatTime(loop.endMs))
    val change = tr(R.string.loop_change)
    Row(Modifier.fillMaxWidth().testTag("loopChip"), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clickable(onClickLabel = change, role = Role.Button) { LoopEditor.open = true },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, com.prism.music.ui.theme.PrismTokens.spectrumRing(), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PrismIcons.Repeat, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(words, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = Color.White)
            }
        }
        val endIt = tr(R.string.loop_end)
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { pc.loop.end() }.semantics { contentDescription = endIt },
            contentAlignment = Alignment.Center,
        ) { Icon(PrismIcons.Close, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
    }
}

/**
 * "Loop a part": where it starts and where it ends, each set to where the song is now or nudged by a second. The two stay
 * at least 3 seconds apart and inside the song by themselves. While the loop is on, a change applies at once.
 */
@Composable
fun LoopSheet(onDismiss: () -> Unit) {
    val pc = LocalContainer.current.player
    val song by pc.currentSong.collectAsState()
    val s = song ?: run { onDismiss(); return }
    val part by pc.loop.part.collectAsState()
    val duration = songLength(pc.duration, s)
    val opened = remember { s.id }
    // Another song, or one that can't be looped now: the sheet goes.
    if (s.id != opened || !pc.loop.offered(s.isLive, duration)) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val on = part?.takeIf { it.songId == s.id }
    var draft by remember { mutableStateOf(LoopBounds.first(pc.position, duration)) }
    val (start, end) = on?.let { it.startMs to it.endMs } ?: draft
    fun apply(to: Pair<Long, Long>) {
        draft = to
        if (on != null) pc.loop.set(to.first, to.second)
    }
    com.prism.music.ui.components.ActionSheet(com.prism.music.data.PlaylistCovers.artOf(s), onDismiss) {
        LoopSheetContent(
            start = start, end = end, on = on != null,
            onStart = { apply(LoopBounds.withStart(it, end, duration)) },
            onEnd = { apply(LoopBounds.withEnd(start, it, duration)) },
            position = { pc.position },
            onTurnOn = { if (pc.loop.set(start, end)) onDismiss() },
            onTurnOff = { pc.loop.end(); onDismiss() },
        )
    }
}

/** [LoopSheet] as it draws (the renders draw it without the app). */
@Composable
internal fun LoopSheetContent(
    start: Long, end: Long, on: Boolean,
    onStart: (Long) -> Unit, onEnd: (Long) -> Unit, position: () -> Long, onTurnOn: () -> Unit, onTurnOff: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 14.dp).testTag("loopSheet")) {
        Text(tr(R.string.loop_a_part), style = MaterialTheme.typography.titleLarge)
        Text(tr(R.string.loop_about), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        LoopEnd(
            tr(R.string.loop_from), start, tr(R.string.loop_start_here), tr(R.string.loop_start_earlier, formatTime(start)),
            tr(R.string.loop_start_later, formatTime(start)), onStart, position,
        )
        Spacer(Modifier.height(14.dp))
        LoopEnd(
            tr(R.string.loop_to), end, tr(R.string.loop_end_here), tr(R.string.loop_end_earlier, formatTime(end)),
            tr(R.string.loop_end_later, formatTime(end)), onEnd, position,
        )
        Spacer(Modifier.height(18.dp))
        com.prism.music.ui.components.PrismButton(onClick = if (on) onTurnOff else onTurnOn, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
            Text(if (on) tr(R.string.loop_end) else tr(R.string.loop_turn_on))
        }
    }
}

/** One end of the loop: its time, a second either way, and "here". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoopEnd(
    name: String, at: Long, here: String, earlier: String, later: String, onSet: (Long) -> Unit, position: () -> Long,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(formatTime(at), style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"))
    }
    Spacer(Modifier.height(6.dp))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LoopKey("−1 s", earlier) { onSet(at - 1_000) }
        LoopKey("+1 s", later) { onSet(at + 1_000) }
        LoopKey(here, null) { onSet(position()) }
    }
}

@Composable
private fun LoopKey(label: String, said: String?, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(50)).background(com.prism.music.ui.components.quietFill())
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (said != null) Modifier.semantics { contentDescription = said } else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.titleSmall) }
}
