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
 * A Spotify song or album link opened, pasted or shared into Prism (#800): the title, artist and length are read from
 * the link's public embed page (no sign-in, cookie or token) and the same song or album is found on YouTube Music.
 * Only Spotify's own hosts are asked, over https, checked again after every redirect. The page's text is untrusted.
 * Playlist links are [SpotifyLink]'s.
 */
object SpotifyItem {
    enum class Kind(val path: String) { TRACK("track"), ALBUM("album") }

    data class Ref(val kind: Kind, val id: String)

    /** What the link's page says. [durationMs] is 0 for an album. */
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
        /** A short link that led to a playlist: the import screen's. */
        data class Playlist(val link: String) : Outcome()
        data class NotFound(val info: Info) : Outcome()
        /** The link leads to no song or album. */
        data object Dead : Outcome()
        /** Spotify's page couldn't be read (no answer, too slow, or not as expected). */
        data object Unreadable : Outcome()
        data object Offline : Outcome()
        /** Spotify answered; the search on YouTube Music didn't. */
        data object SearchFailed : Outcome()
    }

    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val MAX_HOPS = 5
    private const val CALL_SECONDS = 10L
    private const val TIMEOUT_MS = 25_000L

    private val PLAY_HOSTS = setOf("open.spotify.com", "play.spotify.com")
    private val SHORT_HOSTS = setOf("spotify.link", "spoti.fi", "spotify.app.link")

    private val ID = Regex("^[A-Za-z0-9]{15,32}$")
    private val URI_IN_TEXT = Regex("spotify:(track|album):([A-Za-z0-9]{15,32})(?![A-Za-z0-9])")
    private val URL_IN_TEXT = Regex("https?://\\S+")
    private val PLAYLIST_IN_TEXT = Regex("spotify:(?:user:[^:\\s]+:)?playlist:|(?:open|play)\\.spotify\\.com/\\S*playlist/", RegexOption.IGNORE_CASE)
    private val NEXT_DATA = Regex(
        """<script\s+id="__NEXT_DATA__"\s+type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    /** Control characters and the marks that turn text around. */
    private val UNPRINTABLE = Regex("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]")
    private val SPACES = Regex("\\s+")
    private val json = Json { ignoreUnknownKeys = true }

    private fun trimLink(s: String) = s.trim().trimEnd('.', ',', ')', '"', '\'', '>', ';')

    private fun url(raw: String): HttpUrl? = (if ("://" in raw) raw else "https://$raw").toHttpUrlOrNull()

    private fun ref(url: HttpUrl): Ref? {
        if (url.host !in PLAY_HOSTS) return null
        val segs = url.pathSegments.filter { it.isNotBlank() }.dropWhile { it == "embed" || it.startsWith("intl-") }
        val kind = Kind.entries.firstOrNull { it.path == segs.getOrNull(0) } ?: return null
        val id = segs.getOrNull(1)?.takeIf { ID.matches(it) } ?: return null
        return Ref(kind, id)
    }

    /** The song or album a Spotify link or URI names; null for playlists, short links and everything else. */
    fun parse(input: String?): Ref? {
        val text = input?.trim().orEmpty()
        if (text.isEmpty()) return null
        URI_IN_TEXT.find(text)?.let { m -> return Ref(Kind.entries.first { it.path == m.groupValues[1] }, m.groupValues[2]) }
        val links = URL_IN_TEXT.findAll(text).map { trimLink(it.value) }.toList().ifEmpty { listOf(trimLink(text)) }
        return links.firstNotNullOfOrNull { link -> url(link)?.let(::ref) }
    }

    private fun isShortLink(link: String): Boolean {
        val url = url(link) ?: return false
        return url.host in SHORT_HOSTS && url.pathSegments.any { it.isNotBlank() }
    }

    /**
     * The song, album or short link inside [text] (a share, or what was pasted), as the link itself; null when there is
     * none, or the text holds a playlist link.
     */
    fun findIn(text: String?): String? {
        if (text.isNullOrBlank() || PLAYLIST_IN_TEXT.containsMatchIn(text)) return null
        URI_IN_TEXT.find(text)?.let { return it.value }
        URL_IN_TEXT.findAll(text).map { trimLink(it.value) }.firstOrNull { parse(it) != null || isShortLink(it) }?.let { return it }
        // The link alone, without its https://.
        val bare = trimLink(text)
        if ("://" in bare || bare.any(Char::isWhitespace)) return null
        return if (parse(bare) != null || isShortLink(bare)) "https://$bare" else null
    }

    /** The link an incoming intent carries: a share (`ACTION_SEND`) or a link opened with Prism (`ACTION_VIEW`). */
    fun inIntent(action: String?, sharedText: String?, data: String?): String? = when (action) {
        "android.intent.action.SEND" -> findIn(sharedText)
        "android.intent.action.VIEW" -> findIn(data?.takeIf { it.startsWith("spotify:") || url(it)?.host.let { h -> h in PLAY_HOSTS || h in SHORT_HOSTS } })
        else -> null
    }

    /**
     * Reads [input]'s page and finds its song or album. [searchSongs] and [searchAlbums] are YouTube Music's searches;
     * they are only asked when the page named something.
     */
    suspend fun find(
        input: String,
        http: OkHttpClient,
        searchSongs: suspend (String) -> List<Song>,
        searchAlbums: suspend (String) -> List<AlbumItem>,
    ): Outcome {
        var read: Info? = null
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val client = http.newBuilder()
                    .followRedirects(false).followSslRedirects(false)
                    .callTimeout(CALL_SECONDS, TimeUnit.SECONDS)
                    .cookieJar(CookieJar.NO_COOKIES)
                    .build()
                val info = try {
                    when (val page = readPage(input, client)) {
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

    private sealed class Page {
        data class Item(val info: Info) : Page()
        data class Done(val outcome: Outcome) : Page()
    }

    private class Answer(val code: Int, val location: HttpUrl?, val body: String?)

    private fun allowed(url: HttpUrl) = url.isHttps && (url.host in PLAY_HOSTS || url.host in SHORT_HOSTS)

    private fun get(url: HttpUrl, client: OkHttpClient): Answer {
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        return client.newCall(request).execute().use { r ->
            val location = if (r.code in 300..399) r.header("Location")?.let { url.resolve(it) } else null
            val body = if (r.isSuccessful) {
                val source = r.body.source()
                // One byte past the limit there: too big to be the page asked for.
                if (source.request(MAX_BYTES + 1)) null else source.buffer.readUtf8()
            } else null
            Answer(r.code, location, body)
        }
    }

    private fun readPage(input: String, client: OkHttpClient): Page {
        var found = parse(input)
        if (found == null) {
            // A short link: followed a redirect at a time until it names a song or album.
            var next = findIn(input)?.takeIf(::isShortLink)?.let(::url)?.newBuilder()?.scheme("https")?.build()
                ?: return Page.Done(Outcome.Dead)
            var hops = 0
            while (found == null) {
                if (hops++ >= MAX_HOPS || !allowed(next)) return Page.Done(Outcome.Unreadable)
                val answer = get(next, client)
                if (answer.code == 404) return Page.Done(Outcome.Dead)
                next = answer.location ?: return Page.Done(Outcome.Unreadable)
                if (!allowed(next)) return Page.Done(Outcome.Unreadable)
                found = ref(next)
                if (found == null && next.host in PLAY_HOSTS && "playlist" in next.pathSegments) return Page.Done(Outcome.Playlist(next.toString()))
            }
        }
        val target = found ?: return Page.Done(Outcome.Dead)
        var page = "https://open.spotify.com/embed/${target.kind.path}/${target.id}".toHttpUrlOrNull()!!
        var hops = 0
        while (true) {
            val answer = get(page, client)
            if (answer.code == 404 || answer.code == 400) return Page.Done(Outcome.Dead)
            if (answer.code in 300..399) {
                page = answer.location?.takeIf { allowed(it) && ++hops <= MAX_HOPS } ?: return Page.Done(Outcome.Unreadable)
                continue
            }
            return parsePage(answer.body ?: return Page.Done(Outcome.Unreadable), target.kind)
        }
    }

    private fun parsePage(html: String, kind: Kind): Page {
        val unreadable = Page.Done(Outcome.Unreadable)
        val data = NEXT_DATA.find(html)?.groupValues?.get(1) ?: return unreadable
        val props = (json.parseToJsonElement(data) as? JsonObject)?.o("props")?.o("pageProps") ?: return unreadable
        // A link to nothing still answers 200, and says so here.
        if (props.int("status") == 404) return Page.Done(Outcome.Dead)
        val entity = props.o("state")?.o("data")?.o("entity") ?: return unreadable
        if (entity.str("type") != kind.path) return unreadable
        val title = clean(entity.str("name") ?: entity.str("title"))
        if (title.isEmpty()) return unreadable
        val artists = if (kind == Kind.TRACK) {
            entity.arr("artists").map { clean(it.str("name")) }
        } else {
            // "A,\u00a0B": Spotify joins an album's artists with a comma and a no-break space.
            entity.str("subtitle").orEmpty().split(",\u00a0").map(::clean)
        }.filter { it.isNotEmpty() }.take(10)
        if (artists.isEmpty()) return unreadable
        return Page.Item(
            Info(
                kind, title, artists,
                durationMs = if (kind == Kind.TRACK) (entity.long("duration") ?: 0).coerceAtLeast(0) else 0,
                trackCount = if (kind == Kind.ALBUM) entity.arr("trackList").size else 0,
            )
        )
    }

    private fun clean(s: String?): String = s.orEmpty().replace(UNPRINTABLE, " ").replace(SPACES, " ").trim().take(200)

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

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
}
