import com.prism.music.ui.theme.AdaptivePlayerPolicy as T
import kotlin.math.abs

fun main() {
    var assertions = 0
    fun verify(value: Boolean) { check(value) { "Tablet workspace assertion ${assertions + 1}" }; assertions++ }
    for (width in 760..2400 step 4) {
        val w = width.toFloat()
        val side = T.playerWidth(w)
        val peek = T.slidingWorkspace(w, 1f, 1f)
        verify(abs(peek.playerShift - (side + 8f - 52f)) < .001f)
        verify(abs(peek.leading - (side + 8f)) < .001f)
        verify(abs(peek.trailing - 52f) < .001f)
        verify(T.slidingWorkspace(w, 0f, 1f).playerShift == 0f)
        verify(T.slidingWorkspace(w, 1f, 0f).trailing == 0f)
        for (a in -1..11) for (p in -1..11) {
            val g = T.slidingWorkspace(w, a / 10f, p / 10f)
            verify(g.leading in 0f..side+8f && g.trailing in 0f..side+8f)
            verify(g.playerShift >= 0f && g.playerShift <= side+8f)
            verify(w - g.leading - g.trailing - 16f >= 400f)
            val mini = T.compressedPlayerWidth(side, a/10f)
            val slots = T.bottomSlots(w-g.leading-16f, mini, true)
            verify(slots.nav >= 0f && slots.mini >= 0f)
            verify(slots.stacked || abs(slots.nav+slots.mini+slots.gap-(w-g.leading-16f))<.002f)
            verify(T.contentInset(w-g.leading-g.trailing) in 16f..24f)
            verify(T.bottomRoom(w-g.leading,mini,true,p/10f) in 80f..148f)
        }
    }
    for (w in 600..1000) {
        verify(abs(T.portraitSettingsWidth(w.toFloat())-w*.8f)<.001f)
        val s = T.bottomSlots(w-16f,w*.34f,true)
        verify(!s.stacked && s.nav >= 280f)
    }
    verify(T.immersiveDragProgress(1f, 300f, 600f) == .5f)
    verify(T.immersiveDragProgress(.5f, 300f, 600f) == 0f)
    println("Passed $assertions complete tablet geometry assertions (pure Kotlin; not rendered UI tests)")
}
