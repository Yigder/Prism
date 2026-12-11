import com.prism.desktop.DesktopLyrics
import com.prism.music.data.prefs.PrismPortablePolicy as P
import com.prism.music.playback.SongAdjustment
fun main(){
    var n=0
    fun verify(value:Boolean){check(value){"Assertion ${n+1}"};n++}
    val l=DesktopLyrics(DesktopLyrics.parse("[00:05.0][00:15.500]One\n[00:20.12]Two\n[00:65.00]Invalid"),null)
    verify(l.lines.map { it.ms }==listOf(5000L,15500L,20120L))
    for(ms in 0L..25000L step 10)verify(l.indexAt(ms)==l.lines.indexOfLast{it.ms<=ms})
    for(i in 0..100){val v="f:${i/100f}";verify(P.accepts("glass_blur",v,true));verify(!P.accepts("glass_blur",v,false));verify(P.accepts("glass_shadow",v,true))}
    for(k in listOf("cookie","visitor_data","auth_user","look_code","nav_style","player_layout","desktopPanelWidth","onboarded"))verify(!P.accepts(k,"s:secret",true))
    for(k in listOf("local:C:/private.mp3","ytm:short","ytm:../abcde123","upload:abcdefghijk"))verify(!P.songKey(k))
    verify(P.songKey("ytm:abcdefghijk"));verify(!P.accepts("glass_blur","f:NaN",true))
    for(pitch in -12..12)for(speed in 5..20)verify(SongAdjustment.decode("${speed/10f}:$pitch").encoded()=="${speed/10f}:$pitch")
    println("Passed $n portable preference and lyrics assertions")
}
