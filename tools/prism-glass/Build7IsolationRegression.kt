import com.prism.music.data.prefs.PrismGlassDefaults as D
import com.prism.music.data.prefs.PrismGlassAppearance as A
import com.prism.music.data.prefs.PrismBackupPolicy as B
import com.prism.music.data.prefs.PrismPortablePolicy as P
import com.prism.music.ui.theme.GlassMaterialPolicy as G
import kotlin.math.abs
fun main(){
    var count=0
    fun checkThat(value:Boolean){check(value){"Assertion ${count+1}"};count++}
    fun near(a:Float,b:Float)=abs(a-b)<.00001f
    val expected=mapOf("glass_frost" to .5f,"glass_blur" to .2f,"glass_wash" to .5f,"glass_highlights" to .4f,"glass_shadow" to .6f)
    checkThat(D.values==expected)
    for((key,default) in expected){
        val range=if(key=="glass_frost")2f else 1f
        val position=D.marker(default,0f,range)
        checkThat(A.values[key]=="f:$default")
        checkThat(B.validTagged(key,"f:$default"))
        checkThat(P.accepts(key,"f:$default",true))
        checkThat(!P.accepts(key,"f:$default",false))
        checkThat(near(position,default/range))
        for(i in 0..1000){val thumb=i*range/1000f;checkThat(D.marker(default,0f,range)==position);checkThat(D.marker(thumb,0f,range) in 0f..1f)}
    }
    checkThat(D.marker(.5f,0f,2f)==.25f)
    checkThat(D.marker(Float.NaN,0f,1f)==0f)
    checkThat(D.marker(.5f,0f,0f)==0f)
    checkThat(near(G.shadowAlpha(D.SHADOW,0f),.18f))
    checkThat(near(G.shadowAlpha(D.SHADOW,1f),.09f))
    checkThat(near(G.shadowAlpha(Float.NaN,0f),.18f))
    checkThat(G.blurRadius(24f,0f)==0f)
    checkThat(near(G.blurRadius(24f,Float.NaN),4.8f))
    checkThat(A.values["menu_tint"]=="f:0.7" && A.values["menu_blur"]=="f:15.0" && A.values["contrast_level"]=="s:STANDARD")
    println("Passed $count glass default, fixed marker, zero-blur, shadow and backup-policy assertions")
}
