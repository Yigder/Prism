package com.prism.music.data.podcast

import android.content.SharedPreferences
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import com.prism.music.data.model.Song
import java.io.IOException

/**
 * An episode from a feed reads through [rss], everything else through [songs], so a feed's audio never goes near the
 * clients and resolvers that talk to YouTube, and no song near [RssGuard]'s. Picked per `open`, by the song id in
 * `prism://audio/<id>`: Cast's decoder and the tail player get it the same way as the main player.
 */
@OptIn(UnstableApi::class)
class RssOrSongSource(private val rss: DataSource, private val songs: DataSource) : DataSource {
    private var opened: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        rss.addTransferListener(transferListener)
        songs.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (isRss(dataSpec.uri)) rss else songs
        opened = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = opened?.read(buffer, offset, length) ?: error("not open")
    override fun getUri(): Uri? = opened?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = opened?.responseHeaders ?: emptyMap()

    override fun close() {
        val source = opened
        opened = null
        source?.close()
    }

    companion object {
        fun isRss(uri: Uri): Boolean = uri.scheme == "prism" && uri.lastPathSegment?.startsWith(Song.RSS_PREFIX) == true
    }
}

/**
 * I307b: an episode's video file, in video mode (`prism://video/<episode id>`): the link its feed published for it, read
 * through [upstream] (the feed client's, which holds nothing of YouTube's), with no cache of its own: a video is big, and
 * a downloaded episode is its sound only. An episode that left its feed is [RssProblem.EPISODE_GONE].
 */
@OptIn(UnstableApi::class)
fun rssVideoDataSourceFactory(store: RssPodcasts, upstream: DataSource.Factory): DataSource.Factory =
    rssVideoDataSourceFactory({ store.videoUrl(it) }, upstream)

/**
 * The same, with the episode's link looked up only when a video is opened ([videoUrl]), so making the factory (on the
 * main thread, as the player starts) never reads the feeds' file (Neon read of I307b).
 */
@OptIn(UnstableApi::class)
fun rssVideoDataSourceFactory(videoUrl: (String) -> String?, upstream: DataSource.Factory): DataSource.Factory =
    ResolvingDataSource.Factory(upstream) { spec ->
        val id = spec.uri.lastPathSegment.orEmpty()
        val link = videoUrl(id) ?: throw RssException(RssProblem.EPISODE_GONE)
        spec.buildUpon().setUri(link).setKey(id).build()
    }

/**
 * I307b: [song] is a feed's episode whose feed publishes a video for it now, by the feed as it stands ([videoUrl]), not
 * by the song's own mark: a queued or restored song keeps `hasVideo` after its feed drops the video or the show goes
 * (Neon read), and the Video button would offer a picture that can't load.
 */
fun rssHasVideo(song: Song, videoUrl: (String) -> String?): Boolean = song.isRss && videoUrl(song.id) != null

/**
 * I307b: whether a failed video gets another go at its streams. A feed's video file is a plain link with no other
 * way to ask for it (and its failure isn't YouTube's), so it goes straight back to the sound (Neon read).
 */
fun videoRetries(videoId: String): Boolean = !videoId.startsWith(Song.RSS_PREFIX)

/**
 * A downloaded episode from Downloads ([saved]), anything else streamed ([online]): chosen when it's first opened. One
 * source is opened again for each seek, and a download that finished meanwhile may be another version of the file (a new
 * ad stitched in), so what began online stays online until the next play. A saved file removed meanwhile goes online.
 */
class RssSavedFirst(private val saved: DataSource, private val online: DataSource, private val whole: (String) -> Boolean) : DataSource {
    private var current: DataSource? = null
    private var chosen: String? = null
    private var fromSaved = false

    override fun addTransferListener(transferListener: TransferListener) {
        saved.addTransferListener(transferListener)
        online.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val id = dataSpec.uri.lastPathSegment.orEmpty()
        val here = if (chosen == id && !fromSaved) false else whole(id)
        val source = if (here) saved else online
        current = source
        val length = source.open(if (here) dataSpec.buildUpon().setKey(id).build() else dataSpec)
        // Kept only once it opened: before that, nothing was played from either.
        chosen = id
        fromSaved = here
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    override fun getUri(): android.net.Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() {
        current?.close()
        current = null
    }
}

/** The file behind an episode's link isn't the one a part of was kept: [com.prism.music.download.RssDownloader] starts it over. */
class RssFileChanged : IOException("The podcast's file changed: starting over")

/**
 * One episode on its way into Downloads: the feed's own link ([link]), read by [http], [RssGuard]'s client. A file can
 * change between tries (a new ad stitched in, another tracking link), and two versions glued together play as noise: a
 * part-way download goes on only while the server says the same length, date and ETag as when it began ([marks]), else
 * what came goes ([discard]) and the download starts over.
 */
class RssDownloadSource(
    private val http: HttpDataSource,
    private val link: (String) -> String?,
    private val marks: SharedPreferences,
    private val discard: (String) -> Unit,
) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) = http.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val id = dataSpec.uri.lastPathSegment.orEmpty()
        val url = link(id) ?: throw RssException(RssProblem.EPISODE_GONE)
        val was = if (dataSpec.position == 0L) emptyList() else marks.getString(MARK + id, null)?.split('|', limit = 3).orEmpty()
        // Nothing was said about the part that's here, so nothing can match it: start over without spending data on an ask.
        if (dataSpec.position > 0 && was.all { it.isEmpty() }) startOver(id)
        val length = try {
            http.open(dataSpec.buildUpon().setUri(url).setKey(id).build())
        } catch (e: HttpDataSource.HttpDataSourceException) {
            // A sign-in or error page is not the episode: [http] refuses it ([isWebPage]) before a byte of it is stored.
            if (e is HttpDataSource.InvalidContentTypeException) throw RssException(RssProblem.WEB_PAGE)
            // Past the end of what's there now: the file got shorter (a 416, or a server without ranges that ran out).
            val past = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 416 || DataSourceException.isCausedByPositionOutOfRange(e)
            if (past && dataSpec.position > 0) startOver(id)
            throw e
        }
        val headers = http.responseHeaders
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
        // The whole file's length: after the "/" of a partial answer, else a whole answer's own.
        val total = header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            ?: header("Content-Length")?.toLongOrNull()?.takeIf { header("Content-Range") == null }
        // What tells one version of the file from another. The ETag goes last: it may hold a "|" of its own.
        val now = listOf(total?.toString().orEmpty(), header("Last-Modified").orEmpty(), header("ETag")?.removePrefix("W/").orEmpty())
        if (dataSpec.position == 0L) {
            marks.edit().putString(MARK + id, now.joinToString("|")).apply()
        } else {
            val both = was.zip(now).filter { (a, b) -> a.isNotEmpty() && b.isNotEmpty() }
            // Nothing to compare is as good as different.
            if (both.isEmpty() || both.any { (a, b) -> a != b }) startOver(id)
        }
        return length
    }

    private fun startOver(id: String): Nothing {
        http.close()
        discard(id)
        marks.edit().remove(MARK + id).apply()
        throw RssFileChanged()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = http.read(buffer, offset, length)
    override fun getUri(): android.net.Uri? = http.uri
    override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders
    override fun close() = http.close()

    companion object {
        /** Before the episode's id, among the downloads' formats ([marks]). */
        const val MARK = "feed:"

        private val WEB_PAGES = setOf("text/html", "application/xhtml+xml")

        /** For [http]'s content type check: an answer of [type] is a web page. */
        fun isWebPage(type: String?): Boolean = type?.substringBefore(';')?.trim()?.lowercase() in WEB_PAGES
    }
}
