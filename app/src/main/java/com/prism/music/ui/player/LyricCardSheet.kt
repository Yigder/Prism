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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.ui.components.PrismSheet
import kotlinx.coroutines.Dispatchers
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

/** The card before it is shared: swipe through the styles, pick the shape, Share. Closing it keeps the picked lines. */
@Composable
internal fun LyricCardSheet(content: LyricCardContent, card: LyricCardChoice, onDismiss: () -> Unit, onShared: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    PrismSheet(onDismiss) { close ->
        LyricCardPreview(content, card, busy, onShare = { style ->
            if (!busy) {
                busy = true
                scope.launch {
                    val ok = LyricShare.share(context, content.lines, content.title, content.artist, content.coverUrl, card.shape, style, tr(R.string.lyric_share_chooser))
                    // Swiped away while the picture was being made: nothing left to say.
                    if (!isActive) return@launch
                    busy = false
                    if (ok) close { onShared() } else android.widget.Toast.makeText(context, tr(R.string.lyric_share_failed), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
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
            CardControls(pager, card, busy, onShare, Modifier.width(264.dp).padding(end = 12.dp))
        }
    } else {
        Column(scroll, horizontalAlignment = Alignment.CenterHorizontally) {
            CardPages(pager, content, card.shape, covers, Modifier.fillMaxWidth().height(previewHeight))
            CardControls(pager, card, busy, onShare, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun CardPages(pager: PagerState, content: LyricCardContent, shape: LyricCardShape, covers: LyricCardCovers?, modifier: Modifier) {
    val context = LocalContext.current
    HorizontalPager(pager, modifier, beyondViewportPageCount = 1) { page ->
        val style = LyricCardGround.entries[page]
        val name = tr(styleName(style))
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            // The preview is the card drawn at the size it is seen at, never larger than three quarters of the real one.
            val scale = with(LocalDensity.current) { min(maxWidth.toPx() / shape.width, maxHeight.toPx() / shape.height) }.coerceIn(0.2f, 0.75f)
            // Held while the next one is drawn (another shape), so nothing flickers.
            var picture by remember { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(content, covers, shape, scale) {
                val c = covers ?: return@LaunchedEffect
                withContext(Dispatchers.Default) {
                    runCatching { LyricShare.render(context, content.lines, content.title, content.artist, c.small, shape, style, scale, c.large).asImageBitmap() }.getOrNull()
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
private fun CardControls(pager: PagerState, card: LyricCardChoice, busy: Boolean, onShare: (LyricCardGround) -> Unit, modifier: Modifier) {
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
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape).background(scheme.primary)
                .clickable(enabled = !busy, role = Role.Button) { onShare(styles[pager.currentPage]) },
            contentAlignment = Alignment.Center,
        ) {
            Text(tr(if (busy) R.string.preparing else R.string.lyric_share_button), style = MaterialTheme.typography.titleSmall, color = scheme.onPrimary)
        }
    }
}
