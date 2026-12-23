package com.prism.music.connect

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.SongVersions
import com.prism.music.data.local.LocalLossless
import com.prism.music.data.local.OwnFiles
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.PrismMediaSourceFactory
import com.prism.music.playback.toMediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 1.9.2 I458 (#902): a YouTube song that plays on the phone from the listener's own FLAC is cast from that FLAC too, not
 * from YouTube's stream. The speaker is a [FakeRenderer]; what it's sent is what it fetched.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [CastPhoneFileTest.Extractor::class])
class CastPhoneFileTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var fake: FakeRenderer
    private var player: ExoPlayer? = null

    private val song = Song("flacmatched", "Paper Boats", listOf(ArtistRef("The Harbors", null)), durationSec = 10)
    private val uri = Uri.parse("content://media/external/audio/media/77")

    private val hooks = object : Cast.Hooks {
        override fun beforeCasting() = Unit
        override fun afterCasting() = Unit
        override fun remoteChanged() = Unit
    }

    /** The phone's own files, as the media store hands them out. */
    class Files : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = if (gone) null else "audio/flac"
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (gone) throw FileNotFoundException("$uri")
            return ParcelFileDescriptor.open(FLAC, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    /** Ten seconds of sound whose first samples say where it was read from: [FROM_FILE] or [FROM_STREAM]. */
    @Implements(MediaExtractor::class)
    class Extractor {
        private var sample: Byte = 0
        private var read = false

        @Implementation fun setDataSource(context: Context, uri: Uri, headers: Map<String, String>?) {
            context.contentResolver.openFileDescriptor(uri, "r")!!.close()
            if (noDecoder) throw java.io.IOException("no decoder")
            opened += "file"
            sample = FROM_FILE
        }
        @Implementation fun setDataSource(source: MediaDataSource) { opened += "stream"; sample = FROM_STREAM }
        @Implementation fun getTrackCount() = 1
        @Implementation fun getTrackFormat(index: Int): MediaFormat = MediaFormat.createAudioFormat("audio/opus", 48_000, 2).apply { setLong(MediaFormat.KEY_DURATION, 10_000_000) }
        @Implementation fun selectTrack(index: Int) = Unit
        @Implementation fun seekTo(timeUs: Long, mode: Int) = Unit
        @Implementation fun getSampleTime() = 0L
        @Implementation fun advance(): Boolean { read = true; return false }
        @Implementation fun readSampleData(buf: ByteBuffer, offset: Int): Int {
            if (read) return -1
            buf.put(ByteArray(SAMPLE) { sample })
            return SAMPLE
        }
    }

    @Before fun setUp() {
        gone = false
        noDecoder = false
        opened.clear()
        Robolectric.setupContentProvider(Files::class.java, "media")
        runBlocking { c.settings.editNow { it.clear() } }
        c.settings.setLossless(true)
        c.settings.setLosslessLocal(true)
        runBlocking { withTimeout(10_000) { c.settings.flow.first { OwnFiles.kinds(it).lossless } } }
        c.localLossless.use(listOf(LocalLossless.Track(uri, song.title, "The Harbors", 10_000, "audio/flac", FLAC.length())))
    }

    @After fun tearDown() {
        c.cast.disconnect(keepPlaying = true)
        player?.let { c.cast.detach(it); it.release() }
        player = null
        c.cast.prepareGate.setGated(false)
        c.localLossless.use(emptyList())
        c.versions.set(song.id, null)
        runBlocking { c.settings.editNow { it.clear() } }
        fake.close()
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
            assertTrue("timed out waiting for $what (${c.cast.state.value}, read: $opened, renderer: ${fake.actions.distinct()}, ${castProblems()})", System.nanoTime() < until)
            step()
        }
    }

    /** Casts [song] to a renderer that plays [sink]'s types; the types it was offered and what it got of the song. */
    private fun cast(vararg sink: String, refuse: Set<String> = emptySet()): FakeRenderer.Fetch {
        fake = FakeRenderer(sink = sink.joinToString(",") { "http-get:*:$it:*" }, refuse = refuse)
        val dsf = DataSource.Factory { CastNoRunAheadTest.RecordingWavDataSource(CastNoRunAheadTest.SILENT_WAV_60S, ConcurrentHashMap.newKeySet()) {} }
        val p = ExoPlayer.Builder(app, RenderersFactory { _, _, _, _, _ -> arrayOf(CastNoRunAheadTest.SilentAudioRenderer()) })
            .setMediaSourceFactory(PrismMediaSourceFactory(dsf, dsf, prepareGate = c.cast.prepareGate))
            .build()
        player = p
        c.cast.attach(p, hooks)
        p.setMediaItem(song.toMediaItem())
        p.prepare()
        p.play()
        waitFor("the phone playing") { p.playbackState == Player.STATE_READY }
        c.cast.connect(Describe.fetch(c.http, fake.location)!!)
        waitFor("the speaker playing") { fake.state == "PLAYING" }
        // Its header first (44 bytes); the song itself after that.
        waitFor("the song fetched") { fake.fetches.any { it.bytes.size > 44 } }
        return fake.fetches.first { it.bytes.size > 44 }
    }

    private fun assertDecodedFrom(sample: Byte, got: FakeRenderer.Fetch) {
        assertEquals("audio/wav", got.type)
        assertArrayEquals(ByteArray(64) { sample }, got.bytes.copyOf(64))
        assertTrue(fake.uri, fake.uri!!.endsWith("/${song.id}.wav"))
    }

    @Test fun aMatchedFlacGoesAsItIs() {
        val got = cast("audio/wav", "audio/flac")
        assertEquals("audio/flac", got.type)
        assertArrayEquals(FLAC.readBytes(), got.bytes)
        assertTrue("announced as FLAC, not converted: ${fake.meta}", "http-get:*:audio/flac:DLNA.ORG_OP=01;DLNA.ORG_CI=0" in fake.meta!!)
        assertEquals("YouTube's stream isn't read", emptyList<String>(), opened)
    }

    @Test fun aSpeakerWithoutFlacGetsItDecodedFromTheFile() {
        assertDecodedFrom(FROM_FILE, cast("audio/wav", "audio/mpeg"))
        assertTrue("$opened", "stream" !in opened)
    }

    @Test fun aSpeakerThatRefusesTheFlacGetsItDecodedFromTheFile() {
        assertDecodedFrom(FROM_FILE, cast("audio/wav", "audio/flac", refuse = setOf("audio/flac")))
        assertTrue("$opened", "stream" !in opened)
    }

    @Test fun withoutAMatchingFileTheStreamGoesAsBefore() {
        c.localLossless.use(emptyList())
        assertDecodedFrom(FROM_STREAM, cast("audio/wav", "audio/flac"))
    }

    @Test fun withLosslessOffTheStreamGoesAsBefore() {
        c.settings.setLossless(false)
        runBlocking { withTimeout(10_000) { c.settings.flow.first { !OwnFiles.kinds(it).any } } }
        assertDecodedFrom(FROM_STREAM, cast("audio/wav", "audio/flac"))
    }

    @Test fun aFileThatsGoneFallsBackToTheStream() {
        gone = true
        assertDecodedFrom(FROM_STREAM, cast("audio/wav", "audio/flac"))
    }

    /** An ALAC or AIFF file on a phone that can't decode it: the stream was sent before, and still is. */
    @Test fun aFileThisPhoneCantDecodeFallsBackToTheStream() {
        noDecoder = true
        assertDecodedFrom(FROM_STREAM, cast("audio/wav", "audio/mpeg"))
    }

    /** #243: a file picked as the song's version plays whatever the lossless switches say, here and on the speaker. */
    @Test fun aFilePickedAsTheVersionGoesToo() {
        c.localLossless.use(emptyList())
        c.versions.set(song.id, SongVersions.Pick(Song.LOCAL_PREFIX + "77", "My file"))
        assertEquals("audio/flac", cast("audio/wav", "audio/flac").type)
    }

    companion object {
        /** What casting logged went wrong, for a test's message. */
        internal fun castProblems() = ShadowLog.getLogs().filter { it.throwable != null }.takeLast(3).map { "${it.tag}: ${it.msg}: ${it.throwable.stackTraceToString().take(900)}" }

        internal val FLAC = File("src/test/resources/alac/tone.flac").absoluteFile
        /** No more than the fake decoder takes at once (512). */
        private const val SAMPLE = 256
        private const val FROM_FILE: Byte = 0x11
        private const val FROM_STREAM: Byte = 0x22
        @Volatile internal var gone = false
        /** The phone has no decoder for the file. */
        @Volatile private var noDecoder = false
        private val opened = CopyOnWriteArrayList<String>()
    }
}
