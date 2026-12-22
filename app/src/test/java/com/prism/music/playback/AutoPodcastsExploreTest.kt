package com.prism.music.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaConstants
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.TestHooks
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.MoodItem
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.PodcastItem
import com.prism.music.data.model.Shelf
import com.prism.music.data.model.SongItem
import com.prism.music.data.model.Song
import com.prism.music.ui.screens.settings.carFoldersAfter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 1.9.2, T1 (#459) and T2: podcasts and Explore in Android Auto. */
@RunWith(RobolectricTestRunner::class)
class AutoPodcastsExploreTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val usual = listOf(MediaTree.HOME, MediaTree.MADE_FOR_YOU, MediaTree.RECENT, MediaTree.LIBRARY)

    @Volatile private var away = false
    private var signedIn = false
    private var account = emptyList<PodcastItem>()
    private var accountAsked = 0
    private var chartsFail = false
    private val asked = mutableListOf<String>()

    @After fun close() { TestHooks.network = null }

    private fun tree() = MediaTree(
        app.container,
        CarFeeds(
            app.container,
            offline = { away },
            signedIn = { signedIn },
            accountShows = { accountAsked++; account },
            episodes = { id -> if (id != "MPSPshow") error("no such show") else listOf(Song("yt-new", "New", isEpisode = true), Song("yt-old", "Old", isEpisode = true)) },
            explore = { asked += "explore"; listOf(Shelf("New albums", items = listOf(AlbumItem("MPREnew", "An album", "Single", null))), Shelf("Trending", items = listOf(SongItem(Song("t1", "Trending"))))) },
            moods = { asked += "moods"; listOf(Shelf("Moods", items = listOf(MoodItem("FEmusic_moods_and_genres_category", "Chill", "p4r4m", 0)))) },
            charts = { asked += "charts"; if (chartsFail) error("no charts") else listOf(Shelf("Top songs", items = listOf(SongItem(Song("c1", "First")), SongItem(Song("c2", "Second")))), Shelf("Artists", items = listOf(ArtistItem("UCtop", "Someone", "", null)))) },
            mood = { id, params -> asked += "$id|$params"; listOf(Shelf("Playlists", items = listOf(PlaylistItem("VLPLchill", "Chill mix", "", null)))) },
        ),
    )

    private fun ids(tree: MediaTree, parent: String) = runBlocking { tree.children(parent) }.map { it.mediaId }

    /** Adds an RSS show with [count] episodes, newest first, as the listener would, with the feed answered here. */
    private fun addShow(count: Int): String {
        val items = (count downTo 1).joinToString("") { n ->
            "<item><title>Episode $n</title><guid>g$n</guid><enclosure url=\"https://cdn.example.com/$n.mp3\" type=\"audio/mpeg\"/></item>"
        }
        val xml = "<rss version=\"2.0\"><channel><title>Feed show</title>$items</channel></rss>"
        TestHooks.network = okhttp3.Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(xml.toResponseBody("application/rss+xml".toMediaType())).build()
        }
        return runBlocking { app.container.rssPodcasts.add("https://feeds.example.com/show.xml") }.id
    }

    private fun waitFor(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done()) { check(System.currentTimeMillis() < until) { "timed out" }; Thread.sleep(10) }
    }

    private fun MediaItem.status() = mediaMetadata.extras!!.getInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS)

    @Test fun libraryHasAPodcastsFolderOnceAnEpisodeIsUnderWay() {
        val c = app.container
        // On the phone, so it plays with or without a network.
        c.episodes.save(Song("local:ep", "Episode", isEpisode = true), 60_000, 600_000)
        val library = runBlocking { MediaTree(c).children(MediaTree.LIBRARY) }.map { it.mediaId }
        assertTrue(library.toString(), "podcasts" in library)
    }

    @Test fun podcastsCanBeChosenAsATabAndOldChoicesReadAsBefore() {
        assertEquals(listOf("podcasts", "explore", "home"), rootFolderIds("podcasts,explore,home"))
        assertEquals(listOf("podcasts", "home"), rootFolderIds("podcasts,home"))
        // What 1.9.1 could store, and nothing stored, read as they did.
        assertEquals(usual, rootFolderIds(""))
        assertEquals(listOf("library", "home"), rootFolderIds("library,home"))
        assertEquals(usual, rootFolderIds("nope"))
        // A car shows four: a fifth tick waits until one is unticked.
        assertEquals("", carFoldersAfter("", MediaTree.PODCASTS, true))
        assertEquals("home,podcasts", carFoldersAfter("home", MediaTree.PODCASTS, true))
        assertEquals(4, rootFolderIds("home,foryou,recent,library,podcasts").size)
    }

    @Test fun signedOutWithNoShowsThereIsNoPodcastsAnywhere() {
        val c = app.container
        val tree = tree()
        assertFalse(MediaTree.PODCASTS in ids(tree, MediaTree.LIBRARY))
        assertEquals(emptyList<String>(), ids(tree, MediaTree.PODCASTS))
        c.settings.setCarFolders("podcasts,home")
        waitFor { c.settings.current.behavior.carFolders == "podcasts,home" }
        assertEquals("a tab with nothing in it is left out", listOf(MediaTree.HOME), ids(tree, MediaTree.ROOT))
        c.settings.setCarFolders("podcasts")
        waitFor { c.settings.current.behavior.carFolders == "podcasts" }
        assertEquals("never an empty car", usual, ids(tree, MediaTree.ROOT))
        assertEquals(0, accountAsked)
    }

    @Test fun manyShowsAndEpisodesAreCappedAndNewestFirst() {
        val show = addShow(250)
        signedIn = true
        account = (1..150).map { PodcastItem("MPSP$it", "Show $it", "Someone", null) }
        val tree = tree()
        val podcasts = ids(tree, MediaTree.PODCASTS)
        assertEquals(100, podcasts.size)
        assertEquals("pod:$show", podcasts.first())
        ids(tree, MediaTree.PODCASTS)
        assertEquals("kept for a while", 1, accountAsked)
        val episodes = ids(tree, "pod:$show")
        assertEquals(200, episodes.size)
        assertEquals("Episode 250", runBlocking { tree.children("pod:$show") }.first().mediaMetadata.title.toString())
        assertEquals(listOf("yt-new", "yt-old"), ids(tree, "pod:MPSPshow"))
    }

    @Test fun offlineShowsOnlyWhatCanPlayAndAsksNothing() {
        addShow(3)
        val c = app.container
        c.episodes.save(Song("local:ep", "On the phone", isEpisode = true), 60_000, 600_000)
        c.episodes.save(Song("yt-only", "Only online", isEpisode = true), 60_000, 600_000)
        away = true
        signedIn = true
        val tree = tree()
        assertEquals(listOf("local:ep"), ids(tree, MediaTree.PODCASTS))
        assertEquals(emptyList<String>(), ids(tree, "pod:MPSPshow"))
        assertEquals(0, accountAsked)
    }

    @Test fun anUnknownOrOldIdIsAnEmptyListNotAFailure() {
        val tree = tree()
        assertEquals(emptyList<String>(), ids(tree, "pod:MPSPgone"))
        assertEquals(emptyList<String>(), ids(tree, "pod:rss:gone"))
        assertEquals(emptyList<String>(), ids(tree, "not-a-folder"))
        assertNull(runBlocking { tree.episodePick("rss:gone:x") })
    }

    @Test fun exploreAsksOnlyForWhatIsOpenedAndKeepsIt() {
        val tree = tree()
        assertTrue(MediaTree.EXPLORE in ids(tree, MediaTree.LIBRARY))
        assertEquals(listOf(MediaTree.NEW_RELEASES, MediaTree.MOODS, MediaTree.CHARTS), ids(tree, MediaTree.EXPLORE))
        assertEquals("nothing asked before a folder is opened", emptyList<String>(), asked.toList())

        assertEquals(listOf("al:MPREnew"), ids(tree, MediaTree.NEW_RELEASES))
        ids(tree, MediaTree.NEW_RELEASES)
        assertEquals(listOf("explore"), asked.toList())

        val chill = ids(tree, MediaTree.MOODS).single()
        assertEquals("pl:VLPLchill", ids(tree, chill).single())
        assertEquals("FEmusic_moods_and_genres_category|p4r4m", asked.last())

        assertEquals(listOf("c1", "c2", "ar:UCtop"), ids(tree, MediaTree.CHARTS))
        assertEquals("a tapped chart song plays on through the chart", listOf("c1", "c2"), tree.folderOf("c2")!!.second.map { it.id })
    }

    @Test fun exploreThatCannotBeReadIsAskedAgainAndOfflineItIsHidden() {
        val c = app.container
        val tree = tree()
        chartsFail = true
        assertEquals(emptyList<String>(), ids(tree, MediaTree.CHARTS))
        chartsFail = false
        assertEquals(3, ids(tree, MediaTree.CHARTS).size)
        assertEquals(listOf("charts", "charts"), asked.toList())

        c.settings.setCarFolders("explore,home")
        waitFor { c.settings.current.behavior.carFolders == "explore,home" }
        assertEquals(listOf(MediaTree.EXPLORE, MediaTree.HOME), ids(tree, MediaTree.ROOT))
        away = true
        assertEquals(listOf(MediaTree.HOME), ids(tree, MediaTree.ROOT))
        assertFalse(MediaTree.EXPLORE in ids(tree, MediaTree.LIBRARY))
        assertEquals(emptyList<String>(), ids(tree, MediaTree.EXPLORE))
        assertEquals(emptyList<String>(), ids(tree, MediaTree.NEW_RELEASES))
        assertEquals(listOf("charts", "charts"), asked.toList())
    }

    @Test fun anEpisodePickedInTheCarStartsWhereItStoppedAndSaysIfItWasPlayed() {
        val c = app.container
        val show = addShow(3)
        val episodes = c.rssPodcasts.show(show)!!.episodes.map { it.id }
        val (newest, middle, oldest) = episodes
        c.episodes.save(Song(middle, "Episode 2", isEpisode = true), 90_000, 600_000)
        c.episodes.markPlayed(oldest)
        val tree = tree()
        val rows = runBlocking { tree.children("pod:$show") }
        assertEquals(
            listOf(
                MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED,
                MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED,
                MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED,
            ),
            rows.map { it.status() },
        )
        assertEquals(0.15, rows[1].mediaMetadata.extras!!.getDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE), 0.001)

        val (song, at) = runBlocking { tree.episodePick(middle) }!!
        assertEquals(middle, song.id)
        assertEquals(90_000L, at)
        assertEquals(C.TIME_UNSET, runBlocking { tree.episodePick(newest) }!!.second)
        // A car that kept the row after Prism was closed: the tree is new and has listed nothing.
        assertEquals(90_000L, runBlocking { tree().episodePick(middle) }!!.second)
    }

    /** The car isn't told to read a list again when nothing in it changed, nor for a network gone a moment. */
    @Test fun theCarReadsAgainOnlyWhatChanged() = runBlocking {
        val c = app.container
        // The usual tabs, whatever a test before this one stored.
        c.settings.setCarFolders("home,foryou,recent,library")
        waitFor { c.settings.current.behavior.carFolders == "home,foryou,recent,library" }
        val tree = tree()
        assertEquals(usual, ids(tree, MediaTree.ROOT))
        val told = java.util.concurrent.CopyOnWriteArrayList<String>()
        val job = launch(Dispatchers.Default) { tree.tabChanges(settle = 50, away = 1_500).collect { told += it } }
        try {
            delay(500)
            // Offline for a moment: a change elsewhere has it looked at again while away.
            away = true
            c.episodes.save(Song("yt-a", "Only online", isEpisode = true), 60_000, 600_000)
            delay(400)
            away = false
            c.episodes.save(Song("local:a", "On the phone", isEpisode = true), 60_000, 600_000)
            waitFor { told.isNotEmpty() }
            delay(400)
            assertEquals("the usual tabs didn't change", listOf(MediaTree.LIBRARY, MediaTree.PODCASTS), told.toList())
            // Away for good: Explore goes from Library, the tabs stay.
            told.clear()
            away = true
            c.episodes.save(Song("local:b", "Another", isEpisode = true), 60_000, 600_000)
            delay(400)
            assertEquals(emptyList<String>(), told.toList())
            waitFor { told.size >= 3 }
            assertEquals(listOf(MediaTree.LIBRARY, MediaTree.PODCASTS, MediaTree.EXPLORE), told.toList())
        } finally {
            job.cancel()
        }
    }
}
