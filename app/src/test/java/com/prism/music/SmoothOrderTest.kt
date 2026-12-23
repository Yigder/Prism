package com.prism.music

import com.prism.music.data.SmoothOrder
import com.prism.music.playback.DjFlow
import com.prism.music.playback.DjTrack
import com.prism.music.playback.MusicKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/** F15 (1.9.2): a whole playlist in a smooth order. */
class SmoothOrderTest {
    /** [n] songs of every key, tempo and loudness; every [skip]th one not scanned. */
    private fun songs(n: Int, skip: Int = 0): List<Pair<Int, DjTrack?>> {
        val r = java.util.Random(7)
        return (0 until n).map { i ->
            i to if (skip > 0 && i % skip == 0) null
            else DjTrack("s$i", MusicKey(r.nextInt(12), r.nextBoolean(), 0.2f), 70.0 + r.nextInt(100), -20f + r.nextInt(15), "a${r.nextInt(30)}")
        }
    }

    private fun order(list: List<Pair<Int, DjTrack?>>, flow: DjFlow) = runBlocking { SmoothOrder.order(list, flow) { it.second } }

    @Test fun `every song exactly once, the unscanned ones last in their order`() {
        val list = songs(130, skip = 10)
        for (flow in DjFlow.entries) {
            val out = order(list, flow)
            assertEquals(list.map { it.first }, out.map { it.first }.sorted())
            assertEquals(list.filter { it.second == null }.map { it.first }, out.takeLast(13).map { it.first })
        }
    }

    @Test fun `the same list gives the same order`() {
        for (flow in DjFlow.entries) assertEquals(order(songs(200), flow), order(songs(200), flow))
    }

    @Test fun `build up rises and wind down falls across stretches`() {
        val list = songs(400)
        fun loudness(part: List<Pair<Int, DjTrack?>>) = part.map { it.second!!.loudness!!.toDouble() }.average()
        val up = order(list, DjFlow.BUILD)
        assertTrue(loudness(up.take(100)) + 3 < loudness(up.takeLast(100)))
        val down = order(list, DjFlow.WIND_DOWN)
        assertTrue(loudness(down.take(100)) > loudness(down.takeLast(100)) + 3)
    }

    // The printed times are what matter (the A16 is several times slower than a build PC); the limit catches a runaway.
    @Test fun `500 and 2,000 songs stay quick`() {
        order(songs(500), DjFlow.STEADY)
        for (n in listOf(500, 2_000)) for (flow in DjFlow.entries) {
            val list = songs(n)
            val ms = measureTimeMillis { order(list, flow) }
            println("SmoothOrder: $n songs, $flow: $ms ms")
            assertTrue("$n songs took $ms ms", ms < 4_000)
        }
    }
}
