package com.prism.music

import android.net.Uri
import android.os.Looper
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.Song
import com.prism.music.data.podcast.RssException
import com.prism.music.data.podcast.RssGuard
import com.prism.music.data.podcast.RssProblem
import com.prism.music.data.podcast.song
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException

/** 1.9.2 (T7): episodes of shows added by RSS download like YouTube ones, from the feed's own address. */
@RunWith(RobolectricTestRunner::class)
class RssDownloadTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container

    /** The podcast's server: its file, and how it answers. */
    @Volatile private var file = bytes(1, 6000)
    @Volatile private var etag = "\"v1\""
    @Volatile private var ranges = true
    @Volatile private var type = "audio/mpeg"
    /** The next audio answer stops after this many bytes, as a dropped connection does. */
    @Volatile private var dropAfter: Int? = null
    @Volatile private var redirect: String? = null
    @Volatile private var away = false
    @Volatile private var episodeInFeed = true
    private val asked = java.util.Collections.synchronizedList(mutableListOf<Request>())

    private fun bytes(seed: Int, size: Int) = ByteArray(size) { ((it * 31 + seed * 7) % 251).toByte() }

    private fun feed(): String {
        val one = "<item><title>Episode 1</title><guid>g1</guid><enclosure url=\"https://cdn.example.com/1.mp3\" type=\"audio/mpeg\"/></item>"
        val two = "<item><title>Episode 2</title><guid>g2</guid><enclosure url=\"https://cdn.example.com/2.mp3\" type=\"audio/mpeg\"/></item>"
        return "<rss version=\"2.0\"><channel><title>Feed show</title><image><url>https://cdn.example.com/show.png</url></image>${if (episodeInFeed) one else two}</channel></rss>"
    }

    @Before fun server() {
        Strings.resources = app.resources
        TestHooks.network = Interceptor { chain ->
            val req = chain.request()
            if (away) throw IOException("No network in this test")
            val ok = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            val path = req.url.encodedPath
            if (path.endsWith(".xml")) return@Interceptor ok.body(feed().toResponseBody("application/rss+xml".toMediaType())).build()
            if (path.endsWith(".png")) { asked += req; return@Interceptor ok.body(byteArrayOf(1, 2, 3).toResponseBody("image/png".toMediaType())).build() }
            asked += req
            redirect?.let { return@Interceptor ok.code(302).header("Location", it).body("".toResponseBody(null)).build() }
            val from = req.header("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt()?.takeIf { ranges }
            val to = req.header("Range")?.substringAfter('-')?.toIntOrNull()?.takeIf { ranges }
            val whole = file
            if (from != null && from >= whole.size) return@Interceptor ok.code(416).header("Content-Range", "bytes */${whole.size}").body("".toResponseBody(null)).build()
            val part = whole.copyOfRange(from ?: 0, to?.let { minOf(it + 1, whole.size) } ?: whole.size)
            ok.header("ETag", etag).header("Content-Length", part.size.toString())
            if (from != null) ok.code(206).header("Content-Range", "bytes $from-${from + part.size - 1}/${whole.size}")
            val cut = dropAfter
            dropAfter = null
            ok.body(if (cut == null) part.toResponseBody(type.toMediaType()) else dropping(part, cut)).build()
        }
    }

    @After fun close() { TestHooks.network = null }

    private fun dropping(all: ByteArray, after: Int): ResponseBody = object : okio.Source {
        private var sent = 0
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (sent >= after) throw IOException("The connection dropped")
            val n = minOf(byteCount.toInt(), after - sent)
            sink.write(all, sent, n)
            sent += n
            return n.toLong()
        }
        override fun timeout() = okio.Timeout.NONE
        override fun close() {}
    }.buffer().asResponseBody("audio/mpeg".toMediaType(), all.size.toLong())

    private fun episode(): Song {
        val show = runBlocking { c.rssPodcasts.add("https://feeds.example.com/show.xml") }
        return show.episodes.first().song(show)
    }

    /** What Media3's downloader does for one of the download list's songs. */
    private fun fetch(song: Song) {
        val source = CacheDataSource.Factory().setCache(c.downloadCache).setUpstreamDataSourceFactory(c.downloadDataSourceFactory()).createDataSourceForDownloading()
        CacheWriter(source, spec(song), null, null).cache()
    }

    private fun spec(song: Song) = DataSpec.Builder().setUri(Uri.parse("prism://audio/${song.id}")).setKey(song.id).build()

    /** The episode as the player reads it, from [position] to its end. */
    private fun play(song: Song, position: Long = 0): ByteArray {
        val source = c.playbackDataSourceFactory().createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse("prism://audio/${song.id}")).setPosition(position).build())
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(512)
            while (true) {
                val n = source.read(buffer, 0, buffer.size)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            source.close()
        }
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!done()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > until) fail("Timed out: $what")
            Thread.sleep(10)
        }
    }

    private fun downloadNow(song: Song) {
        // The app sets the network rule itself from the settings, so the test's phone is on Wi-Fi.
        val cm = c.app.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        for (cap in listOf(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET, android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED,
            android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) shadowOf(caps).addCapability(cap)
        shadowOf(caps).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        c.settings.setDownloadWifiOnly(false)
        c.downloads.download(song)
        waitFor("queued") { c.downloads.downloads.value[song.id] != null }
        // No screen is up here, so the download waits as it does out of sight (#631): set going by hand.
        c.downloads.manager.resumeDownloads()
        runCatching { waitFor("${song.id} downloaded") { c.downloads.isDownloaded(song.id) } }.onFailure {
            fail("${it.message}: ${c.downloads.downloads.value[song.id]}, waiting for ${c.downloads.manager.notMetRequirements}")
        }
    }

    @Test fun anEpisodeDownloadsAndPlaysWithoutTheNetworkOrItsShow() {
        val song = episode()
        downloadNow(song)
        assertEquals("Feed show", c.downloads.completedSongs().single { it.id == song.id }.artistText)
        waitFor("the show's picture saved") { c.artwork.has(song.thumbnail) }
        assertTrue(asked.isNotEmpty())
        for (r in asked) {
            assertEquals(RssGuard.userAgent, r.header("User-Agent"))
            for (h in listOf("Cookie", "Authorization", "X-Goog-Visitor-Id", "X-Goog-AuthUser", "Origin")) assertEquals("$h to ${r.url}", null, r.header(h))
        }
        // Its show removed, the network gone, the song cache cleared: it still plays whole, and from anywhere in it.
        runBlocking { c.rssPodcasts.remove(song.podcastId!!) }
        away = true
        c.clearSongCache()
        assertArrayEquals(file, play(song))
        assertArrayEquals(file.copyOfRange(4000, file.size), play(song, 4000))
        assertTrue(c.availableOffline(song.id))
        c.downloads.remove(song.id)
        waitFor("removed") { !c.downloads.isDownloaded(song.id) && song.id !in c.downloadCache.keys }
    }

    @Test fun aDroppedDownloadGoesOnWhereItStopped() {
        val song = episode()
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        fetch(song)
        assertEquals("bytes=2500-", asked.last().header("Range")!!.substringBefore('-') + "-")
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aFileThatChangedHalfWayStartsOver() {
        val song = episode()
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        // Another ad stitched in: another length and ETag.
        file = bytes(2, 7000); etag = "\"v2\""
        assertTrue("never glued to the old half", runCatching { fetch(song) }.isFailure)
        fetch(song)
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aShorterNewFileStartsOverToo() {
        val song = episode()
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        file = bytes(3, 1000); etag = "\"v3\""
        assertTrue(runCatching { fetch(song) }.isFailure)
        fetch(song)
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aServerWithoutRangesStillGivesTheSameBytes() {
        val song = episode()
        ranges = false
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        fetch(song)
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aShorterFileOnAServerWithoutRangesStartsOver() {
        val song = episode()
        ranges = false
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        file = bytes(3, 1000); etag = "\"v3\""
        assertTrue(runCatching { fetch(song) }.isFailure)
        fetch(song)
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aWebPageInPlaceOfTheEpisodeStoresNothing() {
        val song = episode()
        for (page in listOf("text/html; charset=utf-8", "Application/XHTML+XML")) {
            type = page
            val error = runCatching { fetch(song) }.exceptionOrNull()
            val refused = generateSequence(error) { it.cause }.filterIsInstance<RssException>().firstOrNull()
            assertEquals(RssProblem.WEB_PAGE, refused?.problem)
            assertEquals(0L, c.downloadCache.getCachedBytes(song.id, 0, Long.MAX_VALUE).coerceAtLeast(0))
        }
    }

    @Test fun aHalfDownloadedEpisodeIsNotPlayedFromDownloads() {
        val song = episode()
        dropAfter = 2500
        assertTrue(runCatching { fetch(song) }.isFailure)
        file = bytes(4, 6000)
        assertArrayEquals(file, play(song))
    }

    @Test fun aRemovedDownloadThatWasPlayingGoesOnOnline() {
        val song = episode()
        fetch(song)
        val source = c.playbackDataSourceFactory().createDataSource()
        fun open(position: Long) = source.open(DataSpec.Builder().setUri(Uri.parse("prism://audio/${song.id}")).setPosition(position).build())
        away = true
        open(0)
        source.close()
        away = false
        c.downloadCache.removeResource(song.id)
        val before = asked.size
        open(4000)
        source.close()
        assertTrue(asked.size > before)
    }

    @Test fun aRedirectToTheHomeNetworkIsRefused() {
        val song = episode()
        redirect = "https://192.168.1.1/1.mp3"
        val error = runCatching { fetch(song) }.exceptionOrNull()
        assertNotNull(error)
        val refused = generateSequence(error) { it.cause }.filterIsInstance<RssException>().firstOrNull()
        assertEquals(RssProblem.OWN_NETWORK, refused?.problem)
        assertFalse(asked.any { it.url.host == "192.168.1.1" })
    }

    @Test fun aDownloadedEpisodeThatLeftTheFeedStaysInItsShow() {
        val song = episode()
        fetch(song)
        episodeInFeed = false
        val show = runBlocking { c.rssPodcasts.refresh(song.podcastId!!) }!!
        assertTrue(show.episodes.any { it.id == song.id })
    }

    @Test fun removingAShowDropsItsUnfinishedDownloadsAndKeepsFinishedOnes() {
        val song = episode()
        away = true
        c.downloads.manager.requirements = Requirements(0)
        c.downloads.download(song)
        waitFor("queued") { c.downloads.downloads.value[song.id] != null }
        val gone = runBlocking { c.rssPodcasts.remove(song.podcastId!!) }
        c.downloads.removeUnfinished(gone)
        waitFor("unfinished one gone") { c.downloads.downloads.value[song.id] == null }
    }

    @Test fun anErrorFromThePodcastsServerIsNotBlamedOnYouTube() {
        val song = episode()
        redirect = null
        away = false
        val answered = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(404, null, null, emptyMap(), spec(song), ByteArray(0))
        assertEquals(tr(R.string.rss_server_error, 404), com.prism.music.download.DownloadFailures.describe(answered, feed = true))
        assertEquals(tr(R.string.the_phone_ran_out_of_space), com.prism.music.download.DownloadFailures.describe(IOException("write failed: ENOSPC"), feed = true))
    }

    @Test fun onlyATapSaysThatAnEpisodeLeftItsFeed() {
        val song = episode()
        episodeInFeed = false
        runBlocking { c.rssPodcasts.refresh(song.podcastId!!) }
        c.downloads.manager.requirements = Requirements(0)
        c.downloads.download(song)
        c.downloads.downloadAll(listOf(song))
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(null, org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        c.downloads.downloadFromTap(song)
        waitFor("said") { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == tr(R.string.rss_episode_gone) }
        assertEquals(null, c.downloads.downloads.value[song.id])
    }

    @Test fun anEpisodeWhoseShowIsGoneIsNotQueued() {
        val song = Song("rss:nothing:here", "Gone", isEpisode = true, podcastId = "rss:nothing")
        c.downloads.manager.requirements = Requirements(0)
        c.downloads.download(song)
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(null, c.downloads.downloads.value[song.id])
    }
}
