package com.prism.music

import com.prism.music.data.imports.LinkItem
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

/**
 * Apple Music, Deezer and TIDAL song and album links ([LinkItem], #800). Offline: answers saved from each service on
 * 22 Dec 2026, cut down to what is read, and a fake client. Spotify's links are [SpotifyItemTest]'s.
 */
class LinkItemTest {

    private fun client(seen: MutableList<Request>, handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain -> seen += chain.request(); handler(chain.request()) }).build()

    private fun response(req: Request, code: Int, body: String = "", location: String? = null): Response =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .apply { if (location != null) header("Location", location) }
            .body(body.toResponseBody("text/html".toMediaType()))
            .build()

    private class Run(val outcome: LinkItem.Outcome, val asked: List<Request>, val searches: List<String>) {
        val urls get() = asked.map { it.url.toString() }
    }

    private fun run(
        input: String,
        songs: List<Song> = emptyList(),
        albums: List<AlbumItem> = emptyList(),
        handler: (Request) -> Response,
    ): Run = runBlocking {
        val seen = mutableListOf<Request>()
        val searches = mutableListOf<String>()
        val outcome = LinkItem.find(input, client(seen, handler), { searches += it; songs }, { searches += it; albums })
        Run(outcome, seen, searches)
    }

    private fun song(title: String, seconds: Int) = Song("aaaaaaaaaaa", title, listOf(ArtistRef("Daft Punk")), durationSec = seconds)

    private val discovery = AlbumItem("MPREb_discovery", "Discovery", "Album • Daft Punk • 2001", null)

    private val appleSong = """
        {"resultCount":1,"results":[{"wrapperType":"track","kind":"song","collectionId":697194953,"trackId":697195787,
        "artistName":"Daft Punk","collectionName":"Discovery","trackName":"Harder Better Faster Stronger","trackTimeMillis":224693}]}
    """
    private val appleAlbum = """
        {"resultCount":1,"results":[{"wrapperType":"collection","collectionType":"Album","artistName":"Daft Punk",
        "collectionName":"Discovery","trackCount":14}]}
    """
    private val deezerSong = """
        {"id":3135556,"title":"Harder, Better, Faster, Stronger","duration":226,"artist":{"id":27,"name":"Daft Punk"},
        "contributors":[{"name":"Daft Punk"}],"type":"track"}
    """
    private val deezerAlbum = """
        {"id":302127,"title":"Discovery","nb_tracks":14,"duration":3662,"artist":{"name":"Daft Punk"},"record_type":"album"}
    """

    private fun tidal(ldJson: String, title: String) = """
        <html><head><title>$title</title>
        <script type="application/ld+json">$ldJson</script>
        <script type="application/ld+json">
          {"@context":"https://schema.org","@graph":[{"@type":"Organization","name":"TIDAL"}]}
        </script></head><body></body></html>
    """
    private val tidalSong = tidal(
        """{"@context":"https://schema.org","@type":"MusicRecording","byArtist":[{"@type":"MusicGroup","name":"Daft Punk"}],
        "duration":"PT5M20S","inAlbum":{"@type":"MusicAlbum","name":"Discovery"},"name":"One More Time"}""",
        "One More Time by Daft Punk on TIDAL",
    )
    private val tidalAlbum = tidal(
        """{"@context":"https://schema.org","@type":"MusicAlbum","byArtist":[{"@type":"MusicGroup","name":"Daft Punk"}],
        "datePublished":"2001-03-12","name":"Discovery"}""",
        "Discovery by Daft Punk on TIDAL",
    )

    @Test fun readsEveryFormOfALink() {
        val track = LinkItem.Kind.TRACK
        val album = LinkItem.Kind.ALBUM
        for ((link, ref) in listOf(
            "https://music.apple.com/us/album/harder-better-faster-stronger/697194953?i=697195787" to LinkItem.Ref(track, "697195787", "us"),
            "https://music.apple.com/de/album/discovery/697194953" to LinkItem.Ref(album, "697194953", "de"),
            "https://music.apple.com/gb/song/one-more-time/697195462" to LinkItem.Ref(track, "697195462", "gb"),
            "https://itunes.apple.com/fr/album/id697194953" to LinkItem.Ref(album, "697194953", "fr"),
            "music.apple.com/album/697194953" to LinkItem.Ref(album, "697194953"),
            "https://www.deezer.com/track/3135556" to LinkItem.Ref(track, "3135556"),
            "https://www.deezer.com/fr/album/302127?utm_source=x" to LinkItem.Ref(album, "302127"),
            "https://tidal.com/browse/track/1550546" to LinkItem.Ref(track, "1550546"),
            "https://tidal.com/track/1550546/u" to LinkItem.Ref(track, "1550546"),
            "https://listen.tidal.com/album/1550545/track/1550546" to LinkItem.Ref(track, "1550546"),
            "https://tidal.com/album/1550545" to LinkItem.Ref(album, "1550545"),
        )) {
            assertEquals(link, ref, LinkItem.parse(link))
            // A link without its https:// is taken only when it is all there is, as Spotify's.
            val shared = if ("://" in link) "Listen: $link" else link
            assertTrue(link, LinkItem.findIn(shared) != null)
        }
        for (other in listOf(
            "https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb",
            "https://music.apple.com/us/artist/daft-punk/5468295",
            "https://www.deezer.com/playlist/908622995",
            "https://tidal.com/browse/playlist/36ea71a8-445e-41a4-82ab-6628c581535d",
            "https://evil.example/track/3135556",
            "daft punk discovery",
        )) assertNull(other, LinkItem.findIn(other))
        assertEquals("https://link.deezer.com/s/31abc", LinkItem.findIn("link.deezer.com/s/31abc"))
    }

    @Test fun aSharedOrOpenedLinkIsTaken() {
        val link = "https://www.deezer.com/track/3135556"
        assertEquals(link, LinkItem.inIntent("android.intent.action.SEND", "Daft Punk $link", null))
        for (opened in listOf(link, "https://music.apple.com/us/album/discovery/697194953", "https://tidal.com/track/1550546")) {
            assertEquals(opened, LinkItem.inIntent("android.intent.action.VIEW", null, opened))
        }
        assertNull(LinkItem.inIntent("android.intent.action.MAIN", link, link))
        assertEquals(LinkItem.Service.APPLE, LinkItem.serviceOf("https://music.apple.com/us/album/discovery/697194953"))
        assertEquals(LinkItem.Service.TIDAL, LinkItem.serviceOf("tidal.com/track/1550546"))
        assertEquals(LinkItem.Service.SPOTIFY, LinkItem.serviceOf("spotify:track:3sK8wGT43QFpWrvNQsrQya"))
    }

    @Test fun linksCanBeOpenedWithPrism() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        for (host in listOf("music.apple.com", "www.deezer.com", "link.deezer.com", "tidal.com", "listen.tidal.com")) {
            assertTrue(host, "android:host=\"$host\"" in manifest)
        }
    }

    @Test fun anAppleSongAndAlbumAreAskedOfTheLinksCountry() {
        val song = run(
            "https://music.apple.com/de/album/harder-better-faster-stronger/697194953?i=697195787",
            songs = listOf(song("Harder Better Faster Stronger", 224)),
        ) { response(it, 200, appleSong) }
        assertTrue(song.outcome is LinkItem.Outcome.PlaySong)
        assertEquals(listOf("https://itunes.apple.com/lookup?id=697195787&country=de"), song.urls)
        val album = run("https://music.apple.com/jp/album/discovery/697194953", albums = listOf(discovery)) { response(it, 200, appleAlbum) }
        assertEquals(discovery, (album.outcome as LinkItem.Outcome.OpenAlbum).album)
        assertEquals(listOf("https://itunes.apple.com/lookup?id=697194953&country=jp"), album.urls)
    }

    @Test fun applesOwnEndingOnASingleIsLeftOff() {
        val r = run("https://music.apple.com/us/album/x/1") { response(it, 200, appleAlbum.replace("\"Discovery\"", "\"One More Time - Single\"")) }
        assertEquals("One More Time", (r.outcome as LinkItem.Outcome.NotFound).info.title)
    }

    @Test fun aDeezerSongAndAlbum() {
        val song = run("https://www.deezer.com/en/track/3135556", songs = listOf(song("Harder, Better, Faster, Stronger", 224))) {
            response(it, 200, deezerSong)
        }
        assertTrue(song.outcome is LinkItem.Outcome.PlaySong)
        assertEquals(listOf("https://api.deezer.com/track/3135556"), song.urls)
        val album = run("https://www.deezer.com/album/302127", albums = listOf(discovery)) { response(it, 200, deezerAlbum) }
        assertEquals(discovery, (album.outcome as LinkItem.Outcome.OpenAlbum).album)
    }

    @Test fun aDeezerShareLinkIsFollowed() {
        val r = run("https://link.deezer.com/s/31abc", songs = listOf(song("Harder, Better, Faster, Stronger", 226))) {
            if (it.url.host == "link.deezer.com") response(it, 302, location = "https://www.deezer.com/en/track/3135556?utm=x")
            else response(it, 200, deezerSong)
        }
        assertTrue(r.outcome is LinkItem.Outcome.PlaySong)
        assertEquals(listOf("https://link.deezer.com/s/31abc", "https://api.deezer.com/track/3135556"), r.urls)
    }

    @Test fun aTidalSongAndAlbumAreReadFromThePagesOwnData() {
        val song = run("https://tidal.com/browse/track/1550546", songs = listOf(song("One More Time", 320))) {
            response(it, 200, tidalSong)
        }
        assertTrue(song.outcome is LinkItem.Outcome.PlaySong)
        assertEquals(listOf("https://tidal.com/track/1550546"), song.urls)
        val album = run("https://tidal.com/album/1550545", albums = listOf(discovery)) {
            if (it.url.encodedPath == "/album/1550545") response(it, 301, location = "https://tidal.com/album/discovery/1550545")
            else response(it, 200, tidalAlbum)
        }
        assertEquals(discovery, (album.outcome as LinkItem.Outcome.OpenAlbum).album)
    }

    @Test fun aDeadLinkIsSaidToBeOne() {
        val apple = run("https://music.apple.com/us/album/x/9999999999") { response(it, 200, """{"resultCount":0,"results":[]}""") }
        val deezer = run("https://www.deezer.com/track/999999999999") {
            response(it, 200, """{"error":{"type":"DataException","message":"no data","code":800}}""")
        }
        val tidal = run("https://tidal.com/track/999999999999") { response(it, 404, "<title>Not Found - TIDAL</title>") }
        for (r in listOf(apple, deezer, tidal)) {
            assertEquals(LinkItem.Outcome.Dead, r.outcome)
            assertTrue(r.searches.isEmpty())
        }
    }

    @Test fun anAnswerNotAsExpectedPlaysNothing() {
        for ((link, body) in listOf(
            "https://music.apple.com/us/album/x/1" to "<html>Sign in</html>",
            "https://music.apple.com/us/album/x/1" to appleSong, // a song where an album was asked for
            "https://www.deezer.com/track/1" to """{"error":{"code":4,"message":"Quota limit exceeded"}}""",
            "https://www.deezer.com/track/1" to "[]",
            "https://tidal.com/track/1" to "<html><title>One More Time by Daft Punk on TIDAL</title></html>",
            "https://tidal.com/track/1" to tidalAlbum,
        )) {
            val r = run(link) { response(it, 200, body) }
            assertEquals("$link $body", LinkItem.Outcome.Unreadable, r.outcome)
            assertTrue(r.searches.isEmpty())
        }
    }

    @Test fun onlyTheServiceIsAskedWithAPlainNameAndNothingAboutTheListener() {
        for (link in listOf("https://music.apple.com/us/album/x/1", "https://www.deezer.com/track/1", "https://tidal.com/track/1", "https://link.deezer.com/s/a")) {
            val r = run(link) { response(it, 302, location = "https://evil.example/track/1") }
            assertEquals(link, LinkItem.Outcome.Unreadable, r.outcome)
            assertEquals(link, 1, r.asked.size)
            val sent = r.asked.single()
            assertEquals("Prism", sent.header("User-Agent"))
            for (header in listOf("Cookie", "Authorization", "Accept-Language", "Referer")) assertNull(header, sent.header(header))
        }
    }
}
