package com.prism.music.ui.player

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.model.hiRes
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The two shapes of a shared lyric card (L4): a Story, or a square. */
enum class LyricCardShape(val width: Int, val height: Int) { STORY(1080, 1920), SQUARE(1080, 1080) }

/**
 * The card's style (#889), in the order the preview swipes through them: the cover's colors, the cover blurred, a small
 * card with room around it, dark words on paper, and the cover large with the words below. Kept by name.
 */
enum class LyricCardGround { COLORS, BLUR, INSET, PAPER, COVER }

/** A card's words ([ink], and [quiet] for the artist) and every color they sit on. */
internal class CardColors(val ink: Int, val quiet: Int, val grounds: IntArray)

/** The words of a card at the size that fits their room: each line's layout, their height together, the gap between. */
internal class CardText(val layouts: List<StaticLayout>, val height: Int, val gap: Int, val fits: Boolean)

/** Where a card's words are, in its full size: from [top] down, never past [bottom]. */
internal class CardWords(val text: CardText, val left: Int, val top: Float, val width: Int, val bottom: Float)

/**
 * The shape and ground of the card, as last tapped on the share bar (#889): kept for the next song and the next start.
 * A remembered choice rather than a setting; kept by name, so one a later build doesn't know falls back to the default.
 */
internal class LyricCardChoice(context: Context) {
    private val prefs = context.getSharedPreferences("lyric_card", Context.MODE_PRIVATE)
    var shape by mutableStateOf(LyricCardShape.entries.firstOrNull { it.name == prefs.getString("shape", null) } ?: LyricCardShape.STORY)
        private set
    var ground by mutableStateOf(LyricCardGround.entries.firstOrNull { it.name == prefs.getString("ground", null) } ?: LyricCardGround.COLORS)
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
 * Sharing a few lyric lines as a picture (L4, #744, #584). Everything happens on the phone: the card is drawn into a
 * bitmap only when Share is tapped, written to the app's cache, handed to Android's share sheet through the existing
 * `.share` FileProvider, and the bitmap is freed right after. Nothing is uploaded.
 */
object LyricShare {
    /** The most lines one card carries. */
    const val MAX_LINES = 5

    /**
     * [picked] with [index] added (kept in song order), or taken out when it is already in. Null when it would be a
     * sixth line: the pick is refused and nothing changes.
     */
    fun toggle(picked: List<Int>, index: Int): List<Int>? = when {
        index in picked -> picked - index
        picked.size >= MAX_LINES -> null
        else -> (picked + index).sorted()
    }

    /** A line that can be picked: real words, not an instrumental gap, not a "[Chorus]" label in plain lyrics. */
    fun canPick(line: LyricLine, synced: Boolean): Boolean {
        if (line.isGap || line.text.isBlank()) return false
        if (!synced && line.text.trim().let { it.startsWith("[") && it.endsWith("]") }) return false
        return true
    }

    /** The words of the picked lines, in song order (line-synced, word-synced and plain lyrics all carry their text). */
    fun texts(lines: List<LyricLine>, picked: List<Int>): List<String> =
        picked.sorted().mapNotNull { lines.getOrNull(it)?.text?.trim()?.takeIf { t -> t.isNotEmpty() } }

    private val typefaces = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()

    /** Prism's own typeface (Outfit), always: never the optional Dyslexia-friendly one, whatever the app is set to. */
    fun typeface(context: Context, weight: Int): Typeface = typefaces.getOrPut(weight) {
        // Outfit is one file with every weight in it: the weight has to be set in the file, or Android thickens its thinnest one.
        if (android.os.Build.VERSION.SDK_INT >= 29) runCatching {
            val font = android.graphics.fonts.Font.Builder(context.resources, R.font.outfit).setFontVariationSettings("'wght' $weight").setWeight(weight).build()
            Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(font).build())
                .setStyle(android.graphics.fonts.FontStyle(weight, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT)).setSystemFallback("sans-serif").build()
        }.getOrNull()?.let { return@getOrPut it }
        val base = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT
        if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight, false) else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun paint(context: Context, sizePx: Float, weight: Int, ink: Int = Color.WHITE, japanese: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = sizePx
        typeface = typeface(context, weight)
        // Japanese shares its characters with Chinese: without this a phone set to another language draws the Chinese forms.
        if (japanese) textLocale = java.util.Locale.JAPAN
    }

    private fun isJapanese(lines: List<String>) = lines.any { l -> l.any { it in '\u3040'..'\u30FF' } }

    /** One line, wrapped to [widthPx]; a right-to-left line is laid out from the right. */
    internal fun layoutOf(text: String, paint: TextPaint, widthPx: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, 1.08f)
            .setIncludePad(false)
            .build()

    /** Where a line may wrap without breaking a word: spaces and hyphens, and anywhere in Chinese, Japanese, Thai and the like. */
    private val BREAKS = Regex("[\\s\\u0E00-\\u0EFF\\u1000-\\u109F\\u1780-\\u17FF\\u2E80-\\u9FFF\\uF900-\\uFAFF\\uFF00-\\uFFEF\\u2013\\u2014/-]+")

    /** The smallest the words ever get. */
    private const val MIN_SIZE = 12f

    /**
     * [lines] at the biggest size, from [start] down, where they all fit [room] wrapped to [width] and no word is wider
     * than a row: long lines shrink, then wrap, and are never cut.
     */
    internal fun fit(context: Context, lines: List<String>, width: Int, room: Int, start: Float, ink: Int = Color.WHITE): CardText {
        val japanese = isJapanese(lines)
        var size = start
        while (true) {
            val p = paint(context, size, 700, ink, japanese)
            val layouts = lines.map { layoutOf(it, p, width) }
            val gap = if (size >= 30f) 34 else size.roundToInt()
            val height = layouts.sumOf { it.height } + gap * max(layouts.size - 1, 0)
            val fits = height <= room && lines.all { line -> line.split(BREAKS).all { p.measureText(it) <= width } }
            if (fits || size <= MIN_SIZE) return CardText(layouts, height, gap, fits)
            size -= 2f
        }
    }

    /** The words from [top] down, never past [bottom]. */
    private fun drawWords(canvas: Canvas, text: CardText, left: Int, top: Float, width: Int, bottom: Float) {
        var y = top
        for (l in text.layouts) {
            canvas.save()
            canvas.translate(left.toFloat(), y)
            canvas.clipRect(0f, 0f, width.toFloat(), max(0f, bottom - y))
            l.draw(canvas)
            canvas.restore()
            y += l.height + text.gap
        }
    }

    /**
     * Draws the card. [cover] is only read (the caller frees it); [large] is the same picture bigger, for the style that
     * shows it large. [scale] draws the same card smaller (the preview): it is laid out at full size either way. [named]:
     * with Prism's name at the song's end (Settings, "Prism name on shared cards").
     */
    fun render(
        context: Context, lines: List<String>, title: String, artist: String, cover: Bitmap?, shape: LyricCardShape, ground: LyricCardGround,
        scale: Float = 1f, large: Bitmap? = null, named: Boolean = true,
    ): Bitmap = draw(context, lines, title, artist, cover, shape, ground, scale, large, named, null) {}

    /** The same card with its words in [wordInk] (null: the style's own), and where they went told to [placed]. */
    private fun draw(
        context: Context, lines: List<String>, title: String, artist: String, cover: Bitmap?, shape: LyricCardShape, ground: LyricCardGround,
        scale: Float, large: Bitmap?, named: Boolean, wordInk: Int?, placed: (CardWords) -> Unit,
    ): Bitmap {
        val w = shape.width
        val h = shape.height
        val out = Bitmap.createBitmap((w * scale).roundToInt(), (h * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (scale != 1f) canvas.scale(out.width / w.toFloat(), out.height / h.toFloat())
        val colors = colorsOf(cover, ground)
        val card = Card(context, canvas, lines, title, artist, cover, shape, colors, if (named) nameInk(cover, ground) else null, wordInk, placed)
        when (ground) {
            LyricCardGround.COLORS, LyricCardGround.BLUR -> card.plain(ground)
            LyricCardGround.INSET -> card.inset()
            LyricCardGround.PAPER -> card.paper()
            LyricCardGround.COVER -> card.coverTop(large ?: cover)
        }
        return out
    }

    /** The card as its video needs it, [width] wide: once with every word still to come, once with every word sung (the still card). */
    internal fun frames(
        context: Context, lines: List<String>, title: String, artist: String, cover: Bitmap?, shape: LyricCardShape, ground: LyricCardGround,
        width: Int, large: Bitmap? = null, named: Boolean = true,
    ): LyricCardFrames {
        val scale = width / shape.width.toFloat()
        var words: CardWords? = null
        val quiet = draw(context, lines, title, artist, cover, shape, ground, scale, large, named, quietInk(cover, ground)) { words = it }
        val sung = try {
            render(context, lines, title, artist, cover, shape, ground, scale, large, named)
        } catch (e: Throwable) {
            quiet.recycle()
            throw e
        }
        return LyricCardFrames(quiet, sung, words!!, scale)
    }

    /** The words still to come: the card's ink let through as far as they can still be read (3:1) on every color under them. */
    internal fun quietInk(cover: Bitmap?, ground: LyricCardGround): Int = letThrough(cover, ground, 100, 3.1)

    /** Prism's name: the card's ink at about 60%, or as much more as it takes to read (3:1) on every color under it. */
    internal fun nameInk(cover: Bitmap?, ground: LyricCardGround): Int = letThrough(cover, ground, 153, 3.05)

    /** The card's ink at [from] of 255, or the least more that reaches [least] contrast on every color of its ground. */
    private fun letThrough(cover: Bitmap?, ground: LyricCardGround, from: Int, least: Double): Int {
        // No cover: Blur is drawn as Colors.
        val colors = colorsOf(cover, if (cover == null && ground == LyricCardGround.BLUR) LyricCardGround.COLORS else ground)
        val ink = colors.ink and 0x00FFFFFF
        return (from..255 step 5).firstOrNull { alpha ->
            colors.grounds.all { ColorUtils.calculateContrast(ColorUtils.compositeColors(ink or (alpha shl 24), it), it) >= least }
        }?.let { ink or (it shl 24) } ?: colors.ink
    }

    /** The colors of a style on this cover: the words read on every one of them (LyricCardStylesTest). */
    internal fun colorsOf(cover: Bitmap?, ground: LyricCardGround): CardColors {
        val base = coverColor(cover)
        val soft = Color.argb(200, 255, 255, 255)
        return when (ground) {
            LyricCardGround.COLORS -> CardColors(Color.WHITE, Color.argb(190, 255, 255, 255), intArrayOf(readable(shade(base, 0.62f)), readable(shade(base, 0.22f))))
            // A white cover under the scrim: the lightest a blurred card can be.
            LyricCardGround.BLUR -> CardColors(Color.WHITE, Color.argb(190, 255, 255, 255), intArrayOf(Color.rgb(105, 105, 105)))
            LyricCardGround.INSET -> CardColors(Color.WHITE, soft, intArrayOf(shade(base, 0.28f)))
            LyricCardGround.PAPER -> {
                val hsv = FloatArray(3)
                Color.colorToHSV(base, hsv)
                fun tone(s: Float, v: Float) = Color.HSVToColor(floatArrayOf(hsv[0], min(hsv[1], s), v))
                CardColors(tone(0.45f, 0.14f), tone(0.35f, 0.34f), intArrayOf(tone(0.07f, 0.97f)))
            }
            LyricCardGround.COVER -> CardColors(Color.WHITE, soft, intArrayOf(shade(base, 0.28f)))
        }
    }

    private class Card(
        val context: Context, val canvas: Canvas, val lines: List<String>, val title: String, val artist: String,
        val cover: Bitmap?, shape: LyricCardShape, val colors: CardColors, val nameInk: Int?, val wordInk: Int?, val placed: (CardWords) -> Unit,
    ) {
        val w = shape.width
        val h = shape.height
        val story = shape == LyricCardShape.STORY

        /** The words from [top] down, never past [bottom]. */
        private fun words(text: CardText, left: Int, top: Float, width: Int, bottom: Float) {
            if (wordInk != null) text.layouts.forEach { it.paint.color = wordInk }
            drawWords(canvas, text, left, top, width, bottom)
            placed(CardWords(text, left, top, width, bottom))
        }

        /** The first two styles: the words on the cover's colors or the blurred cover, the song at the foot. */
        fun plain(ground: LyricCardGround) {
            drawGround(canvas, cover, w, h, ground, colors)
            val margin = 96
            val textW = w - 2 * margin
            val footerH = 190
            val top = if (story) 280 else margin
            val bottom = h - margin - footerH - 40
            val room = bottom - top
            val text = fit(context, lines, textW, room, if (story) 84f else 68f)
            words(text, margin, top + max(0, (room - text.height) / 2).toFloat(), textW, bottom.toFloat())
            footer(margin, h - margin - footerH, textW, footerH)
        }

        /** A smaller card on the cover's color, with room around the words and the song small under them. */
        fun inset() {
            val base = coverColor(cover)
            fill(0f, 0f, w.toFloat(), h.toFloat(), shade(base, 1f), shade(base, 0.55f))
            val outer = if (story) 84 else 72
            val pad = 72
            val textW = w - 2 * (outer + pad)
            val song = 96
            val between = 64
            val room = h - 2 * (if (story) 220 else 72) - 2 * pad - song - between
            val text = fit(context, lines, textW, room, if (story) 72f else 58f, colors.ink)
            val panelH = 2 * pad + text.height + between + song
            val top = max(0, (h - panelH) / 2).toFloat()
            val panel = RectF(outer.toFloat(), top, (w - outer).toFloat(), top + panelH)
            canvas.drawRoundRect(panel, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.grounds[0]; setShadowLayer(48f, 0f, 24f, Color.argb(110, 0, 0, 0)) })
            canvas.drawRoundRect(panel, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.argb(36, 255, 255, 255) })
            words(text, outer + pad, top + pad, textW, top + pad + text.height)
            footer(outer + pad, (top + pad + text.height + between).roundToInt(), textW, song, art = song, titleSize = 38f, artistSize = 30f)
        }

        /** Dark words on light paper tinted like the cover, with a short rule of its color over them. */
        fun paper() {
            val paper = colors.grounds[0]
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = paper })
            val margin = 112
            val textW = w - 2 * margin
            val footerH = 150
            val top = if (story) 300 else 160
            val footerTop = h - (if (story) margin else 80) - footerH
            val bottom = footerTop - 48
            val room = bottom - top
            val text = fit(context, lines, textW, room, if (story) 80f else 62f, colors.ink)
            val y = top + max(0, (room - text.height) / 2).toFloat()
            var accent = coverColor(cover)
            val hsv = FloatArray(3)
            Color.colorToHSV(accent, hsv)
            while (androidx.core.graphics.ColorUtils.calculateContrast(accent, paper) < 4.5 && hsv[2] > 0.05f) {
                hsv[2] *= 0.9f
                accent = Color.HSVToColor(hsv)
            }
            val barLeft = if (isRtl(lines.firstOrNull().orEmpty())) (w - margin - 120).toFloat() else margin.toFloat()
            canvas.drawRoundRect(RectF(barLeft, y - 68f, barLeft + 120f, y - 54f), 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
            words(text, margin, y, textW, bottom.toFloat())
            canvas.drawRect(margin.toFloat(), footerTop - 18f, (w - margin).toFloat(), footerTop - 15f, Paint().apply { color = (colors.ink and 0x00FFFFFF) or (40 shl 24) })
            footer(margin, footerTop, textW, footerH, art = 120, titleSize = 42f, artistSize = 32f)
        }

        /** The cover large across the top, the words and the song below. The cover gives way to long lines. */
        fun coverTop(picture: Bitmap?) {
            val bg = colors.grounds[0]
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = bg })
            val margin = 80
            val textW = w - 2 * margin
            val songH = 112
            val above = 48
            val below = 40
            val foot = 56
            val fixed = above + below + songH + foot
            val least = if (story) 560 else 260
            val most = if (story) 1080 else 560
            val text = fit(context, lines, textW, h - least - fixed, if (story) 72f else 54f, colors.ink)
            val coverH = (h - fixed - text.height).coerceIn(least, most)
            if (picture != null) {
                // Cut from the middle to the space's shape, never stretched.
                val s = max(w / picture.width.toFloat(), coverH / picture.height.toFloat())
                val sw = (w / s).roundToInt().coerceIn(1, picture.width)
                val sh = (coverH / s).roundToInt().coerceIn(1, picture.height)
                val x = (picture.width - sw) / 2
                val y = (picture.height - sh) / 2
                canvas.drawBitmap(picture, android.graphics.Rect(x, y, x + sw, y + sh), RectF(0f, 0f, w.toFloat(), coverH.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            } else {
                fill(0f, 0f, w.toFloat(), coverH.toFloat(), shade(coverColor(null), 0.9f), bg)
            }
            // A few pixels past the cover: a preview's scaled edge would otherwise show as a fine line.
            canvas.drawRect(0f, coverH - 160f, w.toFloat(), coverH + 4f, Paint().apply { shader = LinearGradient(0f, coverH - 160f, 0f, coverH.toFloat(), bg and 0x00FFFFFF, bg, Shader.TileMode.CLAMP) })
            val top = coverH + above
            val bottom = h - foot - songH - below
            words(text, margin, top + max(0, (bottom - top - text.height) / 2).toFloat(), textW, bottom.toFloat())
            footer(margin, h - foot - songH, textW, songH, art = 0, titleSize = 42f, artistSize = 32f)
        }

        private fun fill(left: Float, top: Float, right: Float, bottom: Float, from: Int, to: Int) {
            canvas.drawRect(left, top, right, bottom, Paint().apply { shader = LinearGradient(0f, top, 0f, bottom, from, to, Shader.TileMode.CLAMP) })
        }

        /**
         * The song: its cover small ([art] pixels; 0 for none) beside its title and artist, mirrored for a right-to-left title.
         * Prism's name, when it is on, sits at the far end on the artist's line; only the artist ends before it.
         */
        private fun footer(left: Int, top: Int, width: Int, height: Int, art: Int = 150, titleSize: Float = 46f, artistSize: Float = 36f) {
            val artTop = top + (height - art) / 2f
            val rtl = isRtl(title)
            val room = if (art == 0) 0 else art + 32
            if (art > 0) {
                val artLeft = if (rtl) left + width - art.toFloat() else left.toFloat()
                val box = RectF(artLeft, artTop, artLeft + art, artTop + art)
                val corner = art * 22f / 150f
                val clip = Path().apply { addRoundRect(box, corner, corner, Path.Direction.CW) }
                canvas.save()
                canvas.clipPath(clip)
                if (cover != null) canvas.drawBitmap(cover, null, box, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                else canvas.drawRect(box, Paint().apply { color = (colors.ink and 0x00FFFFFF) or (60 shl 24) })
                canvas.restore()
            }
            val mark = nameInk?.let { paint(context, NAME_SIZE, 900, it).apply { letterSpacing = 0.4f } }
            val markW = mark?.let { kotlin.math.ceil(it.measureText(NAME)).toInt() } ?: 0
            val taken = if (mark == null) 0 else markW + NAME_GAP
            val textLeft = if (rtl) left + taken else left + room
            val textW = width - room - taken
            val japanese = isJapanese(listOf(title, artist) + lines)
            val tp = paint(context, titleSize, 700, colors.ink, japanese)
            val ap = paint(context, artistSize, 400, colors.quiet, japanese)
            val tl = StaticLayout.Builder.obtain(title, 0, title.length, tp, width - room).setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false).build()
            // The artist sits under the title, on its side, whichever way their own letters run.
            val al = StaticLayout.Builder.obtain(artist, 0, artist.length, ap, textW).setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END)
                .setAlignment(if (isRtl(artist) == rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setIncludePad(false).build()
            val blockH = tl.height + 10 + al.height
            var ty = top + (height - blockH) / 2f
            if (mark != null) canvas.drawText(NAME, (if (rtl) left else left + width - markW).toFloat(), ty + tl.height + 10 + al.getLineBaseline(0), mark)
            for (l in listOf(tl, al)) {
                canvas.save(); canvas.translate((if (l === tl && rtl) left else textLeft).toFloat(), ty); l.draw(canvas); canvas.restore()
                ty += l.height + 10
            }
        }
    }

    /** [cover] in 48 × 48, blurred until no edge of it is left (three passes of a box, which come close to a true blur). */
    private fun blurred(cover: Bitmap): Bitmap {
        val n = 48
        val reach = 4
        val small = Bitmap.createScaledBitmap(cover, n, n, true)
        var px = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
        if (small !== cover) small.recycle()
        repeat(6) { pass ->
            val step = if (pass % 2 == 0) 1 else n
            val across = if (pass % 2 == 0) n else 1
            val out = IntArray(n * n)
            for (line in 0 until n) for (i in 0 until n) {
                var r = 0; var g = 0; var b = 0
                for (d in -reach..reach) {
                    val c = px[line * across + (i + d).coerceIn(0, n - 1) * step]
                    r += Color.red(c); g += Color.green(c); b += Color.blue(c)
                }
                val count = 2 * reach + 1
                out[line * across + i * step] = Color.rgb(r / count, g / count, b / count)
            }
            px = out
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    private fun drawGround(canvas: Canvas, cover: Bitmap?, w: Int, h: Int, ground: LyricCardGround, colors: CardColors) {
        if (ground == LyricCardGround.BLUR && cover != null) {
            // A small copy, blurred, stretched over the card, then a dark scrim so the words always read.
            val tiny = blurred(cover)
            canvas.drawBitmap(tiny, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            tiny.recycle()
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = Color.argb(150, 0, 0, 0) })
        } else {
            // Dark enough for white words whatever the cover (a white or yellow one too). No cover: Blur looks as Colors.
            val gradient = if (ground == LyricCardGround.BLUR) colorsOf(cover, LyricCardGround.COLORS) else colors
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w * 0.35f, h.toFloat(), gradient.grounds[0], gradient.grounds[1], Shader.TileMode.CLAMP) })
        }
    }

    /** A strong color of the cover (the most saturated of a small sample), or Prism's violet with no cover. */
    internal fun coverColor(cover: Bitmap?): Int {
        if (cover == null) return 0xFF6C4BD8.toInt()
        val s = Bitmap.createScaledBitmap(cover, 12, 12, true)
        var best = 0
        var bestScore = -1f
        val hsv = FloatArray(3)
        for (x in 0 until 12) for (y in 0 until 12) {
            val c = s.getPixel(x, y)
            Color.colorToHSV(c, hsv)
            val score = hsv[1] * min(hsv[2], 0.9f) + 0.02f * hsv[2]
            if (score > bestScore) { bestScore = score; best = c }
        }
        if (s !== cover) s.recycle()
        return best or 0xFF000000.toInt()
    }

    /** [color] darkened until white text on it reads (relative luminance at most 0.18, about 4.5:1 with white). */
    internal fun readable(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        var c = color
        while (androidx.core.graphics.ColorUtils.calculateLuminance(c) > 0.18 && hsv[2] > 0.05f) {
            hsv[2] *= 0.9f
            c = Color.HSVToColor(hsv)
        }
        return c
    }

    private fun shade(color: Int, v: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = min(1f, hsv[1] * 1.05f)
        hsv[2] = (hsv[2] * v).coerceIn(0.12f, 0.8f)
        return Color.HSVToColor(hsv)
    }

    /** The cover's size on every card but the one that shows it large (the preview reads the same, so it is the same card). */
    internal const val COVER_PX = 256

    /** The cover at [px] for the style that shows it large. */
    internal suspend fun decodeLarge(context: Context, url: String, px: Int): Bitmap? {
        val request = coil3.request.ImageRequest.Builder(context).data(hiRes(url, px)).size(px).allowHardware(false).build()
        return (coil3.SingletonImageLoader.get(context).execute(request) as? coil3.request.SuccessResult)?.image?.toBitmap()
    }

    /**
     * Makes the picture and opens Android's share sheet. Runs the drawing off the main thread, frees the bitmaps when
     * done. Returns false when the picture couldn't be made.
     */
    suspend fun share(
        context: Context, lines: List<String>, title: String, artist: String, coverUrl: String?, shape: LyricCardShape, ground: LyricCardGround, chooserTitle: String,
        named: Boolean = true,
    ): Boolean {
        val file = runCatching {
            withContext(Dispatchers.IO) {
                val cover = coverUrl?.let { runCatching { decodeSmall(context, it, COVER_PX) }.getOrNull() }
                val large = coverUrl?.takeIf { ground == LyricCardGround.COVER }?.let { runCatching { decodeLarge(context, it, shape.width) }.getOrNull() }
                val card = render(context, lines, title, artist, cover, shape, ground, large = large, named = named)
                try {
                    File(context.cacheDir, "share").apply { mkdirs() }.resolve("lyrics.png").also { f -> f.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                } finally {
                    // The cover is the image loader's own (it may be in its memory cache): not ours to free.
                    card.recycle()
                }
            }
        }.getOrNull() ?: return false
        return send(context, file, "image/png", chooserTitle)
    }

    /**
     * The same card as a short silent video in which the words fill in as they are sung ([plan], from the same [lines]),
     * then Android's share sheet. [onProgress] is told the percent, from another thread. Returns false when the video
     * couldn't be made; canceling it leaves nothing behind ([LyricVideoMaker]).
     */
    internal suspend fun shareVideo(
        context: Context, lines: List<String>, title: String, artist: String, coverUrl: String?, shape: LyricCardShape, ground: LyricCardGround,
        plan: LyricVideoPlan, chooserTitle: String, encoder: () -> LyricVideoEncoder, named: Boolean = true, onProgress: (Int) -> Unit,
    ): Boolean {
        val (cover, large) = withContext(Dispatchers.IO) {
            val small = coverUrl?.let { runCatching { decodeSmall(context, it, COVER_PX) }.getOrNull() }
            small to coverUrl?.takeIf { ground == LyricCardGround.COVER }?.let { runCatching { decodeLarge(context, it, VIDEO_WIDTH) }.getOrNull() }
        }
        val file = File(context.cacheDir, "share").resolve("lyrics.mp4")
        val made = LyricVideoMaker.make(plan, file, encoder, { frames(context, lines, title, artist, cover, shape, ground, VIDEO_WIDTH, large, named) }, onProgress)
        return made && send(context, file, "video/mp4", chooserTitle)
    }

    /** Prism's name as the song cards write it, its size on a 1080 wide card and the room kept before it. */
    private const val NAME = "PRISM MUSIC"
    private const val NAME_SIZE = 26f
    private const val NAME_GAP = 28

    /** A video's width: 720 x 1280 for a Story, 720 x 720 for a square. */
    internal const val VIDEO_WIDTH = 720

    private fun send(context: Context, file: File, type: String, chooserTitle: String): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND).setType(type)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        val chooser = Intent.createChooser(send, chooserTitle)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }.isSuccess
}

/**
 * The bar at the bottom of the lyrics while lines are picked: how many, Cancel, and Share, which shows the card first
 * ([LyricCardSheet], where the style and shape are picked; [card] is for the Windows bar, which picks here).
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LyricShareBar(
    count: Int,
    card: LyricCardChoice,
    onShare: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val white = androidx.compose.ui.graphics.Color.White
    Column(
        modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(20.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.82f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr(R.string.lyric_share_count, count, LyricShare.MAX_LINES), color = white, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
            Text(tr(R.string.lyric_share_cancel), color = white.copy(alpha = 0.75f), style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onCancel).padding(horizontal = 10.dp, vertical = 6.dp))
        }
        Text(tr(R.string.lyric_share_button), color = androidx.compose.ui.graphics.Color.Black, style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(white).clickable(onClick = onShare).padding(vertical = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
