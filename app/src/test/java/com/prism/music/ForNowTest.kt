package com.prism.music

import com.prism.music.data.foryou.ForNow
import com.prism.music.data.foryou.ForNow.Play
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** 1.9.2 R5: what goes in Home's "For now" row, with the time and the zone given to it. */
class ForNowTest {
    private val zone = ZoneId.of("America/New_York")

    private fun at(text: String, z: ZoneId = zone) = LocalDateTime.parse(text).atZone(z).toInstant().toEpochMilli()
    private fun song(id: String, artist: String = "artist $id") = Song(id, "Song $id", listOf(ArtistRef(artist, null)), durationSec = 200)

    /** [each] plays of [s] at each of [times]. */
    private fun plays(vararg times: String, s: Song = song("a"), each: Int = 1, heard: Long = 180_000) =
        times.flatMap { t -> List(each) { Play(s, at(t) + it, heard) } }

    private fun ids(plays: List<Play>, now: String, seconds: Int = 10, keep: (Song) -> Boolean = { true }) =
        ForNow.pick(plays, at(now), zone, seconds, keep).map { it.id }

    /** Wednesday 13 May 2026, 08:00. */
    private val now = "2026-05-13T08:00"
    private val mornings = arrayOf("2026-05-06T08:10", "2026-05-07T07:30", "2026-05-08T08:40")

    @Test fun onlyPlaysNearThisTimeOfDayCount() {
        val near = plays(*mornings, s = song("near"), each = 5)
        val late = plays("2026-05-06T09:45", "2026-05-07T17:00", "2026-05-08T06:15", s = song("far"), each = 9)
        assertEquals(listOf("near"), ids(near + late, now))
    }

    @Test fun theWindowGoesAcrossMidnightAndTakesTheDayItBelongsTo() {
        // Saturday 00:30: 23:30 on a Friday night is Saturday's; 23:30 on a Thursday night is Friday's, a weekday.
        val saturdayNights = plays("2026-05-01T23:30", "2026-05-09T01:40", "2026-04-25T00:10", s = song("weekend"), each = 5)
        val fridays = plays("2026-04-30T23:30", "2026-05-07T23:30", "2026-05-14T23:30", s = song("weekday"), each = 5)
        assertEquals(listOf("weekend"), ids(saturdayNights + fridays, "2026-05-16T00:30"))
    }

    @Test fun weekdaysAndWeekendsAreApartAndTheSameWeekdayCountsMore() {
        val weekend = plays("2026-05-02T08:00", "2026-05-03T08:00", "2026-05-09T08:00", s = song("weekend"), each = 9)
        assertEquals(emptyList<String>(), ids(weekend, now))
        // The same number of plays about as old: Wednesday's go before Thursday's.
        val wednesdays = plays("2026-04-22T08:00", "2026-04-29T08:00", "2026-05-06T08:00", s = song("wed"), each = 3)
        val thursdays = plays("2026-04-23T08:00", "2026-04-30T08:00", "2026-05-07T08:00", s = song("thu"), each = 3)
        assertEquals(listOf("wed", "thu"), ids(weekend + thursdays + wednesdays, now))
    }

    @Test fun recentWeeksCountMoreThanOldOnes() {
        val old = plays("2026-02-03T08:00", "2026-02-04T08:00", "2026-02-05T08:00", s = song("old"), each = 8)
        val new = plays(*mornings, s = song("new"), each = 4)
        assertEquals(listOf("new", "old"), ids(old + new, now))
    }

    @Test fun aChangeOfTheClocksDoesNotMoveAHabit() {
        // Sunday 15 March 2026, a week after New York's clocks went forward. 06:45 before the change is 75 minutes early on
        // the clock on the wall (but 135 minutes by UTC).
        val before = plays("2026-02-28T06:45", "2026-03-01T06:45", "2026-03-07T06:45", each = 5)
        assertEquals(listOf("a"), ids(before, "2026-03-15T08:00"))
    }

    @Test fun tooLittleToGoOnShowsNothing() {
        assertEquals("14 plays", emptyList<String>(), ids(plays(*mornings, each = 4) + plays("2026-05-05T08:00", each = 2), now))
    }

    @Test fun fifteenPlaysOnTwoDaysAreNotEnough() {
        assertEquals(emptyList<String>(), ids(plays("2026-05-06T08:00", "2026-05-07T08:00", each = 10), now))
        assertEquals(listOf("a"), ids(plays(*mornings, each = 5), now))
    }

    @Test fun atMostTwoSongsOfAnArtistAndTwelveSongs() {
        val one = (1..4).flatMap { plays(*mornings, s = song("x$it", "Same"), each = 6 - it) }
        val others = (1..20).flatMap { plays(mornings[0], s = song("o$it")) }
        val row = ids(one + others, now)
        assertEquals(12, row.size)
        assertEquals(listOf("x1", "x2"), row.filter { it.startsWith("x") })
    }

    @Test fun aPlaySkippedAtOnceDoesNotCount() {
        val skipped = plays(*mornings, s = song("skipped"), each = 9, heard = 3_000)
        val heard = plays(*mornings, s = song("heard"), each = 5)
        assertEquals(listOf("heard"), ids(skipped + heard, now))
        assertEquals("count everything still drops an instant skip", listOf("heard"), ids(skipped + heard, now, seconds = 0))
        assertEquals(emptyList<String>(), ids(skipped, now, seconds = 0))
        assertEquals("a longer rule", emptyList<String>(), ids(plays(*mornings, each = 9, heard = 20_000), now, seconds = 30))
    }

    @Test fun whatIsLeftOutNeitherShowsNorCounts() {
        val out = plays(*mornings, s = song("out"), each = 9)
        val some = plays(*mornings, s = song("in"), each = 4)
        assertEquals(emptyList<String>(), ids(out + some, now, keep = { it.id != "out" }))
        assertEquals(listOf("out", "in"), ids(out + some, now))
    }

    @Test fun whatCannotBePlayedNowStillCountsButIsNotInTheRow() {
        val all = plays(*mornings, s = song("away"), each = 5) + plays(mornings[0], s = song("here"))
        assertEquals(listOf("here"), ForNow.pick(all, at(now), zone, playable = { it.id == "here" }).map { it.id })
    }
}
