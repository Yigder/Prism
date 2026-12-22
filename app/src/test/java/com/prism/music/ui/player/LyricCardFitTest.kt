package com.prism.music.ui.player

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #889: nothing on a lyric card is cut off, however long the lines. Every line here is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class LyricCardFitTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun cover(): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.rgb(40, 90, 160)) }

    @Test fun theLastOfFiveVeryLongLinesIsStillOnTheCard() {
        val long = List(5) { "made up words that go on and on ".repeat(12) }
        for (ground in LyricCardGround.entries) for (shape in LyricCardShape.entries) {
            val one = LyricShare.render(ctx, long, "Made-up Song", "Made-up Artist", cover(), shape, ground)
            val two = LyricShare.render(ctx, long.dropLast(1) + "other invented text to tell apart ".repeat(12), "Made-up Song", "Made-up Artist", cover(), shape, ground)
            assertFalse("the fifth line was cut off the $shape $ground card", one.sameAs(two))
        }
    }
}
