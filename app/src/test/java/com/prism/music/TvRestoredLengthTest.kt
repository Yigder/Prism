package com.prism.music

import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.Song
import com.prism.music.playback.withLength
import com.prism.music.ui.tv.tvNow
import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.9.2: a song restored after a restart read "3:43 / 0:00" on the TV until it was played. */
class TvRestoredLengthTest {
    private fun now(song: Song) = tvNow(song, false, 223_000, 0, false, false, 0, false, null)

    @Test fun aLengthThatIsntKnownIsntShownAsNothingLong() {
        assertEquals("", now(Song("a", "Song", durationSec = 0)).total)
        assertEquals("4:05", now(Song("a", "Song", durationSec = 245)).total)
    }

    @Test fun theSavedQueueKeepsTheLengthThePlayerRead() {
        fun json(s: Song) = InnerTube.json.encodeToString(Song.serializer(), s)
        fun read(j: String?) = InnerTube.json.decodeFromString(Song.serializer(), j!!).durationSec
        assertEquals(245, read(withLength(json(Song("a", "Song", durationSec = 0)), 245_300)))
        // Its own length stays; an unread one changes nothing.
        assertEquals(200, read(withLength(json(Song("a", "Song", durationSec = 200)), 245_300)))
        assertEquals(0, read(withLength(json(Song("a", "Song", durationSec = 0)), Long.MIN_VALUE + 1)))
    }
}
