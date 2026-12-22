package com.prism.music

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.HistoryPause
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ShuffleOrderPick
import com.prism.music.playback.FreshShuffle
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.playback.leanShuffleFresh
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.random.Random

/**
 * 1.9.2, "Fresh first": songs heard in the last few days lean toward the end of a shuffle. It never leaves a song out,
 * leaves short lists and lists with no history plain, holds for a long list that arrives in pieces, and "Any order" (as
 * Prism comes) touches nothing.
 */
@RunWith(RobolectricTestRunner::class)
class FreshShuffleTest {
    private val now = 1_000_000_000_000L
    private val day = 24L * 60 * 60 * 1000
    private val songs = (0 until 40).toList()

    private fun order(heard: Map<Int, Long>, seed: Int, list: List<Int> = songs) = FreshShuffle.order(list, { heard[it] ?: 0L }, now, Random(seed))

    @Test fun songsHeardLatelyLandLateOverManyOrders() {
        val recent = (0 until 10).associateWith { now - 60_000L }
        var places = 0
        var early = 0
        for (seed in 0 until 500) {
            val out = order(recent, seed)
            assertEquals("nothing left out or doubled", songs, out.sorted())
            out.forEachIndexed { at, s -> if (s in recent) { places += at; if (at < songs.size * 2 / 3) early++ } }
        }
        // Of 0..39 a plain shuffle's mean place is 19.5.
        assertTrue("recent songs land late: ${places / 5000.0}", places / 5000.0 > 27)
        assertTrue("it leans, it never bans: one still comes early now and then", early > 0)
    }

    @Test fun theLongerAgoTheLessItLeans() {
        fun mean(age: Long): Double {
            val heard = (0 until 10).associateWith { now - age }
            return (0 until 500).sumOf { seed -> order(heard, seed).withIndex().filter { it.value in heard }.sumOf { it.index } } / 5000.0
        }
        assertTrue(mean(0) > mean(2 * day + day / 2))
        // Older than the window: plain again.
        val old = (0 until 10).associateWith { now - FreshShuffle.WINDOW_MS - 1 }
        for (seed in 0 until 20) assertEquals(order(emptyMap(), seed), order(old, seed))
    }

    @Test fun aShortListAndAListWithNoHistoryStayPlain() {
        val short = (0 until FreshShuffle.MIN_SONGS - 1).toList()
        for (seed in 0 until 50) assertEquals(order(emptyMap(), seed, short), order(mapOf(0 to now, 1 to now), seed, short))
        // No history: a plain random order, every song in front now and then.
        val fronts = (0 until 2000).map { order(emptyMap(), it).first() }.toSet()
        assertEquals(songs.toSet(), fronts)
        assertEquals(emptyList<Int>(), order(emptyMap(), 1, emptyList()))
    }

    // ---- on a real player ----

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer

    private val opening = (0 until 30).map { Song("a$it", "Song $it") }
    private val pages = listOf((0 until 400).map { Song("b$it", "Song b$it") }, (0 until 70).map { Song("c$it", "Song c$it") })
    private val all = opening + pages.flatten()
    private val heard = all.filterIndexed { i, _ -> i % 5 == 0 }.map { it.id }.toSet()
    private val playlist = QueueSource(QueueKind.PLAYLIST, "A long playlist")

    private fun settled(until: (AppSettings) -> Boolean) = runBlocking { withTimeout(10_000) { c.settings.flow.first(until) } }

    /** Lets what's been handed to the main thread and to background threads finish. */
    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(600) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("never happened: $what")
    }

    private fun comingFromNow(): List<String> {
        val t = player.currentTimeline
        val out = ArrayList<String>()
        var i = player.currentMediaItemIndex
        while (i != C.INDEX_UNSET && out.size < t.windowCount) {
            out += player.getMediaItemAt(i).mediaId
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return out
    }

    /** Where the recently heard songs sit among what's to come, 0 (next) to 1 (last). */
    private fun whereHeardSit(): Double {
        val coming = comingFromNow().drop(1)
        return coming.withIndex().filter { it.value in heard }.map { it.index.toDouble() / coming.size }.average()
    }

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        settled { it.behavior.shuffleOrder == ShuffleOrderPick.ANY }
        runBlocking { for (s in all.filter { it.id in heard }) c.library.recordPlayed(s) }
        player = ExoPlayer.Builder(app).build()
        player.setShuffleOrder(HistoryShuffleOrder(IntArray(0)) { player.currentMediaItemIndex })
        c.player.testPlayer = player
        c.queue.smartShuffle.value = false
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        player.release()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun playTheLongList() {
        val left = ArrayList(pages)
        c.player.playQueue(opening, 0, playlist, shuffle = true, rest = { left.removeFirstOrNull() })
        waitFor("the whole list") { player.mediaItemCount == all.size && !c.queue.filling }
    }

    @Test fun freshFirstHoldsForAListThatFillsInPieces() {
        c.settings.setShuffleOrder(ShuffleOrderPick.FRESH)
        settled { it.behavior.shuffleOrder == ShuffleOrderPick.FRESH }
        playTheLongList()
        // A plain shuffle puts them around the middle (0.5).
        waitFor("the lean") { whereHeardSit() > 0.68 }
        assertEquals("every song, once", all.map { it.id }.sorted(), comingFromNow().sorted())
    }

    @Test fun pausedHistoryMeansAPlainShuffle() {
        c.settings.setShuffleOrder(ShuffleOrderPick.FRESH)
        settled { it.behavior.shuffleOrder == ShuffleOrderPick.FRESH }
        assertTrue(FreshShuffle.on(c))
        c.settings.setHistoryPausedUntil(HistoryPause.FOREVER)
        settled { it.behavior.historyPausedUntil == HistoryPause.FOREVER }
        waitFor("off while paused") { !FreshShuffle.on(c) }
    }

    @Test fun anyOrderLeavesTheOrderAsItIs() {
        playTheLongList()
        val before = comingFromNow()
        runBlocking { player.leanShuffleFresh(c) }
        assertEquals(before, comingFromNow())
        assertTrue("plain shuffle: ${whereHeardSit()}", whereHeardSit() in 0.35..0.65)
    }
}
