package com.prism.music

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prism.music.data.podcast.Opml
import com.prism.music.data.podcast.OpmlException
import com.prism.music.data.podcast.OpmlFeed
import com.prism.music.data.podcast.OpmlImport
import com.prism.music.data.podcast.OpmlProblem
import com.prism.music.data.podcast.OpmlProgress
import com.prism.music.data.podcast.RssGuard
import com.prism.music.data.podcast.RssPodcasts
import com.prism.music.data.podcast.RssShow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Subscription lists (OPML) in and out, over a fake network: no real one is involved. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class OpmlTest {
    private val folder = TemporaryFolder().apply { create() }
    private val asked = CopyOnWriteArrayList<String>()
    /** A feed at this host waits for [release] before it answers. */
    private val slow = CountDownLatch(1)
    private val release = CountDownLatch(1)

    private val network = Interceptor { chain ->
        val r = chain.request()
        asked += r.url.toString()
        if (r.url.host == "slow.example.com") {
            slow.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        val feed = """<rss><channel><title>${r.url.host}</title><item><title>E</title><guid>1</guid><enclosure url="https://cdn.example.com/1.mp3" type="audio/mpeg"/></item></channel></rss>"""
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(if (r.url.host == "dead.example.com") 500 else 200).message("Test")
            .body(feed.toResponseBody(null)).build()
    }

    private val client: OkHttpClient get() = RssGuard.feedClient(network)
    private val store by lazy { RssPodcasts(File(folder.root, "library"), client) }

    private fun read(xml: String) = Opml.read(xml.byteInputStream())
    private fun list(body: String) = """<?xml version="1.0" encoding="UTF-8"?><opml version="2.0"><head><title>x</title></head><body>$body</body></opml>"""
    private fun outline(url: String, title: String = "T") = """<outline type="rss" text="$title" xmlUrl="$url"/>"""
    private fun problem(xml: String): OpmlProblem = try {
        read(xml); fail("read"); throw AssertionError()
    } catch (e: OpmlException) { e.problem }

    private fun import(vararg feeds: OpmlFeed): OpmlProgress = runBlocking {
        val i = OpmlImport({ store }, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        i.start(feeds.toList())
        withTimeout(20_000) { i.progress.first { it?.finished == true }!! }
    }

    private fun feed(host: String, title: String? = null) = OpmlFeed("https://$host/feed", title)

    @Test fun whatIsWrittenReadsBack() {
        val shows = listOf(
            RssShow("a", "https://a.example.com/feed?k=1&x=2", "Tom & \"Jerry\" <live> \uD83C\uDFA7\u0001"),
            RssShow("b", "https://b.example.com/feed", "Plain"),
        )
        val xml = Opml.write(shows)
        assertTrue(xml.contains("""type="rss""""))
        assertEquals(
            listOf(OpmlFeed("https://a.example.com/feed?k=1&x=2", "Tom & \"Jerry\" <live> \uD83C\uDFA7"), OpmlFeed("https://b.example.com/feed", "Plain")),
            Opml.read(xml.toByteArray(Charsets.UTF_8).inputStream()),
        )
    }

    @Test fun foldersAnyLetterCaseAndEachAddressOnce() {
        val feeds = read(
            list(
                """<outline text="News"><outline text="Tech"><outline title="A" XMLURL="https://a.example.com/feed"/></outline></outline>""" +
                    """<outline text="B" xmlurl=" https://b.example.com/feed "/><outline text="again" xmlUrl="https://a.example.com/feed"/><outline text="no address"/>""",
            ),
        )
        assertEquals(listOf(OpmlFeed("https://a.example.com/feed", "A"), OpmlFeed("https://b.example.com/feed", "B")), feeds)
    }

    @Test(timeout = 5_000) fun aDocumentTypeIsRefused() {
        val laughs = """<?xml version="1.0"?><!DOCTYPE opml [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">
            <!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;"><!ENTITY d "&c;&c;&c;&c;&c;&c;&c;&c;&c;&c;">]><opml><body><outline text="&d;" xmlUrl="https://a.example.com/&d;"/></body></opml>"""
        assertEquals(OpmlProblem.NOT_A_LIST, problem(laughs))
        val outside = """<?xml version="1.0"?><!DOCTYPE opml [<!ENTITY x SYSTEM "file:///etc/passwd">]><opml><body><outline text="&x;" xmlUrl="https://a.example.com/"/></body></opml>"""
        assertEquals(OpmlProblem.NOT_A_LIST, problem(outside))
    }

    @Test fun tooBigTooDeepTooManyAndNotAList() {
        assertEquals(OpmlProblem.TOO_BIG, problem(list("<outline text=\"" + "x".repeat(Opml.MAX_BYTES) + "\"/>")))
        assertEquals(OpmlProblem.TOO_BIG, problem(list("<outline>".repeat(100) + "</outline>".repeat(100))))
        assertEquals(OpmlProblem.TOO_BIG, problem(list("<outline/>".repeat(Opml.MAX_OUTLINES + 1))))
        listOf("", "just some words", "\u0000\u0001\u0002PK", "<html><body/></html>", "<rss/>", "<opml><body><outline xmlUrl=\"https://a.example.com/\">", "<opml><body></opml>")
            .forEach { assertEquals(it, OpmlProblem.NOT_A_LIST, problem(it)) }
        assertEquals(emptyList<OpmlFeed>(), read(list("")))
    }

    @Test fun privateAndOtherSchemesAreRefusedAndNeverAskedFor() {
        val r = import(
            OpmlFeed("https://192.168.1.1/feed", "Router"), OpmlFeed("http://localhost/feed", "Here"), OpmlFeed("file:///etc/passwd", "A file"),
            feed("good.example.com"),
        )
        assertEquals(1, r.added)
        assertEquals(listOf("Router", "Here", "A file"), r.failed)
        assertEquals(listOf("https://good.example.com/feed"), asked.toList())
    }

    @Test fun oneDeadFeedDoesntStopTheRestAndShowsAlreadyHereAreLeft() {
        runBlocking { store.add("https://have.example.com/feed") }
        asked.clear()
        val r = import(
            feed("have.example.com"), feed("a.example.com"), OpmlFeed("https://dead.example.com/feed?key=secret", null), feed("b.example.com"),
            OpmlFeed("http://a.example.com/feed", "A again"),
        )
        assertEquals(2, r.added)
        assertEquals(1, r.already)
        assertEquals("named without its address", listOf("dead.example.com"), r.failed)
        assertEquals(5, r.done)
        assertEquals(3, store.shows.value.size)
        assertTrue("a show already here isn't fetched again", asked.none { "have.example.com" in it })
    }

    @Test fun theLimitIsSaid() {
        val have = (1..RssPodcasts.MAX_SHOWS - 1).map { feed("s$it.example.com") }
        import(*have.toTypedArray())
        val r = import(feed("s1.example.com"), feed("x.example.com"), feed("y.example.com"), feed("z.example.com"))
        assertEquals(1, r.already)
        assertEquals(1, r.added)
        assertEquals(2, r.overLimit)
        assertEquals(RssPodcasts.MAX_SHOWS, store.shows.value.size)
    }

    @Test fun cancelKeepsWhatWasAddedAndAddsNoMore(): Unit = runBlocking {
        val i = OpmlImport({ store }, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        i.start(listOf(feed("a.example.com"), feed("slow.example.com"), feed("b.example.com")))
        assertTrue(slow.await(10, TimeUnit.SECONDS))
        i.cancel()
        val r = i.progress.value!!
        assertTrue(r.finished && r.cancelled)
        assertEquals(1, r.added)
        release.countDown()
        Thread.sleep(500)
        assertEquals(listOf("a.example.com"), store.shows.value.map { it.title })
        assertTrue(asked.none { "b.example.com" in it })
        assertEquals(r, i.progress.value)
        i.dismiss()
        assertEquals(null, i.progress.value)
    }
}
