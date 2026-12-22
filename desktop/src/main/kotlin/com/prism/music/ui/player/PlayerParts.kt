package com.prism.music.ui.player

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.canvas.CanvasArtwork
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.tr

// Desktop stand-ins for the few pieces of the phone's player files that the shared lyrics and player backgrounds reach
// (PlayerLyrics.kt, LyricStyles.kt) but that live in files the desktop doesn't share (PlayerControls.kt, CanvasPlayer.kt,
// LyricShareCard.kt). [scrubberFill] is the phone's own; the rest are the desktop's versions. For `:core-ui`: move
// scrubberFill out of PlayerControls.kt (it's plain Compose) and LyricShare's pick rules out of LyricShareCard.kt.

/**
 * The progress bar's played part in [color] (Settings → Player, 1.7.4); null keeps the split light. The phone's
 * PlayerControls.kt `scrubberFill`, unchanged.
 */
@Composable
fun scrubberFill(color: com.prism.music.data.prefs.ScrubberColor, cover: String?): Brush? = when (color) {
    com.prism.music.data.prefs.ScrubberColor.SPECTRUM -> null
    com.prism.music.data.prefs.ScrubberColor.WHITE -> androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.92f))
    com.prism.music.data.prefs.ScrubberColor.ACCENT -> androidx.compose.ui.graphics.SolidColor(onDark(MaterialTheme.colorScheme.primary))
    com.prism.music.data.prefs.ScrubberColor.COVER -> {
        val palette = com.prism.music.ui.components.rememberArtPalette(cover)
        androidx.compose.ui.graphics.SolidColor(onDark(palette?.vibrant ?: MaterialTheme.colorScheme.primary))
    }
}

/** [c] lightened until it reads on the player's dark background (the phone's own). */
private fun onDark(c: Color): Color {
    var out = c.copy(alpha = 1f)
    var n = 0
    while (out.luminance() < 0.28f && n++ < 6) out = androidx.compose.ui.graphics.lerp(out, Color.White, 0.18f)
    return out
}

/** A picture that couldn't be had: not the last song's for the whole of this one (the phone's NowPlaying.kt rule). */
internal fun <T> lastPictureWhile(last: T?, newFailed: Boolean): T? = if (newFailed) null else last

/** The in-app tests' window on the line a canvas shows (CanvasPlayer.kt); read by nothing on the desktop. */
internal object CanvasStats {
    @Volatile var lyricLine: String? = null
}

/**
 * The phone's canvas player, for the shared drawing that shows one (the lyrics' "Canvas" background): the desktop's
 * loop (desktop.canvas.CanvasLoop, FFmpeg through desktop.video) in the box it is given.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun CanvasPlayer(
    canvas: CanvasArtwork,
    saved: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    bottomFade: Float = 0f,
    presentationAlpha: () -> Float = { 1f },
    onCoverChanged: (Float) -> Unit = {},
    hold: Boolean = false,
) = desktop.canvas.CanvasLoop(canvas, isPlaying, modifier, hold = hold)

/** The two shapes of a shared lyric card (L4): a Story, or a square. */
enum class LyricCardShape(val width: Int, val height: Int) { STORY(1080, 1920), SQUARE(1080, 1080) }

/**
 * The card's five styles (#889), as the phone draws them: the cover's colors, the cover blurred, a smaller card on the
 * cover's color, dark words on light paper, and the cover large over the words.
 */
enum class LyricCardGround { COLORS, BLUR, INSET, PAPER, COVER }

/** The card's shape and style as last picked, kept for the next song and the next start (the phone's keys). */
internal class LyricCardChoice(context: android.content.Context) {
    private val prefs = (LyricShare.store ?: context).getSharedPreferences("lyric_card", android.content.Context.MODE_PRIVATE)

    var shape by androidx.compose.runtime.mutableStateOf(LyricCardShape.entries.firstOrNull { it.name == prefs.getString("shape", null) } ?: LyricCardShape.STORY)
        private set
    var ground by androidx.compose.runtime.mutableStateOf(LyricCardGround.entries.firstOrNull { it.name == prefs.getString("ground", null) } ?: LyricCardGround.COLORS)
        private set

    fun pick(shape: LyricCardShape) {
        this.shape = shape
        prefs.edit().putString("shape", shape.name).apply()
    }

    fun pick(ground: LyricCardGround) {
        this.ground = ground
        prefs.edit().putString("ground", ground.name).apply()
    }
}

