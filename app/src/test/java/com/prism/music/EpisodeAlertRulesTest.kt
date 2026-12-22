package com.prism.music

import com.prism.music.data.AlertShow
import com.prism.music.data.EpisodeAlertRules
import com.prism.music.data.ListedEpisode
import com.prism.music.data.ShowNews
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.9.2: what "New episodes" counts as new, and how its one notification reads. */
class EpisodeAlertRulesTest {
    private val day = EpisodeAlertRules.GRACE_MS
    private val then = 100 * day
    private val now = then + day
    private fun ep(id: String, at: Long? = null) = ListedEpisode(id, "Episode $id", at)
    private val old = ep("a", then - 10 * day)
    private val looked = AlertShow("Show", then, listOf("a"))

    private fun fresh(show: AlertShow, listed: List<ListedEpisode>, dated: Boolean = true) =
        EpisodeAlertRules.look(show, listed, now, dated).second.map { it.id }

    @Test fun theFirstLookOnlyRemembers() {
        val (after, fresh) = EpisodeAlertRules.look(AlertShow("Show"), listOf(ep("b", then), old), now, dated = true)
        assertEquals(emptyList<ListedEpisode>(), fresh)
        assertEquals(AlertShow("Show", now, listOf("b", "a")), after)
    }

    @Test fun aNewEpisodeIsNewOnce() {
        val (after, fresh) = EpisodeAlertRules.look(looked, listOf(ep("b", then + 5), old), now, dated = true)
        assertEquals(listOf("b"), fresh.map { it.id })
        assertEquals(emptyList<ListedEpisode>(), EpisodeAlertRules.look(after, listOf(ep("b", then + 5), old), now + day, dated = true).second)
    }

    @Test fun anOldEpisodePublishedAgainUnderANewIdIsNot() {
        assertEquals(emptyList<String>(), fresh(looked, listOf(ep("a2", then - 10 * day), old)))
        assertEquals(emptyList<String>(), fresh(looked, listOf(ep("undated"), old)))
    }

    @Test fun aFeedWhoseIdsAllChangeGivesNothing() {
        assertEquals(emptyList<String>(), fresh(looked, listOf(ep("x", then + 5), ep("y", then + 4))))
        assertEquals(emptyList<String>(), fresh(looked, listOf(ep("x"), ep("y")), dated = false))
    }

    @Test fun aPageThatReadsAsEmptyForgetsNothing() {
        assertEquals(looked, EpisodeAlertRules.look(looked, emptyList(), now, dated = true).first)
    }

    @Test fun withoutDatesTheEpisodesAboveTheNewestSeenAreNew() {
        // "z" is an old one from further down the list, not seen before.
        assertEquals(listOf("c", "b"), fresh(looked, listOf(ep("c"), ep("b"), ep("a"), ep("z")), dated = false))
    }

    @Test fun theSeenListIsBounded() {
        val many = (1..EpisodeAlertRules.SEEN_MAX + 50).map { ep("n$it") }
        assertEquals(EpisodeAlertRules.SEEN_MAX, EpisodeAlertRules.look(looked, many, now, dated = true).first.seen.size)
    }

    @Test fun aShowThatFailsDoesNotStopTheOthersAndAGoneOneIsForgotten() = runBlocking {
        val shows = mapOf("bad" to looked, "gone" to looked, "off" to looked, "good" to looked.copy(name = "Good"))
        val stored = mutableMapOf<String, AlertShow>()
        val forgotten = mutableListOf<String>()
        val news = EpisodeAlertRules.check(
            shows, now, dated = { true },
            fetch = { id ->
                when (id) {
                    "bad" -> throw java.io.IOException("down")
                    "gone" -> null
                    else -> listOf(ep("b", then + 5), old)
                }
            },
            // "off" was switched off while it was being read.
            store = { id, show -> (id != "off").also { if (it) stored[id] = show } },
            forget = { forgotten += it },
        )
        assertEquals(listOf("good"), news.map { it.id })
        assertEquals(setOf("good"), stored.keys)
        assertEquals(listOf("gone"), forgotten)
    }

    @Test fun oneNotificationForACheck() {
        val count = { n: Int -> "$n new episodes" }
        assertNull(EpisodeAlertRules.notice(emptyList(), count))
        val one = EpisodeAlertRules.notice(listOf(ShowNews("rss:1 2", "Show", listOf(ep("b")))), count)!!
        assertEquals("Show" to "Episode b", one.title to one.text)
        assertEquals("prism://podcast?id=rss%3A1+2", one.link)
        val two = EpisodeAlertRules.notice(listOf(ShowNews("s", "Show", listOf(ep("b"), ep("c")))), count)!!
        assertEquals("2 new episodes" to "Show", two.title to two.text)
        assertEquals("prism://podcast?id=s", two.link)
        val shows = EpisodeAlertRules.notice(listOf(ShowNews("s", "Show", listOf(ep("b"), ep("c"))), ShowNews("t", "Other", listOf(ep("d")))), count)!!
        assertEquals("3 new episodes" to "Show, Other", shows.title to shows.text)
        assertEquals("prism://podcasts", shows.link)
    }
}
