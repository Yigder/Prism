package com.prism.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.random.Random

class DesktopWorkspaceRegressionTest {
    @Test fun adjacentPanesNeverOverlapDuringResize() {
        for (w in listOf(420f,680f,900f,1280f,1920f,3840f)) for (e in 0..20) for (p in 0..20) {
            val s = DesktopWorkspacePolicy.geometry(w, 264f, e/20f, 320f, p/20f, 0f)
            assertTrue(s.left >= 0 && s.center >= 1 && s.right >= 0)
            assertTrue(kotlin.math.abs(s.centerEnd + s.rightGap + s.right - w) <= 1.01f)
            assertEquals(s.right,s.player)
        }
    }
    @Test fun editsPreserveExactActiveIndex() {
        val q=listOf("same","other","same","next")
        val moved=DesktopQueuePolicy.move(q,2,0,3)
        assertEquals(1,moved.index);assertEquals("same",moved.queue[moved.index])
        val removed=DesktopQueuePolicy.removeUpcoming(q,2,0)
        assertEquals(1,removed.index);assertEquals("same",removed.queue[removed.index])
        assertEquals(DesktopQueuePolicy.Edit(q,2),DesktopQueuePolicy.removeUpcoming(q,2,2))
        assertEquals(q+"last",DesktopQueuePolicy.append(q,2,"last").queue)
        val shuffled=DesktopQueuePolicy.shuffleUpcoming(q,1,Random(1))
        assertEquals(q.take(2),shuffled.queue.take(2));assertEquals(q.drop(2).sorted(),shuffled.queue.drop(2).sorted())
    }
}
