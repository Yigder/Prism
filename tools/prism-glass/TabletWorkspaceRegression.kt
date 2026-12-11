import com.prism.music.ui.theme.AdaptivePlayerPolicy as T
import com.prism.music.PrismaLens as L
import kotlin.math.abs
fun main() {
    var count = 0
    fun verify(ok: Boolean) { check(ok) { "Tablet assertion ${count+1}" }; count++ }
    for (w in 320..2200 step 4) {
        val width = w.toFloat()
        val p = T.playerWidth(width)
        val s = T.headerSlots(width,p,true)
        verify(s.nav in 0f..width && s.mini in 0f..width)
        verify(s.stacked || abs(s.nav+s.mini+s.gap-width)<.001f)
        verify(!s.stacked || s.nav==width)
        verify(T.headerSlots(width,p,false).nav==width)
        for (i in -10..110) {
            val f = i/100f
            val h = T.paneVisibleHeight(700f,52f,f)
            verify(h in 52f..700f)
            verify(T.workspaceHeaderRoom(width,p,true,f) in 68f..128f)
            if (!s.stacked) verify(T.workspaceHeaderRoom(width,p,true,f)==68f)
            val cell = (s.nav-92f).coerceAtLeast(60f)/3f
            verify(L.expandedWidth(cell,52f,f)>0f && L.expandedHeight(cell,52f,f)>0f)
        }
        verify(T.paneVisibleHeight(700f,52f,0f)==52f)
        verify(T.paneVisibleHeight(700f,52f,1f)==700f)
    }
    println("Passed $count tablet workspace geometry assertions (pure Kotlin; not UI tests)")
}
