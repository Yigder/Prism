package com.prism.music.ui.player

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.ui.components.PrismSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

/** What one lyric card says, taken when Share is tapped: a song that changes underneath doesn't change the card. */
internal data class LyricCardContent(val lines: List<String>, val title: String, val artist: String, val coverUrl: String?)

/** The cover as the preview needs it: small for every style, bigger for the one that shows it large. */
internal class LyricCardCovers(val small: Bitmap?, val large: Bitmap?)

/** The large cover's size in the preview (the shared picture reads the card's full width). */
private const val PREVIEW_LARGE_PX = 544

private suspend fun loadCovers(context: Context, url: String?) = LyricCardCovers(
    url?.let { runCatching { decodeSmall(context, it, LyricShare.COVER_PX) }.getOrNull() },
    url?.let { runCatching { LyricShare.decodeLarge(context, it, PREVIEW_LARGE_PX) }.getOrNull() },
)

private fun styleName(style: LyricCardGround) = when (style) {
    LyricCardGround.COLORS -> R.string.lyric_share_colors
    LyricCardGround.BLUR -> R.string.lyric_share_blur
    LyricCardGround.INSET -> R.string.lyric_share_inset
    LyricCardGround.PAPER -> R.string.lyric_share_paper
    LyricCardGround.COVER -> R.string.lyric_share_cover
}

/** Sharing the card as a video: [progress] is the percent made, null while none is being made. */
internal class LyricCardVideo(val progress: Int?, val onShare: (LyricCardGround) -> Unit, val onCancel: () -> Unit)

/**
 * The card before it is shared: swipe through the styles, pick the shape, Share. Closing it keeps the picked lines. When
 * every line has word times ([LocalCardLines]) it can be shared as a video too; closing the sheet or leaving the app
 * cancels one that is being made.
 */
