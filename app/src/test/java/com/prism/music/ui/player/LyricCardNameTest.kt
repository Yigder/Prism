package com.prism.music.ui.player

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.9.2: Prism's name on the lyric card ("Prism name on shared cards"). Every word here is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class LyricCardNameTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val lines = listOf("First test line", "Second test line", "Third test line")
    private val long = "A very long made up song title that cannot possibly fit on one row of any of these cards at all"
    private val hebrew = "\u05E9\u05D9\u05E8 \u05D1\u05D3\u05D9\u05E7\u05D4"

    private fun cover(): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { b ->
        for (x in 0 until 64) for (y in 0 until 64) b.setPixel(x, y, Color.rgb(x * 4, 60, 255 - y * 4))
    }

    private fun card(shape: LyricCardShape, ground: LyricCardGround, named: Boolean, title: String = "Song", art: Bitmap? = cover(), artist: String = "Artist") =
        LyricShare.render(ctx, lines, title, artist, art, shape, ground, named = named)

    /** The smallest box holding every pixel on which [a] and [b] differ; null when they are the same picture. */
    private fun difference(a: Bitmap, b: Bitmap): Rect? {
        val x = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
        val y = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var box: Rect? = null
        for (i in x.indices) if (x[i] != y[i]) {
            val px = i % a.width
            val py = i / a.width
            box = (box ?: Rect(px, py, px + 1, py + 1)).apply { union(px, py, px + 1, py + 1) }
        }
        return box
    }

    private fun save(name: String, b: Bitmap) {
        val dir = File("build/lyric-share-previews").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun everyStyleAndShapeCarriesTheNameAtTheSongsFarEnd() {
        for (shape in LyricCardShape.entries) for (ground in LyricCardGround.entries) for (art in listOf(cover(), null)) {
            val on = card(shape, ground, true, art = art)
            val box = difference(on, card(shape, ground, false, art = art))
            val where = "$shape/$ground/${if (art == null) "no cover" else "cover"}: $box"
            assertTrue(where, box != null && box.left > on.width / 2 && box.top > on.height / 2)
            // Small: the name's own letters, on one row.
            assertTrue(where, box!!.width() <= 320 && box.height() <= 40)
            if (art != null) save("name-${shape.name.lowercase()}-${ground.name.lowercase()}", on)
        }
    }

    @Test
    fun aLongTitleOrArtistGivesWayAndNeverReachesTheName() {
        for (shape in LyricCardShape.entries) for (ground in LyricCardGround.entries) {
            val short = card(shape, ground, true)
            val box = difference(short, card(shape, ground, false))!!
            val named = card(shape, ground, true, title = long)
            val name = Bitmap.createBitmap(named, box.left, box.top, box.width(), box.height())
            assertTrue("$shape/$ground: the name is as with a short title", name.sameAs(Bitmap.createBitmap(short, box.left, box.top, box.width(), box.height())))
            // Only the song's rows change for it: the lyrics stay where they were.
            val changed = difference(named, card(shape, ground, false, title = long))!!
            assertTrue("$shape/$ground: $changed", changed.top > box.top - 90 && changed.bottom <= box.bottom + 20)
            save("name-long-${shape.name.lowercase()}-${ground.name.lowercase()}", named)
            // The artist shares the name's row and ends before it.
            val wide = card(shape, ground, true, artist = long)
            val beside = Bitmap.createBitmap(wide, box.left, box.top, box.width(), box.height())
            assertTrue("$shape/$ground: the name is as with a short artist", beside.sameAs(Bitmap.createBitmap(short, box.left, box.top, box.width(), box.height())))
        }
    }

    @Test
    fun rightToLeftPutsTheNameOnTheLeft() {
        for (shape in LyricCardShape.entries) for (ground in LyricCardGround.entries) {
            val on = card(shape, ground, true, title = hebrew)
            val off = card(shape, ground, false, title = hebrew)
            // Only the name's corner: the left third, on the song's rows. A left-to-right artist stays under the title.
            val changed = difference(on, off)!!
            assertTrue("$shape/$ground: $changed", changed.left < on.width / 3 && changed.top > on.height / 2 && changed.width() <= 320)
            // And the other way round: a right-to-left artist stays under a left-to-right title.
            val other = difference(card(shape, ground, true, artist = hebrew), card(shape, ground, false, artist = hebrew))!!
            assertTrue("$shape/$ground: $other", other.left > on.width / 2 && other.width() <= 320)
            save("name-rtl-${shape.name.lowercase()}-${ground.name.lowercase()}", on)
        }
    }

    @Test
    fun theVideosTwoDrawingsPlaceItTheSame() {
        for (ground in LyricCardGround.entries) {
            val on = LyricShare.frames(ctx, lines, "Song", "Artist", cover(), LyricCardShape.STORY, ground, 1080, named = true)
            val off = LyricShare.frames(ctx, lines, "Song", "Artist", cover(), LyricCardShape.STORY, ground, 1080, named = false)
            fun name(sung: Float) = difference(on.draw { sung }.copy(Bitmap.Config.ARGB_8888, false), off.draw { sung }.copy(Bitmap.Config.ARGB_8888, false))
            val quiet = name(0f)
            assertTrue("$ground", quiet != null)
            assertEquals("$ground", quiet, name(1000f))
        }
        assertNull(difference(cover(), cover()))
    }

    @Test
    fun theNameReadsOnEveryCardAndIsQuietWhereItCan() {
        val covers = listOf(Color.WHITE, Color.BLACK, Color.YELLOW, Color.rgb(20, 40, 160), Color.rgb(128, 128, 128))
            .map { c -> Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(c) } } + null
        for (art in covers) for (ground in LyricCardGround.entries) {
            val colors = LyricShare.colorsOf(art, if (art == null && ground == LyricCardGround.BLUR) LyricCardGround.COLORS else ground)
            val ink = LyricShare.nameInk(art, ground)
            assertEquals("its own ink", colors.ink and 0x00FFFFFF, ink and 0x00FFFFFF)
            assertTrue("60% or more", Color.alpha(ink) >= 153)
            for (bg in colors.grounds) assertTrue("$ground", ColorUtils.calculateContrast(ColorUtils.compositeColors(ink, bg), bg) >= 3.0)
        }
    }
}
