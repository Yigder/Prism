import com.prism.desktop.LargePanePolicy as P
import com.prism.music.ui.theme.ShelfDensityPolicy as S
import kotlin.math.abs

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    for (w in 360..2400 step 8) for (a in 0..10) for (p in 0..10) for (i in listOf(0f,.5f,1f)) {
        val g=P.tabletShell(w.toFloat(),a/10f,p/10f,i)
        verify(g.center >= 1f && g.center <= w)
        verify(g.left >= 0f && g.playerShift >= 0f)
        verify(g.player in 1f..w.toFloat())
        verify(g.dock <= w)
        if (i==1f) verify(abs(g.player-w)<.01f)
        if (a==0) verify(g.playerShift==0f)
        if (p==0) verify(g.playerShift==0f)
    }
    for (kind in S.Kind.values()) verify(S.shelf(1440f,kind,100).full==kind.maxFull)
    println("PASS: $checks desktop geometry checks; not Windows UI validation")
}
