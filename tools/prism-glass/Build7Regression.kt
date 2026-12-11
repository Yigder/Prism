import com.prism.music.ui.theme.GlassMaterialPolicy as G
import com.prism.music.ui.theme.PrismMotionPolicy as M
import com.prism.music.data.prefs.PrismGlassAppearance as D
import com.prism.music.data.prefs.PrismBackupPolicy as B
import kotlin.math.abs
fun main() {
    var count=0
    fun verify(ok:Boolean) { check(ok) { "Build 7 assertion ${count+1}" }; count++ }
    fun near(a:Float,b:Float)=abs(a-b)<.00001f
    for ((tone,max) in listOf(0f to .30f, .5f to .225f, 1f to .15f)) {
        verify(near(G.shadowAlpha(0f,tone),0f));verify(near(G.shadowAlpha(.4f,tone),max*.4f));verify(near(G.shadowAlpha(1f,tone),max))
        var last=0f
        for(i in 0..1000){val a=G.shadowAlpha(i/1000f,tone);verify(a>=last-.00001f && a<=max+.00001f);last=a}
    }
    verify(near(G.shadowAlpha(Float.NaN,0f),.18f));verify(near(G.shadowAlpha(-1f,1f),0f));verify(near(G.shadowAlpha(2f,1f),.15f))
    verify(D.values["glass_shadow"]=="f:0.6");verify(D.values.size==194)
    verify(B.validTagged("glass_shadow","f:0.4"));verify(!B.validTagged("glass_shadow","f:NaN"));verify(!B.validTagged("glass_shadow","s:0.4"))
    val known=setOf("glass_shadow")
    verify(B.native(B.APP_ID,2,7,1));verify(B.accepts("glass_shadow",true,known,known));verify(!B.accepts("glass_shadow",false,known,known))
    verify(near(M.width(76f,224f,0f),76f));verify(near(M.width(76f,224f,1f),224f))
    var previous=76f
    for(i in 0..1000){val p=i/1000f;val w=M.width(76f,224f,p);verify(w>=previous-.001f);verify(near(w,M.width(76f,224f,p)));verify(M.labelAlpha(p) in 0f..1f);previous=w}
    verify(M.labelAlpha(0f)==0f);verify(near(M.labelAlpha(1f),1f))
    verify(G.blurRadius(24f,0f)==0f);verify(G.blurRadius(8f,0f)==0f)
    println("Passed $count Build 7 shadow, preference and motion assertions")
}
