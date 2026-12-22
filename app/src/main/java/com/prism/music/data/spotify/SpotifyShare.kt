package com.prism.music.data.spotify

import com.prism.music.data.imports.ImportKeys
import com.prism.music.data.imports.MatchStatus
import com.prism.music.data.imports.TrackMatcher
import com.prism.music.data.imports.TrackToMatch
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A song's Spotify link, for sharing with friends who use Spotify (I449, #892, #800): the id its Spotify import brought
 * ([imported]), else the listener's own Spotify connection searched ([search]) and only a track Prism's import matcher is
 * sure is the same song taken. Ids found are kept in memory only, at most [MAX].
 */
class SpotifyShare(
    private val scope: CoroutineScope,
    private val imported: suspend (videoId: String) -> String?,
    private val search: suspend (Song) -> String?,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    private val found = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > MAX
    }
    private var generation = 0

    /** [song]'s link on Spotify, or null when there's no sure match, no answer within [timeoutMs], or it isn't a song. */
    suspend fun link(song: Song): String? {
        if (!eligible(song)) return null
        val (known, asked) = synchronized(found) { found[song.id] to generation }
        if (known != null) return url(known)
        // In [scope], not the caller's: a request can't be cut off mid-way, and a late answer is kept for the next share.
        val looking = scope.async(Dispatchers.IO) {
            val id = attempt { idOf(imported(song.id)) } ?: attempt { idOf(search(song)) }
            if (id != null) synchronized(found) { if (asked == generation) found[song.id] = id }
            id
        }
        return withTimeoutOrNull(timeoutMs) { looking.await() }?.let(::url)
    }

    /** Disconnected: nothing found with that connection stays. */
    fun forget() = synchronized(found) { generation++; found.clear() }

    private suspend fun attempt(block: suspend () -> String?): String? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        const val TIMEOUT_MS = 4_000L
        const val MAX = 100
        private val ID = Regex("[A-Za-z0-9]{10,40}")

        /** Songs and music videos; not podcasts, live streams or the listener's own files. */
        fun eligible(song: Song) = !song.isEpisode && !song.isLocal && !song.isRss && !song.isLive && !song.isUpload

        fun idOf(uri: String?): String? = uri?.takeIf { it.startsWith("spotify:track:") }?.removePrefix("spotify:track:")?.takeIf(ID::matches)

        fun url(id: String) = "https://open.spotify.com/track/$id"

        private fun artists(song: Song) = song.artists.joinToString(", ") { it.name }.ifBlank { song.primaryArtist }

        /**
         * The candidate (its id a Spotify URI) the import matcher is sure is [song]: the import's rules turned around
         * (title, main artist, version, length). With an album known, a sure one from that album goes first.
         */
        fun pick(song: Song, candidates: List<Song>): String? {
            val want = TrackToMatch(song.title, artists(song), durationMs = song.durationSec * 1000L)
            fun sure(from: List<Song>) = TrackMatcher.judge(want, from).takeIf { it.status == MatchStatus.SURE }?.song?.id
            val album = song.album?.title?.let(ImportKeys::core)?.takeIf { it.isNotEmpty() }
            val onAlbum = album?.let { a -> sure(candidates.filter { c -> c.album?.title?.let(ImportKeys::core) == a }) }
            return onAlbum ?: sure(candidates)
        }

        /** With the listener's own developer app: the Web API's search, by title and artist, then once more plainly. */
        suspend fun byApi(api: SpotifyApi, song: Song): String? {
            val want = TrackToMatch(song.title, artists(song), durationMs = song.durationSec * 1000L)
            val queries = listOf("${ImportKeys.core(song.title)} artist:${ImportKeys.mainArtist(want.artist)}", TrackMatcher.queryFor(want))
            for (q in queries) {
                val hits = SpotifyParse.searchTracks(api.get("/search", mapOf("q" to q, "type" to "track", "limit" to "10")))
                val songs = hits.map {
                    Song(it.uri, it.title, it.artists.map { a -> ArtistRef(a) }, album = it.album?.let { a -> AlbumRef(a) }, durationSec = (it.durationMs / 1000).toInt())
                }
                pick(song, songs)?.let { return it }
            }
            return null
        }

        /** With "Sign in to Spotify": the web player's search, as Spotify's canvas finds a song ([read]: SpotifyWeb.read). */
        suspend fun bySession(read: suspend (String, kotlinx.serialization.json.JsonObject) -> kotlinx.serialization.json.JsonObject, song: Song): String? {
            val hits = SpotifyCanvasParse.hits(read(SpotifyCanvas.SEARCH, SpotifyCanvasParse.searchVars("${song.title} ${song.primaryArtist}")))
            return pick(song, hits.map { Song(it.uri, it.title, it.artists.map { a -> ArtistRef(a) }, durationSec = (it.durationMs / 1000).toInt()) })
        }
    }
}
