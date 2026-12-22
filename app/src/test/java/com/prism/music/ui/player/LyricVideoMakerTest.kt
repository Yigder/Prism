package com.prism.music.ui.player

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.prism.music.R
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Making the lyric card's video, with an encoder that only writes down what it is given (1.9.2). Every line here is made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class LyricVideoMakerTest {
    @get:Rule val compose = createComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val file get() = File(ctx.cacheDir, "share/lyrics.mp4")
    private val part get() = File(file.path + ".part")

    private val line = LyricLine(0, "one two", words = listOf(LyricWord(0, 200, "one "), LyricWord(200, 400, "two")))
    private val plan = LyricVideoPlan.of(listOf(line.text), listOf(line))!!

    private val open = AtomicInteger()
    private val most = AtomicInteger()
    private val made = AtomicInteger()

    /** [failAt]: -1 when it starts, a frame's number, or [Int.MAX_VALUE] never. [holdAt]: stops at that frame until [go]. */
    private inner class Fake(private val failAt: Int = Int.MAX_VALUE, private val holdAt: Int = -1) : LyricVideoEncoder {
        val held = CountDownLatch(1)
        val go = CountDownLatch(1)
        val times = ArrayList<Long>()
        var finished = false
        val released = AtomicInteger()
        private var out: OutputStream? = null
        private var thread: Thread? = null

        init { made.incrementAndGet(); most.accumulateAndGet(open.incrementAndGet(), ::maxOf) }

        override fun start(file: File, width: Int, height: Int, fps: Int) {
            thread = Thread.currentThread()
            out = file.outputStream()
            if (failAt == -1) error("no encoder here")
        }

        override fun frame(picture: Bitmap, timeUs: Long) {
            assertEquals("one thread throughout", thread, Thread.currentThread())
            if (times.size == failAt) error("broke off")
            out!!.write(1)
            times += timeUs
            if (times.size == holdAt) { held.countDown(); go.await(20, TimeUnit.SECONDS) }
        }

        override fun finish() { finished = true }
        override fun release() { released.incrementAndGet(); open.decrementAndGet(); out?.close(); go.countDown() }
    }

    private fun frames() = LyricShare.frames(ctx, listOf(line.text), "Paper Lanterns", "The Made-up Band", null, LyricCardShape.SQUARE, LyricCardGround.COLORS, 72)
    private suspend fun make(encoder: () -> LyricVideoEncoder, progress: (Int) -> Unit = {}) = LyricVideoMaker.make(plan, file, encoder, ::frames, progress)

    private fun nothingLeft(vararg fakes: Fake) {
        for (f in fakes) assertEquals("let go of once", 1, f.released.get())
        assertEquals(0, open.get())
        assertFalse("the half-written file is gone", part.exists())
    }

    @After fun clean() { file.parentFile?.deleteRecursively() }

    @Test fun aVideoIsMadeWhole() = runBlocking {
        val fake = Fake()
        val percents = ArrayList<Int>()
        assertTrue(make({ fake }) { percents += it })
        assertTrue(fake.finished)
        assertEquals(plan.frames, fake.times.size)
        assertEquals((0 until plan.frames).map(plan::timeUs), fake.times)
        assertEquals(plan.frames.toLong(), file.length())
        assertEquals(100, percents.last())
        assertEquals(percents.distinct().sorted(), percents)
        nothingLeft(fake)
    }

    @Test fun aFailureLeavesNothingAndTheNextOneWorks() = runBlocking {
        val atStart = Fake(failAt = -1)
        val halfway = Fake(failAt = 20)
        assertFalse(make({ atStart }))
        assertFalse(make({ halfway }))
        assertFalse("not even an encoder", make({ error("none") }))
        assertEquals(20, halfway.times.size)
        assertFalse(halfway.finished)
        nothingLeft(atStart, halfway)
        assertFalse(file.exists())
        // The card itself can't be drawn (no memory): the same.
        assertFalse(LyricVideoMaker.make(plan, file, { Fake() }, { throw OutOfMemoryError("made up") }, {}))
        assertTrue(make({ Fake() }))
        assertTrue(file.exists())
    }

    @Test fun cancelingStopsAtTheNextPicture() = runBlocking {
        val fake = Fake(holdAt = 10)
        val job = launch(Dispatchers.Default) { make({ fake }); error("it was canceled") }
        assertTrue(fake.held.await(20, TimeUnit.SECONDS))
        assertTrue("it is being written under another name", part.exists() && !file.exists())
        job.cancel()
        fake.go.countDown()
        job.cancelAndJoin()
        assertEquals(10, fake.times.size)
        assertFalse(fake.finished)
        nothingLeft(fake)
        assertFalse(file.exists())
    }

    @Test fun neverTwoAtOnce() = runBlocking {
        val first = Fake(holdAt = 5)
        val second = Fake().also { open.decrementAndGet(); most.set(1) }
        val a = async(Dispatchers.Default) { make({ first }) }
        assertTrue(first.held.await(20, TimeUnit.SECONDS))
        var asked = false
        val b = async(Dispatchers.Default) { make({ asked = true; most.accumulateAndGet(open.incrementAndGet(), ::maxOf); second }) }
        Thread.sleep(300)
        assertFalse("the second waits for the first", asked)
        first.go.countDown()
        assertTrue(a.await() && b.await())
        assertEquals(1, most.get())
        nothingLeft(first, second)
    }

    private val shareVideo get() = ctx.getString(R.string.lyric_share_video)
    private val cancel get() = ctx.getString(R.string.lyric_share_cancel)
    private var shown by mutableStateOf(true)

    private fun sheet(lines: List<LyricLine>, owner: LifecycleOwner? = null, encoder: () -> LyricVideoEncoder) = compose.setContent {
        val card = androidx.compose.runtime.remember { LyricCardChoice(ctx) }
        val sheet = @androidx.compose.runtime.Composable {
            CompositionLocalProvider(LocalCardLines provides lines) {
                if (shown) LyricCardSheet(LyricCardContent(lines.map { it.text }, "Paper Lanterns", "The Made-up Band", null), card, { shown = false }, {}, encoder)
            }
        }
        if (owner == null) sheet() else CompositionLocalProvider(LocalLifecycleOwner provides owner) { sheet() }
    }

    private fun shows(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test fun theSheetCancelsAndStartsAgain() {
        val fakes = listOf(Fake(holdAt = 5), Fake(failAt = 3))
        var next = 0
        open.set(0); most.set(0)
        sheet(listOf(line)) { most.accumulateAndGet(open.incrementAndGet(), ::maxOf); fakes[next++] }
        compose.onNodeWithText(shareVideo).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(20_000) { fakes[0].held.count == 0L }
        // The progress and Cancel are where the two buttons were: there is nothing to tap twice.
        compose.waitUntil(20_000) { shows(cancel) }
        assertFalse(shows(shareVideo) || shows(ctx.getString(R.string.lyric_share_button)))
        compose.onNodeWithText(cancel).performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(20_000) { shows(shareVideo) }
        // Started again before the first has stopped: it waits, then fails, with a plain message and the buttons back.
        compose.onNodeWithText(shareVideo).performClick()
        assertEquals(1, next)
        fakes[0].go.countDown()
        compose.waitUntil(20_000) { fakes[1].released.get() == 1 && shows(shareVideo) }
        assertEquals(ctx.getString(R.string.lyric_share_video_failed), ShadowToast.getTextOfLatestToast())
        assertEquals(1, most.get())
        nothingLeft(*fakes.toTypedArray())
        assertFalse(file.exists())
    }

    @Test fun closingTheSheetCancels() {
        val fake = Fake(holdAt = 5)
        sheet(listOf(line)) { fake }
        compose.onNodeWithText(shareVideo).performScrollTo().performClick()
        compose.waitUntil(20_000) { fake.held.count == 0L }
        shown = false
        compose.waitForIdle()
        fake.go.countDown()
        compose.waitUntil(20_000) { fake.released.get() == 1 && !part.exists() }
        assertFalse(fake.finished || file.exists())
    }

    @Test fun leavingTheAppCancels() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        val fake = Fake(holdAt = 5)
        sheet(listOf(line), owner) { fake }
        compose.onNodeWithText(shareVideo).performScrollTo().performClick()
        compose.waitUntil(20_000) { fake.held.count == 0L }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        fake.go.countDown()
        compose.waitUntil(20_000) { fake.released.get() == 1 && !part.exists() }
        assertFalse(fake.finished || file.exists())
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitUntil(20_000) { shows(shareVideo) }
    }

    /** On Windows, where these tests run, FileProvider doesn't know a path with backslashes as one in its folder. */
    @Implements(androidx.core.content.FileProvider::class)
    class ShareFolder {
        companion object {
            @JvmStatic @Implementation
            fun getUriForFile(context: Context, authority: String, file: File): android.net.Uri = android.net.Uri.parse("content://$authority/share/${file.name}")
        }
    }

    @Config(shadows = [ShareFolder::class], instrumentedPackages = ["androidx.core.content"])
    @Test fun aFinishedVideoOpensTheShareSheet() {
        sheet(listOf(line)) { Fake() }
        compose.onNodeWithText(shareVideo).performScrollTo().performClick()
        var chooser: android.content.Intent? = null
        compose.waitUntil(20_000) { org.robolectric.Shadows.shadowOf(ctx as android.app.Application).nextStartedActivity?.let { chooser = it }; chooser != null }
        @Suppress("DEPRECATION") val send = chooser!!.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals("video/mp4", send.type)
        assertTrue(send.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION") val uri = send.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)!!
        assertEquals("lyrics.mp4", uri.lastPathSegment)
        compose.waitUntil(20_000) { !shown }
    }

    @Test fun noWordTimesNoButton() {
        sheet(listOf(line, LyricLine(3_000, "no times here"))) { Fake() }
        compose.onNodeWithText(ctx.getString(R.string.lyric_share_button)).assertExists()
        assertFalse(shows(shareVideo))
    }

    @Test fun theSizeFitsWhatTheEncoderAsksFor() {
        assertEquals(720 to 1280, videoSize(720, 1280, 2, 2) { _, _ -> true })
        assertEquals(720 to 1280, videoSize(720, 1280, 16, 16) { _, _ -> true })
        assertEquals(704 to 1280, videoSize(720, 1280, 64, 64) { _, _ -> true })
        assertEquals("odd or no alignment is made even", 720 to 720, videoSize(720, 720, 1, 1) { w, h -> w % 2 == 0 && h % 2 == 0 })
        assertEquals("a small encoder", 528 to 960, videoSize(720, 1280, 16, 16) { _, h -> h <= 960 })
        assertEquals(null, videoSize(720, 1280, 16, 16) { _, _ -> false })
    }
}