@Composable
internal fun LyricCardSheet(
    content: LyricCardContent, card: LyricCardChoice, onDismiss: () -> Unit, onShared: () -> Unit,
    encoder: () -> LyricVideoEncoder = ::CodecLyricVideoEncoder,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val named = com.prism.music.ui.theme.LocalAppSettings.current.behavior.nameOnCards
    var busy by remember { mutableStateOf(false) }
    val sung = LocalCardLines.current
    val plan = remember(content, sung) { LyricVideoPlan.of(content.lines, sung) }
    var making by remember { mutableStateOf<Job?>(null) }
    var percent by remember { mutableIntStateOf(0) }
    val cancel = { making?.cancel(); making = null }
    LifecycleStartEffect(Unit) { onStopOrDispose { cancel() } }
    PrismSheet(onDismiss) { close ->
        LyricCardPreview(content, card, busy, onShare = { style ->
            if (!busy) {
                busy = true
                scope.launch {
                    val ok = LyricShare.share(context, content.lines, content.title, content.artist, content.coverUrl, card.shape, style, tr(R.string.lyric_share_chooser), named)
                    // Swiped away while the picture was being made: nothing left to say.
                    if (!isActive) return@launch
                    busy = false
                    if (ok) close { onShared() } else android.widget.Toast.makeText(context, tr(R.string.lyric_share_failed), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }, video = plan?.let { times ->
            LyricCardVideo(if (making == null) null else percent, onCancel = cancel, onShare = { style ->
                if (!busy && making == null) {
                    percent = 0
                    making = scope.launch {
                        // The next one, if this is canceled and another is started before it has stopped, has a percent of its own.
                        val mine = coroutineContext[Job]
                        val ok = LyricShare.shareVideo(
                            context, content.lines, content.title, content.artist, content.coverUrl, card.shape, style, times, tr(R.string.lyric_share_chooser), encoder, named,
                        ) { made -> if (mine?.isActive == true) percent = made }
                        making = null
                        if (ok) close { onShared() } else android.widget.Toast.makeText(context, tr(R.string.lyric_share_video_failed), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            })
        })
    }
}

/**
 * The sheet's inside. Each page draws the card itself, smaller, off the main thread; only the page seen and its
 * neighbors exist, so no more than three pictures are held, and none once it closes.
 */
@Composable
internal fun LyricCardPreview(
    content: LyricCardContent,
    card: LyricCardChoice,
    busy: Boolean,
    onShare: (LyricCardGround) -> Unit,
    load: suspend (Context, String?) -> LyricCardCovers = ::loadCovers,
    video: LyricCardVideo? = null,
) {
    val context = LocalContext.current
    val covers by produceState<LyricCardCovers?>(null, content.coverUrl) { value = withContext(Dispatchers.IO) { load(context, content.coverUrl) } }
    val styles = LyricCardGround.entries
    val pager = rememberPagerState(initialPage = card.ground.ordinal) { styles.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { card.pick(styles[it]) } }

    val screen = LocalConfiguration.current
    // On its side (and on a tablet on its side) the controls go beside the card; the sheet is at most 640 dp wide.
    val wide = screen.screenWidthDp > screen.screenHeightDp && screen.screenWidthDp >= 520
    val previewHeight = (screen.screenHeightDp - if (wide) 96 else 290).coerceIn(160, 560).dp
    val scroll = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)
    if (wide) {
        Row(scroll, verticalAlignment = Alignment.CenterVertically) {
            CardPages(pager, content, card.shape, covers, Modifier.weight(1f).height(previewHeight))
            CardControls(pager, card, busy, onShare, video, Modifier.width(264.dp).padding(end = 12.dp))
        }
    } else if (screen.screenHeightDp >= 560 && screen.fontScale < 1.5f) {
        // The controls first, all of them; the card gets the height that is left.
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CardPages(pager, content, card.shape, covers, Modifier.weight(1f, fill = false).fillMaxWidth().height(previewHeight))
            CardControls(pager, card, busy, onShare, video, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
    } else {
        Column(scroll, horizontalAlignment = Alignment.CenterHorizontally) {
            CardPages(pager, content, card.shape, covers, Modifier.fillMaxWidth().height(previewHeight))
            CardControls(pager, card, busy, onShare, video, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun CardPages(pager: PagerState, content: LyricCardContent, shape: LyricCardShape, covers: LyricCardCovers?, modifier: Modifier) {
    val context = LocalContext.current
    val named = com.prism.music.ui.theme.LocalAppSettings.current.behavior.nameOnCards
    HorizontalPager(pager, modifier, beyondViewportPageCount = 1) { page ->
        val style = LyricCardGround.entries[page]
        val name = tr(styleName(style))
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            // The preview is the card drawn at the size it is seen at, never larger than three quarters of the real one.
            val scale = with(LocalDensity.current) { min(maxWidth.toPx() / shape.width, maxHeight.toPx() / shape.height) }.coerceIn(0.2f, 0.75f)
            // Held while the next one is drawn (another shape), so nothing flickers.
            var picture by remember { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(content, covers, shape, scale, named) {
                val c = covers ?: return@LaunchedEffect
                withContext(Dispatchers.Default) {
                    runCatching { LyricShare.render(context, content.lines, content.title, content.artist, c.small, shape, style, scale, c.large, named).asImageBitmap() }.getOrNull()
                }?.let { picture = it }
            }
            val seen = picture
            if (seen == null) {
                CircularProgressIndicator()
            } else {
                val corners = RoundedCornerShape(18.dp)
                val says = (listOf(name) + content.lines).joinToString("\n")
                Image(seen, says, Modifier.aspectRatio(seen.width / seen.height.toFloat()).shadow(14.dp, corners).clip(corners))
            }
        }
    }
}

@Composable
private fun CardControls(pager: PagerState, card: LyricCardChoice, busy: Boolean, onShare: (LyricCardGround) -> Unit, video: LyricCardVideo?, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val styles = LyricCardGround.entries
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(styleName(styles[pager.currentPage])), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Row {
            styles.forEachIndexed { i, style ->
                val name = tr(styleName(style))
                val on = pager.currentPage == i
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { scope.launch { pager.animateScrollToPage(i) } })
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(if (on) 10.dp else 8.dp).clip(CircleShape).background(if (on) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.4f)))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (shape in LyricCardShape.entries) {
                val on = card.shape == shape
                Box(
                    Modifier.heightIn(min = 48.dp).widthIn(min = 96.dp).clip(CircleShape)
                        .background(if (on) scheme.secondaryContainer else scheme.surfaceVariant.copy(alpha = 0.5f))
                        .selectable(selected = on, role = Role.RadioButton, onClick = { card.pick(shape) })
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tr(if (shape == LyricCardShape.STORY) R.string.lyric_share_story else R.string.lyric_share_square),
                        style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
        }
        // Both as tall as the taller of the two: a long name wraps.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val making = video?.progress
            if (making != null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr(R.string.lyric_share_video_making, making), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                    LinearProgressIndicator(progress = { making / 100f }, modifier = Modifier.fillMaxWidth())
                }
                CardButton(tr(R.string.lyric_share_cancel), scheme.secondaryContainer, scheme.onSecondaryContainer, true, Modifier.widthIn(min = 88.dp), video.onCancel)
            } else {
                CardButton(tr(if (busy) R.string.preparing else R.string.lyric_share_button), scheme.primary, scheme.onPrimary, !busy, Modifier.weight(1f)) {
                    onShare(styles[pager.currentPage])
                }
                if (video != null) CardButton(tr(R.string.lyric_share_video), scheme.secondaryContainer, scheme.onSecondaryContainer, !busy, Modifier.weight(1f)) {
                    video.onShare(styles[pager.currentPage])
                }
            }
        }
    }
}

@Composable
private fun CardButton(text: String, ground: Color, ink: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).fillMaxHeight().clip(CircleShape).background(ground)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = ink, textAlign = TextAlign.Center)
    }
}
