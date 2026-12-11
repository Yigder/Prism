package com.prism.desktop
import com.prism.desktop.audio.mixCrossfade
import com.prism.music.data.prefs.CrossfadeCurve
import kotlin.test.*
class DesktopCrossfadeCurveTest {
    @Test fun everyCurveUsesOriginalPrismGainLawAcrossChunks() {
        for(curve in CrossfadeCurve.entries) {
            val frames=257
            val a=FloatArray(frames*2){if(it%2==0).4f else .2f}
            val b=FloatArray(frames*2){if(it%2==0)-.2f else .3f}
            mixCrossfade(a,b,frames,0,frames.toLong(),curve)
            for(i in 0 until frames) {
                val (incoming,outgoing)=curve.gains(i.toFloat()/(frames-1))
                assertEquals(.4f*outgoing-.2f*incoming,a[i*2],.0001f)
                assertEquals(.2f*outgoing+.3f*incoming,a[i*2+1],.0001f)
            }
        }
    }
}
