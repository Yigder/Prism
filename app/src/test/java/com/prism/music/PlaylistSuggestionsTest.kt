package com.prism.music

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.LocalRadio
import com.prism.music.data.foryou.MixMaker
import com.prism.music.data.foryou.PlaylistSuggestions
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Related
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

/** 1.9.2 R6 (#880): which songs a playlist is offered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaylistSuggestionsTest {
    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    @org.junit.After fun close() = made.closeAfterTest()

    private fun song(id: String, title: String = "Song $id", artist: String = "Artist $id", explicit: Boolean = false) =
        Song(id, title, listOf(ArtistRef(artist)), durationSec = 200, explicit = explicit)

    private class Fake(var radio: List<Song>, var fails: Boolean = false) : MixMaker.Sources {
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        override suspend fun radio(seed: Song): List<Song> {
            asked.add(seed.id)
            if (fails) throw java.io.IOException("no answer")
            return radio
        }
        override suspend fun related(seed: Song): Related {
            if (fails) throw java.io.IOException("no answer")
            return Related(emptyList(), emptyList())
        }
        override suspend fun artistTop(artist: ArtistItem): List<Song> = emptyList()
    }

    private fun store(fake: Fake) = c.forYou.suggestions.also { it.sources = { fake } }
    private fun ask(s: PlaylistSuggestions, id: String, list: List<Song>, round: Int = 0) =
        kotlinx.coroutines.runBlocking { s.ask(id, list, round) }

    private val playlist = (1..40).map { song("p$it") }

    @Test fun seedsAreSpreadOverThePlaylistAndMoveOnAtARefresh() {
        val first = PlaylistSuggestions.seeds(playlist, 0)
        assertEquals(4, first.size)
        for (q in 0..3) assertTrue("one out of quarter $q", playlist.indexOf(first[q]) in q * 10 until (q + 1) * 10)
        assertTrue(PlaylistSuggestions.seeds(playlist, 1).none { it in first })
        assertEquals(playlist.take(3), PlaylistSuggestions.seeds(playlist.take(3), 5))
        val phoneFile = song("local:1")
        assertEquals(listOf("p1"), PlaylistSuggestions.seeds(listOf(phoneFile, song("p1")), 0).map { it.id })
    }

    @Test fun nothingThePlaylistHoldsNothingRefusedNothingBlocked() {
        val list = listOf(song("p1", "Glass Tide", "Mira Vale"), song("p2", "Harbor", "Mira Vale"))
        val again = song("other", "Glass Tide (Remastered)", "Mira Vale")
        val blocked = song("b", artist = "Blocked Band")
        val notForMe = song("n")
        val disliked = song("d")
        val rude = song("e", explicit = true)
        val fine = (1..3).map { song("f$it") }
        c.exclusions.setArtist(Excluded("", "Blocked Band"), true)
        c.exclusions.setSong(Excluded("n", "Song n"), true)
        c.library.setDisliked(disliked, true)
        c.settings.setExplicitContent(com.prism.music.data.prefs.ExplicitContent.HIDE)
        val until = System.currentTimeMillis() + 5_000
        while (!c.library.isDisliked("d") || c.settings.current.behavior.explicitContent != com.prism.music.data.prefs.ExplicitContent.HIDE) {
            assertTrue("set up", System.currentTimeMillis() < until)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val fake = Fake(list + again + blocked + notForMe + disliked + rude + fine)
        val got = ask(store(fake), "PL1", list)!!
        assertEquals(setOf("f1", "f2", "f3"), got.rows.map { it.id }.toSet())
        c.exclusions.setArtist(Excluded("", "Blocked Band"), false)
        c.exclusions.setSong(Excluded("n", "Song n"), false)
        c.library.setDisliked(disliked, false)
        c.settings.setExplicitContent(com.prism.music.data.prefs.ExplicitContent.SHOW)
    }

    @Test fun aSongAlreadyPlayedButNotInThePlaylistIsWelcome() {
        val known = song("known")
        repeat(5) { c.recFeedback.heard(known.id, known.primaryArtist) }
        assertEquals(listOf("known"), ask(store(Fake(listOf(known))), "PL2", playlist)!!.rows.map { it.id })
    }

    @Test fun anAddedSongGivesItsRowToTheNextAndIsNotOfferedAgain() {
        val pool = (1..30).map { song("n$it") }
        val s = store(Fake(pool))
        val first = ask(s, "PL3", playlist)!!
        assertEquals(PlaylistSuggestions.SHOWN, first.rows.size)
        assertEquals(PlaylistSuggestions.SHOWN, first.rows.map { it.id }.distinct().size)
        val gone = first.rows[2]
        val after = s.added("PL3", gone)!!
        assertEquals(PlaylistSuggestions.SHOWN, after.rows.size)
        assertEquals("the rows around it stay where they were", first.rows.filterNot { it == gone }, after.rows.filterIndexed { i, _ -> i != 2 })
        assertEquals(first.spares.first(), after.rows[2])
        // A moment later the playlist may not list it yet: still left out.
        assertTrue(gone.id in s.leftOutOf("PL3", playlist))
        assertTrue(ask(s, "PL3", playlist, 1)!!.rows.none { it.id == gone.id })
    }

    @Test fun aRefreshGivesAnotherSetAndAFailureKeepsTheOneShown() {
        val fake = Fake((1..60).map { song("n$it") })
        val s = store(fake)
        val first = ask(s, "PL4", playlist)!!
        assertEquals("four seeds at most", 4, fake.asked.size)
        val second = ask(s, "PL4", playlist, 1)!!
        assertTrue(second.rows.none { it in first.rows })
        fake.fails = true
        assertNull(ask(s, "PL4", playlist, 2))
        assertEquals(second, s.kept("PL4"))
        assertNull("nothing to draw for a playlist never answered", ask(s, "PL5", playlist))
        assertNull(s.kept("PL5"))
    }

    @Test fun anArtistTakesTwoRowsAtMost() {
        val pool = (1..10).map { song("m$it", artist = "Mira Vale") } + (1..10).map { song("o$it") }
        val rows = ask(store(Fake(pool)), "PL6", playlist)!!.rows
        assertTrue(rows.count { it.primaryArtist == "Mira Vale" } <= 2)
        assertEquals(rows.size, rows.map(LocalRadio::sameSong).distinct().size)
    }

    @Test fun whenThePartBelongsOnThePage() {
        fun belongs(
            on: Boolean = true, editable: Boolean = true, whole: Boolean = true, empty: Boolean = false, online: Boolean = true,
            offlineCopy: Boolean = false, tv: Boolean = false, selecting: Boolean = false, rearranging: Boolean = false, narrowed: Boolean = false,
        ) = PlaylistSuggestions.belongs(on, editable, whole, empty, online, offlineCopy, tv, selecting, rearranging, narrowed)
        assertTrue(belongs())
        assertFalse("switched off", belongs(on = false))
        assertFalse("not the listener's to change", belongs(editable = false))
        assertFalse("not all loaded", belongs(whole = false))
        assertFalse(belongs(empty = true))
        assertFalse(belongs(online = false))
        assertFalse(belongs(offlineCopy = true))
        assertFalse(belongs(tv = true))
        assertFalse(belongs(selecting = true))
        assertFalse(belongs(rearranging = true))
        assertFalse(belongs(narrowed = true))
        assertFalse("off as Prism comes", com.prism.music.data.prefs.AppSettings().behavior.playlistSuggestions)
    }
}

/** A network for Robolectric, set up before the container is made. */
internal fun online(app: Application) {
    val cm = app.getSystemService(ConnectivityManager::class.java)
    val caps = ShadowNetworkCapabilities.newInstance()
    shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
}
