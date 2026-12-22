package com.prism.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord
import com.prism.music.ui.player.CodecLyricVideoEncoder
import com.prism.music.ui.player.LyricCardGround
import com.prism.music.ui.player.LyricCardShape
import com.prism.music.ui.player.LyricShare
import com.prism.music.ui.player.LyricVideoMaker
import com.prism.music.ui.player.LyricVideoPlan
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * The lyric card's video (1.9.2) with the phone's own encoder, which the unit tests don't have. Silent; every word and the
 * cover are made up. The video is left in the test's cache as `lyric-video-test/story.mp4`, and its size and the time it
 * took are in the log under "LyricVideoTest".
 */
@RunWith(AndroidJUnit4::class)
class LyricVideoDeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val dir = File(ctx.cacheDir, "lyric-video-test")
    private val texts = listOf("The kettle hums a tune at seven", "I left the window open for the rain", "and every streetlight learned my name")

    /** Each word half a second, one after the other: 21 words, 10.4 s, so the video is 12 s. */
    private val plan = run {
        var at = 1_000L
        val lines = texts.map { text ->
            val words = text.split(" ")
            LyricLine(at, text, words = words.map { w -> LyricWord(at, at + WORD_MS, "$w ").also { at += WORD_MS } })
        }
        LyricVideoPlan.of(texts, lines)!!
    }

    private fun cover(): Bitmap = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 720f, 720f, Color.rgb(230, 90, 60), Color.rgb(40, 60, 160), Shader.TileMode.CLAMP) })
    }

    private fun frames(shape: LyricCardShape, style: LyricCardGround) =
        cover().let { LyricShare.frames(ctx, texts, "Paper Lanterns", "The Made-up Band", it, shape, style, LyricShare.VIDEO_WIDTH, it) }

    private fun check(file: File, width: Int, height: Int) {
        val seconds = plan.durationMs / 1000f
        val reader = MediaExtractor()
        try {
            reader.setDataSource(file.path)
            assertEquals("one track, no sound", 1, reader.trackCount)
            val format = reader.getTrackFormat(0)
            assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, format.getString(MediaFormat.KEY_MIME))
            assertEquals(width, format.getInteger(MediaFormat.KEY_WIDTH))
            assertEquals(height, format.getInteger(MediaFormat.KEY_HEIGHT))
            val length = format.getLong(MediaFormat.KEY_DURATION) / 1_000_000f
            assertTrue("$length s", abs(length - seconds) < 0.15f)
            reader.selectTrack(0)
            var pictures = 0
            while (reader.sampleTime >= 0) { pictures++; if (!reader.advance()) break }
            assertEquals("no picture is lost", plan.frames, pictures)
        } finally {
            reader.release()
        }
        // Read back: the words really fill, and the card is the right way up and in its own colors.
        val eyes = MediaMetadataRetriever()
        try {
            eyes.setDataSource(file.path)
            val first = eyes.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)!!
            val last = eyes.getFrameAtTime((plan.durationMs - 200) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            fun light(b: Bitmap) = (0 until b.height step 4).sumOf { y -> (0 until b.width step 4).sumOf { x -> Color.green(b.getPixel(x, y)).toLong() } }
            assertTrue("the last picture has more light in its words", light(last) > light(first) * 1.01)
        } finally {
            eyes.release()
        }
    }

    @Test fun aTwelveSecondStory() = runBlocking {
        assertEquals("the length asked for", 12_000f, plan.durationMs.toFloat(), 100f)
        val file = File(dir, "story.mp4")
        val began = SystemClock.elapsedRealtime()
        val made = LyricVideoMaker.make(plan, file, ::CodecLyricVideoEncoder, { frames(LyricCardShape.STORY, LyricCardGround.COLORS) }) {}
        val took = SystemClock.elapsedRealtime() - began
        Log.i("LyricVideoTest", "made=$made took=$took ms size=${file.length() / 1024} KB")
        assertTrue("the video was made", made)
        assertFalse(File(file.path + ".part").exists())
        check(file, 720, 1280)
        // At most 4 Mbit/s, give or take: 12 s is under 8 MB.
        assertTrue("${file.length()} bytes", file.length() in 20_000..8_000_000)
        assertTrue("$took ms", took < 40_000)
    }

    @Test fun canceledThenMadeAgain() = runBlocking {
        val file = File(dir, "square.mp4")
        // Canceled three times over: an encoder that wasn't let go of would run out soon after.
        repeat(3) {
            val going = CompletableDeferred<Unit>()
            val job = launch {
                LyricVideoMaker.make(plan, file, ::CodecLyricVideoEncoder, { frames(LyricCardShape.SQUARE, LyricCardGround.PAPER) }) { if (it > 5) going.complete(Unit) }
            }
            going.await()
            job.cancelAndJoin()
            assertFalse(file.exists() || File(file.path + ".part").exists())
        }
        assertTrue(LyricVideoMaker.make(plan, file, ::CodecLyricVideoEncoder, { frames(LyricCardShape.SQUARE, LyricCardGround.INSET) }) {})
        check(file, 720, 720)
    }

    @After fun clean() { File(dir, "square.mp4").delete() }

    private companion object { const val WORD_MS = 495L }
}
