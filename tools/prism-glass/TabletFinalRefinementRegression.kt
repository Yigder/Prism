import com.prism.music.ui.theme.AdaptivePlayerPolicy as T
import kotlin.math.abs

fun main() {
    var n = 0
    fun verify(ok: Boolean) { check(ok) { "Final tablet geometry assertion ${n+1}" }; n++ }
    for (width in 760..2200 step 4) {
        val w = width.toFloat()
        val side = T.playerWidth(w)
        verify(side == T.accountWidth(w))
        verify(abs(T.compressedPlayerWidth(side, 1f) / side - .70f) < .001f)
        verify(T.compressedPlayerWidth(side, 0f) == side)
        for (a in -1..11) for (p in -1..11) {
            val (left, right) = T.sideProgress(a/10f, p/10f)
            verify(left in 0f..1f && right in 0f..1f)
            verify(left + right <= 1.00001f)
            val insets = T.paneInsets(w,a/10f,p/10f)
            verify(insets.leading >= 8f && insets.trailing >= 8f)
            verify(w - insets.leading - insets.trailing >= w - side - 24.001f)
            val mini = T.compressedPlayerWidth(side,left)
            verify(mini in side*.6999f..side)
            val header = T.headerSlots(w-insets.leading-8f,mini,true)
            verify(header.nav>=0f && header.mini>=0f)
            verify(T.compactCollectionPlay(w-insets.leading-insets.trailing) in 100f..140f)
        }
        for (h in 480..1200 step 40) {
            val hero = T.cinematicHeight(w-side,h.toFloat())
            verify(hero >= 1f && hero <= h*.94f+.001f)
        }
    }
    verify(T.immersiveDragProgress(1f,0f,300f)==1f)
    verify(T.immersiveDragProgress(1f,150f,300f)==.5f)
    verify(T.immersiveDragProgress(1f,400f,300f)==0f)
    verify(T.immersiveDragProgress(1f,-100f,300f)==1f)
    println("Passed $n final tablet geometry assertions (pure Kotlin; not rendered UI tests)")
}
