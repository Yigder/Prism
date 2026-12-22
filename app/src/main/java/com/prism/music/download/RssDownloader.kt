package com.prism.music.download

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import com.prism.music.data.model.Song
import com.prism.music.data.podcast.RssException
import com.prism.music.data.podcast.RssFileChanged
import com.prism.music.data.podcast.RssProblem
import java.io.IOException

/**
 * A feed episode's download. The manager's tries share one downloader, and Media3's keeps its place in the file, so once a
 * changed file has emptied the cache it would ask from the old byte for good: a new one ([make]) starts from the first
 * byte, at most [FRESH_STARTS] times in one download.
 */
@OptIn(UnstableApi::class)
class RssDownloader(private val make: () -> Downloader) : Downloader {
    private val lock = Any()
    private var inner = make()
    private var canceled = false
    private var freshStarts = 0
    private var gaveUp = false

    override fun download(progressListener: Downloader.ProgressListener?) {
        while (true) {
            val current = synchronized(lock) {
                if (canceled) return
                // The manager's further tries ask the server for nothing.
                if (gaveUp) throw RssException(RssProblem.KEEPS_CHANGING)
                inner
            }
            try {
                current.download(progressListener)
                return
            } catch (e: IOException) {
                if (generateSequence<Throwable>(e) { it.cause }.take(10).none { it is RssFileChanged }) throw e
                synchronized(lock) {
                    if (canceled) return
                    if (freshStarts == FRESH_STARTS) {
                        gaveUp = true
                        throw RssException(RssProblem.KEEPS_CHANGING, cause = e)
                    }
                    freshStarts++
                    inner = make()
                }
            }
        }
    }

    override fun cancel() = synchronized(lock) {
        canceled = true
        inner.cancel()
    }

    override fun remove() = synchronized(lock) { inner }.remove()

    companion object {
        const val FRESH_STARTS = 2

        /** [plain]'s downloader for everything; a feed episode's is wrapped. */
        fun factory(plain: DownloaderFactory) = DownloaderFactory { request ->
            if (request.id.startsWith(Song.RSS_PREFIX)) RssDownloader { plain.createDownloader(request) } else plain.createDownloader(request)
        }
    }
}
