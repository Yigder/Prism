package com.prism.music

import android.net.Uri
import android.os.Looper
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.offline.Download
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.Song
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import java.io.IOException

/**
 * 1.9.2 (T7), the fresh read of [RssDownloadTest]'s change: its faults, each as a test that fails until it's fixed, and
 * a few things that held. Downloads go through the app's own download manager, whose tries share one downloader.
 */
@RunWith(RobolectricTestRunner::class)
class RssDownloadReviewTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container

    @Volatile private var file = bytes(1, 6000)
    @Volatile private var etag: String? = "\"v1\""
    @Volatile private var modified: String? = null
    /** False: a 200 with everything, whatever was asked. */
    @Volatile private var ranges = true
    /** No length said (a chunked answer). */
    @Volatile private var chunked = false
    @Volatile private var type = "audio/mpeg"
    @Volatile private var code = 200
    /** The next audio answer stops after this many bytes; then [afterDrop] runs. */
    @Volatile private var dropAfter: Int? = null
    @Volatile private var afterDrop: () -> Unit = {}
    /** Before each audio answer, its number from 1. */
    @Volatile private var before: (Int) -> Unit = {}
    @Volatile private var away = false
    /** Bytes of audio sent in all: what the listener's data pays for. */
    private val sentAll = java.util.concurrent.atomic.AtomicInteger()
    private val asked = java.util.Collections.synchronizedList(mutableListOf<Request>())

    private fun bytes(seed: Int, size: Int) = ByteArray(size) { ((it * 31 + seed * 7) % 251).toByte() }

    private fun feed() = "<rss version=\"2.0\"><channel><title>Feed show</title><item><title>Episode 1</title><guid>g1</guid>" +
        "<enclosure url=\"https://cdn.example.com/1.mp3?token=SECRET\" type=\"audio/mpeg\"/></item></channel></rss>"

    @Before fun server() {
        Strings.resources = app.resources
        TestHooks.network = Interceptor { chain ->
            val req = chain.request()
            if (away) throw IOException("No network in this test")
            val ok = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            if (req.url.encodedPath.endsWith(".xml")) return@Interceptor ok.body(feed().toResponseBody("application/rss+xml".toMediaType())).build()
            asked += req
            before(asked.size)
            if (code != 200) return@Interceptor ok.code(code).body("".toResponseBody(null)).build()
            val from = req.header("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt()?.takeIf { ranges }
            val to = req.header("Range")?.substringAfter('-')?.toIntOrNull()?.takeIf { ranges }
            val whole = file
            if (from != null && from >= whole.size) return@Interceptor ok.code(416).header("Content-Range", "bytes */${whole.size}").body("".toResponseBody(null)).build()
            val part = whole.copyOfRange(from ?: 0, to?.let { minOf(it + 1, whole.size) } ?: whole.size)
            etag?.let { ok.header("ETag", it) }
            modified?.let { ok.header("Last-Modified", it) }
            if (!chunked) ok.header("Content-Length", part.size.toString())
            if (from != null) ok.code(206).header("Content-Range", "bytes $from-${from + part.size - 1}/${whole.size}")
            val cut = dropAfter
            dropAfter = null
            ok.body(body(part, cut)).build()
        }
    }

    @After fun close() { TestHooks.network = null }

    private fun body(all: ByteArray, cut: Int?): ResponseBody = object : okio.Source {
        private var sent = 0
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (cut != null && sent >= cut) { afterDrop(); throw IOException("The connection dropped") }
            if (sent >= all.size) return -1
            val n = minOf(byteCount.toInt(), (cut ?: all.size) - sent)
            sink.write(all, sent, n)
            sent += n
            sentAll.addAndGet(n)
            return n.toLong()
        }
        override fun timeout() = okio.Timeout.NONE
        override fun close() {}
    }.buffer().asResponseBody(type.toMediaType(), if (chunked) -1 else all.size.toLong())

    private fun episode(): Song {
        val show = runBlocking { c.rssPodcasts.add("https://feeds.example.com/show.xml") }
        return show.episodes.first().song(show)
    }

    private fun DataSource.from(song: Song, position: Long, atMost: Int = Int.MAX_VALUE): ByteArray {
        try {
            open(DataSpec.Builder().setUri(Uri.parse("prism://audio/${song.id}")).setPosition(position).build())
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(500)
            while (out.size() < atMost) {
                val n = read(buffer, 0, buffer.size)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            close()
        }
    }

    private fun play(song: Song, position: Long = 0) = c.playbackDataSourceFactory().createDataSource().from(song, position)

    private fun waitFor(what: String, seconds: Int = 15, done: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1000
        while (!done()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > until) fail("Timed out: $what")
            Thread.sleep(10)
        }
    }

    private fun state(song: Song) = c.downloads.downloads.value[song.id]?.state

    /** Downloads [song] as a tap does, to its end (all of the manager's tries, about 15 s). Null when it's there, else what the listener reads. */
    private fun download(song: Song): String? {
        // The app sets the network rule itself from the settings, so the test's phone is on Wi-Fi.
        val cm = c.app.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        for (cap in listOf(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET, android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED,
            android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) shadowOf(caps).addCapability(cap)
        shadowOf(caps).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        c.settings.setDownloadWifiOnly(false)
        c.downloads.download(song)
        waitFor("queued") { state(song) != null }
        c.downloads.manager.resumeDownloads()
        waitFor("an end, now ${state(song)}", 60) { state(song) == Download.STATE_COMPLETED || c.downloads.failures.value[song.id] != null }
        val said = c.downloads.failures.value[song.id]
        println("REVIEW ${asked.size} requests ${asked.map { it.header("Range") }}, state ${state(song)}, said: $said, sent: $sentAll, kept: ${c.downloadCache.getCachedBytes(song.id, 0, -1)}")
        return said
    }

    // ---- One download, two versions of the file

    @Test fun held_aDropWithTheSameFileGoesOn() {
        val song = episode()
        dropAfter = 2500
        assertEquals(null, download(song))
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aFileThatChangedAtADropStillDownloads() {
        val song = episode()
        dropAfter = 2500
        afterDrop = { file = bytes(2, 7000); etag = "\"v2\"" }
        assertEquals(null, download(song))
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aShorterFileAtADropStillDownloads() {
        val song = episode()
        dropAfter = 2500
        afterDrop = { file = bytes(3, 1000); etag = "\"v3\"" }
        assertEquals(null, download(song))
        away = true
        assertArrayEquals(file, play(song))
    }

    /** The signal goes for longer than the manager's tries; by the time it's back (Prism tries again by itself) the ad is another. */
    @Test fun aFileThatChangedWhileOfflineDownloadsOnTheNextTry() {
        val song = episode()
        dropAfter = 2500
        afterDrop = { away = true }
        assertTrue(download(song) != null)
        assertEquals("the part that came is kept", 2500L, c.downloadCache.getCachedBytes(song.id, 0, -1))
        away = false
        file = bytes(2, 7000); etag = "\"v2\""
        c.downloads.download(song)
        waitFor("taken up again") { state(song) != Download.STATE_FAILED }
        waitFor("an end", 60) { state(song) == Download.STATE_COMPLETED || state(song) == Download.STATE_FAILED }
        println("REVIEW next try: state ${state(song)}, ${asked.map { it.header("Range") }}, said ${c.downloads.failures.value[song.id]}")
        assertEquals(Download.STATE_COMPLETED, state(song))
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun held_aSecondTapAfterThatFailureFetchesItWhole() {
        val song = episode()
        dropAfter = 2500
        afterDrop = { file = bytes(2, 7000); etag = "\"v2\"" }
        if (download(song) != null) {
            c.downloads.remove(song.id)
            waitFor("removed") { state(song) == null }
            waitFor("its failure forgotten") { c.downloads.failures.value[song.id] == null }
            assertEquals(null, download(song))
        }
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun held_aFileThatIsNewEachTimeDownloadsWithoutADrop() {
        val song = episode()
        before = { n -> file = bytes(n, 6000 + n * 10); etag = "\"$n\"" }
        assertEquals(null, download(song))
        val kept = file
        away = true
        assertArrayEquals(kept, play(song))
    }

    @Test fun anotherFileOfTheSameLengthIsNotGluedOn() {
        val song = episode()
        etag = null
        modified = "Mon, 21 Dec 2026 10:00:00 GMT"
        dropAfter = 2500
        afterDrop = { file = bytes(2, 6000); modified = "Tue, 22 Dec 2026 10:00:00 GMT" }
        if (download(song) != null) return // Stopping is safe too.
        away = true
        val kept = play(song)
        assertTrue("two versions in one saved file", kept.contentEquals(file) || kept.contentEquals(bytes(1, 6000)))
    }

    // ---- Servers that say little

    @Test fun held_anAnswerWithNoLengthDownloadsWhole() {
        val song = episode()
        chunked = true; ranges = false; etag = null
        assertEquals(null, download(song))
        away = true
        assertArrayEquals(file, play(song))
        assertArrayEquals(file.copyOfRange(4000, file.size), play(song, 4000))
    }

    @Test fun anAnswerWithNoLengthSurvivesADrop() {
        val song = episode()
        chunked = true; ranges = false; etag = null
        dropAfter = 2500
        val said = download(song)
        assertTrue("$sentAll bytes sent for a file of ${file.size}", sentAll.get() <= 2 * file.size)
        assertEquals(null, said)
        away = true
        assertArrayEquals(file, play(song))
    }

    @Test fun aWebPageIsNotAnEpisode() {
        val song = episode()
        type = "text/html; charset=utf-8"
        file = "<html><body>Please sign in</body></html>".toByteArray()
        assertTrue("a sign-in page is kept as the downloaded episode", download(song) != null)
    }

    // ---- Playing while it comes down

    /** ExoPlayer opens the same source again for each seek: what it began online must not go on in another version of the file. */
    @Test fun anEpisodeBeingStreamedKeepsToItsOwnFileWhenTheDownloadFinishes() {
        val song = episode()
        val streamed = file
        val player = c.playbackDataSourceFactory().createDataSource()
        assertArrayEquals(streamed.copyOf(1000), player.from(song, 0, 1000))
        file = bytes(2, 7000); etag = "\"v2\""
        assertEquals(null, download(song))
        file = streamed; etag = "\"v1\""
        assertArrayEquals("bytes of the saved version", streamed.copyOfRange(5000, 6000), player.from(song, 5000))
    }

    @Test fun aSeekPastAShorterSavedFileStillPlays() {
        val song = episode()
        val streamed = file
        val player = c.playbackDataSourceFactory().createDataSource()
        player.from(song, 0, 1000)
        file = bytes(2, 4000); etag = "\"v2\""
        assertEquals(null, download(song))
        file = streamed; etag = "\"v1\""
        assertArrayEquals(streamed.copyOfRange(5000, 6000), player.from(song, 5000))
    }

    // ---- A private feed's link

    @Test fun held_aPrivateLinkIsNotInLogsWordsOrSettings() {
        val song = episode()
        code = 403
        val said = download(song)
        assertEquals(tr(R.string.rss_server_error, 403), said)
        assertTrue("asked with the link", asked.any { "SECRET" in it.url.toString() })
        val logged = ShadowLog.getLogs().filter { l -> "SECRET" in l.msg.orEmpty() || l.throwable?.stackTraceToString()?.contains("SECRET") == true }
        assertEquals(emptyList<String>(), logged.map { "${it.tag}: ${it.msg}" })
        val prefs = java.io.File(app.dataDir, "shared_prefs").listFiles().orEmpty().filter { "SECRET" in it.readText() }
        assertEquals(emptyList<String>(), prefs.map { it.name })
    }
}
