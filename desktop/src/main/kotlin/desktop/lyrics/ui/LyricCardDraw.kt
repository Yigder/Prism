package desktop.lyrics.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.prism.music.ui.player.LyricCardGround
import com.prism.music.ui.player.LyricCardShape
import desktop.ui.theme.PrismDesktopFonts
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * The lyric card in its five styles (#889), the phone's LyricShareCard.kt on a computer. The card is drawn at
 * ShareCards.LYRIC_SCALE, so one pixel here is one of the phone's: every number below is the phone's own.
 */

/** A card's words ([ink], and [quiet] for the artist) and every color they sit on. */
internal class CardColors(val ink: Color, val quiet: Color, val grounds: List<Color>)

/** The words of a card at the size that fits their room: each line's layout, their height together, the gap between. */
class CardText(val layouts: List<TextLayoutResult>, val height: Int, val gap: Int, val size: Float, val fits: Boolean)

/** Where a line may wrap without breaking a word (the phone's): spaces and hyphens, and anywhere in Chinese, Japanese, Thai and the like. */
private val BREAKS = Regex("[\\s\\u0E00-\\u0EFF\\u1000-\\u109F\\u1780-\\u17FF\\u2E80-\\u9FFF\\uF900-\\uFAFF\\uFF00-\\uFFEF\\u2013\\u2014/-]+")

/** Prism's name as the pictures carry it (the phone's), its size on a card (px) and the room it keeps beside the song. */
private const val NAME = "PRISM MUSIC"
private const val NAME_SIZE = 26f
private const val NAME_GAP = 28

/** The smallest the words ever get (px). */
private const val MIN_SIZE = 12f

private fun isJapanese(lines: List<String>) = lines.any { l -> l.any { it in '\u3040'..'\u30FF' } }

/** A line's style at [px]: Prism's own typeface, the phone's line spacing (1.08 of the font's own height). */
private fun Density.cardStyle(px: Float, weight: FontWeight, ink: Color, japanese: Boolean): TextStyle {
    val sp = px.toSp()
    return TextStyle(
        color = ink, fontSize = sp, fontFamily = PrismDesktopFonts.outfit, fontWeight = weight, textDirection = TextDirection.Content,
        // Japanese shares its characters with Chinese: without this a computer set to another language draws the Chinese forms.
        localeList = if (japanese) LocaleList("ja") else null,
    )
}

/**
 * [lines] at the biggest size, from [start] px down in the phone's 2 px steps, where they all fit [room] wrapped to
 * [width] and no word is wider than a row: long lines shrink, then wrap, and are never cut.
 */
internal fun Density.fitCard(measurer: TextMeasurer, lines: List<String>, width: Int, room: Int, start: Float, ink: Color, japanese: Boolean): CardText {
    var size = start
    while (true) {
        val base = cardStyle(size, FontWeight.Bold, ink, japanese)
        val style = base.copy(lineHeight = (size * 1.08f * 1.2f).toSp())
        val layouts = lines.map { measurer.measure(it, style, constraints = Constraints(minWidth = width, maxWidth = width)) }
        val gap = if (size >= 30f) 34 else size.roundToInt()
        val height = layouts.sumOf { it.size.height } + gap * max(layouts.size - 1, 0)
        val fits = height <= room && lines.all { line ->
            line.split(BREAKS).all { it.isEmpty() || measurer.measure(it, base, softWrap = false, maxLines = 1).size.width <= width }
        }
        if (fits || size <= MIN_SIZE) return CardText(layouts, height, gap, size, fits)
        size -= 2f
    }
}

private fun hsb(color: Int): FloatArray = java.awt.Color.RGBtoHSB((color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF, FloatArray(3))

private fun opaque(h: Float, s: Float, v: Float): Color = Color(java.awt.Color.HSBtoRGB(h, s, v))

/** The colors of a style on this cover (the phone's): the words read on every one of them (ShareCardsTest). */
internal fun colorsOf(cover: ImageBitmap?, ground: LyricCardGround): CardColors {
    val base = ShareCards.coverColor(cover)
    val soft = Color.White.copy(alpha = 200f / 255f)
    val faint = Color.White.copy(alpha = 190f / 255f)
    return when (ground) {
        LyricCardGround.COLORS -> ShareCards.groundColors(cover).let { (top, bottom) -> CardColors(Color.White, faint, listOf(top, bottom)) }
        // A white cover under the scrim: the lightest a blurred card can be.
        LyricCardGround.BLUR -> CardColors(Color.White, faint, listOf(Color(105, 105, 105)))
        LyricCardGround.INSET, LyricCardGround.COVER -> CardColors(Color.White, soft, listOf(Color(ShareCards.shade(base, 0.28f))))
        LyricCardGround.PAPER -> {
            val (h, s) = hsb(base).let { it[0] to it[1] }
            fun tone(most: Float, v: Float) = opaque(h, minOf(s, most), v)
            CardColors(tone(0.45f, 0.14f), tone(0.35f, 0.34f), listOf(tone(0.07f, 0.97f)))
        }
    }
}

/** [color] darkened until it stands out on [paper] (4.5:1), for Paper's short rule. */
private fun accentOn(color: Int, paper: Color): Color {
    val hsv = hsb(color)
    var c = Color(color)
    while (contrast(c, paper) < 4.5f && hsv[2] > 0.05f) {
        hsv[2] *= 0.9f
        c = opaque(hsv[0], hsv[1], hsv[2])
    }
    return c
}

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** Prism's name in the card's own ink, let through to 60%, or as much more as 3:1 on every color under it takes. */
internal fun nameInk(cover: ImageBitmap?, ground: LyricCardGround): Color {
    // No cover: Blur looks as Colors.
    val colors = colorsOf(cover, if (ground == LyricCardGround.BLUR && cover == null) LyricCardGround.COLORS else ground)
    for (alpha in 153..255 step 5) {
        val ink = colors.ink.copy(alpha = alpha / 255f)
        if (colors.grounds.all { contrast(ink.compositeOver(it), it) >= 3.05f }) return ink
    }
    return colors.ink
}

/**
 * The lyric card, as the phone draws it (in dp at half the phone's pixels), in the style [ground]. Always in Outfit,
 * Prism's own typeface, never the optional dyslexia-friendly one. [large] is the cover bigger, for the style that
 * shows it large.
 */
@Composable
fun LyricCard(
    lines: List<String>, title: String, artist: String, cover: ImageBitmap?, shape: LyricCardShape, ground: LyricCardGround,
    large: ImageBitmap? = null,
    /** Prism's name, small, at the far end of the artist's row ("Prism name on shared cards"). */
    named: Boolean = true,
    /** Told the words as they are drawn (the tests' proof that nothing is cut). */
    onText: (CardText) -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    val story = shape == LyricCardShape.STORY
    val colors = colorsOf(cover, ground)
    Box(Modifier.fillMaxSize()) {
        if (ground == LyricCardGround.BLUR && cover != null) {
            Image(cover, null, Modifier.fillMaxSize().blur(36.dp), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 150f / 255f)))
        }
        Canvas(Modifier.fillMaxSize()) {
            val card = CardPainter(this, measurer, lines, title, artist, cover, story, colors, if (named) nameInk(cover, ground) else null, onText)
            when (ground) {
                LyricCardGround.COLORS, LyricCardGround.BLUR -> {
                    // No cover: Blur looks as Colors.
                    if (ground == LyricCardGround.COLORS || cover == null) card.gradient()
                    card.plain()
                }
                LyricCardGround.INSET -> card.inset()
                LyricCardGround.PAPER -> card.paper()
                LyricCardGround.COVER -> card.coverTop(large ?: cover)
            }
        }
    }
}

