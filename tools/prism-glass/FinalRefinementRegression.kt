import com.prism.music.ui.theme.GlassMaterialPolicy as G
import com.prism.music.data.prefs.PrismBackupPolicy as B
import com.prism.music.data.prefs.PrismGlassAppearance as D
import kotlin.math.abs
fun main() {
    var count = 0
    fun verify(value: Boolean) { check(value) { "Assertion ${count+1}" }; count++ }
    val steps = listOf(0f,.01f,.10f,.25f,.30f,.50f,.75f,.95f,1f)
    for (max in listOf(8f,20f,24f,25f,28f)) {
        for (fraction in steps) verify(abs(G.blurRadius(max,fraction)-max*fraction)<.00001f)
        verify(G.blurRadius(max,0f)==0f)
        verify(G.blurRadius(max,1f)==max)
    }
    for (start in listOf(1f,.7f,.4f,0f)) for (f in steps + steps.reversed()) verify(abs(G.remaining(start,f)-start*(1-f))<.00001f)
    verify(B.native(B.APP_ID,2,4,1)); verify(B.native(B.APP_ID,2,4,0)); verify(!B.native(B.APP_ID,2,5,0)); verify(!B.native(B.APP_ID,2,4,2)); verify(!B.native("com.prism.music",2,4,1)); verify(!B.native("",2,4,1))
    val visual = setOf("glass_blur","glass_frost","theme_mode","accent","home_layout","lyrics_style","player_layout")
    val known = visual + setOf("lossless","music_pitch","mix_seconds","onboarded","look_history","frosted_pages")
    visual.forEach { verify(!B.accepts(it,false,known,visual)); verify(B.accepts(it,true,known,visual)) }
    for (name in listOf("lossless","music_pitch","mix_seconds")) verify(B.accepts(name,false,known,visual))
    for (name in listOf("onboarded","look_history","frosted_pages","unknown")) for (native in listOf(false,true)) verify(!B.accepts(name,native,known,visual))
    verify(!B.validTagged("glass_blur","f:NaN")); verify(!B.validTagged("glass_blur","s:0")); verify(B.validTagged("glass_blur","f:0")); verify(!B.validTagged("lossless","b:yes"))
    verify(D.values["glass_blur"]=="f:0.2"); verify(D.values["glass_frost"]=="f:0.5"); verify(D.values["menu_tint"]=="f:0.7"); verify(D.values["menu_blur"]=="f:15.0"); verify(D.values["contrast_level"]=="s:STANDARD")
    D.values.forEach { (k,v) -> check(B.validTagged(k,v)) { "Invalid official default type: $k" }; count++ }
    verify("CURRENT_YEAR" !in D.values.getValue("home_layout")); verify(D.values.keys.none { it in setOf("cookie","visitor_data","account_email","onboarded") })
    println("Passed $count final-refinement assertions; ${D.values.size} official defaults type-checked")
}
