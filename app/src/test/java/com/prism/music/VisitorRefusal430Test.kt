package com.prism.music

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.stream.ResolvedStream
import com.prism.music.data.stream.StreamWay
import com.prism.music.data.stream.WayMemory
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/**
 * I430 / I425 (1.9.1): YouTube refuses every visionOS link of about one visitor id in four, and none of the others' (live,
 * 20 Dec: [StreamStall430LiveTest.refusalsPerVisitor]). Prism kept one for as long as it ran and asked with it again after
 * a refusal, over IPv4 only, which was refused too, and went over to NewPipe (~2 s a lookup, refused as often) for the
 * network. Now a refusal costs that visitor id, and the same quick way goes on with another.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisitorRefusal430Test {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var yt: StreamFakeYouTube? = null

    @After fun close() { yt?.close() }

    private fun fake(account: Boolean = false) = StreamFakeYouTube(context, account).also { yt = it; it.streams.servedPausesMs = emptyList(); it.newVisitors = true }

    private fun visitor(url: String) = Uri.parse(url).getQueryParameter("vis")
    private fun client(url: String) = Uri.parse(url).getQueryParameter("c")
    private fun v4(url: String) = Uri.parse(url).getQueryParameter("prism_v4") != null
    private fun remembered() = WayMemory(context.getSharedPreferences(WayMemory.PREFS, Context.MODE_PRIVATE).asStore()).get("net-1")

    /** [url] refused part-way, as the app tells it: its first bytes came, then a 403, told by the stream and the player. */
    private fun refuse(yt: StreamFakeYouTube, id: String, url: String) {
        yt.streams.fetched(url.toHttpUrl(), 200, null)
        yt.streams.fetched(url.toHttpUrl(), 403, null)
        yt.streams.invalidate(id, refused = true)
    }

    /** [id] played as the player does, a fresh link after each refusal, six at most; its links, the last one serving. */
    private fun play(yt: StreamFakeYouTube, id: String, refused: (String) -> Boolean): List<String> {
        val links = mutableListOf<String>()
        repeat(6) {
            val url = runCatching { yt.streams.resolve(id).audioUrl }.getOrNull() ?: return links
            links += url
            if (!refused(url)) { yt.streams.fetched(url.toHttpUrl(), 200, null); return links }
            refuse(yt, id, url)
        }
        return links
    }

    @Test fun aRefusedVisitorIsGivenUpForEverySong() {
        val yt = fake()
        val bad = { url: String -> visitor(url) == "v1" }
        val a = play(yt, "songA", bad)
        assertEquals("the same way, as another visitor: $a", listOf("v1", "v2"), a.map(::visitor))
        assertFalse("not over IPv4 only", a.any(::v4))
        val rest = (1..10).map { play(yt, "song$it", bad) }
        assertEquals("no other song is refused", List(10) { listOf("v2") }, rest.map { l -> l.map(::visitor) })
        assertEquals("one quick lookup a song, one more for the refused one: ${yt.asked}", 12, yt.asked.size)
        assertEquals(0, yt.newPipeAsks.get())
        assertNull("the network keeps its order", remembered())
    }

    @Test fun songsLookedUpAheadAsTheRefusedVisitorArentPlayedFromItsLinks() {
        val yt = fake()
        val next = yt.streams.resolve("songB").audioUrl
        assertEquals("v1", visitor(next))
        assertEquals("kept while nothing is refused", next, yt.streams.resolve("songB").audioUrl)
        play(yt, "songA") { visitor(it) == "v1" }
        assertEquals("v2", visitor(yt.streams.resolve("songB").audioUrl))
    }

    @Test fun aLateRefusalOfTheOldLinkDoesntCostTheNewVisitor() {
        val yt = fake()
        val old = yt.streams.resolve("songB").audioUrl
        play(yt, "songA") { visitor(it) == "v1" }
        val new = yt.streams.resolve("songB").audioUrl
        refuse(yt, "songB", old)
        assertEquals("its new link stands", new, yt.streams.resolve("songB").audioUrl)
        assertEquals("v2", visitor(yt.streams.resolve("songC").audioUrl))
    }

    /** The follow-up's own case: one link in ten refused whoever asks, 100 songs. */
    @Test fun oneLinkInTenRefusedAtRandomNeverMovesTheNetwork() {
        val yt = fake()
        val random = Random(430)
        val links = (1..100).map { play(yt, "song$it") { random.nextInt(10) == 0 } }
        val refused = links.sumOf { it.size - 1 }
        assertTrue("some were: $refused", refused in 5..20)
        assertEquals("a quick lookup for each refusal, no more", 100 + refused, yt.asked.size)
        assertTrue("never over IPv4 only, never another client", links.flatten().all { !v4(it) && client(it) == "VISIONOS" })
        assertEquals("nor through NewPipe", 0, yt.newPipeAsks.get())
        assertNull(remembered())
    }

    /** As measured: one visitor id in four has everything refused. 40 starts of the app, 15 songs each. */
    @Test fun oneVisitorInFourRefusedCostsAtMostAFewLookupsAStart() {
        val random = Random(430)
        var refusals = 0; var newPipe = 0; var ipv4Starts = 0; var lookups = 0
        repeat(40) { start ->
            yt?.close()
            val yt = fake()
            val bad = HashMap<String, Boolean>()
            val links = (1..15).flatMap { song -> play(yt, "s${start}_$song") { bad.getOrPut(visitor(it)!!) { random.nextInt(4) == 0 } } }
            refusals += links.count { bad[visitor(it)] == true }
            newPipe += yt.newPipeAsks.get()
            if (links.any(::v4)) ipv4Starts++
            lookups += yt.asked.size
        }
        println("[430] 600 songs, 40 starts: $refusals refusals, $lookups lookups, $newPipe NewPipe asks, $ipv4Starts starts moved to IPv4 only")
        assertTrue("$refusals refusals in 600 songs", refusals in 1..25)
        assertEquals(600 + refusals, lookups)
        assertEquals("never the slow way", 0, newPipe)
        // Three refused visitors in a row (1.6 % of starts by chance) do look like the network; that way is as quick.
        assertTrue("$ipv4Starts of 40 starts", ipv4Starts <= 2)
    }

    // ------------------------------------------------------------------ a way that really doesn't work is still left

    /** "Beat It" `kOn-HdEg6AQ` signed in had a 403 on every direct link while the account's played. */
    @Test fun aSongRefusedToEveryVisitorGoesOnToTheAccount() {
        val yt = fake(account = true)
        val links = play(yt, "beatit") { client(it) == "VISIONOS" }
        assertEquals("three visitors, one more over IPv4 only, then the account: $links", listOf("VISIONOS", "VISIONOS", "VISIONOS", "VISIONOS", "TV_SAMSUNG"), links.map(::client))
        assertEquals(listOf(false, false, false, true, false), links.map(::v4))
        assertEquals("each a visitor of its own", 4, links.take(4).map(::visitor).toSet().size)
    }

    /** #408: a network where only links asked for and fetched over IPv4 play. */
    @Test fun aNetworkWhereOnlyIpv4PlaysIsStillFoundAndKept() {
        val yt = fake()
        val a = play(yt, "songA") { !v4(it) }
        assertEquals(listOf(false, false, false, true), a.map(::v4))
        assertEquals(StreamWay(StreamWay.DIRECT, ipv4 = true), remembered())
        assertEquals("the next song that way at once", listOf(true), play(yt, "songB") { !v4(it) }.map(::v4))
        // A refused visitor there: the same way again with another, and it's kept as before.
        val bad = visitor(yt.streams.resolve("songC").audioUrl)
        val c = play(yt, "songC") { !v4(it) || visitor(it) == bad }
        assertEquals("$c", listOf(true, true), c.map(::v4))
        assertEquals(StreamWay(StreamWay.DIRECT, ipv4 = true), remembered())
        assertEquals(listOf(true), play(yt, "songD") { !v4(it) }.map(::v4))
    }

    /** One refusal over IPv4 only used to end those tries for the session; a refused visitor alone no longer does. */
    @Test fun aRefusedVisitorSaysNothingOfIpv4() {
        val yt = fake()
        play(yt, "songA") { visitor(it) in setOf("v1", "v2") }
        val b = play(yt, "songB") { !v4(it) }
        assertEquals("the IPv4-only step is still there: $b", listOf(false, false, false, true), b.map(::v4))
    }

    @Test fun aMusicVideosRefusedVisitorIsReplacedToo() {
        val yt = fake()
        fun video(): ResolvedStream = yt.streams.resolve("vid", withVideo = true)
        val first = video()
        yt.streams.fetched(first.videoUrl!!.toHttpUrl(), 403, null)
        yt.streams.fetched(first.audioUrl.toHttpUrl(), 403, null)
        repeat(3) { yt.streams.invalidate("vid", refused = true) }
        val again = video()
        assertEquals("v2", visitor(again.videoUrl!!))
        assertFalse(v4(again.videoUrl!!))
        assertEquals("two lookups: ${yt.asked}", 2, yt.asked.size)
        assertEquals("and songs go on as that visitor", "v2", visitor(yt.streams.resolve("songA").audioUrl))
    }
}
