package com.prism.music

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.GlassLook
import com.prism.music.ui.theme.frostedBlurDp
import com.prism.music.ui.theme.liquidOptics
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp

/**
 * #429: with Liquid Glass (Regular and Clear) a song's title scrolling under the tab bar or the mini player could be read
 * through the bar. What a bar's body lets through is two numbers of Haze's: how far it blurs, and `depth`, the share of
 * its picture that is the blur (the rest is the page laid over it sharp). These read both back through Haze's own code,
 * for bars of the sizes Prism draws.
 */
class Glass429Test {
    private val density = Density(2.625f)

    /** The floating tab bar, the mini player, the round "Listen Together" pill, the side rail, and a tall mini player. */
    private val bars = listOf(Size(300f, 56f), Size(380f, 64f), Size(120f, 34f), Size(72f, 400f), Size(380f, 132f))

    private class Body(val blurDp: Float, val depth: Float)

    /** Haze's own resolver (internal to it, so called by name): the blur and depth it will draw this bar with. */
    private fun body(optics: GlassOptics, bar: Size): Body {
        val kt = Class.forName("dev.chrisbanes.haze.glass.GlassRenderParamsKt")
        val resolve = kt.declaredMethods.single { it.name.startsWith("resolveGlassOptics") }
        // A Size as Compose packs it: width in the high half, height in the low.
        fun bits(dp: Float) = java.lang.Float.floatToRawIntBits(dp * density.density).toLong() and 0xFFFFFFFFL
        val r = resolve.invoke(null, optics, (bits(bar.width) shl 32) or bits(bar.height), density)
        fun f(name: String) = r.javaClass.getMethod(name).invoke(r) as Float
        return Body(f("getBlurRadiusPx") / density.density, f("getDepth"))
    }

    /**
     * How much of a 16 sp title's letter shapes is left behind the glass, 0 to 1 (strokes about 3.5 dp apart): the sharp
     * share passes whole, the blurred share by what a Gaussian of Haze's width leaves (its sigma is 0.577 of the radius,
     * plus half a pixel).
     */
    private fun lettersLeft(b: Body): Double {
        val sigmaDp = 0.57735 * b.blurDp + 0.5 / density.density
        val blurred = exp(-2 * PI * PI * sigmaDp * sigmaDp / (3.5 * 3.5))
        return (1 - b.depth) + b.depth * blurred
    }

    @Test fun blurSliderIsContinuousAndReachesZero() {
        for (clear in listOf(false, true)) for (bar in bars) {
            var previous = -1f
            for (blur in listOf(0f, .25f, .3f, .5f, .75f, 1f)) {
                val resolved = body(liquidOptics(clear, blur), bar)
                assertEquals(1f, resolved.depth, .0001f)
                if (blur == 0f) assertEquals(0f, resolved.blurDp, .01f)
                assertTrue(resolved.blurDp >= previous)
                previous = resolved.blurDp
            }
        }
        assertEquals(0f, frostedBlurDp(0f, true), .0001f)
        assertEquals(0f, frostedBlurDp(0f, false), .0001f)
    }
    @Test fun opticsRemainAtZeroBlur() {
        for (clear in listOf(false, true)) {
            val zero = liquidOptics(clear, 0f)
            val full = liquidOptics(clear, 1f)
            assertEquals(full, zero.copy(blurRadius = full.blurRadius))
        }
        assertTrue(body(liquidOptics(false, 1f), bars[1]).blurDp in 20f..25f)
        assertEquals(8f, body(liquidOptics(true, 1f), bars[1]).blurDp, .01f)
    }

    private fun hazeClear(): GlassOptics = GlassOptics.clear
}
