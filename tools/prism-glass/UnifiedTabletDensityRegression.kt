import com.prism.music.ui.theme.ShelfDensityPolicy as S
import kotlin.math.abs

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    for (kind in S.Kind.values()) {
        verify(S.shelf(1440f, kind, 100).full == kind.maxFull)
        for (w in 160..2200 step 8) for (count in 1..20) for (scale in listOf(1f, 1.3f, 2f)) {
            val g = S.shelf(w.toFloat(), kind, count, scale)
            verify(g.full in 1..minOf(count, kind.maxFull))
            verify(g.width.isFinite() && g.width in 1f..w.toFloat())
            verify(g.peek == 0f || g.peek in .05f.. .12f)
            verify(count > g.full || g.peek == 0f)
            if (g.peek > 0f) verify(abs(g.width * (g.full + g.peek) + S.GAP * g.full - w) < .01f)
            verify(S.grid(w.toFloat(),kind,scale) in 1..kind.maxFull)
        }
    }
    verify(S.SONG_ROWS == 4)
    println("PASS: $checks density checks; pure geometry, not visual validation")
}
