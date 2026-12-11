import com.prism.music.PrismChromeGeometry as G
import com.prism.music.PrismScrollDirection
import com.prism.music.compactOnScrollPreference
import kotlin.math.abs

fun main() {
    var n = 0
    fun verify(v: Boolean) { check(v) { "assertion ${n + 1}" }; n++ }
    for (w in listOf(280f, 320f, 360f, 412f, 840f)) {
        val root = G.bounds(w, 0f, 0f, 1f)
        verify(root.height == 128f && root.miniWidth == w && root.navWidth == w - 72f)
        val compact = G.bounds(w, 1f, 0f, 1f)
        verify(compact.height == 64f && compact.navWidth == 64f && compact.miniX == 72f && compact.miniWidth == w - 144f && compact.miniHeight == 64f)
        val search = G.bounds(w, 0f, 1f, 1f)
        verify(search.navWidth == 0f && search.searchWidth == w - 72f && search.miniWidth == w)
        verify(G.bounds(w, 1f, 1f, 1f) == search)
        val ime = G.bounds(w, 0f, 1f, 0f)
        verify(ime.height == 64f && ime.miniY == -64f)
        for (ci in 0..100) for (si in 0..100) for (mi in listOf(0f, .25f, .5f, .75f, 1f)) {
            val c = ci / 100f; val s = si / 100f
            val b = G.bounds(w, c, s, mi)
            verify(b.navWidth >= 0f && b.searchWidth >= 0f && b.navWidth + b.searchWidth <= w - 72f + .001f)
            verify(b.miniWidth > 0f && b.miniX + b.miniWidth <= w + .001f)
            verify(b.height in 64f..136f)
            val rowY = b.height - 64f
            // Rectangular bounds cannot overlap horizontally AND vertically when the mini is visible.
            val above = b.miniY + b.miniHeight <= rowY + .001f
            if (mi > 0f && !above) {
                verify(b.miniX >= b.navWidth + 7.99f)
                verify(b.miniX + b.miniWidth <= w - 71.99f)
                verify(b.searchWidth == 0f)
            }
            if (ci < 100) verify(abs(G.bounds(w, (ci+1)/100f, s, mi).miniWidth - b.miniWidth) < 8f)
        }
        // Search from compact must lift the mini before the Search field grows.
        verify(G.bounds(w, 1f, .25f, 1f).searchWidth == 0f)
        val lifted = G.bounds(w, 1f, .5f, 1f)
        verify(lifted.navWidth == compact.navWidth && lifted.miniWidth == w && lifted.height == root.height)
        val direct = G.bounds(w, 1f, .25f, 0f)
        verify(direct.searchWidth > 0f && direct.navWidth < compact.navWidth && direct.height == 64f)
        verify(G.bounds(w, 0f, .25f, 1f).searchWidth > 0f)
    }
    for (a in 0..2) for (b in 0..2) if (a != b) {
        verify(G.direction(a,b,false) == if (b>a) 1 else -1)
        verify(G.direction(a,b,true) == if (b>a) 1 else -1)
    }
    verify(G.direction(-1,0,true)==-1);verify(G.direction(1,-1,false)==1)
    // Same gesture rule at multiple Android densities, with no writes while stationary.
    for (density in listOf(1f, 1.5f, 2f, 3f, 4f)) {
        val detector = PrismScrollDirection(28f * density)
        var compact = false
        fun delta(y: Float, x: Float = 0f, user: Boolean = true, allowed: Boolean = true): Boolean? =
            detector.consume(x * density, y * density, user, allowed, compact).also { if (it != null) compact = it }
        repeat(13) { verify(delta(-2f) == null) }
        verify(delta(-2f) == true && compact)
        verify(delta(-100f) == null && compact)
        verify(delta(0f) == null && compact)
        repeat(6) { verify(delta(4f) == null) }
        verify(delta(4f) == false && !compact)
        verify(delta(-100f, 200f) == null && !compact)
        verify(delta(-100f, user = false) == null && !compact)
        verify(delta(-100f, allowed = false) == null && !compact)
        verify(delta(-20f) == null)
        verify(delta(0f, 10f) == null)
        verify(delta(-10f) == null)
        detector.reset()
        verify(delta(-20f) == null)
        verify(delta(8f) == null)
        verify(delta(-10f) == null)
        verify(delta(-18f) == true)
        verify(delta(100f) == false) // rapid reversal; animation need not be complete
        verify(delta(-100f) == true)
        compact = false; detector.reset() // manual expand preserves page, next drag compacts
        verify(delta(100f) == null && !compact)
        verify(delta(-100f) == true)
        verify(delta(100f, allowed = false) == null && compact) // Search / Now Playing
        detector.reset()
        verify(delta(100f) == false)
    }
    for (saved in listOf(null, false, true)) for (legacy in listOf(null, false, true)) {
        verify(compactOnScrollPreference(saved, legacy) == (saved ?: legacy ?: true))
    }
    println("Passed $n chrome geometry, preference, scroll and direction assertions (not device rendering tests)")
}
