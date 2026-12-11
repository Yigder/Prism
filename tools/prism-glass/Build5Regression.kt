import com.prism.music.ui.theme.GlassMaterialPolicy as G
import com.prism.music.data.prefs.PrismBackupPolicy as B
import com.prism.music.data.prefs.PrismGlassAppearance as D
import kotlin.math.abs
fun main() {
    var count = 0
    fun verify(value: Boolean) { check(value) { "Assertion ${count+1}" }; count++ }
    val known = setOf("glass_wash", "glass_highlights", "home_header")
    known.forEach { name ->
        verify(B.accepts(name,true,known,known)); verify(!B.accepts(name,false,known,known))
    }
    verify(B.native(B.APP_ID,2,5,1)); verify(B.native(B.APP_ID,2,4,1))
    verify(B.validTagged("home_header", "s:TITLE_ONLY"))
    for (name in listOf("glass_wash", "glass_highlights")) {
        verify(B.validTagged(name,D.values.getValue(name)))
        verify(!B.validTagged(name,"f:NaN")); verify(!B.validTagged(name,"s:0"))
    }
    verify(D.values["glass_wash"]=="f:0.5"); verify(D.values["glass_highlights"]=="f:0.4")
    verify(D.values["home_header"]=="s:GREETING")
    for (lens in listOf(false,true)) {
        var prior=0f
        for (i in 0..1000) {
            val alpha=G.washAlpha(i/1000f,lens)
            verify(alpha in 0f..0.66f); verify(alpha>=prior); prior=alpha
        }
        verify(abs(G.washAlpha(Float.NaN,lens)-G.washAlpha(.50f,lens))<.0001f)
    }
    for (base in listOf(.25f,.32f,.34f,.40f,.44f)) {
        var prior=0f
        verify(G.specular(base,0f)==0f)
        for (i in 0..1000) {
            val spec=G.specular(base,i/1000f)
            verify(spec in 0f..1f); verify(spec>=prior); prior=spec
        }
        verify(G.specular(base,.65f)>base)
    }
    verify(G.blurRadius(25f,0f)==0f)
    verify(G.washAlpha(0f,false)==0f)
    verify(G.washAlpha(0f,true)>0f) // Resting selection remains discernible independently of wash.
    println("Passed $count Build 5 material/default/backup assertions")
}
