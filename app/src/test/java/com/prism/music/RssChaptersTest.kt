package com.prism.music

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prism.music.data.Chapter
import com.prism.music.data.podcast.RssFeed
import com.prism.music.data.podcast.RssGuard
import com.prism.music.data.podcast.RssPodcasts
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** #168: a feed's chapters: Podlove's in the feed, the list in the show notes, and the Podcasting 2.0 file. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class RssChaptersTest {
    private val url = "https://pod.example.com/feed.xml"
    private val file = "https://pod.example.com/chapters.json"
    private val asked = CopyOnWriteArrayList<Request>()
    private val answers = HashMap<String, () -> Pair<Int, String>>()
    private val dir = File(System.getProperty("java.io.tmpdir"), "rss-chapters-${System.nanoTime()}")

    private val network = Interceptor { chain ->
        val r = chain.request()
        asked += r
        val (code, body) = (answers[r.url.toString()] ?: error("Nothing answers ${r.url}"))()
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("Test").header("ETag", "\"v1\"")
            .body(body.toResponseBody(null)).build()
    }

    private fun store() = RssPodcasts(dir, RssGuard.feedClient(network))

    private fun feed(extra: String, notes: String = "About it.") = """<rss xmlns:psc="http://podlove.org/simple-chapters" xmlns:podcast="https://podcastindex.org/namespace/1.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
        <channel><title>A Show</title><item><title>One</title><guid>1</guid><itunes:duration>30:00</itunes:duration>
        <description><![CDATA[$notes]]></description><enclosure url="https://cdn.example.com/1.mp3" type="audio/mpeg"/>$extra</item></channel></rss>"""

    private val notes = "<p>${"Long show notes. ".repeat(300)}</p><ul><li>0:00 Hello</li><li>5:00 News</li><li>20:00 Goodbye</li></ul>"
    private val fromNotes = listOf(Chapter(0, "Hello"), Chapter(300_000, "News"), Chapter(1_200_000, "Goodbye"))
    private val psc = """<psc:chapters version="1.2"><psc:chapter start="00:10:00.000" title="Second"/><psc:chapter start="00:00:00" title="First &amp; best"/><psc:chapter start="nonsense" title="x"/></psc:chapters>"""

    @Before fun answers() { answers[url] = { 200 to feed("") } }

    private fun item(extra: String, n: String = "About it.") =
        RssFeed.parse(ByteArrayInputStream(feed(extra, n).toByteArray()), url.toHttpUrl()).items.single()

    @Test fun podlovesChaptersAreReadAndGoBeforeTheShowNotes() {
        assertEquals(listOf(Chapter(0, "First & best"), Chapter(600_000, "Second")), item(psc, notes).chapters)
    }

    @Test fun showNotesListThemWhenTheFeedHasNoneEvenPastTheLengthShown() {
        assertEquals(fromNotes, item("", notes).chapters)
        assertEquals(emptyList<Chapter>(), item("").chapters)
    }

    @Test fun theChaptersFileLinkGoesThroughTheGuard() {
        assertEquals(file, item("""<podcast:chapters url="/chapters.json" type="application/json+chapters"/>""").chaptersUrl)
        assertNull(item("""<podcast:chapters url="http://192.168.1.1/x.json" type="application/json+chapters"/>""").chaptersUrl)
    }

    @Test fun theFileIsAskedOnlyWhenTheEpisodePlaysAndOnce() = runBlocking {
        answers[url] = { 200 to feed("""<podcast:chapters url="$file" type="application/json+chapters"/>""", notes) }
        answers[file] = { 200 to """{"chapters":[{"startTime":0,"title":"A"},{"startTime":60,"title":"B"}]}""" }
        val store = store()
        val show = store.add(url)
        assertEquals(1, asked.size)
        val id = show.episodes.single().id
        assertEquals(listOf(Chapter(0, "A"), Chapter(60_000, "B")), store.chapters(id))
        assertEquals(listOf(Chapter(0, "A"), Chapter(60_000, "B")), store.chapters(id))
        assertEquals(2, asked.size)
    }

    @Test fun aMissingOrHugeFileLeavesTheShowNotes() = runBlocking {
        answers[url] = { 200 to feed("""<podcast:chapters url="$file" type="application/json+chapters"/>""", notes) }
        val store = store()
        val id = store.add(url).episodes.single().id
        answers[file] = { 404 to "" }
        assertEquals(fromNotes, store.chapters(id))
        answers[file] = { 200 to """{"chapters":[{"startTime":0,"title":"A"},{"startTime":60,"title":"B"}]}""" + " ".repeat(600_000) }
        assertEquals(fromNotes, store.chapters(id))
    }

    /** A show kept by the Prism before has no chapters: its next refresh reads it whole instead of hearing "not changed". */
    @Test fun aShowKeptBeforeIsReadAgainOnce() = runBlocking {
        answers[url] = { 200 to feed("", notes) }
        val store = store()
        val id = store.add(url).id
        val kept = File(dir, RssPodcasts.FILE)
        kept.writeText(kept.readText().replace("\"reads\":1", "\"reads\":0"))
        val again = store()
        asked.clear()
        again.refresh(id)
        assertNull(asked.single().header("If-None-Match"))
        again.refresh(id)
        assertEquals("\"v1\"", asked.last().header("If-None-Match"))
    }
}
