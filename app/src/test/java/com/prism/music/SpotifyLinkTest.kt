package com.prism.music

import com.prism.music.data.imports.LibraryJob
import com.prism.music.data.imports.ParsedLibrary
import com.prism.music.data.imports.SpotifyLink
import com.prism.music.data.spotify.SpotifyWeb
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Importing a public Spotify playlist by link ([SpotifyLink]): URL/URI parsing, embed fallback, anonymous Pathfinder
 * paging past 100 tracks, persisted-query hash rotation, private/empty error handling, and idempotent LibraryJob merge.
 */
class SpotifyLinkTest {

    private fun fakeClient(handler: (Request, String?) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }
                handler(req, body)
            })
            .build()

    private fun response(req: Request, code: Int, body: String, mediaType: String = "application/json", finalUrl: String? = null): Response {
        val effectiveReq = if (finalUrl != null) req.newBuilder().url(finalUrl).build() else req
        return Response.Builder()
            .request(effectiveReq)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body(body.toResponseBody(mediaType.toMediaType()))
            .build()
    }

    private fun embedHtml(
        id: String,
        name: String,
        tracks: List<Triple<String, String, String>>,
        token: String? = "anon-token-1",
        cover: String? = "https://mosaic.scdn.co/300/$id",
    ): String {
        val listJson = tracks.joinToString(",") { (tid, title, subtitle) ->
            """{"uri":"spotify:track:$tid","title":"$title","subtitle":"$subtitle","duration":210000,"entityType":"track"}"""
        }
        val coverJson = if (cover != null) """"coverArt":{"sources":[{"url":"$cover","width":300,"height":300}]},""" else ""
        val sessJson = if (token != null) """"session":{"accessToken":"$token","isAnonymous":true}""" else ""
        return """
            <html><head></head><body>
            <script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"state":{
              "data":{"entity":{"type":"playlist","id":"$id","name":"$name",$coverJson"trackList":[$listJson]}},
              "settings":{$sessJson}
            }}}}
            </script></body></html>
        """.trimIndent()
    }

    private fun pfTrack(id: String, name: String, artist: String, album: String, ms: Long = 200_000L): String = """
        {"itemV2":{"__typename":"TrackResponseWrapper","data":{
          "uri":"spotify:track:$id","name":"$name","trackDuration":{"totalMilliseconds":$ms},
          "artists":{"items":[{"profile":{"name":"$artist"}}]},
          "albumOfTrack":{"name":"$album"}
        }}}
    """.trimIndent()

    private fun pfPage(name: String, total: Int, items: List<String>): String = """
        {"data":{"playlistV2":{"__typename":"Playlist","name":"$name","description":"",
          "content":{"totalCount":$total,"items":[${items.joinToString(",")}]}}}}
    """.trimIndent()

    // ---- Parsing & Share-sheet extraction

    @Test fun parsesAllPublicSpotifyPlaylistUrlAndUriVariants() {
        val id = "6WGDupG57XBcAsCSxYEOfT"
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("https://open.spotify.com/playlist/$id?si=6d5f1929"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("https://open.spotify.com/intl-it/playlist/$id"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("https://open.spotify.com/embed/playlist/$id"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("https://open.spotify.com/user/someone/playlist/$id?si=abc"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("https://play.spotify.com/playlist/$id"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("open.spotify.com/playlist/$id"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("spotify:playlist:$id"))
        assertEquals(SpotifyLink.Ref(id, false), SpotifyLink.parse("spotify:user:alice:playlist:$id"))
        assertEquals(SpotifyLink.Ref(id, true), SpotifyLink.parse("https://open.spotify.com/playlist/$id?si=abc&pt=secret123"))
    }

    @Test fun rejectsNonPlaylistUrlsAndFindsLinksInsideSharedMessages() {
        assertNull(SpotifyLink.parse("https://open.spotify.com/track/3sK8wGT43QFpWrvNQsrQya"))
        assertNull(SpotifyLink.parse("https://open.spotify.com/album/4aawyAB9vmqN3uQ7FjRGTy"))
        assertNull(SpotifyLink.parse("https://evil.example/playlist/6WGDupG57XBcAsCSxYEOfT"))
        assertNull(SpotifyLink.parse("https://music.youtube.com/playlist?list=PL123"))
        assertNull(SpotifyLink.parse("not a link at all"))

        assertTrue(SpotifyLink.isShortLink("https://spotify.link/abc123XYZ"))
        assertTrue(SpotifyLink.isShortLink("https://spoti.fi/3AbCdEf"))
        assertFalse(SpotifyLink.isShortLink("https://spotify.link/"))
        assertFalse(SpotifyLink.isShortLink("https://evil.spotify.link/abc"))

        assertEquals(
            "https://open.spotify.com/playlist/5siKKcOnuhWQdX4RHe3Zbb?si=22b",
            SpotifyLink.findIn("Check out this playlist: https://open.spotify.com/playlist/5siKKcOnuhWQdX4RHe3Zbb?si=22b."),
        )
        assertEquals(
            "https://spotify.link/xyz987",
            SpotifyLink.findIn("Listen here https://spotify.link/xyz987"),
        )
        assertNull(SpotifyLink.findIn("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    // ---- Fetching, pagination, hash rotation & fallbacks

    @Test fun paginatesPast100TracksViaPathfinderAndSkipsNonMusicItems() = runBlocking {
        val id = "6WGDupG57XBcAsCSxYEOfT"
        val page1Items = (1..100).map { i -> pfTrack("tr$i", "Song $i", "Artist $i", "Album $i", 180_000L + i) }
        val episode = """{"itemV2":{"__typename":"EpisodeResponseWrapper","data":{"uri":"spotify:episode:ep1","name":"Pod"}}}"""
        val page2Items = listOf(episode) + (101..125).map { i -> pfTrack("tr$i", "Song $i", "Artist $i", "Album $i", 190_000L + i) }
        val offsets = mutableListOf<Int>()
        val progressSteps = mutableListOf<Pair<Int, Int>>()

        val client = fakeClient { req, body ->
            when {
                req.url.toString() == "https://open.spotify.com/embed/playlist/$id" ->
                    response(req, 200, embedHtml(id, "Synth & Chill", listOf(Triple("tr1", "Song 1", "Artist 1"))), "text/html")
                req.url.toString() == SpotifyWeb.URL -> {
                    assertEquals("Bearer anon-token-1", req.header("Authorization"))
                    val off = Regex(""""offset":(\d+)""").find(body.orEmpty())!!.groupValues[1].toInt()
                    offsets += off
                    val payload = if (off == 0) pfPage("Synth & Chill", 126, page1Items) else pfPage("Synth & Chill", 126, page2Items)
                    response(req, 200, payload)
                }
                else -> response(req, 404, "")
            }
        }

        val outcome = SpotifyLink.fetch(
            rawInput = "https://open.spotify.com/playlist/$id?si=abc",
            http = client,
            codes = { listOf("a".repeat(64)) },
            refreshCodes = { false },
            onProgress = { d, t -> progressSteps += d to t },
            pause = {},
        )

        val loaded = outcome as SpotifyLink.Outcome.Loaded
        assertEquals("Synth & Chill", loaded.playlist.name)
        assertEquals("spotify:playlist:$id", loaded.playlist.uri)
        assertEquals("https://mosaic.scdn.co/300/$id", loaded.coverUrl)
        assertFalse(loaded.truncated)
        assertEquals(125, loaded.tracks.size)
        assertEquals(125, loaded.playlist.tracks.size)
        assertEquals("Album 125", loaded.playlist.tracks.last().album)
        assertEquals(190_125L, loaded.tracks.last().durationMs)
        assertEquals(listOf(0, 100), offsets)
        assertEquals(listOf(100 to 126, 125 to 126), progressSteps)
    }

    @Test fun refreshesPersistedQueryCodeAfter412AndSucceeds() = runBlocking {
        val id = "1FKhaNh4WC4vPLg4xPw3tC"
        val oldCode = "1".repeat(64)
        val newCode = "2".repeat(64)
        var currentCodes = listOf(oldCode)
        var refreshCalls = 0

        val client = fakeClient { req, body ->
            when {
                req.url.toString() == "https://open.spotify.com/embed/playlist/$id" ->
                    response(req, 200, embedHtml(id, "Fresh List", listOf(Triple("t1", "Africa", "TOTO"))), "text/html")
                req.url.toString() == SpotifyWeb.URL -> {
                    if (body.orEmpty().contains(newCode)) {
                        response(req, 200, pfPage("Fresh List", 1, listOf(pfTrack("t1", "Africa", "TOTO", "Toto IV", 295_000L))))
                    } else {
                        response(req, 412, """{"errors":[{"message":"PersistedQueryNotFound"}]}""")
                    }
                }
                else -> response(req, 404, "")
            }
        }

        val outcome = SpotifyLink.fetch(
            rawInput = "https://open.spotify.com/playlist/$id",
            http = client,
            codes = { currentCodes },
            refreshCodes = { refreshCalls++; currentCodes = listOf(newCode); true },
            pause = {},
        )

        val loaded = outcome as SpotifyLink.Outcome.Loaded
        assertEquals(1, refreshCalls)
        assertEquals("Toto IV", loaded.playlist.tracks.single().album)
        assertFalse(loaded.truncated)
    }

    @Test fun fallsBackToEmbedTrackListWhenPathfinderFailsAndPreservesArtistCommas() = runBlocking {
        val id = "5siKKcOnuhWQdX4RHe3Zbb"
        val embedTracks = (1..100).map { i ->
            if (i == 1) Triple("t1", "EARFQUAKE", "Tyler, The Creator,\u00a0Playboi Carti")
            else Triple("t$i", "Track $i", "Artist $i")
        }
        val client = fakeClient { req, _ ->
            when (req.url.toString()) {
                "https://open.spotify.com/embed/playlist/$id" ->
                    response(req, 200, embedHtml(id, "Huge List", embedTracks), "text/html")
                SpotifyWeb.URL -> response(req, 500, "{}")
                else -> response(req, 404, "")
            }
        }

        val outcome = SpotifyLink.fetch(
            rawInput = "https://open.spotify.com/playlist/$id",
            http = client,
            codes = { listOf("a".repeat(64)) },
            refreshCodes = { false },
            pause = {},
        )

        val loaded = outcome as SpotifyLink.Outcome.Loaded
        assertTrue("100 tracks from embed alone signals truncation", loaded.truncated)
        assertEquals(100, loaded.tracks.size)
        assertEquals(listOf("Tyler, The Creator", "Playboi Carti"), loaded.tracks.first().artists)
        assertEquals("Tyler, The Creator", loaded.playlist.tracks.first().artist)
    }

    @Test fun privateOrMissingPlaylistReturnsNotFoundOrPrivate() = runBlocking {
        val id = "4TvpjP8Y04QyIUIl9go6Ux"
        val errorPage = """<html><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"status":404}}}</script></body></html>"""
        val client = fakeClient { req, _ -> response(req, 200, errorPage, "text/html") }

        val outcome = SpotifyLink.fetch(
            rawInput = "https://open.spotify.com/playlist/$id?si=abc&pt=secretToken",
            http = client,
            codes = { listOf("a".repeat(64)) },
            refreshCodes = { false },
            pause = {},
        )

        assertEquals(SpotifyLink.Outcome.Error.NotFoundOrPrivate(hadPrivateToken = true), outcome)
    }

    @Test fun resolvesSpotifyShortLinkToPlaylistAndRejectsNonSpotifyRedirect() = runBlocking {
        val id = "5siKKcOnuhWQdX4RHe3Zbb"
        val okClient = fakeClient { req, _ ->
            when (req.url.toString()) {
                "https://spotify.link/abc123" ->
                    response(req, 200, "", "text/html", finalUrl = "https://open.spotify.com/playlist/$id?si=xyz")
                "https://open.spotify.com/embed/playlist/$id" ->
                    response(req, 200, embedHtml(id, "Short Linked", listOf(Triple("t1", "Creep", "Radiohead")), token = null), "text/html")
                else -> response(req, 404, "")
            }
        }
        val ok = SpotifyLink.fetch("https://spotify.link/abc123", okClient, { emptyList() }, { false }, pause = {})
        assertTrue(ok is SpotifyLink.Outcome.Loaded)
        assertEquals("Short Linked", (ok as SpotifyLink.Outcome.Loaded).playlist.name)

        val badClient = fakeClient { req, _ ->
            response(req, 200, "", "text/html", finalUrl = "https://example.com/playlist/$id")
        }
        val bad = SpotifyLink.fetch("https://spotify.link/evil", badClient, { emptyList() }, { false }, pause = {})
        assertEquals(SpotifyLink.Outcome.Error.BadLink, bad)
    }

    @Test fun importingTheSamePlaylistLinkTwiceAddsOnlyNewSongsInLibraryJob() = runBlocking {
        val id = "5siKKcOnuhWQdX4RHe3Zbb"
        val client1 = fakeClient { req, _ ->
            response(req, 200, embedHtml(id, "Mountain", listOf(Triple("t1", "Africa", "TOTO")), token = null), "text/html")
        }
        val first = SpotifyLink.fetch("https://open.spotify.com/playlist/$id", client1, { emptyList() }, { false }, pause = {}) as SpotifyLink.Outcome.Loaded

        val choice = LibraryJob.LibraryChoice(liked = false, playlists = true, albums = false, artists = false)
        val job1 = LibraryJob().plus(ParsedLibrary(playlists = listOf(first.playlist)), choice)
        assertEquals(1, job1.playlists.size)
        assertEquals("spotify:playlist:$id", job1.playlists.single().uri)

        // Same link again, unchanged -> nothing new.
        val sameNews = job1.news(ParsedLibrary(playlists = listOf(first.playlist)))
        assertEquals(0, sameNews.playlists)
        assertEquals(0, sameNews.playlistSongs)

        // Same link later, renamed and with one new track -> tops up the same playlist by URI.
        val client2 = fakeClient { req, _ ->
            response(
                req, 200,
                embedHtml(id, "Mountain (Renamed)", listOf(Triple("t1", "Africa", "TOTO"), Triple("t2", "Creep", "Radiohead")), token = null),
                "text/html",
            )
        }
        val second = SpotifyLink.fetch("https://open.spotify.com/playlist/$id", client2, { emptyList() }, { false }, pause = {}) as SpotifyLink.Outcome.Loaded
        val grownNews = job1.news(ParsedLibrary(playlists = listOf(second.playlist)))
        assertEquals(0, grownNews.playlists)
        assertEquals(1, grownNews.playlistSongs)

        val job2 = job1.plus(ParsedLibrary(playlists = listOf(second.playlist)), choice)
        assertEquals(1, job2.playlists.size)
        assertEquals("Mountain (Renamed)", job2.playlists.single().name)
        assertEquals(2, job2.playlists.single().keys.size)
    }
}
