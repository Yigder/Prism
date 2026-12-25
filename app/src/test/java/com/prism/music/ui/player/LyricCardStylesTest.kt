package com.prism.music.ui.player

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import com.prism.music.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #889: every style of the lyric card reads on any cover and keeps its words whole. Every line here is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class LyricCardStylesTest {
    @get:Rule val compose = createComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun cover(color: Int): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }

    private val covers = listOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.rgb(255, 200, 210), Color.rgb(128, 128, 128), Color.rgb(10, 14, 40), Color.BLACK)

    @Test fun theWordsReadOnEveryCover() {
        for (style in LyricCardGround.entries) for (c in covers + null) {
            val colors = LyricShare.colorsOf(c?.let(::cover), style)
            // The first two styles keep their look: the artist's line is large enough for the 3:1 of large text.
            val quietLeast = if (style == LyricCardGround.COLORS || style == LyricCardGround.BLUR) 3.0 else 4.5
            for (ground in colors.grounds) {
                for ((ink, least) in listOf(colors.ink to 4.5, colors.quiet to quietLeast)) {
                    val seen = ColorUtils.compositeColors(ink, ground)
                    val ratio = ColorUtils.calculateContrast(seen, ground)
                    assertTrue("$style on cover $c: contrast $ratio", ratio >= least)
                }
            }
        }
    }

    @Test fun longLinesShrinkAndWrapWithoutCuttingAWord() {
        val long = List(5) { "A rather long made up test line number ${it + 1} that has to wrap over several rows of the card" }
        val five = LyricShare.fit(ctx, long, 768, 700, 72f)
        assertTrue("five long lines fit", five.fits && five.height <= 700)
        assertTrue("they wrapped", five.layouts.all { it.lineCount > 1 })
        // One word wider than a row at the starting size is made smaller, not broken in two.
        val word = LyricShare.fit(ctx, listOf("abcdefghij".repeat(3)), 768, 1000, 84f)
        assertEquals(1, word.layouts.single().lineCount)
        // Arabic and Japanese: right to left from the right, and Japanese wraps where it likes.
        val arabic = LyricShare.fit(ctx, listOf("\u0633\u0637\u0631 \u062A\u062C\u0631\u064A\u0628\u064A \u0645\u062E\u062A\u0631\u0639 ".repeat(4)), 768, 700, 72f)
        assertTrue(arabic.fits)
        assertEquals(android.text.Layout.DIR_RIGHT_TO_LEFT, arabic.layouts.single().getParagraphDirection(0))
        val japanese = LyricShare.fit(ctx, listOf("\u3053\u308C\u306F\u4F5C\u308A\u3082\u306E\u306E\u6B4C\u8A5E\u3067\u3059".repeat(5)), 768, 700, 72f)
        assertTrue(japanese.fits && japanese.layouts.single().lineCount > 1)
    }

    @Test fun thePreviewSharesTheStyleItShows() {
        var shared: LyricCardGround? = null
        compose.setContent {
            val card = androidx.compose.runtime.remember { LyricCardChoice(ctx) }
            LyricCardPreview(LyricCardContent(listOf("A made-up line"), "Made-up Song", "Made-up Artist", null), card, busy = false, onShare = { shared = it })
        }
        compose.onNodeWithContentDescription(ctx.getString(R.string.lyric_share_paper)).performClick()
        compose.onNodeWithContentDescription(ctx.getString(R.string.lyric_share_paper)).assertIsSelected()
        compose.onNodeWithText(ctx.getString(R.string.lyric_share_button)).performClick()
        compose.runOnIdle { assertEquals(LyricCardGround.PAPER, shared) }
        assertEquals(LyricCardGround.PAPER, LyricCardChoice(ctx).ground)
    }

    /** On a common phone the Share button was cut in half until the sheet was scrolled. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun theShareButtonIsWholeWithoutScrolling() {
        compose.setContent {
            val card = androidx.compose.runtime.remember { LyricCardChoice(ctx) }
            // What the sheet leaves its inside: less the bars and its handle.
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.height(790.dp)) {
                LyricCardPreview(LyricCardContent(listOf("A made-up line"), "Made-up Song", "Made-up Artist", null), card, busy = false, onShare = {})
            }
        }
        val share = compose.onNodeWithText(ctx.getString(R.string.lyric_share_button)).fetchSemanticsNode()
        assertTrue("whole height", share.size.height >= with(compose.density) { 48.dp.roundToPx() })
        assertTrue("above the foot", share.positionInRoot.y + share.size.height <= with(compose.density) { 790.dp.toPx() })
        assertEquals("nothing of it is cut", share.size.height.toFloat(), share.boundsInRoot.height, 1f)
    }
}
