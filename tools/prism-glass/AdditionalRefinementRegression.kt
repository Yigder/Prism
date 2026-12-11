import com.prism.music.ui.theme.BackdropSamplingPolicy as B
import com.prism.music.ui.theme.GlassMaterialPolicy as G
import kotlin.math.abs

fun main() {
    var n = 0
    fun verify(ok: Boolean) { check(ok) { "assertion ${n+1}" }; n++ }
    for (w in listOf(4, 16, 40)) for (h in listOf(4, 16, 96)) {
        val grid = FloatArray(w*h) { if (it % w < w/2) 0f else 1f }
        verify(B.mean(grid,w,h,0f,0f,1f,1f) == .5f)
        verify(B.mean(grid,w,h,0f,0f,.5f,1f) == 0f)
        verify(B.mean(grid,w,h,.5f,0f,1f,1f) == 1f)
        verify(B.mean(grid,w,h,-1f,-1f,.5f,2f) == 0f)
        verify(B.mean(grid,w,h,.5f,0f,2f,2f) == 1f)
        verify(B.mean(grid,w,h,1f,0f,2f,1f) == null)
        verify(B.mean(grid,w,h,0f,0f,0f,1f) == null)
        var dark: Boolean? = null
        for (i in 1..1000) {
            val bright = i % 2 == 0
            val value = if (bright) B.mean(grid,w,h,.6f,.2f,.9f,.8f) else B.mean(grid,w,h,.1f,.2f,.4f,.8f)
            verify(value != null)
            dark = G.dark(value!!,dark)
            verify(dark == !bright)
        }
        for (v in listOf(0f,.2f,.35f,.6f,1f)) {
            val constant = FloatArray(w*h) { v }
            verify(abs(B.mean(constant,w,h,.17f,.19f,.81f,.97f)!! - v) < .0001f)
        }
    }
    verify(B.mean(floatArrayOf(Float.NaN),1,1,0f,0f,1f,1f) == null)
    verify(B.mean(floatArrayOf(-1f,2f),2,1,0f,0f,1f,1f) == .5f)
    verify(B.mean(floatArrayOf(1f),2,2,0f,0f,1f,1f) == null)
    verify(B.mean(floatArrayOf(1f),1,1,Float.NaN,0f,1f,1f) == null)
    println("Passed $n backdrop sampling and tone policy assertions")
}
