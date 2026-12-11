import com.prism.music.PrismChromeGeometry as C
import com.prism.music.ui.theme.GlassMaterialPolicy as G
import com.prism.music.ui.theme.ScrollOpticsPolicy as S
import com.prism.music.data.prefs.PrismGlassAppearance as D
import com.prism.music.data.prefs.PrismBackupPolicy as B
import kotlin.math.abs

fun main() {
    var n=0
    fun verify(ok:Boolean) { check(ok) { "assertion ${n+1}" }; n++ }
    fun near(a:Float,b:Float)=abs(a-b)<.002f
    for (w in listOf(240f,280f,360f,412f,720f,840f)) for (c in listOf(0f,.1f,.5f,.72f,1f)) for (m in listOf(0f,.01f,.1f,.25f,.5f,.75f,1f)) {
        val start=C.bounds(w,c,0f,m)
        var lastNav=start.navWidth; var lastField=0f
        for (i in 0..1000) {
            val s=i/1000f
            val g=C.bounds(w,c,s,m)
            verify(g.navWidth<=lastNav+.001f)
            verify(g.searchWidth>=lastField-.001f)
            verify(g.navWidth+g.searchWidth<=w-72f+.001f)
            verify(g.miniX>=0f && g.miniWidth>0f && g.miniX+g.miniWidth<=w+.001f)
            if (m>0f && g.miniY+g.miniHeight>g.height-64f+.001f) {
                verify(g.searchWidth<=.001f && g.miniX>=g.navWidth+7.99f)
            }
            if (m==0f && i>0) verify(g.searchWidth>0f && near(g.height,64f))
            verify(g==C.bounds(w,c,s,m)) // direct function, same point on reversal
            lastNav=g.navWidth;lastField=g.searchWidth
        }
        verify(near(lastNav,0f));verify(near(lastField,w-72f))
        verify(C.bounds(w,c,1f,m)==C.bounds(w,0f,1f,m))
    }
    val samples=listOf(0f to 0f,.25f to 3f,.5f to 10f,.75f to 20f,1f to 28f)
    for ((p,r) in samples) verify(near(S.heroBlur(p),r))
    for (height in listOf(0f,100f,400f,1000f,2000f)) {
        var lastBlur=0f;var lastFade=0f
        for (i in 0..1000) {
            val p=S.heroProgress(i*height/1000f,height);val blur=S.heroBlur(p);val fade=S.topFade(p)
            verify(blur>=lastBlur-.001f && blur<=28f)
            verify(fade>=lastFade-.001f && fade<=1f)
            verify(S.heroBlur(p)==blur)
            lastBlur=blur;lastFade=fade
        }
        verify(S.heroProgress(-50f,height)==0f)
        if(height>0f) verify(S.heroProgress(height,height)==1f)
    }
    verify(S.heroProgress(Float.NaN,200f)==0f);verify(S.heroProgress(20f,Float.NaN)==0f)
    for ((x,a) in listOf(0f to 0f,.30f to .12f,.65f to .45f,1f to .8f)) verify(near(S.bottomOpacity(x),a))
    for (h in listOf(64f,128f)) for (inset in listOf(0f,24f,40f)) for (session in listOf(false,true)) {
        verify(near(S.bottomHeight(h,inset,session),h+inset+60f+if(session)42f else 0f))
    }
    for (clear in listOf(false,true)) for (dark in listOf(false,true)) {
        val e=G.edges(dark,clear)
        verify(near(G.calibratedHighlight(e.specular,.65f),e.specular));verify(near(G.calibratedHighlight(e.rim,.65f),e.rim))
        verify(G.calibratedHighlight(e.rim,0f)==0f);verify(e.outline<.4f);verify(e.sides<=.1f)
        for (p in listOf(0f,.25f,.30f,.5f,.75f,1f)) verify(near(G.blurRadius(if(clear)8f else 24f,p),(if(clear)8f else 24f)*p))
    }
    verify(D.values["glass_frost"]=="f:0.5");verify(D.values["glass_blur"]=="f:0.2")
    verify(D.values["menu_tint"]=="f:0.7");verify(D.values["menu_blur"]=="f:15.0");verify(D.values["contrast_level"]=="s:STANDARD")
    verify(B.native(B.APP_ID,2,6,1));verify(!B.native("com.prism.music",2,6,1))
    val known=setOf("glass_blur","glass_frost","glass_wash","glass_highlights")
    for(k in known) {verify(!B.accepts(k,false,known,known));verify(B.accepts(k,true,known,known))}
    println("Passed $n Build 6 geometry, optics, scroll and compatibility assertions")
}
