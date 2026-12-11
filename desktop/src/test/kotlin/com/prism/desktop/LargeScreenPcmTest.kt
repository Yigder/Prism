package com.prism.desktop

import com.prism.desktop.audio.PcmTail
import com.prism.desktop.audio.mixEqualPower
import com.prism.desktop.audio.sourcePosition
import kotlin.math.sqrt
import kotlin.test.*

class LargeScreenPcmTest {
    @Test fun tailPreservesStereoOrderAcrossWrapAndOverflow() {
        for (capacity in listOf(0,1,3,7,32,128)) {
            val tail=PcmTail(capacity); val actual=mutableListOf<Float>(); var position=0
            val emit: (FloatArray,Int,Int)->Unit={a,off,n->repeat(n*2){actual.add(a[off*2+it])}}
            for (n in listOf(1,3,2,31,5,128,4,0,63)) {
                val src=FloatArray(n*2){(position++).toFloat()};tail.append(src,n,emit)
                assertTrue(tail.frames<=capacity)
            }
            tail.drain(emit=emit);assertEquals(List(position){it.toFloat()},actual);assertEquals(0,tail.frames)
        }
    }
    @Test fun overlapEndpointsAndChunkContinuity() {
        val out=FloatArray(2002){if(it%2==0) .5f else -.5f};val incoming=FloatArray(2002){if(it%2==0) -.25f else .25f}
        val all=out.copyOf();mixEqualPower(all,incoming,1001,0,1001)
        assertEquals(.5f,all[0],1e-6f);assertEquals(-.25f,all[2000],1e-6f)
        assertEquals((.25/sqrt(2.0)).toFloat(),all[1000],1e-6f)
        var offset=0
        while(offset<1001){val n=minOf(173,1001-offset);val a=out.copyOfRange(offset*2,(offset+n)*2);val b=incoming.copyOfRange(offset*2,(offset+n)*2);mixEqualPower(a,b,n,offset.toLong(),1001);assertContentEquals(all.copyOfRange(offset*2,(offset+n)*2),a);offset+=n}
    }
    @Test fun clockUsesConsumedNotQueuedFrames() {
        assertEquals(1.5,sourcePosition(1.5,100,100,1.25,10.0),1e-8)
        assertEquals(2.75,sourcePosition(1.5,48100,100,1.25,10.0),1e-8)
        assertEquals(10.0,sourcePosition(1.5,960100,100,1.25,10.0),1e-8)
    }
    @Test fun contentPaneGeometry() {
        for(w in 600..2400 step 7){val s=LargePanePolicy.sidebarWidth(w.toFloat());val p=LargePanePolicy.panelWidth(w.toFloat());val d=LargePanePolicy.dockFraction(w.toFloat(),s,p);assertTrue(s in 240f..300f);assertTrue(d in 0f..1f);assertTrue(LargePanePolicy.mainWidth(w.toFloat(),s,p*d)>=0f)}
        assertFalse(LargePanePolicy.sideCollection(699f,true));assertTrue(LargePanePolicy.sideCollection(700f,true))
        assertEquals(440f,LargePanePolicy.heroHeight(1000f,800f,1f,true),.001f)
        assertEquals(400f,LargePanePolicy.heroHeight(400f,800f,1f,false),.001f)
    }
}
