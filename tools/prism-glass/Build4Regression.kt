import com.prism.music.ui.screens.ArtistTransitionGeometry as A
import com.prism.music.ui.theme.GlassMaterialPolicy as G
fun main() {
    var count=0
    fun verify(ok:Boolean) { check(ok) { "Assertion ${count+1}" }; count++ }
    for (density in listOf(1f, 2f, 2.625f, 3f, 4f)) for (heroDp in listOf(100f, 320f, 412f, 850f)) for (headerDp in listOf(0f, 5f, 10f, 32f, 100f, 280f, 400f, 520f, 1000f)) {
        val hero=heroDp*density; val header=headerDp*density; val guard=10f*density
        val end=A.fadeEnd(hero,header,guard)
        verify(end >= 0f && end <= header && end <= hero*1.3f)
        if(header>guard) verify(end <= header-guard)
        var prior=0f
        for (y in 0..header.toInt()) {
            val alpha=A.fadeOpacity(y.toFloat(),hero,header,guard)
            verify(alpha in 0f..1f && alpha>=prior-.00001f)
            if(y>=end) verify(alpha==1f)
            prior=alpha
        }
        // Terminal-pixel compositing reference, independent of artwork and theme color.
        val alpha=A.fadeOpacity(header,hero,header,guard)
        for(bg in listOf(0,25,128,220,255)) for(art in listOf(0,123,255)) verify((art*(1-alpha)+bg*alpha).toInt()==bg)
    }
    verify(A.fadeEnd(Float.NaN,100f,10f)==0f)
    verify(A.fadeEnd(100f,0f,10f)==0f)
    verify(A.fadeEnd(100f,5f,10f)==0f)
    verify(G.dark(.1f,null) && !G.dark(.9f,null))
    println("Passed $count Build 4 geometry / reference alpha / luminance assertions")
}
