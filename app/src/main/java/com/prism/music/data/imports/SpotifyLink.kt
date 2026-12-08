package com.prism.music.data.imports

import com.prism.music.data.spotify.SpotifyTrack
import com.prism.music.data.spotify.SpotifyWeb
import com.prism.music.data.spotify.SpotifyWebParse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Reads a public Spotify playlist from its share link without a Spotify sign-in or API key.
 *
 * Spotify's public embed page (`open.spotify.com/embed/playlist/<id>`) carries the playlist's title, cover, up to 100
 * tracks, and an anonymous web-player token inside its `__NEXT_DATA__` script. With that token, Prism pages through the
 * whole playlist (past 100 songs, with album names and clean artist lists) via the same read-only `fetchPlaylist` query
 * and persisted-query code book [SpotifyWeb] uses, falling back to the embed's track list if Spotify changes the query.
 * Nothing is written to Spotify and no third-party service is contacted.
 */
object SpotifyLink {
    const val EMBED_CAP = 100
    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 100
    private const val PAGE_PAUSE_MS = 200L
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val ID = Regex("^[A-Za-z0-9]{15,32}$")
    private val URL_IN_TEXT = Regex("https?://\\S+")
    private val URI_IN_TEXT = Regex("spotify:(?:user:[^:\\s]+:)?playlist:([A-Za-z0-9]{15,32})")
    private val NEXT_DATA = Regex(
        """<script\s+id="__NEXT_DATA__"\s+type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val PLAY_HOSTS = setOf("open.spotify.com", "play.spotify.com")
    private val SHORT_HOSTS = setOf("spotify.link", "spoti.fi")
    private val JSON_MEDIA = "application/json; charset=UTF-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    data class Ref(val id: String, val privateToken: Boolean = false)

    sealed class Outcome {
        data class Loaded(
            val playlist: LibraryPlaylist,
            val tracks: List<SpotifyTrack>,
            val coverUrl: String?,
            /** True when Pathfinder wasn't available and the embed page stopped at [EMBED_CAP] songs. */
            val truncated: Boolean = false,
        ) : Outcome()

        sealed class Error : Outcome() {
            data object BadLink : Error()
            data class NotFoundOrPrivate(val hadPrivateToken: Boolean = false) : Error()
            data object Empty : Error()
            data class Network(val detail: String) : Error()
        }
    }

    internal data class Embed(
        val name: String,
        val coverUrl: String?,
        val tracks: List<SpotifyTrack>,
        val accessToken: String?,
    )

    /**
     * Parses a Spotify playlist URL (`open.spotify.com/playlist/…`, including `/intl-xx/`, `/embed/`, `/user/name/`,
     * and query parameters) or URI (`spotify:playlist:…`). Returns null for other links or short links (use [isShortLink]).
     */
    fun parse(input: String?): Ref? {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        URI_IN_TEXT.find(trimmed)?.let { return Ref(it.groupValues[1]) }
        val candidates = URL_IN_TEXT.findAll(trimmed)
            .map { it.value.trimEnd('.', ',', ')', '"', '\'', '>', ';') }
            .toList()
            .ifEmpty { listOf(if ("://" in trimmed) trimmed else "https://$trimmed") }
        for (raw in candidates) {
            val url = raw.toHttpUrlOrNull() ?: continue
            if (url.host.lowercase() !in PLAY_HOSTS) continue
            val segs = url.pathSegments.filter { it.isNotBlank() }
            val idx = segs.indexOf("playlist")
            if (idx < 0 || idx + 1 >= segs.size) continue
            val id = segs[idx + 1]
            if (!ID.matches(id)) continue
            val pt = !url.queryParameter("pt").isNullOrBlank()
            return Ref(id, privateToken = pt)
        }
        return null
    }

    /** True when [raw] is a Spotify short share URL (`spotify.link/…` or `spoti.fi/…`). */
    fun isShortLink(raw: String?): Boolean {
        val url = raw?.trim()?.trimEnd('.', ',', ')', '"', '\'', '>', ';')?.toHttpUrlOrNull() ?: return false
        return url.host.lowercase() in SHORT_HOSTS && url.pathSegments.any { it.isNotBlank() }
    }

    /**
     * First Spotify playlist link, URI, or Spotify short link inside [text] (e.g. from Android's Share sheet).
     */
    fun findIn(text: String?): String? {
        if (text.isNullOrBlank()) return null
        URI_IN_TEXT.find(text)?.let { return it.value }
        return URL_IN_TEXT.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', '"', '\'', '>', ';') }
            .firstOrNull { parse(it) != null || isShortLink(it) }
    }

    /** Parses the embed page's `__NEXT_DATA__` JSON into playlist info, fallback tracks, and anonymous token. */
    internal fun parseEmbed(html: String, id: String): Embed? {
        val raw = NEXT_DATA.find(html)?.groupValues?.get(1) ?: return null
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val state = root.o("props")?.o("pageProps")?.o("state") ?: return null
        val entity = state.o("data")?.o("entity") ?: return null
        val type = entity.str("type")
        if (type != null && !type.equals("playlist", ignoreCase = true)) return null
        val name = entity.str("name")?.takeIf { it.isNotBlank() }
            ?: entity.str("title")?.takeIf { it.isNotBlank() }
            ?: id
        val cover = entity.o("coverArt")?.arr("sources")?.let(::pickImage)
        val token = state.o("settings")?.o("session")?.str("accessToken")?.takeIf { it.isNotBlank() }
        val tracks = entity.arr("trackList").mapNotNull { t ->
            val uri = t.str("uri")?.takeIf { it.startsWith("spotify:track:") } ?: return@mapNotNull null
            val title = t.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // Spotify's embed joins multiple artists with ",\u00a0" (comma + NBSP), keeping commas inside names intact.
            val rawArtists = t.str("subtitle").orEmpty()
            val artists = rawArtists.split(",\u00a0")
                .map { it.replace('\u00a0', ' ').trim() }
                .filter { it.isNotBlank() }
            if (artists.isEmpty()) return@mapNotNull null
            SpotifyTrack(
                uri = uri,
                title = title,
                artists = artists,
                album = null,
                durationMs = t.long("duration") ?: 0L,
            )
        }
        return Embed(name = name, coverUrl = cover, tracks = tracks, accessToken = token)
    }

    /**
     * Fetches a public Spotify playlist from [rawInput] (a playlist URL, `spotify:playlist:` URI, or short link).
     * Calls [onProgress] with `(loaded, total)` while paging through large playlists.
     */
    suspend fun fetch(
        rawInput: String,
        http: OkHttpClient,
        codes: () -> List<String>,
        refreshCodes: suspend () -> Boolean,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        pause: suspend (Long) -> Unit = { delay(it) },
    ): Outcome = withContext(Dispatchers.IO) {
        val ref = resolveRef(rawInput, http) ?: return@withContext Outcome.Error.BadLink
        val embedReq = Request.Builder()
            .url("https://open.spotify.com/embed/playlist/${ref.id}")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val embedHtml = try {
            http.newCall(embedReq).execute().use { r ->
                when (r.code) {
                    in 200..299 -> r.body.string()
                    403, 404 -> return@withContext Outcome.Error.NotFoundOrPrivate(ref.privateToken)
                    else -> return@withContext Outcome.Error.Network("HTTP ${r.code}")
                }
            }
        } catch (e: Exception) {
            return@withContext Outcome.Error.Network(e.message ?: e.javaClass.simpleName)
        }
        val embed = parseEmbed(embedHtml, ref.id)
            ?: return@withContext Outcome.Error.NotFoundOrPrivate(ref.privateToken)

        var name = embed.name
        var tracks = embed.tracks
        var truncated = embed.tracks.size >= EMBED_CAP

        if (embed.accessToken != null) {
            when (val pf = fetchPathfinder(ref.id, embed.accessToken, http, codes, refreshCodes, onProgress, pause)) {
                is PathfinderResult.Loaded -> {
                    pf.name?.takeIf { it.isNotBlank() }?.let { name = it }
                    tracks = pf.tracks
                    truncated = false
                }
                PathfinderResult.NotFound -> return@withContext Outcome.Error.NotFoundOrPrivate(ref.privateToken)
                PathfinderResult.Failed -> Unit // Keep the embed's track list as a fallback.
            }
        }

        val clean = tracks.filter { it.title.isNotBlank() && it.artist.isNotBlank() }
        if (clean.isEmpty()) return@withContext Outcome.Error.Empty
        val playlist = LibraryPlaylist(
            name = name,
            tracks = clean.map { LibraryTrack(it.title, it.artist, it.album, it.uri) },
            uri = "spotify:playlist:${ref.id}",
        )
        Outcome.Loaded(playlist = playlist, tracks = clean, coverUrl = embed.coverUrl, truncated = truncated)
    }

    private fun resolveRef(rawInput: String, http: OkHttpClient): Ref? {
        parse(rawInput)?.let { return it }
        val short = findIn(rawInput)?.takeIf(::isShortLink) ?: return null
        val req = Request.Builder().url(short).header("User-Agent", USER_AGENT).build()
        return runCatching {
            http.newCall(req).execute().use { r -> parse(r.request.url.toString()) }
        }.getOrNull()
    }

    private sealed class PathfinderResult {
        data class Loaded(val name: String?, val tracks: List<SpotifyTrack>) : PathfinderResult()
        data object NotFound : PathfinderResult()
        data object Failed : PathfinderResult()
    }

    private sealed class QueryAnswer {
        data class Data(val data: JsonObject) : QueryAnswer()
        data object UnknownCode : QueryAnswer()
        data object Failed : QueryAnswer()
    }

    private suspend fun fetchPathfinder(
        id: String,
        token: String,
        http: OkHttpClient,
        codes: () -> List<String>,
        refreshCodes: suspend () -> Boolean,
        onProgress: (Int, Int) -> Unit,
        pause: suspend (Long) -> Unit,
    ): PathfinderResult {
        val tracks = ArrayList<SpotifyTrack>()
        var name: String? = null
        var offset = 0
        var activeCode: String? = null
        var refreshed = false

        for (pageIndex in 0 until MAX_PAGES) {
            if (pageIndex > 0) pause(PAGE_PAUSE_MS)
            val vars = JsonObject(mapOf(
                "uri" to JsonPrimitive("spotify:playlist:$id"),
                "offset" to JsonPrimitive(offset),
                "limit" to JsonPrimitive(PAGE_SIZE),
                "enableWatchFeedEntrypoint" to JsonPrimitive(false),
            ))
            val data = queryWithCodeFallback(http, token, vars, activeCode, codes, {
                if (refreshed) false else { refreshed = true; refreshCodes() }
            }) { activeCode = it } ?: return PathfinderResult.Failed

            val pl = data.o("playlistV2") ?: return PathfinderResult.Failed
            if (pl.str("__typename") == "NotFound") return PathfinderResult.NotFound
            if (pageIndex == 0) name = SpotifyWebParse.playlistName(data).first
            val page = runCatching { SpotifyWebParse.playlistItems(data) }.getOrNull() ?: return PathfinderResult.Failed
            tracks += page.items.filterNotNull()
            offset += page.items.size
            if (page.total > 0) onProgress(tracks.size, page.total)
            if (page.items.isEmpty() || offset >= page.total) break
        }
        return PathfinderResult.Loaded(name, tracks)
    }

    private suspend fun queryWithCodeFallback(
        http: OkHttpClient,
        token: String,
        vars: JsonObject,
        preferred: String?,
        codes: () -> List<String>,
        refresh: suspend () -> Boolean,
        onCodeWorked: (String) -> Unit,
    ): JsonObject? {
        var tried = emptySet<String>()
        repeat(2) { round ->
            val list = (listOfNotNull(preferred) + codes()).distinct().filter { it !in tried }
            for (code in list) {
                when (val a = postPathfinder(http, token, code, vars)) {
                    is QueryAnswer.Data -> { onCodeWorked(code); return a.data }
                    QueryAnswer.UnknownCode -> tried = tried + code
                    QueryAnswer.Failed -> return null
                }
            }
            if (round == 0 && !refresh()) return null
        }
        return null
    }

    private fun postPathfinder(http: OkHttpClient, token: String, code: String, vars: JsonObject): QueryAnswer {
        val req = Request.Builder()
            .url(SpotifyWeb.URL)
            .header("Authorization", "Bearer $token")
            .header("app-platform", "WebPlayer")
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(SpotifyWeb.body("fetchPlaylist", code, vars).toRequestBody(JSON_MEDIA))
            .build()
        val (status, text) = try {
            http.newCall(req).execute().use { r -> r.code to r.body.string() }
        } catch (_: Exception) {
            return QueryAnswer.Failed
        }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        val error = (root?.get("errors") as? JsonArray)?.firstOrNull()?.let { it as? JsonObject }?.str("message")
        return when {
            status == 412 || error?.contains("PersistedQueryNotFound", ignoreCase = true) == true -> QueryAnswer.UnknownCode
            status !in 200..299 || error != null -> QueryAnswer.Failed
            else -> root?.o("data")?.let { QueryAnswer.Data(it) } ?: QueryAnswer.Failed
        }
    }

    private fun pickImage(sources: List<JsonObject>): String? {
        val sized = sources.filter { it.str("url") != null }
        return (sized.filter { (it.int("width") ?: 0) >= 300 }.minByOrNull { it.int("width") ?: 0 }
            ?: sized.maxByOrNull { it.int("width") ?: 0 })?.str("url")
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.o(k: String) = this[k]?.takeIf { it !is JsonNull } as? JsonObject
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
}
