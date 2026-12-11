import com.prism.music.ui.theme.AdaptivePlayerPolicy as T
import com.prism.desktop.LargePanePolicy as W
import kotlin.math.abs

fun main() {
    var n=0
    fun verify(ok:Boolean) { check(ok) { "Adaptive geometry assertion ${n+1}" }; n++ }
    verify(!T.tablet(400,860));verify(!T.tablet(960,420));verify(!T.tablet(700,900));verify(T.tablet(760,900));verify(T.tablet(1280,800))
    for (width in 760..2200 step 4) {
        val w=width.toFloat(); val player=T.playerWidth(w);val account=T.accountWidth(w)
        verify(player in 240f..440f);verify(account == player)
        for (i in 0..100) {
            val p=i/100f;val main=w-player*(1f-p)-account*p
            verify(main>=480f-1e-3f)
            verify(abs(main-(w-account*p-player*(1f-p)))<.001f)
            val room=T.topRoom(main-24f,p);verify(room in 72f..138f)
            verify(T.collectionHeader(main) in 112f..280f)
            verify(T.cinematicHeight(main,800f)<=minOf(main*1.12f,752f)+.001f)
        }
    }
    for(width in 420..2400 step 3) {
        val w=width.toFloat()
        for(left in listOf(0f,76f,264f,300f)) {
            val player=W.playerWidth(w,left,300f);val docked=W.dockedWidth(w,left,player)
            verify(player>=1f && player<=w-left+.001f);verify(docked in 0f..player)
            for (i in 0..20) {
                val p=i/20f;val main=W.mainWidth(w,left,docked*p)
                verify(main>=0f && main<=w+.001f)
                if(w-left>=320f)verify(main>=320f-.001f)
            }
        }
    }
    println("Passed $n adaptive pane/hero/toolbar geometry assertions (pure Kotlin; not UI tests)")
}
