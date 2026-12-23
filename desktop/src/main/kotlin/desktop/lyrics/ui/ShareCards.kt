package desktop.lyrics.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.prism.music.ui.player.LyricCardGround
import com.prism.music.ui.player.LyricCardShape
import desktop.replay.ui.SharePicture
import desktop.ui.theme.PrismDesktopFonts

/**
 * The phone's share cards on a computer (B33): a few lyric lines as a picture (the phone's LyricShareCard.kt, L4) and
 * a song's story card (its ShareSheet.kt card). The drawing is the phone's, in the same proportions; the picture is
 * then saved where the listener picks or copied (Replay's [SharePicture]), since a computer has no share sheet.
 * Nothing is uploaded.
 */
object ShareCards {
    /** The lyric card is drawn at half its pixels in dp, at twice the density: 1080 × 1920 (Story) or 1080 × 1080. */
    const val LYRIC_SCALE = 2f

    /** The song card: the phone's 212 dp wide preview, recorded 1080 px wide (9:16), so every size matches. */
    const val SONG_WIDTH_DP = 212
    const val SONG_HEIGHT_DP = 377
    const val SONG_SCALE = 1080f / SONG_WIDTH_DP

    /** A cover's bytes as a picture, or null when they aren't one. */
    fun decode(bytes: ByteArray?): ImageBitmap? = bytes?.let {
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(it).use { img -> img.toComposeImageBitmap() } }.getOrNull()
    }

    /** [lines] of [title] by [artist] on a card of [shape] and [ground], as PNG bytes (1080 px wide). */
    fun lyricPng(
        lines: List<String>, title: String, artist: String, cover: ImageBitmap?, shape: LyricCardShape, ground: LyricCardGround,
        named: Boolean = true, onText: (CardText) -> Unit = {},
    ): ByteArray = SharePicture.render((shape.width / LYRIC_SCALE).toInt(), (shape.height / LYRIC_SCALE).toInt(), LYRIC_SCALE) {
        LyricCard(lines, title, artist, cover, shape, ground, named = named, onText = onText)
    }

    /** A song's story card as PNG bytes, 1080 × 1920. */
    fun songPng(card: SongCard, cover: ImageBitmap?): ByteArray =
        SharePicture.render(SONG_WIDTH_DP, SONG_HEIGHT_DP, SONG_SCALE) { SongStoryCard(card, cover) }

    /** A strong color of the cover (the most saturated of a 12 × 12 sample), or Prism's violet with no cover (the phone's). */
    fun coverColor(cover: ImageBitmap?): Int {
        if (cover == null || cover.width <= 0 || cover.height <= 0) return VIOLET
        val map = cover.toPixelMap()
        var best = 0
        var bestScore = -1f
        val hsv = FloatArray(3)
        for (x in 0 until 12) for (y in 0 until 12) {
            val c = map[(x * cover.width / 12).coerceAtMost(cover.width - 1), (y * cover.height / 12).coerceAtMost(cover.height - 1)].toArgb()
            java.awt.Color.RGBtoHSB((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, hsv)
            val score = hsv[1] * minOf(hsv[2], 0.9f) + 0.02f * hsv[2]
            if (score > bestScore) { bestScore = score; best = c }
        }
        return best or 0xFF000000.toInt()
    }

    /** [color] darkened until white words on it read (relative luminance at most 0.18, about 4.5:1), the phone's rule. */
    fun readable(color: Int): Int {
        val hsv = FloatArray(3)
        java.awt.Color.RGBtoHSB((color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF, hsv)
        var c = color
        while (Color(c).luminance() > 0.18f && hsv[2] > 0.05f) {
            hsv[2] *= 0.9f
            c = java.awt.Color.HSBtoRGB(hsv[0], hsv[1], hsv[2])
        }
        return c or 0xFF000000.toInt()
    }

    internal fun shade(color: Int, v: Float): Int {
        val hsv = FloatArray(3)
        java.awt.Color.RGBtoHSB((color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF, hsv)
        return java.awt.Color.HSBtoRGB(hsv[0], minOf(1f, hsv[1] * 1.05f), (hsv[2] * v).coerceIn(0.12f, 0.8f))
    }

    /** The card's two colors, top and bottom, from the cover: dark enough for white words whatever the cover. */
    fun groundColors(cover: ImageBitmap?): Pair<Color, Color> {
        val base = coverColor(cover)
        return Color(readable(shade(base, 0.62f))) to Color(readable(shade(base, 0.22f)))
    }

    private const val VIOLET = 0xFF6C4BD8.toInt()
}

/** Whether [text] starts in a right-to-left script (its first strong letter), as the phone's text direction picks. */
internal fun isRtl(text: String): Boolean {
    for (ch in text) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return false
}

/** What a song's story card shows: its kind ("Song"), title and artist, its cover, and where to listen. */
data class SongCard(val kind: String, val title: String, val subtitle: String, val footer: String, val round: Boolean = false, val named: Boolean = true)

/**
 * The phone's story card (ShareSheet.kt): the cover on its own frost, what it is, its title and artist, and where to
 * listen, light on dark. [cover] is drawn as given (the caller fetches it first: an off-screen picture can't wait).
 */
@Composable
fun SongStoryCard(card: SongCard, cover: ImageBitmap?) {
    val font = PrismDesktopFonts.outfit
    MaterialTheme(colorScheme = darkColorScheme()) {
        val settle = Color(ShareCards.readable(ShareCards.coverColor(cover)))
        Box(Modifier.fillMaxSize().background(if (cover != null) settle else Color(0xFF16161C))) {
            if (cover != null) Image(
                cover, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.4f) }),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.18f), 0.55f to Color.Black.copy(alpha = 0.32f), 1f to Color.Black.copy(alpha = 0.66f))))
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                val shape = if (card.round) CircleShape else RoundedCornerShape(10.dp)
                Box(Modifier.fillMaxWidth(0.72f).aspectRatio(1f).shadow(16.dp, shape).clip(shape).background(Color.White.copy(alpha = 0.08f))) {
                    if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Spacer(Modifier.height(16.dp))
                Text(card.kind.uppercase(), color = Color.White.copy(alpha = 0.7f),
                    style = TextStyle(fontFamily = font, letterSpacing = 0.18.em, fontWeight = FontWeight.Bold, fontSize = 8.sp))
                Spacer(Modifier.height(3.dp))
                Text(card.title, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, lineHeight = 20.sp))
                if (card.subtitle.isNotBlank()) Text(card.subtitle, color = Color.White.copy(alpha = 0.78f), textAlign = TextAlign.Center, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = font, fontSize = 11.sp))
                Spacer(Modifier.weight(1f))
                Text(card.footer, color = Color.White.copy(alpha = 0.7f), style = TextStyle(fontFamily = font, fontSize = 8.sp))
                if (card.named) {
                    Spacer(Modifier.height(2.dp))
                    Text("PRISM MUSIC", color = Color.White, style = TextStyle(fontFamily = font, letterSpacing = 0.4.em, fontWeight = FontWeight.Black, fontSize = 9.sp))
                }
            }
        }
    }
}
