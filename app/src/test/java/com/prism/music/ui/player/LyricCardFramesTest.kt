package com.prism.music.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pictures of the lyric card's video (1.9.2). Every line here is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class LyricCardFramesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun cover(color: Int): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }
    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** The left and right edge of what differs between two pictures, and how many pixels do. */
    private fun changed(a: IntArray, b: IntArray, width: Int): Triple<Int, Int, Int> {
        var left = width; var right = -1; var n = 0
        for (i in a.indices) if (a[i] != b[i]) { val x = i % width; left = minOf(left, x); right = maxOf(right, x); n++ }
        return Triple(left, right, n)
    }

    private val lines = listOf("The kettle hums at seven", "and every streetlight learned my name")

    @Test fun everyStyleGoesFromQuietToTheStillCard() {
        for (style in LyricCardGround.entries) for (shape in LyricCardShape.entries) {
            val c = cover(Color.rgb(200, 90, 60))
            val frames = LyricShare.frames(ctx, lines, "Paper Lanterns", "The Made-up Band", c, shape, style, 720)
            val start = pixels(frames.draw { 0f })
            val half = pixels(frames.draw { if (it == 0) lines[0].length.toFloat() else 0f })
            val done = pixels(frames.draw { lines[it].length.toFloat() })
            val still = LyricShare.render(ctx, lines, "Paper Lanterns", "The Made-up Band", c, shape, style, 720f / shape.width)
            assertEquals(720, still.width)
            assertEquals(if (shape == LyricCardShape.STORY) 1280 else 720, still.height)
            assertTrue("$style $shape ends as the still card", done.contentEquals(pixels(still)))
            val whole = changed(start, done, 720).third
            val first = changed(start, half, 720).third
            assertTrue("$style $shape: the words change", whole > 2_000)
            assertTrue("$style $shape: half of it is $first of $whole", first in whole / 5..whole * 4 / 5)
            // Only words move: the song at the foot and the cover never do.
            val foot = 720 * (still.height - (if (style == LyricCardGround.INSET) 0 else 100))
            assertTrue((foot until start.size).all { start[it] == done[it] })
            frames.release()
        }
    }

    @Test fun wordsStillToComeCanBeRead() {
        val covers = listOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.rgb(255, 200, 210), Color.rgb(128, 128, 128), Color.rgb(10, 14, 40), Color.BLACK)
        for (style in LyricCardGround.entries) for (c in covers.map(::cover) + null) {
            // What is really under the words: the card with none.
            val ground = LyricShare.render(ctx, listOf(" "), "", "", c, LyricCardShape.STORY, style, 0.2f)
            val under = if (style == LyricCardGround.INSET || style == LyricCardGround.COVER) listOf(LyricShare.colorsOf(c, style).grounds[0])
            else (0 until ground.height step 8).map { ground.getPixel(4, it) }
            val quiet = LyricShare.quietInk(c, style)
            val sung = LyricShare.colorsOf(c, style).ink
            for (g in under) {
                val ratio = ColorUtils.calculateContrast(ColorUtils.compositeColors(quiet, g), g)
                assertTrue("$style: $ratio", ratio >= 3.0)
                val full = ColorUtils.calculateContrast(ColorUtils.compositeColors(sung, g), g)
                assertTrue("$style: sung $full against $ratio", full >= ratio * 1.25)
            }
        }
    }

    @Test fun aWordFillsFromTheSideItIsReadFrom() {
        fun sweep(text: String): Pair<Triple<Int, Int, Int>, Triple<Int, Int, Int>> {
            val f = LyricShare.frames(ctx, listOf(text), "", "", cover(Color.BLUE), LyricCardShape.SQUARE, LyricCardGround.PAPER, 720)
            val quiet = pixels(f.draw { 0f })
            val part = changed(quiet, pixels(f.draw { text.length * 0.4f }), 720)
            val all = changed(quiet, pixels(f.draw { text.length.toFloat() }), 720)
            f.release()
            return part to all
        }
        val (part, all) = sweep("streetlights")
        assertEquals(all.first.toFloat(), part.first.toFloat(), 1f)
        assertTrue("$part of $all", part.second < (all.first + all.second) / 2 + 20 && part.third > 0)
        val (rPart, rAll) = sweep("\u0645\u062E\u062A\u0631\u0639\u0627\u062A")
        assertEquals(rAll.second.toFloat(), rPart.second.toFloat(), 1f)
        assertTrue("$rPart of $rAll", rPart.first > (rAll.first + rAll.second) / 2 - 20 && rPart.third > 0)
    }

    @Test fun aWrappedLineFillsRowByRow() {
        val long = "A rather long made up line that has to wrap over several rows of the card to fit"
        val layout = LyricShare.fit(ctx, listOf(long), 700, 900, 72f).layouts.single()
        assertTrue(layout.lineCount > 2)
        assertTrue(sungParts(layout, 0f).isEmpty())
        val second = layout.getLineStart(1) + 3.5f
        val parts = sungParts(layout, second)
        assertEquals("the row above whole", layout.getLineTop(1).toFloat(), parts.first().bottom, 0f)
        assertTrue(parts.first().width() >= layout.width)
        assertTrue(parts.drop(1).all { it.top == layout.getLineTop(1).toFloat() && it.bottom == layout.getLineBottom(1).toFloat() })
        // How much of the text's own width is filled (the space a row wraps at reaches past it), to half a pixel of a row.
        val grown = (0..long.length * 4).map { i -> i / 4f to sungParts(layout, i / 4f).sumOf { (minOf(it.right, layout.width.toFloat()) - maxOf(it.left, 0f)) * it.height().toDouble() } }
        val back = grown.zipWithNext().filter { (a, b) -> b.second < a.second - layout.getLineBottom(0) / 2 }
        assertTrue("never less: $back", back.isEmpty())
        // Rows that end without a space, in the middle of the words: the last letter fills from its own side.
        val han = LyricShare.fit(ctx, listOf("\u7D19".repeat(40)), 700, 900, 72f).layouts.single()
        val end = han.getLineEnd(0)
        assertTrue(han.lineCount > 1)
        val lastLetter = sungParts(han, end - 0.5f).last()
        assertEquals(han.getPrimaryHorizontal(end - 1), lastLetter.left, 0.5f)
        assertTrue("$lastLetter", lastLetter.width() > 1f && lastLetter.right < han.getLineRight(0) - 1f)
        // English inside a Hebrew line fills left to right, the Hebrew around it right to left.
        val mixed = LyricShare.fit(ctx, listOf("\u05E9\u05DC\u05D5\u05DD hello \u05E2\u05D5\u05DC\u05DD"), 900, 400, 60f).layouts.single()
        val hebrew = sungParts(mixed, 2f).single()
        val english = sungParts(mixed, 7f).last()
        assertTrue(english.right <= hebrew.left)
        assertEquals(sungParts(mixed, 6f).last().left, english.left, 0f)
    }
}
