import com.prism.music.PrismaLens
import com.prism.music.ui.screens.ArtistTransitionGeometry as Art
import com.prism.music.data.prefs.PrismGlassAppearance
import com.prism.music.data.prefs.LookValue
import kotlin.math.abs

/** Pure production functions; not a substitute for Compose/Android or audio-device tests. */
fun main() {
    var n = 0
    fun verify(test: Boolean) { check(test); n++ }
    verify(PrismaLens.WIDTH == 1.12f)
    verify(PrismaLens.HEIGHT == 1.42f)
    for (cell in listOf(75f, 80f, 90f, 100f, 120f, 200f)) {
        val w = PrismaLens.expandedWidth(cell,64f,1f)
        val h = PrismaLens.expandedHeight(cell,64f,1f)
        verify(w / h >= 1.35f - .0001f)
        verify(h > 64f)
        verify(PrismaLens.expandedWidth(cell,64f,0f) == cell-8f)
        verify(PrismaLens.expandedHeight(cell,64f,0f) == 54f)
        for (i in 0..100) {
            val e=i/100f
            verify(PrismaLens.expandedWidth(cell,64f,e) in (cell-8f)..(w+.0001f))
            verify(PrismaLens.expandedHeight(cell,64f,e) in 54f..(h+.0001f))
        }
    }
    for (i in 0..300) {
        val p = PrismaLens.position(i.toFloat(), 300f, 3)
        verify(p in 0f..2f)
        verify(PrismaLens.target(p,3) in 0..2)
    }
    verify(PrismaLens.target(PrismaLens.position(0f,300f,3),3)==0)
    verify(PrismaLens.target(PrismaLens.position(300f,300f,3),3)==2)
    for ((w,h) in listOf(1920 to 1080,1000 to 1000,1080 to 1920)) {
        for (screen in listOf(320f,360f,412f,840f)) {
            verify(abs(Art.seam(screen,w,h)/screen - h.toFloat()/w) < .0001f)
        }
    }
    // Higher content does not change the proportional artwork height. Status/header clearance wins on tiny photos.
    for (width in listOf(240f, 320f, 412f, 840f)) for (aspect in listOf(.35f,.76f,1f,1.5f,2.2f)) {
        val seam = width * aspect
        for (titleHeight in listOf(40f, 80f, 120f)) {
            val top = Art.titleTop(seam, titleHeight, 92f)
            verify(top >= 92f)
            verify(abs(top - maxOf(seam * .88f - titleHeight / 2f, 92f)) < .001f)
            if (seam * .88f - titleHeight/2f >= 92f) verify(top + titleHeight/2f < seam)
        }
    }
    for (i in 1..300) for (extent in listOf(.3f,.8f,1f,2f,5f)) {
        val (a,b,c,d) = Art.fadeStops(i/100f, extent)
        verify(a >= 0f && a < b && b < c && c < d && d <= 1f)
    }
    verify(com.prism.music.ui.screens.heroImageUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj") == "https://lh3.googleusercontent.com/abc=w1440")
    verify(com.prism.music.ui.screens.heroImageUrl("https://example.com/abc=w120-h120") == "https://example.com/abc=w120-h120")
    verify(com.prism.music.ui.screens.heroImageUrl("content://media/external/images/5") == "content://media/external/images/5")
    var oldM=0f; var oldS=0f
    for (i in 0..200) {
        val t=i/100f; val m=Art.moderate(t); val s=Art.strong(t)
        verify(m>=oldM && s>=oldS); verify(m in 0f..1f && s in 0f..1f); oldM=m; oldS=s
    }
    verify(Art.strong(1f)==1f); verify(Art.moderate(0.4f)==0f)
    for ((k,v) in PrismGlassAppearance.values) {
        val tagged = when(v) { "b:true" -> "b:1"; "b:false" -> "b:0"; else -> v }
        val value=LookValue.untag(tagged,tagged.first())
        check(value!=null) { k }; verify(LookValue.tag(value)==tagged)
    }
    verify(LookValue.untag("b:true",'b')==null)
    verify(LookValue.untag("f:NaN",'f')==null)
    println("Passed $n assertions: lens geometry, monotone blur ramps, hero geometry, native appearance value round trips, higher-title clearance and ordered fade stops")
}
