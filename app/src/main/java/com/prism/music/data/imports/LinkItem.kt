package com.prism.music.data.imports

import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * A song or album link from another service opened, pasted or shared into Prism (#800): what it names is read from the
 * service's public answer (no sign-in, cookie or token) and the same song or album is found on YouTube Music. Nothing is
 * asked until the listener sends a link, only that service is asked, over https, checked again after every redirect, and
 * its answer is untrusted. Each service is a [Source]: [SpotifyItem], [AppleItem], [DeezerItem], [TidalItem].
 */
object LinkItem {
    enum class Service(val label: String) { SPOTIFY("Spotify"), APPLE("Apple Music"), DEEZER("Deezer"), TIDAL("TIDAL") }

    enum class Kind(val path: String) { TRACK("track"), ALBUM("album") }

    /** [country] is the store an Apple link names. */
    data class Ref(val kind: Kind, val id: String, val country: String? = null)

    /** What the service says. [durationMs] is 0 for an album, or when it isn't said. */
    data class Info(val kind: Kind, val title: String, val artists: List<String>, val durationMs: Long = 0, val trackCount: Int = 0) {
        val artistText: String get() = artists.joinToString(", ")
    }

    sealed class Outcome {
        /** A sure match: play it. */
        data class PlaySong(val song: Song) : Outcome()
        /** A sure match: open it. */
        data class OpenAlbum(val album: AlbumItem) : Outcome()
        /** Not sure: the listener picks. */
        data class Songs(val info: Info, val songs: List<Song>) : Outcome()
        data class Albums(val info: Info, val albums: List<AlbumItem>) : Outcome()
        /** A short Spotify link that led to a playlist: the import screen's. */
        data class Playlist(val link: String) : Outcome()
        data class NotFound(val info: Info) : Outcome()
        /** The link leads to no song or album. */
        data object Dead : Outcome()
        /** The service's answer couldn't be read (no answer, too slow, or not as expected). */
        data object Unreadable : Outcome()
        data object Offline : Outcome()
        /** The service answered; the search on YouTube Music didn't. */
        data object SearchFailed : Outcome()
    }

    /** One service: what its links look like, and how its answer is read. */
    abstract class Source(val service: Service) {
        /** Hosts whose links name a song or album. */
        internal abstract val hosts: Set<String>
        /** Hosts of share links that only redirect. */
        internal open val shortHosts: Set<String> get() = emptySet()
        /** A plain name, nothing about the listener. */
        internal open val userAgent: String get() = "Prism"
        internal open val accept: String get() = "application/json"

        /** The song or album [url] names, when it is one of [hosts]'. */
        internal abstract fun ref(url: HttpUrl): Ref?

        internal abstract fun read(ref: Ref, web: Web): Page

        /** Where a short link led, when that is something else's to take. */
        internal open fun elsewhere(url: HttpUrl): Outcome? = null

        internal fun ours(url: HttpUrl) = url.isHttps && (url.host in hosts || url.host in shortHosts)

        /** The song or album a link names; null for playlists, short links and everything else. */
        open fun parse(input: String?): Ref? {
            val text = input?.trim().orEmpty()
            if (text.isEmpty()) return null
            val links = URL_IN_TEXT.findAll(text).map { trimLink(it.value) }.toList().ifEmpty { listOf(trimLink(text)) }
            return links.firstNotNullOfOrNull { link -> url(link)?.let(::ref) }
        }

        internal fun isShortLink(link: String): Boolean {
            val url = url(link) ?: return false
            return url.host in shortHosts && url.pathSegments.any { it.isNotBlank() }
        }

        /** The song, album or short link inside [text] (a share, or what was pasted), as the link itself. */
        open fun findIn(text: String?): String? {
            if (text.isNullOrBlank()) return null
            URL_IN_TEXT.findAll(text).map { trimLink(it.value) }.firstOrNull { parse(it) != null || isShortLink(it) }?.let { return it }
            // The link alone, without its https://.
            val bare = trimLink(text)
            if ("://" in bare || bare.any(Char::isWhitespace)) return null
            return if (parse(bare) != null || isShortLink(bare)) "https://$bare" else null
        }

        /** The link an incoming intent carries: a share (`ACTION_SEND`) or a link opened with Prism (`ACTION_VIEW`). */
        fun inIntent(action: String?, sharedText: String?, data: String?): String? = when (action) {
            "android.intent.action.SEND" -> findIn(sharedText)
            "android.intent.action.VIEW" -> findIn(data?.takeIf { it.startsWith("spotify:") || url(it)?.host.let { h -> h in hosts || h in shortHosts } })
            else -> null
        }
    }

    private val sources: List<Source> get() = listOf(SpotifyItem, AppleItem, DeezerItem, TidalItem)

    private fun sourceOf(input: String): Source? = sources.firstOrNull { it.parse(input) != null || it.findIn(input) != null }

    fun parse(input: String?): Ref? = sources.firstNotNullOfOrNull { it.parse(input) }

    fun findIn(text: String?): String? = sources.firstNotNullOfOrNull { it.findIn(text) }

    fun inIntent(action: String?, sharedText: String?, data: String?): String? =
        sources.firstNotNullOfOrNull { it.inIntent(action, sharedText, data) }

    /** Whose link [link] is, for the words shown about it. */
    fun serviceOf(link: String): Service = sourceOf(link)?.service ?: Service.SPOTIFY

    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val MAX_HOPS = 5
    private const val CALL_SECONDS = 10L
    private const val TIMEOUT_MS = 25_000L

    private val URL_IN_TEXT = Regex("https?://\\S+")
    /** Control characters and the marks that turn text around. */
    private val UNPRINTABLE = Regex("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]")
    private val SPACES = Regex("\\s+")
    internal val json = Json { ignoreUnknownKeys = true }

    private fun trimLink(s: String) = s.trim().trimEnd('.', ',', ')', '"', '\'', '>', ';')

    private fun url(raw: String): HttpUrl? = (if ("://" in raw) raw else "https://$raw").toHttpUrlOrNull()

    /**
     * Reads [input]'s song or album and finds it on YouTube Music. [searchSongs] and [searchAlbums] are YouTube Music's
     * searches; they are only asked when the service named something.
     */
    suspend fun find(
        input: String,
        http: OkHttpClient,
        searchSongs: suspend (String) -> List<Song>,
        searchAlbums: suspend (String) -> List<AlbumItem>,
    ): Outcome {
        val source = sourceOf(input) ?: return Outcome.Dead
        var read: Info? = null
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val client = http.newBuilder()
                    .followRedirects(false).followSslRedirects(false)
                    .callTimeout(CALL_SECONDS, TimeUnit.SECONDS)
                    .cookieJar(CookieJar.NO_COOKIES)
                    .build()
                val info = try {
                    when (val page = readPage(input, source, Web(client, source))) {
                        is Page.Item -> page.info
                        is Page.Done -> return@withContext page.outcome
                    }
                } catch (e: UnknownHostException) {
                    return@withContext Outcome.Offline
                } catch (e: IOException) {
                    return@withContext Outcome.Unreadable
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withContext Outcome.Unreadable
                }
                read = info
                try {
                    if (info.kind == Kind.TRACK) matchSong(info, searchSongs) else matchAlbum(info, searchAlbums)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: UnknownHostException) {
                    Outcome.Offline
                } catch (e: Exception) {
                    Outcome.SearchFailed
                }
            }
        } ?: if (read == null) Outcome.Unreadable else Outcome.SearchFailed
    }

    internal sealed class Page {
        data class Item(val info: Info) : Page()
        data class Done(val outcome: Outcome) : Page()

        companion object {
            val dead = Done(Outcome.Dead)
            val unreadable = Done(Outcome.Unreadable)
        }
    }

    /** What a service said, as a [Page]: unreadable without a title and an artist. */
    internal fun item(kind: Kind, title: String?, artists: List<String?>, durationMs: Long = 0, trackCount: Int = 0): Page {
        val name = clean(title)
        val by = artists.map(::clean).filter { it.isNotEmpty() }.distinct().take(10)
        if (name.isEmpty() || by.isEmpty()) return Page.unreadable
        return Page.Item(
            Info(
                kind, name, by,
                durationMs = if (kind == Kind.TRACK) durationMs.coerceAtLeast(0) else 0,
                trackCount = if (kind == Kind.ALBUM) trackCount else 0,
            )
        )
    }

    private fun clean(s: String?): String = s.orEmpty().replace(UNPRINTABLE, " ").replace(SPACES, " ").trim().take(200)

    internal class Answer(val code: Int, val location: HttpUrl?, val body: String?)

    /** [source]'s requests: no cookies, no redirects by themselves, nothing past [MAX_BYTES]. */
    internal class Web(private val client: OkHttpClient, private val source: Source) {
        fun get(url: HttpUrl): Answer {
            val request = Request.Builder().url(url)
                .header("User-Agent", source.userAgent)
                .header("Accept", source.accept)
                .build()
            return client.newCall(request).execute().use { r ->
                val location = if (r.code in 300..399) r.header("Location")?.let { url.resolve(it) } else null
                val body = if (r.isSuccessful) {
                    val bytes = r.body.source()
                    // One byte past the limit there: too big to be the answer asked for.
                    if (bytes.request(MAX_BYTES + 1)) null else bytes.buffer.readUtf8()
                } else null
                Answer(r.code, location, body)
            }
        }

        /** [start]'s answer, read by [parse]; redirects are followed only on [start]'s host and the source's own. */
        fun read(start: String, parse: (String) -> Page): Page {
            var url = start.toHttpUrlOrNull() ?: return Page.unreadable
            val first = url.host
            var hops = 0
            while (true) {
                val answer = get(url)
                if (answer.code == 404 || answer.code == 400) return Page.dead
                if (answer.code in 300..399) {
                    url = answer.location
                        ?.takeIf { it.isHttps && (it.host == first || source.ours(it)) && ++hops <= MAX_HOPS }
                        ?: return Page.unreadable
                    continue
                }
                return answer.body?.let(parse) ?: Page.unreadable
            }
        }
    }

    private fun readPage(input: String, source: Source, web: Web): Page {
        var found = source.parse(input)
        if (found == null) {
            // A short link: followed a redirect at a time until it names a song or album.
            var next = source.findIn(input)?.takeIf(source::isShortLink)?.let(::url)?.newBuilder()?.scheme("https")?.build()
                ?: return Page.dead
            var hops = 0
            while (found == null) {
                if (hops++ >= MAX_HOPS || !source.ours(next)) return Page.unreadable
                val answer = web.get(next)
                if (answer.code == 404) return Page.dead
                next = answer.location ?: return Page.unreadable
                if (!source.ours(next)) return Page.unreadable
                found = source.ref(next)
                if (found == null) source.elsewhere(next)?.let { return Page.Done(it) }
            }
        }
        return source.read(found ?: return Page.dead, web)
    }

    private suspend fun matchSong(info: Info, search: suspend (String) -> List<Song>): Outcome {
        val result = TrackMatcher(search).match(TrackToMatch(info.title, info.artists.joinToString("; "), durationMs = info.durationMs))
        val song = result.song
        return when {
            result.status == MatchStatus.SURE && song != null -> Outcome.PlaySong(song)
            result.status == MatchStatus.REVIEW && result.candidates.isNotEmpty() -> Outcome.Songs(info, result.candidates)
            else -> Outcome.NotFound(info)
        }
    }

    private suspend fun matchAlbum(info: Info, search: suspend (String) -> List<AlbumItem>): Outcome {
        val artist = info.artists.first()
        val outcome = judgeAlbum(info, search("${info.title} $artist"))
        if (outcome !is Outcome.NotFound || ImportKeys.core(info.title) == ImportKeys.norm(info.title)) return outcome
        // The title's brackets written otherwise on YouTube Music: once more without them.
        return judgeAlbum(info, search("${ImportKeys.core(info.title)} $artist"))
    }

    /** Sure only for the same whole title by the same artist; anything near it is the listener's to pick. */
    internal fun judgeAlbum(info: Info, found: List<AlbumItem>): Outcome {
        val full = ImportKeys.norm(info.title)
        val core = ImportKeys.core(info.title)
        val artist = ImportKeys.norm(info.artists.firstOrNull().orEmpty())
        fun byArtist(a: AlbumItem) = artist.isNotEmpty() && " $artist " in " ${ImportKeys.norm(a.subtitle)} "
        val albums = found.distinctBy { it.id }
        val sameTitle = albums.filter { ImportKeys.norm(it.title) == full }
        val exact = sameTitle.filter(::byArtist)
        if (exact.isNotEmpty()) {
            fun short(a: AlbumItem) = a.subtitle.substringBefore(" • ") in setOf("Single", "EP")
            val kind = when {
                info.trackCount in 1..3 -> exact.filter(::short)
                info.trackCount >= 7 -> exact.filterNot(::short)
                else -> emptyList()
            }.ifEmpty { exact }
            // The same subtitle twice (the explicit and the clean one): the first.
            return if (kind.map { it.subtitle }.distinct().size == 1) Outcome.OpenAlbum(kind.first())
            else Outcome.Albums(info, kind.take(3))
        }
        val near = albums.filter { byArtist(it) && (ImportKeys.core(it.title) == core || TrackMatcher.likeness(ImportKeys.core(it.title), core) >= 0.6) }
        val choices = (near + sameTitle).distinctBy { it.id }.take(3)
        return if (choices.isEmpty()) Outcome.NotFound(info) else Outcome.Albums(info, choices)
    }

    internal fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    internal fun JsonObject.o(k: String) = this[k] as? JsonObject
    internal fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    internal fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    internal fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
}
