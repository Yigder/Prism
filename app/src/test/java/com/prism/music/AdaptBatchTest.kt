package com.prism.music

import androidx.media3.common.C
import androidx.media3.exoplayer.source.ShuffleOrder
import com.prism.music.data.foryou.RadioTopUp
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.QueueEdit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.2 (R1): a batch with an artist pushed down, one leaning towards a liked song, and the waiting songs put in order again. */
class AdaptBatchTest {
    private fun song(id: String, artist: String = "A$id") = Song(id, "Song $id", listOf(ArtistRef(artist)), durationSec = 200)
    private val rules = RadioTopUp.Rules(emptySet(), emptySet(), { false }, { true })
    private fun artists(list: List<Song>) = list.map { it.primaryArtist }
    private fun batch(songs: List<Song>, down: (Song) -> Int = { 0 }) = RadioTopUp.batch(emptyList(), songs, songRadio = true, rules, pushedDown = down)
    private fun noRow(list: List<Song>) = artists(list).zipWithNext().none { (a, b) -> a == b }

    /** X on every third place of the radio, 40 others. */
    private val radio = (0 until 60).map { if (it % 3 == 0) song("x$it", "X") else song("o$it", "O${it % 20}") }

    @Test fun anArtistJustPushedDownKeepsOneSongAtTheBack() {
        assertEquals("as it was", 3, artists(batch(radio)).count { it == "X" })
        val b = batch(radio) { if (it.primaryArtist == "X") 1 else 0 }
        assertEquals(listOf("X"), artists(b).filter { it == "X" })
        assertEquals("X", b.last().primaryArtist)
        assertEquals("no smaller", RadioTopUp.BATCH, b.size)
        assertTrue(noRow(b))
    }

    @Test fun furtherDownTheySitThisBatchOut() {
        val b = batch(radio) { if (it.primaryArtist == "X") 2 else 0 }
        assertTrue(b.none { it.primaryArtist == "X" })
        assertEquals(RadioTopUp.BATCH, b.size)
    }

    @Test fun aRadioWithNothingElseIsNeverEmptied() {
        val onlyX = (0 until 30).map { song("x$it", "X") }
        val was = batch(onlyX)
        assertTrue(was.isNotEmpty())
        assertEquals(was.map { it.id }.toSet(), batch(onlyX) { 5 }.map { it.id }.toSet())
        // Three others, the rest X: filled up with X as far as there are any.
        val few = onlyX + song("a") + song("b") + song("c")
        val b = batch(few) { if (it.primaryArtist == "X") 3 else 0 }
        assertEquals(setOf("Aa", "Ab", "Ac"), artists(b).take(3).toSet())
        assertTrue("some of X's behind them", b.size > 3)
    }

    @Test fun aBatchWithNobodyPushedDownIsTheBatchItWas() {
        assertEquals(RadioTopUp.batch(emptyList(), radio, true, rules), batch(radio) { if (it.id == "not here") 3 else 0 })
    }

    @Test fun noRepeatsPushesDownTheSameWay() = runBlocking {
        val none = RadioTopUp.NoRepeats({ false }, emptyList(), null, { emptyList() }, { emptyList() }, { null })
        val a = RadioTopUp.next(RadioTopUp.Page(radio, "more"), "seed", null, emptyList(), true, rules, noRepeats = none, pushedDown = { if (it.primaryArtist == "X") 2 else 0 })
        assertTrue(a.add.isNotEmpty() && a.add.none { it.primaryArtist == "X" })
        assertEquals("more", a.continuation)
    }

    @Test fun aLikeBringsAFewSongsNearItAndTheRadioGoesOn() {
        val page = RadioTopUp.Page((0 until 50).map { song("r$it", "R${it % 25}") }, "more")
        val near = listOf(song("l0", "Liked"), song("l1", "Liked"), song("l2", "Liked"), song("gone", "N"), song("r30", "R5"), song("n1"), song("n2"), song("n3"))
        val out = RadioTopUp.leaning(page, near) { it.id != "gone" }
        val b = batch(out.songs)
        val ours = near.map { it.id }.toSet()
        assertEquals("five at most, two by one artist, none that can't play", listOf("l0", "l1", "r30", "n1", "n2"), b.map { it.id }.filter { it in ours })
        assertEquals("spread over the batch", listOf(1, 6, 11, 16, 21), b.indices.filter { b[it].id in ours })
        assertEquals("the radio's own page follows", "more", out.continuation)
        assertEquals("no song twice", out.songs.size, out.songs.map { it.id }.toSet().size)
        assertEquals("nothing near it: the radio as it was", page.songs, RadioTopUp.leaning(page, near) { false }.songs)
    }

    // --- The songs waiting

    private fun back(names: String, down: Map<String, Int>, after: String? = null): String {
        val a = names.split(' ')
        val order = QueueEdit.pushedBack(a, a.map { down[it] ?: 0 }, after)
        assertEquals("every song once", a.indices.toList(), order.sorted())
        return order.joinToString(" ") { a[it] }
    }

    @Test fun theWaitingSongsPushedDownGoBehindTheOthers() {
        assertEquals("b c d e f x", back("x b c d e f", mapOf("x" to 1)))
        assertEquals("a b c d x", back("a x b c d", mapOf("x" to 1)))
        assertEquals("most pushed down last", "a b x y", back("y a x b", mapOf("x" to 1, "y" to 2)))
        assertEquals("not in a row at the end", "a b c d x e x", back("x a b x c d e", mapOf("x" to 1)))
        assertEquals("nobody", "a x b", back("a x b", emptyMap()))
        assertEquals("everybody", "x y x", back("x y x", mapOf("x" to 1, "y" to 2)))
    }

    @Test fun takingAnArtistOutDoesntLeaveTwoOfAnotherInARow() {
        assertEquals("b a c a x", back("a x a b c", mapOf("x" to 1), after = "a"))
    }

    @Test fun askedAgainTheOrderStays() {
        val a = "x a b x c d e x f".split(' ')
        val level = { n: List<String> -> n.map { if (it == "x") 1 else 0 } }
        val once = QueueEdit.pushedBack(a, level(a)).map { a[it] }
        assertEquals(once, QueueEdit.pushedBack(once, level(once)).map { once[it] })
    }

    private fun ShuffleOrder.list(): List<Int> =
        generateSequence(getFirstIndex().takeIf { it != C.INDEX_UNSET }) { getNextIndex(it).takeIf { n -> n != C.INDEX_UNSET } }.toList()

    @Test fun shuffledOnlyThoseSongsChangePlaces() {
        val order = HistoryShuffleOrder(intArrayOf(2, 0, 4, 1, 3, 5)) { 0 }
        // Playing 0; 4, 3 and 5 are Prism's, 1 is the listener's own between them.
        assertEquals(listOf(2, 0, 3, 1, 5, 4), order.dealt(listOf(4, 3, 5), listOf(3, 5, 4)).list())
        assertEquals(2, order.dealt(listOf(4, 3, 5), listOf(3, 5, 4)).getPreviousIndex(0))
        for (bad in listOf(listOf(3, 5), listOf(3, 5, 1), listOf(3, 3, 4))) assertEquals(order.list(), order.dealt(listOf(4, 3, 5), bad).list())
        assertEquals(order.list(), order.dealt(listOf(4, 9), listOf(9, 4)).list())
    }
}
