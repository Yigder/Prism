package com.prism.music.connect

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.local.LocalLossless
import com.prism.music.data.local.OwnFiles
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.PrismMediaSourceFactory
import com.prism.music.playback.toMediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 1.9.2 I269 (#793): a Google speaker group gets a streamed song as it comes (Opus or AAC, about a tenth of the WAV it
 * got before), and the WAV when it can't load that. A single speaker, a TV and a DLNA renderer get what they always did.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [CastPhoneFileTest.Extractor::class])
class CastGroupFormatTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var player: ExoPlayer? = null
    private var device: FakeCastDevice? = null
    private var dlna: FakeRenderer? = null

    private val hooks = object : Cast.Hooks {
        override fun beforeCasting() = Unit
        override fun afterCasting() = Unit
        override fun remoteChanged() = Unit
    }

    @Before fun setUp() {
        CastPhoneFileTest.gone = false
        runBlocking { c.settings.editNow { it.clear() } }
    }

    @After fun tearDown() {
        c.cast.disconnect(keepPlaying = true)
        player?.let { c.cast.detach(it); it.release() }
        player = null
        c.cast.prepareGate.setGated(false)
        c.localLossless.use(emptyList())
        runBlocking { c.settings.editNow { it.clear() } }
        device?.close()
        dlna?.close()
    }

    private fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
        player?.playbackLooper?.let { looper ->
            val done = CountDownLatch(1)
            if (looper.thread.isAlive && Handler(looper).post { done.countDown() }) done.await(5, TimeUnit.SECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(15)
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!ok()) {
            assertTrue("timed out waiting for $what (${c.cast.state.value}, offered: $offered, ${CastPhoneFileTest.castProblems()})", System.nanoTime() < until)
            step()
        }
    }

    /** A song whose stream is [bytes], already loaded whole into the song cache. */
    private fun song(id: String, bytes: ByteArray): Song {
        val len = bytes.size.toLong()
        val hole = c.playerCache.startReadWrite(id, 0, len)
        val f = c.playerCache.startFile(id, 0, len)
        f.writeBytes(bytes)
        c.playerCache.commitFile(f, len)
        c.playerCache.releaseHoleSpan(hole!!)
        c.playerCache.applyContentMetadataMutations(id, ContentMetadataMutations().also { ContentMetadataMutations.setContentLength(it, len) })
        return Song(id, "Song $id", listOf(ArtistRef("The Harbors", null)), durationSec = 10)
    }

    private fun play(vararg songs: Song) {
        val dsf = DataSource.Factory { CastNoRunAheadTest.RecordingWavDataSource(CastNoRunAheadTest.SILENT_WAV_60S, ConcurrentHashMap.newKeySet()) {} }
        val p = ExoPlayer.Builder(app, RenderersFactory { _, _, _, _, _ -> arrayOf(CastNoRunAheadTest.SilentAudioRenderer()) })
            .setMediaSourceFactory(PrismMediaSourceFactory(dsf, dsf, prepareGate = c.cast.prepareGate))
            .build()
        player = p
        c.cast.attach(p, hooks)
        p.setMediaItems(songs.map { it.toMediaItem() })
        p.prepare()
        p.play()
        waitFor("the phone playing") { p.playbackState == Player.STATE_READY }
    }

    /** Plays [songs] to a Cast device of [model]; back once it plays. */
    private fun cast(vararg songs: Song, model: String = GoogleCastDevices.GROUP_MODEL, refuse: Set<String> = emptySet()): FakeCastDevice {
        val f = FakeCastDevice(tls = true, refuse = refuse).also { device = it }
        play(*songs)
        c.cast.connect(f.renderer().copy(name = "Downstairs", model = model))
        waitFor("the device playing") { f.state == "PLAYING" }
        return f
    }

    /** The types the device was asked to load, in order. */
    private val offered: List<String?>
        get() = device?.received.orEmpty().filter { it.first == CastNs.MEDIA && it.second["type"]?.jsonPrimitive?.content == "LOAD" }
            .map { it.second["media"]?.jsonObject?.get("contentType")?.jsonPrimitive?.content }

    @Test fun aGroupGetsOpusAsItComes() {
        val f = cast(song("groupopus", OPUS))
        assertEquals(listOf("audio/webm"), offered)
        assertArrayEquals(OPUS, URL(f.contentId).readBytes())
        assertEquals("the song's length", 10.0, f.durationS, 0.05)
    }

    @Test fun aGroupGetsAacAsItComes() {
        val f = cast(song("groupaac", AAC))
        assertEquals(listOf("audio/mp4"), offered)
        assertArrayEquals(AAC, URL(f.contentId).readBytes())
    }

    @Test fun aGroupCanAskForThePartItWants() {
        val f = cast(song("groupseek", OPUS))
        val part = URL(f.contentId).openConnection().apply { setRequestProperty("Range", "bytes=150000-150099") }.getInputStream().use { it.readBytes() }
        assertEquals(listOf("audio/webm"), offered)
        assertArrayEquals(OPUS.copyOfRange(150_000, 150_100), part)
    }

    @Test fun aGroupThatCantLoadItGetsTheWav() {
        val f = cast(song("grouprefused", OPUS), refuse = setOf("audio/webm"))
        assertEquals(listOf("audio/webm", "audio/wav"), offered)
        assertTrue(f.contentId, f.contentId!!.endsWith(".wav"))
    }

    /** Refusing Opus says nothing about the listener's own FLACs: those still go as they are, and the next stream as WAV. */
    @Test fun afterARefusalFilesStillGoAsTheyAre() {
        Robolectric.setupContentProvider(CastPhoneFileTest.Files::class.java, "media")
        c.settings.setLossless(true)
        c.settings.setLosslessLocal(true)
        runBlocking { withTimeout(10_000) { c.settings.flow.first { OwnFiles.kinds(it).lossless } } }
        val mine = Song("groupflac", "Paper Boats", listOf(ArtistRef("The Harbors", null)), durationSec = 10)
        c.localLossless.use(listOf(LocalLossless.Track(Uri.parse("content://media/external/audio/media/77"), mine.title, "The Harbors", 10_000, "audio/flac", CastPhoneFileTest.FLAC.length())))
        cast(song("groupfirst", OPUS), mine, song("grouplast", OPUS), refuse = setOf("audio/webm"))
        player!!.seekToNextMediaItem()
        waitFor("the FLAC") { offered.size == 3 }
        player!!.seekToNextMediaItem()
        waitFor("the last song") { offered.size == 4 }
        assertEquals(listOf("audio/webm", "audio/wav", "audio/flac", "audio/wav"), offered)
    }

    /** Anything else (a video's file with its sound, a podcast) isn't sent as it is. */
    @Test fun aGroupGetsOtherFilesAsWav() {
        cast(song("groupvideo", VIDEO))
        assertEquals(listOf("audio/wav"), offered)
    }

    @Test fun oneSpeakerStillGetsTheWav() {
        cast(song("onespeaker", OPUS), model = "Google Nest Mini")
        assertEquals(listOf("audio/wav"), offered)
    }

    @Test fun aDlnaSpeakerStillGetsTheWav() {
        val r = FakeRenderer(sink = "http-get:*:audio/wav:*,http-get:*:audio/webm:*,http-get:*:audio/mp4:*").also { dlna = it }
        play(song("dlnaspeaker", OPUS))
        c.cast.connect(Describe.fetch(c.http, r.location)!!)
        waitFor("the speaker playing") { r.state == "PLAYING" }
        assertTrue(r.uri, r.uri!!.endsWith("/dlnaspeaker.wav"))
    }

    companion object {
        private fun file(vararg head: Int) = ByteArray(200_000) { i -> (head.getOrNull(i) ?: (i * 31 % 251)).toByte() }
        /** The first bytes YouTube's Opus (WebM), its AAC (an MP4 made for streaming) and its picture-and-sound MP4 start with. */
        private val OPUS = file(0x1A, 0x45, 0xDF, 0xA3)
        private val AAC = file(0, 0, 0, 0x18, 'f'.code, 't'.code, 'y'.code, 'p'.code, 'd'.code, 'a'.code, 's'.code, 'h'.code)
        private val VIDEO = file(0, 0, 0, 0x18, 'f'.code, 't'.code, 'y'.code, 'p'.code, 'm'.code, 'p'.code, '4'.code, '2'.code)
    }
}
