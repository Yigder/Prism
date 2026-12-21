package com.prism.music.data.stream

import com.prism.music.core.MemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** I430: how many refusals move a song and a network on ([VisitorRefusals]), and for how long ([WayMemory]). */
class VisitorRefusalsTest {
    private var now = 1_000_000_000L
    private val v = VisitorRefusals { now }

    @Test fun aSongMovesOnAfterThreeVisitorsInARow() {
        assertEquals(listOf(true, true, false, false), List(4) { v.askAgain("a") })
        assertTrue("another song has its own", v.askAgain("b"))
        now += VisitorRefusals.SONG_MS + 1
        assertTrue("later it starts over", v.askAgain("a"))
        v.askAgain("a"); v.anotherNetwork()
        assertTrue("so it does on another network", v.askAgain("a"))
    }

    @Test fun aNetworkIsCountedBySeveralSongsWithinTheHour() {
        repeat(5) { v.leftDirect("net", "a") }
        v.leftDirect("net", "b")
        assertFalse("one song often isn't several", v.networkRefuses("net"))
        v.leftDirect("net", "c")
        assertTrue(v.networkRefuses("net"))
        assertFalse(v.networkRefuses("other"))
        now += VisitorRefusals.NETWORK_MS + 1
        assertFalse(v.networkRefuses("net"))
    }

    @Test fun aRefusedVisitorIsKnownUntilItsTheOnlyOne() {
        assertFalse(v.isRefused(null))
        v.refuse("x")
        assertTrue(v.isRefused("x"))
        v.allow("x")
        assertFalse(v.isRefused("x"))
    }

    @Test fun aKeptWayRunsOutHoweverOftenItPlays() {
        val store = MemoryStore()
        val way = StreamWay(StreamWay.NEWPIPE, ipv4 = false)
        val m = WayMemory(store, now = { now })
        m.worked("net", way)
        repeat(5) { now += 60 * 60_000L; m.worked("net", way) }
        assertEquals(way, m.get("net"))
        assertEquals("after a restart too", way, WayMemory(store, now = { now }).get("net"))
        now += 60 * 60_000L + 1
        assertNull("the usual way gets another try", m.get("net"))
        assertTrue("and it's gone from the store: ${store.all()}", store.all().isEmpty())
    }

    @Test fun whatOneRefusalLeftBehindInAnEarlierVersionIsntBelieved() {
        val store = MemoryStore(mapOf("a" to "NewPipe|0|$now", "b" to "visionOS|4|$now"))
        val m = WayMemory(store, now = { now })
        assertNull(m.get("a"))
        assertEquals("a way as quick stays", StreamWay(StreamWay.DIRECT, ipv4 = true), m.get("b"))
    }
}
