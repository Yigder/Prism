package com.prism.music

import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.spotify.SpotifyShare
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** I449: a song's Spotify link for sharing, matched by Prism's import matcher turned around. */
class SpotifyShareTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun stop() = scope.cancel()

    private fun song(id: String, title: String = "Blinding Lights", artist: String = "The Weeknd", sec: Int = 200, album: String? = null) =
        Song(id, title, listOf(ArtistRef(artist)), album?.let { AlbumRef(it) }, sec)

    private fun spot(id: String, title: String = "Blinding Lights", artist: String = "The Weeknd", sec: Int = 200, album: String? = null) =
        song("spotify:track:$id", title, artist, sec, album)

    private val mine = song("fHI8X4OXluQ", album = "After Hours")

    private var searches = 0

    private fun share(imported: String? = null, timeoutMs: Long = 5_000, search: suspend (Song) -> String? = { "spotify:track:$RIGHT" }) =
        SpotifyShare(scope, imported = { imported }, search = { searches++; search(it) }, timeoutMs = timeoutMs)

    private fun link(s: SpotifyShare, song: Song = mine) = runBlocking { s.link(song) }

    @Test fun theRightSongIsTaken() {
        assertEquals("spotify:track:$RIGHT", SpotifyShare.pick(mine, listOf(spot(OTHER, "Save Your Tears"), spot(RIGHT, sec = 201))))
    }

    @Test fun aLiveVersionIsNotTaken() {
        assertNull(SpotifyShare.pick(mine, listOf(spot(OTHER, "Blinding Lights - Live"), spot(OTHER + "2", "Blinding Lights (Live)"))))
    }

    @Test fun aCoverByAnotherArtistIsNotTaken() {
        assertNull(SpotifyShare.pick(mine, listOf(spot(OTHER, artist = "Some Cover Band"))))
    }

    @Test fun anotherLengthIsNotTaken() {
        assertNull(SpotifyShare.pick(mine, listOf(spot(OTHER, sec = 207), spot(OTHER + "2", sec = 260))))
    }

    @Test fun theKnownAlbumsTrackGoesFirst() {
        val single = spot(OTHER, album = "Blinding Lights")
        val onAlbum = spot(RIGHT, sec = 202, album = "After Hours")
        assertEquals("spotify:track:$RIGHT", SpotifyShare.pick(mine, listOf(single, onAlbum)))
        assertEquals("spotify:track:$OTHER", SpotifyShare.pick(song("x"), listOf(single, onAlbum)))
    }

    @Test fun aFoundIdIsRememberedAndForgottenOnDisconnect() {
        val s = share()
        assertEquals(url(RIGHT), link(s))
        assertEquals(url(RIGHT), link(s))
        assertEquals("searched once", 1, searches)
        s.forget()
        assertEquals(url(RIGHT), link(s))
        assertEquals(2, searches)
    }

    @Test fun theImportsOwnIdIsUsedWithoutASearch() {
        assertEquals(url(OTHER), link(share(imported = "spotify:track:$OTHER")))
        assertEquals(0, searches)
    }

    @Test fun noMatchNoNetAndAStrangeAnswerGiveNothing() {
        assertNull(link(share { null }))
        assertNull(link(share { throw IOException("offline") }))
        assertNull(link(share { "spotify:track:../../nope" }))
    }

    @Test fun aSlowSearchIsGivenUpOnAndItsAnswerKeptForNextTime() {
        val answer = CompletableDeferred<String>()
        val s = share(timeoutMs = 100) { answer.await() }
        assertNull(link(s))
        answer.complete("spotify:track:$RIGHT")
        runBlocking { delay(200) }
        assertEquals(url(RIGHT), link(s))
        assertEquals(1, searches)
    }

    @Test fun podcastsOwnFilesLiveStreamsAndUploadsKeepTheUsualLink() {
        val s = share()
        for (other in listOf(mine.copy(isEpisode = true), mine.copy(isLive = true), mine.copy(isUpload = true), mine.copy(id = "local:1"))) {
            assertNull(other.toString(), link(s, other))
        }
        assertEquals(0, searches)
    }

    private fun url(id: String) = "https://open.spotify.com/track/$id"

    private companion object {
        const val RIGHT = "0VjIjW4GlUZAMYd2vXMi3b"
        const val OTHER = "5QO79kh1waicV47BqGRL3g"
    }
}
