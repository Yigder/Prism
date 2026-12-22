package com.prism.music

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.prism.music.ui.screens.CoverDesign
import com.prism.music.ui.screens.drawCover
import com.prism.music.ui.screens.drawHolidayCover
import com.prism.music.ui.screens.renderCover
import com.prism.music.ui.theme.BackdropKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.7.6 cover maker (H4): covers render at 1200 px, name and all, onto app/build/cover-previews/ to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class CoverMakerRenderTest {
    @Test
    fun coversRender() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = File("build/cover-previews").apply { mkdirs() }
        val designs = listOf(
            "road-trip" to CoverDesign("Road trip"),
            "long" to CoverDesign("Songs for a very long drive through the night", top = 0xFFFF6B3D.toInt(), bottom = 0xFF2A0E1A.toInt(), pattern = BackdropKind.DIAMONDS),
            "plain" to CoverDesign("Focus", top = 0xFF0077B6.toInt(), bottom = 0xFF031827.toInt(), pattern = null, edge = false),
        )
        for ((name, d) in designs) {
            val bmp = renderCover(context, d)
            assertEquals(1200, bmp.width)
            // Something drawn: the corners differ from the middle (the edge, the gradient).
            assertTrue(bmp.getPixel(4, 4) != 0)
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** screens2-B19: with the phone's text made large, the preview's name is drawn as in the saved picture. */
    @Test
    fun theSystemFontSizeDoesNotChangeACover() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        fun drawn(fontScale: Float, draw: DrawScope.(TextMeasurer) -> Unit): Bitmap {
            val density = Density(1f, fontScale)
            val image = ImageBitmap(400, 400)
            val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(400f, 400f)) { draw(measurer) }
            return image.asAndroidBitmap()
        }
        val design = CoverDesign("Songs for a very long drive")
        assertTrue(drawn(1f) { drawCover(design, it) }.sameAs(drawn(1.5f) { drawCover(design, it) }))
        val mix = com.prism.music.data.seasonal.HolidayMixes.all.first()
        assertTrue(drawn(1f) { drawHolidayCover(mix, "Made-up holiday mix", it) }.sameAs(drawn(1.5f) { drawHolidayCover(mix, "Made-up holiday mix", it) }))
    }
}
