package com.prism.music

import com.prism.music.data.FavoriteArtist
import com.prism.music.data.foryou.ReleaseRadar
import com.prism.music.data.innertube.InnerTubeException
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.model.ArtistPage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * I346: a look round the listener's artists asks for up to 200 pages, one after the other. Once YouTube refused, it asked
 * for every one of them all the same, stayed due, and began again at the next look at Home. Made-up artists, no network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ReleaseRadarRefusedTest {
    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c get() = made.value
    private val asked = ArrayList<String>()
    private var answer: (Int) -> Throwable? = { null }

    @After fun close() = made.closeAfterTest()

    private fun radar() = ReleaseRadar(c, 0) { id ->
        asked += id
        answer(asked.size)?.let { throw it }
        ArtistPage(id, "Artist $id", null, null, null, emptyList(), null, null)
    }

    private fun star(n: Int) = c.artistPrefs.star((1..n).map { FavoriteArtist("UC$it", "Artist $it", null, 1L) })
    private fun hoursLater(hours: Int) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("release_radar", android.content.Context.MODE_PRIVATE)
        prefs.edit().putLong("refused_at", prefs.getLong("refused_at", 0) - hours * 3_600_000L).commit()
    }

    @Test fun aRefusalEndsTheLookAndPrismRestsForHours() = runBlocking {
        star(12)
        answer = { if (it > 2) YouTubeRefusedException(429) else null }
        val r = radar()
        assertTrue(r.due())
        assertEquals("not one to try again in half a minute", 0, r.refresh(minHours = 12))
        assertEquals("nothing after the refusal", 3, asked.size)
        assertFalse("not due at the next look at Home", r.due())
        assertEquals(0, radar().refresh(minHours = 12))
        assertEquals("nor by itself", 3, asked.size)
        // The listener's own "look now" is always tried, up to the refusal.
        answer = { YouTubeRefusedException(429) }
        r.refresh()
        assertEquals(4, asked.size)
        // Hours later, the whole look.
        hoursLater(hours = 6)
        answer = { null }
        assertTrue(r.due())
        r.refresh(minHours = 12)
        assertEquals(16, asked.size)
        assertFalse("looked: not due for three days", r.due())
    }

    @Test fun oneArtistsRefusedPageDoesntEndTheLook() = runBlocking {
        star(5)
        // The last one's page too: that's still a whole look, not one to begin again.
        answer = { if (it == 2 || it == 5) InnerTubeException("YouTube Music returned HTTP 403", 403) else null }
        val r = radar()
        r.refresh(minHours = 12)
        assertEquals(5, asked.size)
        assertFalse(r.due())
        hoursLater(hours = 7)
        assertFalse("done for three days", r.due())
    }

    @Test fun offlineItStaysDueAsBefore() = runBlocking {
        star(4)
        answer = { java.io.IOException("offline") }
        val r = radar()
        assertEquals(-1, r.refresh(minHours = 12))
        assertEquals(4, asked.size)
        assertTrue(r.due())
    }
}