private class CardPainter(
    private val scope: DrawScope, private val measurer: TextMeasurer, private val lines: List<String>, private val title: String,
    private val artist: String, private val cover: ImageBitmap?, private val story: Boolean, private val colors: CardColors,
    private val nameInk: Color?, private val onText: (CardText) -> Unit,
) {
    private val w = scope.size.width.roundToInt()
    private val h = scope.size.height.roundToInt()

    private fun fit(width: Int, room: Int, start: Float, ink: Color = colors.ink, japanese: Boolean = isJapanese(lines)) =
        with(scope) { fitCard(measurer, lines, width, room, start, ink, japanese) }

    /** The words from [top] down, never past [bottom]. */
    private fun words(text: CardText, left: Float, top: Float, width: Int, bottom: Float) = with(scope) {
        onText(text)
        var y = top
        for (l in text.layouts) {
            clipRect(left, y, left + width, maxOf(y, bottom)) { drawText(l, topLeft = Offset(left, y)) }
            y += l.size.height + text.gap
        }
    }

    fun gradient() = with(scope) {
        val (top, bottom) = ShareCards.groundColors(cover)
        drawRect(Brush.linearGradient(listOf(top, bottom), start = Offset.Zero, end = Offset(size.width * 0.35f, size.height)))
    }

    /** The first two styles: the words on the cover's colors or the blurred cover, the song at the foot. */
    fun plain() {
        val margin = 96
        val textW = w - 2 * margin
        val footerH = 190
        val top = if (story) 280 else margin
        val bottom = h - margin - footerH - 40
        val room = bottom - top
        // Glyphs as before on these two: no locale set.
        val text = fit(textW, room, if (story) 84f else 68f, japanese = false)
        words(text, margin.toFloat(), (top + max(0, (room - text.height) / 2)).toFloat(), textW, bottom.toFloat())
        footer(margin, h - margin - footerH, textW, footerH, japanese = false)
    }

    /** A smaller card on the cover's color, with room around the words and the song small under them. */
    fun inset() = with(scope) {
        val base = ShareCards.coverColor(cover)
        fill(0f, h.toFloat(), Color(ShareCards.shade(base, 1f)), Color(ShareCards.shade(base, 0.55f)))
        val outer = if (story) 84 else 72
        val pad = 72
        val textW = w - 2 * (outer + pad)
        val song = 96
        val between = 64
        val room = h - 2 * (if (story) 220 else 72) - 2 * pad - song - between
        val text = fit(textW, room, if (story) 72f else 58f)
        val panelH = 2 * pad + text.height + between + song
        val top = max(0, (h - panelH) / 2).toFloat()
        val panel = Size((w - 2 * outer).toFloat(), panelH.toFloat())
        val corner = CornerRadius(56f, 56f)
        // The shadow (Android's setShadowLayer(48, 0, 24): a Gaussian of 0.57735 r + 0.5).
        drawIntoCanvas {
            it.nativeCanvas.drawRRect(
                org.jetbrains.skia.RRect.makeXYWH(outer.toFloat(), top + 24f, panel.width, panel.height, 56f),
                org.jetbrains.skia.Paint().apply {
                    color = Color.Black.copy(alpha = 110f / 255f).toArgb()
                    maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(org.jetbrains.skia.FilterBlurMode.NORMAL, 28.2f)
                },
            )
        }
        drawRoundRect(colors.grounds[0], Offset(outer.toFloat(), top), panel, corner)
        drawRoundRect(Color.White.copy(alpha = 36f / 255f), Offset(outer.toFloat(), top), panel, corner, style = Stroke(3f))
        words(text, (outer + pad).toFloat(), top + pad, textW, top + pad + text.height)
        footer(outer + pad, (top + pad + text.height + between).roundToInt(), textW, song, art = song, titleSize = 38f, artistSize = 30f)
    }

    /** Dark words on light paper tinted like the cover, with a short rule of its color over them. */
    fun paper() = with(scope) {
        val paper = colors.grounds[0]
        drawRect(paper)
        val margin = 112
        val textW = w - 2 * margin
        val footerH = 150
        val top = if (story) 300 else 160
        val footerTop = h - (if (story) margin else 80) - footerH
        val bottom = footerTop - 48
        val room = bottom - top
        val text = fit(textW, room, if (story) 80f else 62f)
        val y = (top + max(0, (room - text.height) / 2)).toFloat()
        val barLeft = if (isRtl(lines.firstOrNull().orEmpty())) (w - margin - 120).toFloat() else margin.toFloat()
        drawRoundRect(accentOn(ShareCards.coverColor(cover), paper), Offset(barLeft, y - 68f), Size(120f, 14f), CornerRadius(7f, 7f))
        words(text, margin.toFloat(), y, textW, bottom.toFloat())
        drawRect(colors.ink.copy(alpha = 40f / 255f), Offset(margin.toFloat(), footerTop - 18f), Size(textW.toFloat(), 3f))
        footer(margin, footerTop, textW, footerH, art = 120, titleSize = 42f, artistSize = 32f)
    }

    /** The cover large across the top, the words and the song below. The cover gives way to long lines. */
    fun coverTop(picture: ImageBitmap?) = with(scope) {
        val bg = colors.grounds[0]
        drawRect(bg)
        val margin = 80
        val textW = w - 2 * margin
        val songH = 112
        val above = 48
        val below = 40
        val foot = 56
        val fixed = above + below + songH + foot
        val least = if (story) 560 else 260
        val most = if (story) 1080 else 560
        val text = fit(textW, h - least - fixed, if (story) 72f else 54f)
        val coverH = (h - fixed - text.height).coerceIn(least, most)
        if (picture != null) {
            // Cut from the middle to the space's shape, never stretched.
            val s = max(w / picture.width.toFloat(), coverH / picture.height.toFloat())
            val sw = (w / s).roundToInt().coerceIn(1, picture.width)
            val sh = (coverH / s).roundToInt().coerceIn(1, picture.height)
            drawImage(
                picture, srcOffset = IntOffset((picture.width - sw) / 2, (picture.height - sh) / 2), srcSize = IntSize(sw, sh),
                dstSize = IntSize(w, coverH), filterQuality = FilterQuality.High,
            )
        } else {
            fill(0f, coverH.toFloat(), Color(ShareCards.shade(ShareCards.coverColor(null), 0.9f)), bg)
        }
        fill(coverH - 160f, coverH.toFloat(), bg.copy(alpha = 0f), bg, overhang = 4f)
        val top = coverH + above
        val bottom = h - foot - songH - below
        words(text, margin.toFloat(), (top + max(0, (bottom - top - text.height) / 2)).toFloat(), textW, bottom.toFloat())
        footer(margin, h - foot - songH, textW, songH, art = 0, titleSize = 42f, artistSize = 32f)
    }

    /** [from] at [top] to [to] at [bottom], full width; [overhang] carries [to] a few pixels further. */
    private fun fill(top: Float, bottom: Float, from: Color, to: Color, overhang: Float = 0f) = with(scope) {
        drawRect(Brush.verticalGradient(listOf(from, to), startY = top, endY = bottom), Offset(0f, top), Size(size.width, bottom - top + overhang))
    }

    /** The song: its cover small ([art] pixels; 0 for none) beside its title and artist, mirrored for a right-to-left title. */
    private fun footer(
        left: Int, top: Int, width: Int, height: Int, art: Int = 150, titleSize: Float = 46f, artistSize: Float = 36f,
        japanese: Boolean = isJapanese(listOf(title, artist) + lines),
    ) = with(scope) {
        val artTop = top + (height - art) / 2f
        val rtl = isRtl(title)
        val room = if (art == 0) 0 else art + 32
        if (art > 0) {
            val artLeft = if (rtl) (left + width - art).toFloat() else left.toFloat()
            val corner = art * 22f / 150f
            val clip = Path().apply { addRoundRect(RoundRect(artLeft, artTop, artLeft + art, artTop + art, CornerRadius(corner, corner))) }
            clipPath(clip) {
                if (cover != null) drawImage(
                    cover, srcSize = IntSize(cover.width, cover.height), dstOffset = IntOffset(artLeft.toInt(), artTop.toInt()),
                    dstSize = IntSize(art, art), filterQuality = FilterQuality.High,
                ) else drawRect(colors.ink.copy(alpha = 60f / 255f), Offset(artLeft, artTop), Size(art.toFloat(), art.toFloat()))
            }
        }
        // The name keeps the far end of the artist's row; only the artist gives way to it.
        val name = nameInk?.let {
            measurer.measure(NAME, cardStyle(NAME_SIZE, FontWeight.Black, it, false).copy(letterSpacing = 0.4.em), softWrap = false, maxLines = 1)
        }
        val taken = name?.let { it.size.width + NAME_GAP } ?: 0
        val textLeft = (if (rtl) left + taken else left + room).toFloat()
        val textW = (width - room - taken).coerceAtLeast(1)
        fun row(text: String, px: Float, weight: FontWeight, ink: Color, wide: Int = textW) = measurer.measure(
            // Both on the title's side, whichever way their own letters run.
            text, cardStyle(px, weight, ink, japanese).copy(textAlign = if (rtl) TextAlign.Right else TextAlign.Left), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(minWidth = wide, maxWidth = wide),
        )
        val t = row(title, titleSize, FontWeight.Bold, colors.ink, width - room)
        val a = row(artist, artistSize, FontWeight.Normal, colors.quiet)
        var y = top + (height - (t.size.height + 10 + a.size.height)) / 2f
        drawText(t, topLeft = Offset(if (rtl) left.toFloat() else textLeft, y))
        y += t.size.height + 10
        drawText(a, topLeft = Offset(textLeft, y))
        if (name != null) {
            val x = if (rtl) left.toFloat() else (left + width - name.size.width).toFloat()
            drawText(name, topLeft = Offset(x, y + a.firstBaseline - name.firstBaseline))
        }
    }
}
