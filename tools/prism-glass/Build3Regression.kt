import com.prism.music.playback.SongAdjustment
import com.prism.music.playback.adjustmentKey
import com.prism.music.ui.screens.ArtistTransitionGeometry as Art

fun main() {
    var n = 0
    fun verify(value: Boolean) { check(value) { "assertion ${n+1}" }; n++ }
    val normal = SongAdjustment.NORMAL
    for (speed in 10..40) for (pitch in -12..12) {
        val a = SongAdjustment(speed / 20f, pitch)
        verify(SongAdjustment.decode(a.encoded()) == a)
        verify(SongAdjustment.permitsOverlap(a, normal) == a.normal)
        verify(SongAdjustment.permitsOverlap(normal, a) == a.normal)
        verify(a.copy(speed = 1f).pitch == pitch)
        verify(a.copy(pitch = 0).speed == a.speed)
    }
    for (bad in listOf(null, "", "NaN:0", "Infinity:0", "0.4:1", "2.1:0", "1:13", "1:-13", "1:0:0", "garbage")) verify(SongAdjustment.decode(bad) == normal)
    val keys = listOf(adjustmentKey("same", false,false,false,false), adjustmentKey("same",true,false,false,false), adjustmentKey("same",false,true,false,false))
    verify(keys.toSet().size == 3 && keys.none { it == null })
    verify(adjustmentKey("same",false,false,true,false) == null)
    verify(adjustmentKey("same",false,false,false,true) == null)
    verify(adjustmentKey("",false,false,false,false) == null)
    verify(Art.ARTIST_HEIGHT_RATIO > 1f && Art.ALBUM_HEIGHT_RATIO == 1f)
    for (i in 0..1000) {
        val x = i/1000f
        verify(Art.moderate(x) in 0f..1f && Art.strong(x) in 0f..1f)
        if (i>0) verify(Art.moderate(x)>=Art.moderate((i-1)/1000f) && Art.strong(x)>=Art.strong((i-1)/1000f))
    }
    verify(Art.strong(1f) > .999f)
    println("Passed $n Build 3 pure assertions (adjustment codec, identities, overlap gate and blur ramp)")
}
