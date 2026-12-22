package com.prism.music

import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import com.prism.music.data.podcast.RssException
import com.prism.music.data.podcast.RssFileChanged
import com.prism.music.data.podcast.RssProblem
import com.prism.music.download.RssDownloader
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** 1.9.2 (T7): a changed file starts over with a new downloader, within a limit, and cancel and remove still reach it. */
@RunWith(RobolectricTestRunner::class)
class RssDownloaderTest {
    @Before fun words() { Strings.resources = ApplicationProvider.getApplicationContext<PrismApp>().resources }

    private class Fake(val does: (Fake) -> Unit) : Downloader {
        var runs = 0
        var canceled = false
        var removed = false
        override fun download(progressListener: Downloader.ProgressListener?) { runs++; does(this) }
        override fun cancel() { canceled = true }
        override fun remove() { removed = true }
    }

    private val made = mutableListOf<Fake>()
    private fun changed(): Nothing = throw IOException("wrapped", RssFileChanged())
    private fun downloader(does: (Fake) -> Unit) = RssDownloader { Fake(does).also { made += it } }

    @Test fun aCancelBetweenTwoDownloadersStartsNoSecondOne() {
        lateinit var d: RssDownloader
        d = downloader { d.cancel(); changed() }
        d.download(null)
        assertEquals(1, made.size)
        assertTrue(made[0].canceled)
    }

    @Test fun cancelAndRemoveReachTheOneInUse() {
        lateinit var d: RssDownloader
        d = downloader { if (made.size == 1) changed() else { d.cancel(); d.remove() } }
        d.download(null)
        assertEquals(2, made.size)
        assertTrue(made[1].canceled && made[1].removed)
        assertTrue(!made[0].canceled && !made[0].removed)
    }

    @Test fun twoFreshStartsAndThenWordsWithNothingAskedAgain() {
        val d = downloader { changed() }
        repeat(3) {
            val said = runCatching { d.download(null) }.exceptionOrNull() as RssException
            assertEquals(RssProblem.KEEPS_CHANGING, said.problem)
            assertEquals(tr(R.string.rss_keeps_changing), said.message)
        }
        assertEquals(1 + RssDownloader.FRESH_STARTS, made.size)
        assertEquals(List(made.size) { 1 }, made.map { it.runs })
    }

    @Test fun anyOtherErrorIsLeftToTheManager() {
        val error = IOException("The connection dropped")
        val d = downloader { throw error }
        assertSame(error, runCatching { d.download(null) }.exceptionOrNull())
        assertEquals(1, made.size)
    }

    @Test fun aSongKeepsThePlainDownloader() {
        val plain = mutableListOf<Fake>()
        val factory = RssDownloader.factory(DownloaderFactory { Fake {}.also { plain += it } })
        fun request(id: String) = DownloadRequest.Builder(id, android.net.Uri.parse("prism://audio/$id")).build()
        assertSame(factory.createDownloader(request("dQw4w9WgXcQ")), plain.last())
        assertNotSame(factory.createDownloader(request("video:dQw4w9WgXcQ")).javaClass, RssDownloader::class.java)
        assertTrue(factory.createDownloader(request("rss:show:1")) is RssDownloader)
    }
}
