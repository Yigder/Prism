package com.prism.music.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.ColorUtils
import com.prism.music.ui.screens.meshMovement
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * I463 (#906): Color mesh went too strong, most of all on skin tones and oranges. "Background movement" changes the
 * movement only, and the extra color is held back around orange and skin. Also draws covers of its own as the player
 * shows them (app/build/mesh463/), to look at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class MeshColorTest {
    /** The mesh's color for a cover that is [color] all over. */
    private fun cell(color: Int): Int {
        val solid = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return meshOf(solid, 1)!!.image.asAndroidBitmap().getPixel(16, 16)
    }

    private fun sat(c: Int) = FloatArray(3).also { ColorUtils.colorToHSL(c, it) }[1]

    private fun pixels(intensity: Float): IntArray {
        val mesh = meshOf(portrait().let { Bitmap.createScaledBitmap(it, 120, 120, true) }, 1)!!
        val b = bakeMeshBlur(mesh, 180, 390, 180, 16f, intensity).asAndroidBitmap()
        return IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    }

    @Test fun theColorsAreAsStrongAtStillTheDefaultAndLively() {
        for (v in listOf(0f, com.prism.music.data.prefs.AppSettings().meshSpeed, 0.5f, 1f)) assertEquals("at $v", 1f, meshMovement(v).second)
    }

    /** A strength stored by the slider before (up to 1.5) draws as the default does. */
    @Test fun aStoredStrongerStrengthDrawsAsTheDefault() = assertArrayEquals(pixels(1f), pixels(1.5f))

    @Test fun skinAndOrangeComeOutLessSaturatedThanTheCover() {
        // Light, medium, tan and deep skin, and an orange. Before, each came out 12% more saturated than the cover.
        for (c in listOf(0xFFF1C7A5, 0xFFD9A07A, 0xFFA56B46, 0xFF6B4226, 0xFFE08A3C).map { it.toInt() }) {
            val got = sat(cell(c))
            assertTrue("${Integer.toHexString(c)}: cover ${sat(c)}, mesh $got", got < sat(c) - 0.02f)
        }
    }

    @Test fun bluesGreensPurplesAndRedsStayAsTheyWere() {
        for (c in listOf(0xFF2F6BD8, 0xFF1F8FA8, 0xFF2E9E5B, 0xFF7B4BC4, 0xFFB03A9E, 0xFFC8282E, 0xFFB93655, 0xFFB5C43A).map { it.toInt() }) {
            assertEquals(Integer.toHexString(c), (sat(c) * 1.12f).coerceAtMost(1f), sat(cell(c)), 0.025f)
        }
    }

    /** No step between orange and the hues beside it: a degree of hue never moves the saturation by much. */
    @Test fun theHoldingBackIsSmooth() {
        var last: Float? = null
        for (hue in -20..80) {
            val got = sat(cell(ColorUtils.HSLToColor(floatArrayOf(((hue + 360) % 360).toFloat(), 0.6f, 0.35f))))
            last?.let { assertEquals("at $hue", it, got, 0.035f) }
            last = got
        }
    }

    private fun cover(draw: Canvas.(Paint) -> Unit): Bitmap =
        Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).also { Canvas(it).draw(Paint(Paint.ANTI_ALIAS_FLAG)) }

    private fun Paint.fill(c: Long) = apply { shader = null; color = c.toInt() }

    /** A portrait in skin tones on an orange sunset. */
    private fun portrait() = cover { p ->
        p.shader = LinearGradient(0f, 0f, 0f, 600f, 0xFFF7C77E.toInt(), 0xFFD9662B.toInt(), Shader.TileMode.CLAMP)
        drawRect(0f, 0f, 600f, 600f, p)
        drawOval(RectF(150f, 60f, 450f, 430f), p.fill(0xFF5A3322))
        drawRect(255f, 340f, 345f, 480f, p.fill(0xFFC98A66))
        drawOval(RectF(80f, 450f, 520f, 760f), p.fill(0xFFE8A070))
        p.shader = RadialGradient(270f, 220f, 190f, 0xFFF6D3B5.toInt(), 0xFFD79A74.toInt(), Shader.TileMode.CLAMP)
        drawOval(RectF(190f, 110f, 410f, 390f), p)
        for (x in listOf(255f, 345f)) drawOval(RectF(x - 18, 225f, x + 18, 242f), p.fill(0xFF3A2418))
        drawOval(RectF(262f, 315f, 338f, 340f), p.fill(0xFFB4545A))
        drawPath(Path().apply { moveTo(188f, 200f); quadTo(300f, 40f, 420f, 210f); quadTo(330f, 120f, 188f, 200f) }, p.fill(0xFF4A2A1C))
    }

    private fun night() = cover { p ->
        p.shader = LinearGradient(0f, 0f, 600f, 600f, 0xFF1B2A78.toInt(), 0xFF6A2FA0.toInt(), Shader.TileMode.CLAMP)
        drawRect(0f, 0f, 600f, 600f, p)
        drawCircle(420f, 170f, 110f, p.fill(0xFF9FB4F5))
        drawPath(Path().apply { moveTo(0f, 600f); lineTo(180f, 300f); lineTo(360f, 600f) }, p.fill(0xFF2D66D8))
        drawPath(Path().apply { moveTo(180f, 600f); lineTo(420f, 360f); lineTo(600f, 600f) }, p.fill(0xFF8E3FC0))
    }

    private fun mixed() = cover { p ->
        drawRect(0f, 0f, 600f, 600f, p.fill(0xFF1F7A72))
        drawRect(0f, 0f, 300f, 260f, p.fill(0xFFC23440))
        drawRect(300f, 0f, 600f, 200f, p.fill(0xFFE9C53B))
        drawRect(0f, 420f, 250f, 600f, p.fill(0xFF3F9A4A))
        drawRect(360f, 380f, 600f, 600f, p.fill(0xFF2F62C4))
        drawCircle(300f, 300f, 140f, p.fill(0xFFDB9E78))
        drawCircle(470f, 280f, 70f, p.fill(0xFFE5762E))
    }

    /** The cover over its mesh, as on the player, at rest in its drift for this movement. */
    private fun player(art: Bitmap, movement: Float): Bitmap {
        val w = 360; val h = 760
        val mesh = meshOf(Bitmap.createScaledBitmap(art, 120, 120, true), 7)!!
        val behind = bakeMeshBlur(mesh, w, h, w, 32f, meshMovement(movement).second).asAndroidBitmap()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val drift = meshDrift(meshMovement(movement).first)
        c.save()
        if (drift != null) { c.translate(w * drift.reachX, 0f); c.scale(drift.scale, drift.scale, w / 2f, h / 2f) }
        c.drawBitmap(behind, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
        c.restore()
        c.drawBitmap(art, null, RectF(40f, 40f, w - 40f, w - 40f), paint)
        // Title, artist and controls, white as the player's.
        paint.color = -1
        c.drawRoundRect(RectF(40f, 430f, 230f, 446f), 4f, 4f, paint)
        paint.alpha = 160
        c.drawRoundRect(RectF(40f, 456f, 160f, 468f), 4f, 4f, paint)
        c.drawRoundRect(RectF(40f, 520f, 320f, 524f), 2f, 2f, paint)
        paint.alpha = 255
        c.drawCircle(180f, 610f, 34f, paint)
        return out
    }

    @Test fun drawsTheCoversToLookAt() {
        val dir = File("build/mesh463").apply { mkdirs() }
        for ((name, art) in listOf("portrait" to portrait(), "night" to night(), "mixed" to mixed())) {
            for ((at, v) in listOf("still" to 0f, "halfway" to 0.5f, "lively" to 1f)) {
                File(dir, "$name-$at.png").outputStream().use { player(art, v).compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
