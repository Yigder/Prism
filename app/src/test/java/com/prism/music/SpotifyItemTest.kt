package com.prism.music

import com.prism.music.data.imports.SpotifyItem
import com.prism.music.data.imports.SpotifyLink
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

/**
 * A Spotify song or album link opened in Prism ([SpotifyItem], #800): the link forms, the embed page read without a
 * sign-in, the match on YouTube Music, and every way of saying no. All offline: made-up pages and a fake client.
 */
class SpotifyItemTest {

    private val trackId = "3sK8wGT43QFpWrvNQsrQya"
    private val albumId = "4aawyAB9vmqN3uQ7FjRGTy"
    private val playlistId = "5siKKcOnuhWQdX4RHe3Zbb"

    private fun client(seen: MutableList<Request> = mutableListOf(), handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain -> seen += chain.request(); handler(chain.request()) }).build()

    private fun response(req: Request, code: Int, body: String = "", location: String? = null): Response =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .apply { if (location != null) header("Location", location) }
            .body(body.toResponseBody("text/html".toMediaType()))
            .build()

    private fun page(pageProps: String) =
        """<html><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":$pageProps}}</script></body></html>"""

    private fun entity(json: String) = page("""{"state":{"data":{"entity":$json}}}""")

    private val trackPage = entity("""{"type":"track","name":"Creep","artists":[{"name":"Radiohead"}],"duration":238640}""")
    private val albumPage = entity("""{"type":"album","name":"Pablo Honey","subtitle":"Radiohead","trackList":[{},{},{},{},{},{},{},{},{},{},{},{}]}""")

    private fun song(id: String, title: String, artist: String, seconds: Int) = Song(id, title, listOf(ArtistRef(artist)), durationSec = seconds)

    private class Run(val outcome: SpotifyItem.Outcome, val asked: List<Request>, val searches: List<String>)

    private fun run(
        input: String,
        songs: List<Song> = emptyList(),
        albums: List<AlbumItem> = emptyList(),
        handler: (Request) -> Response,
    ): Run = runBlocking {
        val seen = mutableListOf<Request>()
        val searches = mutableListOf<String>()
        val outcome = SpotifyItem.find(input, client(seen, handler), { searches += it; songs }, { searches += it; albums })
        Run(outcome, seen, searches)
    }

    @Test fun readsEveryFormOfASongAndAlbumLink() {
        val track = SpotifyItem.Ref(SpotifyItem.Kind.TRACK, trackId)
        for (link in listOf(
            "https://open.spotify.com/track/$trackId",
            "https://open.spotify.com/track/$trackId?si=abc123",
            "https://open.spotify.com/intl-de/track/$trackId?si=abc123",
            "open.spotify.com/track/$trackId",
            "spotify:track:$trackId",
            "Listen: https://open.spotify.com/track/$trackId.",
        )) assertEquals(link, track, SpotifyItem.parse(link))
        val album = SpotifyItem.Ref(SpotifyItem.Kind.ALBUM, albumId)
        assertEquals(album, SpotifyItem.parse("https://open.spotify.com/album/$albumId"))
        assertEquals(album, SpotifyItem.parse("https://open.spotify.com/intl-pt/album/$albumId?si=x"))
        assertEquals(album, SpotifyItem.parse("spotify:album:$albumId"))
        assertNull(SpotifyItem.parse("https://evil.example/track/$trackId"))
        assertNull(SpotifyItem.findIn("creep radiohead"))
        assertEquals("https://spotify.link/abc123", SpotifyItem.findIn("spotify.link/abc123"))
    }

    @Test fun playlistLinksStayThePlaylistImportsOwn() {
        for (link in listOf("https://open.spotify.com/playlist/$playlistId?si=1", "spotify:playlist:$playlistId")) {
            assertNull(SpotifyItem.parse(link))
            assertNull(SpotifyItem.findIn(link))
            assertNull(SpotifyItem.inIntent("android.intent.action.SEND", link, null))
            assertNull(SpotifyItem.inIntent("android.intent.action.VIEW", null, link))
            assertEquals(playlistId, SpotifyLink.parse(link)?.id)
        }
    }

    @Test fun aSharedOrOpenedLinkIsTaken() {
        val link = "https://open.spotify.com/track/$trackId"
        assertEquals(link, SpotifyItem.inIntent("android.intent.action.SEND", "Creep $link", null))
        assertEquals(link, SpotifyItem.inIntent("android.intent.action.VIEW", null, link))
        assertEquals("spotify:album:$albumId", SpotifyItem.inIntent("android.intent.action.VIEW", null, "spotify:album:$albumId"))
        assertNull(SpotifyItem.inIntent("android.intent.action.MAIN", link, link))
    }

    @Test fun aSureSongIsPlayedFromTheEmbedPageAlone() {
        val r = run("https://open.spotify.com/intl-de/track/$trackId?si=abc", songs = listOf(song("aaaaaaaaaaa", "Creep", "Radiohead", 238))) {
            response(it, 200, trackPage)
        }
        assertEquals("aaaaaaaaaaa", (r.outcome as SpotifyItem.Outcome.PlaySong).song.id)
        assertEquals(listOf("https://open.spotify.com/embed/track/$trackId"), r.asked.map { it.url.toString() })
        assertNull(r.asked.single().header("Authorization"))
        assertNull(r.asked.single().header("Cookie"))
    }

    @Test fun aSureAlbumIsOpened() {
        val album = AlbumItem("MPREb_pablo", "Pablo Honey", "Album • Radiohead • 1993", null)
        val r = run("spotify:album:$albumId", albums = listOf(album)) { response(it, 200, albumPage) }
        assertEquals(album, (r.outcome as SpotifyItem.Outcome.OpenAlbum).album)
    }

    @Test fun anUnsureMatchIsOfferedAsAChoice() {
        // The same song, 11 seconds longer than Spotify's.
        val r = run("spotify:track:$trackId", songs = listOf(song("bbbbbbbbbbb", "Creep", "Radiohead", 250))) { response(it, 200, trackPage) }
        assertEquals(listOf("bbbbbbbbbbb"), (r.outcome as SpotifyItem.Outcome.Songs).songs.map { it.id })
        val other = AlbumItem("MPREb_other", "Pablo Honey (Collector's Edition)", "Album • Radiohead • 2009", null)
        val a = run("spotify:album:$albumId", albums = listOf(other)) { response(it, 200, albumPage) }
        assertEquals(listOf(other), (a.outcome as SpotifyItem.Outcome.Albums).albums)
    }

    @Test fun nothingOnYouTubeMusicIsSaid() {
        val r = run("spotify:track:$trackId") { response(it, 200, trackPage) }
        assertEquals("Creep", (r.outcome as SpotifyItem.Outcome.NotFound).info.title)
    }

    @Test fun aDeadLinkIsSaidToBeOne() {
        val gone = run("spotify:track:$trackId") { response(it, 200, page("""{"status":404}""")) }
        assertEquals(SpotifyItem.Outcome.Dead, gone.outcome)
        assertTrue(gone.searches.isEmpty())
        assertEquals(SpotifyItem.Outcome.Dead, run("spotify:track:$trackId") { response(it, 404) }.outcome)
    }

    @Test fun aRedirectToAForeignHostIsRefused() {
        for (input in listOf("spotify:track:$trackId", "https://spotify.link/abc123")) {
            val r = run(input) { response(it, 302, location = "https://evil.example/track/$trackId") }
            assertEquals(input, SpotifyItem.Outcome.Unreadable, r.outcome)
            assertEquals("only Spotify was asked", 1, r.asked.size)
        }
        val plain = run("spotify:track:$trackId") { response(it, 302, location = "http://open.spotify.com/embed/track/$trackId") }
        assertEquals("nor without https", 1, plain.asked.size)
    }

    @Test fun aShortLinkIsFollowedToItsSongOrPlaylist() {
        val r = run("https://spotify.link/abc123", songs = listOf(song("aaaaaaaaaaa", "Creep", "Radiohead", 238))) {
            if (it.url.host == "spotify.link") response(it, 307, location = "https://open.spotify.com/track/$trackId?si=x")
            else response(it, 200, trackPage)
        }
        assertTrue(r.outcome is SpotifyItem.Outcome.PlaySong)
        val list = run("https://spotify.link/abc123") { response(it, 307, location = "https://open.spotify.com/playlist/$playlistId") }
        assertEquals("https://open.spotify.com/playlist/$playlistId", (list.outcome as SpotifyItem.Outcome.Playlist).link)
    }

    @Test fun offlineAsksNoSearch() {
        val r = run("spotify:track:$trackId") { throw UnknownHostException("open.spotify.com") }
        assertEquals(SpotifyItem.Outcome.Offline, r.outcome)
        assertTrue(r.searches.isEmpty())
    }

    @Test fun aPageNotAsExpectedPlaysNothing() {
        for (body in listOf("<html>Log in</html>", page("{}"), entity("""{"type":"episode","name":"x","artists":[{"name":"y"}]}"""))) {
            val r = run("spotify:track:$trackId") { response(it, 200, body) }
            assertEquals(body, SpotifyItem.Outcome.Unreadable, r.outcome)
            assertTrue(r.searches.isEmpty())
        }
    }
}