/**
 * Picking lyric lines (hold a line, as on the phone: a long press with the mouse) and sharing them (B33). The phone's
 * pick rules, unchanged. The bar's Share shows the card first ([desktop.lyrics.ui.LyricCardDialog]), where it is saved
 * or copied; its Copy takes the words as text. Which of the two is [Action], set just before the shared lyrics page asks
 * for the card.
 */
object LyricShare {
    const val MAX_LINES = 5

    enum class Action { SHOW, COPY_TEXT }

    /** What the bar's last button asked for (read by [LyricCardSheet] as it opens). */
    @Volatile var action: Action = Action.SHOW

    /** A cover's bytes for the card (desktop.app.Main sets it to Prism's connection; null: the card goes without). */
    @Volatile var cover: suspend (String) -> ByteArray? = { null }

    /** Where the card's style and shape are kept (desktop.app.Main: Prism's own settings folder). */
    @Volatile var store: android.content.Context? = null

    /** The last thing done ("Saved: …", "Picture copied"), shown under the lyrics for a moment (desktop.ui.lyrics). */
    val done = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun toggle(picked: List<Int>, index: Int): List<Int>? = when {
        index in picked -> picked - index
        picked.size >= MAX_LINES -> null
        else -> (picked + index).sorted()
    }

    fun canPick(line: LyricLine, synced: Boolean): Boolean {
        if (line.isGap || line.text.isBlank()) return false
        if (!synced && line.text.trim().let { it.startsWith("[") && it.endsWith("]") }) return false
        return true
    }

    /** The words of the picked lines, in song order (the phone's). */
    fun texts(lines: List<LyricLine>, picked: List<Int>): List<String> =
        picked.sorted().mapNotNull { lines.getOrNull(it)?.text?.trim()?.takeIf { t -> t.isNotEmpty() } }

    /** The cover at [url] as a picture, or null when there is none to be had. */
    suspend fun loadCover(url: String?, fetch: suspend (String) -> ByteArray? = cover): androidx.compose.ui.graphics.ImageBitmap? {
        val bytes = url?.let {
            runCatching { fetch(it) }.onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e }.getOrNull()
        }
        return desktop.lyrics.ui.ShareCards.decode(bytes)
    }

    /** The lines copied as text; true when done. */
    fun copyWords(texts: List<String>): Boolean = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(texts.joinToString("\n")), null)
        done.value = tr(R.string.d_lyric_lines_copied)
    }.isSuccess
}

/** What one lyric card says (the phone's LyricCardSheet.kt). */
internal data class LyricCardContent(val lines: List<String>, val title: String, val artist: String, val coverUrl: String?)

/**
 * The bar's Share: the card, shown before it is saved or copied (the phone's sheet, as a window). The bar's Copy takes
 * the words at once.
 */
@Composable
internal fun LyricCardSheet(content: LyricCardContent, card: LyricCardChoice, onDismiss: () -> Unit, onShared: () -> Unit) {
    val asked = androidx.compose.runtime.remember(content) { LyricShare.action }
    if (asked == LyricShare.Action.SHOW) {
        desktop.lyrics.ui.LyricCardDialog(content, card, onDismiss, onShared)
        return
    }
    androidx.compose.runtime.LaunchedEffect(content) {
        if (LyricShare.copyWords(content.lines)) onShared()
        onDismiss()
    }
}

/** The bar as the shared lyrics page asks for it; the style and shape are picked on the card itself. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LyricShareBar(count: Int, card: LyricCardChoice, onShare: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) =
    LyricShareBar(count, onShare, onCancel, modifier)

/** The bar at the bottom of the lyrics while lines are picked: how many, then Share (the card), Copy (the words) and Cancel. */
@Composable
internal fun LyricShareBar(count: Int, onShare: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val white = Color.White
    @Composable
    fun Pill(label: String, tag: String, strong: Boolean = false, onClick: () -> Unit) = Text(
        label, color = if (strong) Color.Black else white, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (strong) white else white.copy(alpha = 0.12f))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag),
    )
    fun go(a: LyricShare.Action) { LyricShare.action = a; onShare() }
    Row(
        modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.82f)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr(R.string.lyric_share_count, count, LyricShare.MAX_LINES), color = white, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Pill(tr(R.string.lyric_share_button), "lyric_pick_share", strong = true) { go(LyricShare.Action.SHOW) }
        Pill(tr(R.string.copy), "lyric_pick_copy") { go(LyricShare.Action.COPY_TEXT) }
        Pill(tr(R.string.cancel), "lyric_pick_cancel", onClick = onCancel)
    }
}
