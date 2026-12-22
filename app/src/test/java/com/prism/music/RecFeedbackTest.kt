package com.prism.music

import com.prism.music.data.foryou.RecFeedback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the listener made of Prism's suggestions (1.7.9): skips keep songs out a while, a full listen lets them back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecFeedbackTest {
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun skipsAndListens() {
        val fb = RecFeedback(app).apply { clear() }
        fb.skipped("new", "Artist")
        assertTrue("a new song skipped once is out", fb.turnedDown("new", known = false))
        fb.skipped("fav", "Artist")
        assertFalse("a song you know needs two skips", fb.turnedDown("fav", known = true))
        fb.skipped("fav", "Artist")
        assertTrue(fb.turnedDown("fav", known = true))
        fb.heard("fav", "Artist")
        assertFalse("heard through, it's welcome again", fb.turnedDown("fav", known = true))
        // Kept across a restart.
        assertTrue(RecFeedback(app).turnedDown("new", known = false))
    }

    @Test fun servedAndDoubt() {
        val fb = RecFeedback(app).apply { clear() }
        fb.served(listOf("a", "b"))
        assertEquals(0, fb.servedDaysAgo("a"))
        assertEquals(null, fb.servedDaysAgo("z"))
        assertEquals(setOf("a", "b"), fb.servedOn(0))
        assertEquals(0.0, fb.artistDoubt("Someone"), 1e-9)
        repeat(6) { fb.skipped("s$it", "Someone") }
        assertTrue("an artist whose suggestions get skipped counts for less", fb.artistDoubt("someone") > 0.4)
        fb.clear()
        assertFalse(fb.turnedDown("s1", known = false))
        assertEquals(null, fb.servedDaysAgo("a"))
    }

    private val day = 86_400_000L

    @Test fun theSwipeFeedRemembersForThirtyDaysAndClearingForgets() {
        val fb = RecFeedback(app).apply { clear() }
        val now = System.currentTimeMillis()
        fb.feedShown("yesterday", now - day)
        fb.feedShown("old", now - 31 * day)
        assertEquals(setOf("yesterday"), fb.feedSeen(now).keys)
        assertEquals("kept across a restart", setOf("yesterday"), RecFeedback(app).feedSeen(now).keys)
        assertTrue(fb.feedSeen(now + 30 * day).isEmpty())
        // Dropped from the file, not only passed over.
        assertFalse(app.getSharedPreferences("for_you_feedback", 0).getString("state", "")!!.contains("\"old\""))
        fb.clear()
        assertTrue(fb.feedSeen().isEmpty())
        assertTrue(RecFeedback(app).feedSeen().isEmpty())
    }

    @Test fun theSwipeFeedMemoryHasATopNumberAndTheNewestStay() {
        val now = System.currentTimeMillis()
        val full = (0..RecFeedback.MAX_FEED).joinToString(",") { "\"k$it\":${now - 1000 - it}" }
        app.getSharedPreferences("for_you_feedback", 0).edit().putString("state", "{\"feed\":{$full}}").commit()
        val fb = RecFeedback(app)
        fb.feedShown("new", now)
        val kept = fb.feedSeen(now)
        assertEquals(RecFeedback.MAX_FEED, kept.size)
        assertTrue("new" in kept && "k0" in kept)
        assertFalse("the longest ago goes", "k${RecFeedback.MAX_FEED}" in kept)
    }

    @Test fun aBrokenOrMissingFileReadsAsEmpty() {
        val prefs = app.getSharedPreferences("for_you_feedback", 0)
        prefs.edit().clear().commit()
        assertTrue(RecFeedback(app).feedSeen().isEmpty())
        prefs.edit().putString("state", "{\"feed\":[oh no").commit()
        val fb = RecFeedback(app)
        assertTrue(fb.feedSeen().isEmpty())
        fb.feedShown("a")
        assertEquals(setOf("a"), RecFeedback(app).feedSeen().keys)
    }
}
