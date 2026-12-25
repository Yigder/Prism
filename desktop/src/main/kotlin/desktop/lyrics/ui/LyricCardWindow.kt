package desktop.lyrics.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.ui.player.LyricCardChoice
import com.prism.music.ui.player.LyricCardContent
import com.prism.music.ui.player.LyricCardGround
import com.prism.music.ui.player.LyricCardShape
import com.prism.music.ui.player.LyricShare
import desktop.replay.ui.SharePicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tags of the lyric card's window. */
object LyricCardTags {
    const val DIALOG = "lyric_card_window"
    const val CARD = "lyric_card_picture"
    const val NAME = "lyric_card_name"
    const val PREVIOUS = "lyric_card_previous"
    const val NEXT = "lyric_card_next"
    const val SAVE = "lyric_card_save"
    const val COPY = "lyric_card_copy"
    const val FAILED = "lyric_card_failed"
    fun style(ground: LyricCardGround) = "lyric_card_style_${ground.name.lowercase()}"
    fun shape(shape: LyricCardShape) = "lyric_card_shape_${shape.name.lowercase()}"
}

internal fun styleName(style: LyricCardGround) = when (style) {
    LyricCardGround.COLORS -> R.string.lyric_share_colors
    LyricCardGround.BLUR -> R.string.lyric_share_blur
    LyricCardGround.INSET -> R.string.lyric_share_inset
    LyricCardGround.PAPER -> R.string.lyric_share_paper
    LyricCardGround.COVER -> R.string.lyric_share_cover
}

/** The one card held: the picture as it will be saved, and the same as a bitmap to show. */
private class Seen(val ground: LyricCardGround, val shape: LyricCardShape, val png: ByteArray, val picture: ImageBitmap)

/**
 * The card before it is shared (the phone's sheet, in the dialog Windows uses for a song's card): the real picture, its
 * five styles by name (‹ ›, Left and Right, or a click on a name), Story or Square, then Save as a picture… or Copy the
 * picture. Esc or Close goes back to the picked lines.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricCardDialog(
    content: LyricCardContent,
    card: LyricCardChoice,
    onDismiss: () -> Unit,
    onShared: () -> Unit,
    cover: suspend (String) -> ByteArray? = LyricShare.cover,
    /** Where pictures go (Replay's: Windows' save dialog, the clipboard); tests give their own. */
    save: (ByteArray, String) -> String? = { png, title -> SharePicture.saveAs(png, title)?.name },
    copy: (ByteArray) -> Unit = SharePicture::copy,
) {
    // Loaded once; the holder is null until then, its picture null for a song with no cover.
    val art by produceState<Pair<String?, ImageBitmap?>?>(null, content.coverUrl) {
        value = content.coverUrl to LyricShare.loadCover(content.coverUrl, cover)
    }
    var seen by remember { mutableStateOf<Seen?>(null) }
    var failed by remember { mutableStateOf(false) }
    val ground = card.ground
    val shape = card.shape
    val named = desktop.ui.theme.PrismDesktopTheme.settings.behavior.nameOnCards
    LaunchedEffect(content, art, ground, shape, named) {
        val loaded = art ?: return@LaunchedEffect
        val next = withContext(Dispatchers.Default) {
            runCatching {
                val png = ShareCards.lyricPng(content.lines, content.title, content.artist, loaded.second, shape, ground, named)
                Seen(ground, shape, png, requireNotNull(ShareCards.decode(png)))
            }.getOrNull()
        }
        failed = next == null
        if (next != null) seen = next
    }

    val styles = LyricCardGround.entries
    fun step(by: Int) = card.pick(styles[(card.ground.ordinal + by + styles.size) % styles.size])
    // Save and Copy give the card that is seen, never one still being drawn.
    val ready = seen?.takeIf { it.ground == ground && it.shape == shape }
    // Done as before: the lyrics page says it, the picks are let go and the card closes. A save dialog closed without
    // saving leaves the card up.
    fun finish(act: () -> String?) {
        failed = false
        val said = runCatching(act).onFailure { failed = true }.getOrNull() ?: return
        LyricShare.done.value = said
        onShared()
        onDismiss()
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val height = (window - 340.dp).coerceIn(200.dp, 500.dp)
    val width = height * (shape.width.toFloat() / shape.height)
    val name = tr(styleName(ground))

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(LyricCardTags.DIALOG).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> { step(-1); true }
                Key.DirectionRight -> { step(1); true }
                Key.Escape -> { onDismiss(); true }
                else -> false
            }
        },
        title = { Text(tr(R.string.lyric_card)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).focusRequester(focus).focusable(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Arrow("‹", tr(R.string.widget_previous), LyricCardTags.PREVIOUS) { step(-1) }
                    // The card gives way to the dialog's width, so both arrows are always in view.
                    Box(Modifier.weight(1f, fill = false).widthIn(max = width).aspectRatio(shape.width.toFloat() / shape.height), contentAlignment = Alignment.Center) {
                        val shown = seen
                        if (shown != null) {
                            val corners = RoundedCornerShape(16.dp)
                            val ratio = shown.shape.width.toFloat() / shown.shape.height
                            Image(
                                shown.picture, (listOf(tr(styleName(shown.ground))) + content.lines).joinToString("\n"),
                                Modifier.aspectRatio(ratio).shadow(14.dp, corners).clip(corners).testTag(LyricCardTags.CARD),
                                contentScale = ContentScale.Fit, filterQuality = FilterQuality.High,
                            )
                        } else if (!failed) CircularProgressIndicator()
                    }
                    Arrow("›", tr(R.string.widget_next), LyricCardTags.NEXT) { step(1) }
                }
                Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag(LyricCardTags.NAME))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (style in styles) Choice(tr(styleName(style)), ground == style, LyricCardTags.style(style)) { card.pick(style) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in LyricCardShape.entries) {
                        Choice(tr(if (s == LyricCardShape.STORY) R.string.lyric_share_story else R.string.lyric_share_square), shape == s, LyricCardTags.shape(s)) { card.pick(s) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    OutlinedButton(
                        enabled = ready != null, modifier = Modifier.testTag(LyricCardTags.SAVE),
                        onClick = {
                            val png = ready?.png ?: return@OutlinedButton
                            finish {
                                save(png, listOf(content.title, content.artist).filter { it.isNotBlank() }.joinToString(" - "))
                                    ?.let { tr(R.string.d_share_saved, it) }
                            }
                        },
                    ) { Text(tr(R.string.d_share_save)) }
                    OutlinedButton(
                        enabled = ready != null, modifier = Modifier.testTag(LyricCardTags.COPY),
                        onClick = {
                            val png = ready?.png ?: return@OutlinedButton
                            finish { copy(png); tr(R.string.d_share_copied) }
                        },
                    ) { Text(tr(R.string.d_share_copy)) }
                }
                if (failed) Text(tr(R.string.d_share_failed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(LyricCardTags.FAILED))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.close)) } },
    )
}

@Composable
private fun Arrow(glyph: String, says: String, tag: String, onClick: () -> Unit) =
    IconButton(onClick = onClick, modifier = Modifier.testTag(tag).semantics { contentDescription = says }) {
        Text(glyph, style = MaterialTheme.typography.headlineLarge)
    }

/** One of a set of choices, as a pill with its name; a screen reader hears the name and whether it is the one picked. */
@Composable
private fun Choice(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        label, style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (on) scheme.secondaryContainer else scheme.surfaceVariant.copy(alpha = 0.5f))
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick).testTag(tag)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
