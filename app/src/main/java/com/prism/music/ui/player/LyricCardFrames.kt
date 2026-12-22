package com.prism.music.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The pictures of a lyric card's video. The card is drawn twice beforehand, with every word still to come ([quiet]) and
 * with every word sung ([sung], the still card itself); a frame is the first with the sung part of the second laid over
 * it. [scale] is the video's size against the card's full size, which [words] is in.
 */
internal class LyricCardFrames(private val quiet: Bitmap, private val sung: Bitmap, private val words: CardWords, private val scale: Float) {
    private val picture = Bitmap.createBitmap(quiet.width, quiet.height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(picture)
    private val box = Rect()

    /** The card with [sungOf] letters of each line sung. The same bitmap every time: use it before the next one. */
    fun draw(sungOf: (Int) -> Float): Bitmap {
        canvas.drawBitmap(quiet, 0f, 0f, null)
        var y = words.top
        words.text.layouts.forEachIndexed { i, layout ->
            for (part in sungParts(layout, sungOf(i))) {
                // Outward at the line's own top and bottom, so no edge of a letter stays quiet there.
                val bottom = min(y + part.bottom, words.bottom) * scale
                box.set(
                    ((words.left + part.left) * scale).roundToInt(),
                    ((y + part.top) * scale).let { if (part.top <= 0f) floor(it).toInt() else it.roundToInt() },
                    ((words.left + part.right) * scale).roundToInt(),
                    if (part.bottom >= layout.height) ceil(bottom).toInt() else bottom.roundToInt(),
                )
                if (!box.isEmpty && box.intersect(0, 0, sung.width, sung.height)) canvas.drawBitmap(sung, box, box, null)
            }
            y += layout.height + words.text.gap
        }
        return picture
    }

    fun release() {
        quiet.recycle()
        sung.recycle()
        picture.recycle()
    }
}

/** How far past its first letter's edge a row is filled: some letters reach a little over it. */
private const val OVERHANG = 6f

/**
 * The parts of [layout] its first [sung] letters take: the rows above the one being sung, then that row's letters from
 * the side it is read from. A row that mixes directions fills in the order it is sung, each piece from its own side.
 */
internal fun sungParts(layout: Layout, sung: Float): List<RectF> {
    val width = layout.width.toFloat()
    if (sung <= 0f) return emptyList()
    if (sung >= layout.text.length) return listOf(RectF(-OVERHANG, 0f, width + OVERHANG, layout.height.toFloat()))
    val at = sung.toInt()
    val row = layout.getLineForOffset(at)
    val top = layout.getLineTop(row).toFloat()
    val bottom = layout.getLineBottom(row).toFloat()
    val parts = ArrayList<RectF>()
    if (row > 0) parts += RectF(-OVERHANG, 0f, width + OVERHANG, top)
    val path = Path()
    fun letters(from: Int, to: Int): RectF? {
        layout.getSelectionPath(from, to, path)
        val box = RectF()
        path.computeBounds(box, true)
        if (box.width() <= 0f) return null
        return box.apply { this.top = top; this.bottom = bottom }
    }
    val rowStart = layout.getLineStart(row)
    var from = rowStart
    while (from < at) {
        val rtl = layout.isRtlCharAt(from)
        var to = from + 1
        while (to < at && layout.isRtlCharAt(to) == rtl) to++
        letters(from, to)?.let {
            if (from == rowStart) { if (rtl) it.right += OVERHANG else it.left -= OVERHANG }
            parts += it
        }
        from = to
    }
    // A row's last letter ends at the row's edge: asked for by itself, its box would be the whole row. (A row mostly ends
    // with the space it wraps at, which has no width there.)
    val last = at + 1 == layout.getLineEnd(row) && at + 1 < layout.text.length
    val letter = when {
        sung <= at -> null
        !last -> letters(at, at + 1)
        layout.isRtlCharAt(at) -> RectF(layout.getLineLeft(row), top, layout.getPrimaryHorizontal(at), bottom)
        else -> RectF(layout.getPrimaryHorizontal(at), top, layout.getLineRight(row), bottom)
    }
    if (letter != null && letter.width() > 0f) letter.let {
        val part = it.width() * (sung - at)
        if (layout.isRtlCharAt(at)) it.left = it.right - part else it.right = it.left + part
        parts += it
    }
    return parts
}
