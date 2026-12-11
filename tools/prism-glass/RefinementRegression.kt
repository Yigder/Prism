import com.prism.music.ui.theme.GlassMaterialPolicy as P

fun main() {
    var n = 0
    fun verify(ok: Boolean) { check(ok) { "assertion ${n + 1}" }; n++ }
    verify(P.dark(0f, null)); verify(!P.dark(1f, null))
    for (i in 28..41) {
        verify(P.dark(i/100f, true)); verify(!P.dark(i/100f, false))
    }
    var dark = false
    repeat(100) { for (i in 28..41) { dark=P.dark(i/100f,dark); verify(!dark) } }
    dark=P.dark(.26f,dark); verify(dark)
    repeat(100) { for (i in 28..41) { dark=P.dark(i/100f,dark); verify(dark) } }
    verify(!P.dark(.43f,dark))
    for (window in listOf(400f, 800f, 1600f)) for (height in listOf(100f, window/2, window)) {
        verify(P.sheetExposure(window,window,height)==0f)
        verify(P.sheetExposure(window,window-height,height)==1f)
        var previous=1f
        for (i in 0..1000) {
            val value=P.sheetExposure(window,window-height+height*i/1000f,height)
            verify(value in 0f..1f && value <= previous+.00001f)
            previous=value
        }
        verify(P.sheetExposure(window,window+10,height)==0f)
    }
    verify(P.sheetExposure(100f,10f,0f)==0f)
    verify(P.sheetExposure(100f,Float.NaN,10f)==0f)
    println("Passed $n refinement policy assertions (luminance hysteresis and sheet exposure)")
}
