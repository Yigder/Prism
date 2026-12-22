package com.prism.music

import com.prism.music.data.foryou.SessionTaste
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.9.2 (R1): what a session makes of the artists skipped and the song liked. */
class SessionTasteTest {
    private var time = 1_000L
    private var on = true
    private val taste = SessionTaste(on = { on }, now = { time })
    private fun song(id: String, artist: String = "X") = Song(id, "Song $id", listOf(ArtistRef(artist)), durationSec = 200)

    @Test fun twoSkipsPushAnArtistDownAndEachFurtherOneMore() {
        val next = song("next")
        taste.skipped(song("a"))
        assertEquals("one skip is the song", 0, taste.pushedDown(next))
        assertEquals(0, taste.version)
        taste.skipped(song("b", " x "))
        assertEquals("the same artist however it's written", 1, taste.pushedDown(next))
        taste.skipped(song("c"))
        assertEquals(2, taste.pushedDown(next))
        assertEquals("nobody else", 0, taste.pushedDown(song("other", "Y")))
        assertEquals(2, taste.version)
    }

    @Test fun theSameSongSkippedTwiceIsOneSkip() {
        taste.skipped(song("a")); taste.skipped(song("a"))
        assertEquals(0, taste.pushedDown(song("next")))
    }

    @Test fun hearingOneThroughALikeOrPickingOneTakesItBack() {
        val ways: List<(Song) -> Unit> = listOf(taste::heardThrough, taste::liked, taste::chosen)
        for (way in ways) {
            taste.skipped(song("a")); taste.skipped(song("b")); taste.skipped(song("c"))
            val was = taste.version
            way(song("d"))
            assertEquals(0, taste.pushedDown(song("next")))
            assertNotEquals("the waiting songs are looked at again", was, taste.version)
        }
    }

    @Test fun aSessionIsForgottenAfterHoursOfNothingAndWithTheSwitchOff() {
        taste.skipped(song("a")); taste.skipped(song("b"))
        time += SessionTaste.IDLE_MS
        assertEquals(0, taste.pushedDown(song("next")))
        taste.skipped(song("c"))
        assertEquals("starts over", 0, taste.pushedDown(song("next")))
        taste.skipped(song("d"))
        assertEquals(1, taste.pushedDown(song("next")))
        on = false
        assertEquals(0, taste.pushedDown(song("next")))
        taste.liked(song("e"))
        assertNull(taste.near(setOf("e")))
        on = true
        assertEquals("nothing noted before comes back", 0, taste.pushedDown(song("next")))
    }

    @Test fun aLikeCountsForOneBatchOfItsOwnQueue() {
        val a = song("a")
        taste.liked(a)
        assertNull("liked elsewhere", taste.near(setOf("z")))
        assertEquals(a, taste.near(setOf("a", "z")))
        taste.unliked(a)
        assertNull(taste.near(setOf("a")))
        taste.liked(a)
        val b = song("b", "Y")
        taste.liked(b)
        taste.followed(a)
        assertEquals("a later like isn't followed yet", b, taste.near(setOf("a", "b")))
        taste.followed(b)
        assertNull(taste.near(setOf("a", "b")))
    }

    @Test fun aSongWithNoArtistPushesNobodyDown() {
        val blank = Song("a", "x"); val other = Song("b", "y")
        taste.skipped(blank); taste.skipped(other)
        assertEquals(0, taste.pushedDown(Song("c", "z")))
    }
}
