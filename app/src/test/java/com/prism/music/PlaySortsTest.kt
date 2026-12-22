package com.prism.music

import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.PlayData
import com.prism.music.data.PlaySorts
import com.prism.music.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 1.9.2: a playlist sorted by "Least played" and "Not played lately". */
@RunWith(RobolectricTestRunner::class)
class PlaySortsTest {
    // In the playlist's order: often, never, once long ago, once lately, never, skipped (heard, no counted play).
    private val list = listOf("often", "never1", "old", "new", "never2", "skipped")
    private val data = PlayData(
        plays = mapOf("often" to 9, "old" to 1, "new" to 1),
        lastAt = mapOf("often" to 500L, "old" to 100L, "new" to 900L, "skipped" to 300L),
    )

    @Test fun leastPlayedPutsNeverPlayedFirstAndKeepsTheListsOrderOnTies() =
        assertEquals(listOf("never1", "never2", "skipped", "old", "new", "often"), PlaySorts.leastPlayed(list, { it }, data))

    @Test fun notPlayedLatelyPutsNeverPlayedFirstThenTheLongestUnheard() =
        assertEquals(listOf("never1", "never2", "old", "skipped", "often", "new"), PlaySorts.notPlayedLately(list, { it }, data))

    @Test fun withNoHistoryTheListStaysAsItIs() {
        assertEquals(list, PlaySorts.leastPlayed(list, { it }, PlayData()))
        assertEquals(list, PlaySorts.notPlayedLately(list, { it }, PlayData()))
    }

    @Test fun theLibraryKnowsWhatWasPlayed() = runBlocking {
        val library = ApplicationProvider.getApplicationContext<PrismApp>().container.library
        val before = System.currentTimeMillis()
        library.recordPlayed(Song("played", "Played"))
        assertTrue((library.playData().lastAt["played"] ?: 0L) >= before)
        assertEquals(setOf("played"), library.playedSince(before - 1).keys)
        assertTrue(library.playedSince(System.currentTimeMillis() + 1).isEmpty())
    }
}
