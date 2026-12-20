package com.prism.music.playback

import android.net.ConnectivityManager
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.TestHooks
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/**
 * #845, the A16's third reading: with the player closed and the screen off, 37.9 MB an hour of Canvas and video came in
 * that nobody could see: loops for the songs ahead, and a music video's sync measure that ran for nearly five minutes.
 * Neither fetches anything now until the player is up on a screen that's on; then both go ahead.
 */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NobodyLooking845Test {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var service: ServiceController<PlaybackService>? = null

    private fun pass(ms: Long, until: () -> Boolean = { false }) {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end && !until()) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    /** [ms] of real time (Load ahead's own wait is real time), the main thread kept going. */
    private fun real(ms: Long, until: () -> Boolean = { false }) {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end && !until()) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(20)
        }
    }

    @Before fun fresh() { requests.clear(); bytes.clear() }

    @After fun tearDown() {
        service?.let { runCatching { it.destroy() } }
        service = null
        PlaybackServices.running = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun wifi() {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        shadowOf(cm).setActiveNetworkInfo(
            org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, android.net.NetworkInfo.State.CONNECTED,
            ),
        )
        assertTrue(!cm.isActiveNetworkMetered)
    }

    /** Canvas on, with loops from music videos (as on the A16). */
    private fun loopsOn() {
        c.settings.setCanvasEnabled(true)
        c.settings.setCanvasUseVideos(true)
        c.settings.setCanvasFillsBackground(true)
        pass(10_000) { c.settings.current.behavior.canvas.let { it.enabled && it.useVideos && it.fillsBackground } }
        assertTrue(c.settings.current.behavior.canvas.useVideos)
    }

    private fun asksAbout(word: String) = synchronized(requests) { requests.filter { word in it } }

    private fun song(id: String) = Song(id, "Title $id", listOf(ArtistRef("Artist $id")), durationSec = 200)

    @Test(timeout = 120_000) fun withThePlayerClosedAndTheScreenOffNoLoopIsFetchedForTheSongsAhead() {
        wifi(); loopsOn()
        c.visible.value = false
        c.canvasAhead.ahead(listOf(song("cv845a"), song("cv845b")))
        // Load ahead's own wait is 8 s; then a song's loop is looked for and fetched.
        real(15_000)
        assertEquals("asked about the songs ahead: ${asksAbout("cv845")}", emptyList<String>(), asksAbout("cv845"))
    }

    @Test(timeout = 120_000) fun withThePlayerUpTheLoopsAheadAreLookedFor() {
        wifi(); loopsOn()
        c.visible.value = true
        c.playerShown.value = true
        c.canvasAhead.ahead(listOf(song("cv845c")))
        real(20_000) { asksAbout("cv845c").isNotEmpty() }
        assertTrue("its loop is looked for: $requests", asksAbout("cv845c").isNotEmpty())
    }

    @Test(timeout = 120_000) fun thePlayerComingUpLooksForTheLoopsThatWaited() {
        wifi(); loopsOn()
        c.visible.value = false
        c.canvasAhead.ahead(listOf(song("cv845d")))
        real(11_000)
        assertEquals(emptyList<String>(), asksAbout("cv845d"))
        c.visible.value = true
        c.playerShown.value = true
        c.canvasAhead.ahead(listOf(song("cv845d")))
        real(20_000) { asksAbout("cv845d").isNotEmpty() }
        assertTrue("$requests", asksAbout("cv845d").isNotEmpty())
    }

    /** Someone who watches music videos: songs are measured against theirs ahead, but only while the player shows. */
    @Test(timeout = 120_000) fun withThePlayerClosedAndTheScreenOffNoMusicVideoIsMeasured() {
        wifi()
        service = Robolectric.buildService(PlaybackService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        c.videoSync.noteWatched()
        c.visible.value = false
        service!!.get().prefetchVideo(song("vs845song"), "vs845video")
        // The measure waits ~3 s for the song to be under way (it isn't the player's), then fetches both.
        pass(20_000)
        val fetched = asksAbout("googlevideo").filter { "vs845" in it }
        assertEquals("fetched for the video's sync: $fetched", emptyList<String>(), fetched)
    }

    @Test(timeout = 120_000) fun withThePlayerUpAMusicVideoIsMeasuredAhead() {
        wifi()
        service = Robolectric.buildService(PlaybackService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        c.videoSync.noteWatched()
        c.visible.value = true
        c.playerShown.value = true
        service!!.get().prefetchVideo(song("vs845song2"), "vs845video2")
        pass(30_000) { asksAbout("googlevideo").any { "vs845video2" in it } }
        assertTrue("$requests", asksAbout("googlevideo").any { "vs845video2" in it })
    }

    /** The player going out of sight (the screen off) stops a measure under way: nothing more is fetched for it. */
    @Test(timeout = 120_000) fun aMeasureUnderWayStopsWhenThePlayerGoesOutOfSight() {
        wifi()
        service = Robolectric.buildService(PlaybackService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        c.videoSync.noteWatched()
        c.visible.value = true
        c.playerShown.value = true
        service!!.get().prefetchVideo(song("vs845song3"), "vs845video3")
        fun began() = asksAbout("googlevideo").any { "845song3" in it || "845video3" in it }
        pass(20_000) { began() }
        assertTrue("it began: $requests", began())
        c.visible.value = false
        real(6_000)
        val got = bytes.filterKeys { it.endsWith("845song3") || it.endsWith("845video3") }.values.sumOf { it.get() }
        val asked = asksAbout("googlevideo").filter { "vs845" in it }
        println("#845 video sync stopped after $got bytes; asked: $asked")
        assertTrue("stopped within a read or two, not the ${asked.size} ranges asked for: $got bytes", got < 160_000)
        assertTrue("not remembered as unmatched: asked again when the player shows", c.videoSync.cached("vs845song3", "vs845video3") == null)
    }

    companion object {
        /** Every request, its address and body. */
        private val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        /** Song or video id -> bytes of googlevideo answers read by the app. */
        private val bytes = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

        /** [n] bytes for [id], 4 KB at a time with a pause between (a phone's Wi-Fi, not a test's memory), counted as read. */
        private fun slowBody(id: String, n: Int): okhttp3.ResponseBody {
            val count = bytes.getOrPut(id) { java.util.concurrent.atomic.AtomicLong() }
            val source = object : okio.Source {
                var left = n.toLong()
                override fun read(sink: okio.Buffer, byteCount: Long): Long {
                    if (left <= 0) return -1
                    Thread.sleep(30)
                    val k = minOf(byteCount, left, 4_096L)
                    sink.write(ByteArray(k.toInt()))
                    left -= k
                    count.addAndGet(k)
                    return k
                }
                override fun timeout() = okio.Timeout.NONE
                override fun close() {}
            }
            return source.buffer().asResponseBody(null, n.toLong())
        }

        private const val LENGTH = 400_000

        private fun playable(id: String): String {
            fun f(itag: Int, mime: String, kbps: Int) = """{"itag":$itag,"mimeType":"$mime","averageBitrate":"${kbps}000","contentLength":"$LENGTH","approxDurationMs":"200000",""" +
                """"url":"https://rr1---sn-test.googlevideo.com/videoplayback?id=o-$id&ei=e$id&itag=$itag&expire=9999999999&clen=$LENGTH&c=VISIONOS"}"""
            val opus = "audio/webm; codecs=\\\"opus\\\""
            val aac = "audio/mp4; codecs=\\\"mp4a.40.5\\\""
            return """{"playabilityStatus":{"status":"OK"},"streamingData":{"expiresInSeconds":"21600","adaptiveFormats":[""" +
                """${f(251, opus, 130)},${f(249, opus, 50)},${f(139, aac, 48)}]},"videoDetails":{"lengthSeconds":"200"}}"""
        }

        @BeforeClass @JvmStatic fun youTube() {
            TestHooks.network = Interceptor { chain ->
                val req = chain.request()
                val body = runCatching { okio.Buffer().also { req.body?.writeTo(it) }.readUtf8() }.getOrDefault("")
                requests += "${req.url} $body"
                val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fake")
                fun json(code: Int, text: String) = b.code(code).body(text.toResponseBody("application/json".toMediaType())).build()
                when {
                    req.url.host.endsWith("googlevideo.com") -> {
                        val range = req.header("Range")?.substringAfter("bytes=")
                        val from = range?.substringBefore('-')?.toIntOrNull() ?: 0
                        val to = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(LENGTH - 1) ?: (LENGTH - 1)
                        val id = req.url.queryParameter("id").orEmpty().removePrefix("o-")
                        b.code(if (range != null) 206 else 200).header("Content-Length", "${to - from + 1}")
                            .apply { if (range != null) header("Content-Range", "bytes $from-$to/$LENGTH") }
                            .body(slowBody(id, to - from + 1)).build()
                    }
                    req.url.encodedPath.endsWith("/player") -> {
                        val o = runCatching { InnerTube.json.parseToJsonElement(body).jsonObject }.getOrNull()
                        val client = o?.get("context")?.jsonObject?.get("client")?.jsonObject?.get("clientName")?.toString()?.trim('"')
                        val id = o?.get("videoId")?.toString()?.trim('"').orEmpty()
                        json(200, if (client == "VISIONOS") playable(id) else """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"nope"}}""")
                    }
                    req.url.encodedPath.contains("visitor_id") -> json(200, """{"responseContext":{"visitorData":"v"}}""")
                    else -> json(404, "{}")
                }
            }
        }

        @AfterClass @JvmStatic fun internetBack() { TestHooks.network = null }
    }
}
