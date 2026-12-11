package com.prism.music.data.spotify

/**
 * Where "Your playlists" and "Liked Songs" read the listener's library from: Spotify's Web API with their own
 * developer app ([ApiLibrary]), or the sign-in on Spotify's page ([WebLibrary], 1.8.7.5), which can only read.
 * Everything after the reading (matching, the mirror, the likes' plan) is the same for both.
 */
interface SpotifyLibrary {
    /** False for the sign-in: nothing is ever written to Spotify with it. */
    val canWrite: Boolean

    /** True when the songs of a playlist the listener only follows can be read (the sign-in; a developer app gets 403). */
    val readsFollowed: Boolean

    /** True when a snapshot changes whenever the songs do (the Web API); false when it only counts them (the sign-in). */
    val snapshotsTell: Boolean

    /** Every playlist in the library (own, collaborative and followed), up to [maxPages] pages of 50. */
    suspend fun playlists(maxPages: Int): List<SpotifyPlaylist>

    /** One playlist's songs in order; [SpotifyError.Forbidden] when Spotify keeps them to itself. */
    suspend fun playlistItems(id: String, maxPages: Int): List<SpotifyTrack>

    /** What tells that a playlist changed, and its name now; null when it can't be asked. */
    suspend fun playlistSnapshot(id: String): Pair<String, String?>?

    suspend fun savedTracks(max: Int): List<SavedTrack>
}

class ApiLibrary(private val api: SpotifyApi) : SpotifyLibrary {
    override val canWrite = true
    override val readsFollowed = false
    override val snapshotsTell = true

    override suspend fun playlists(maxPages: Int): List<SpotifyPlaylist> {
        val all = ArrayList<SpotifyPlaylist>()
        var page = SpotifyParse.playlists(api.get("/me/playlists", mapOf("limit" to "50")))
        all += page.items
        var pages = 1
        while (pages < maxPages) { val next = page.next ?: break; page = SpotifyParse.playlists(api.next(next)); all += page.items; pages++ }
        return all
    }

    override suspend fun playlistItems(id: String, maxPages: Int): List<SpotifyTrack> {
        val out = ArrayList<SpotifyTrack>()
        var page = SpotifyParse.playlistItems(api.get("/playlists/$id/items", mapOf("limit" to "50", "additional_types" to "track", "fields" to SpotifyApiFields.ITEM_FIELDS)))
        out += page.items.filterNotNull()
        var pages = 1
        while (pages < maxPages) { val next = page.next ?: break; page = SpotifyParse.playlistItems(api.next(next)); out += page.items.filterNotNull(); pages++ }
        return out
    }

    override suspend fun playlistSnapshot(id: String): Pair<String, String?>? =
        runCatching { SpotifyParse.playlistSnapshot(api.get("/playlists/$id", mapOf("fields" to "snapshot_id,name,description"))) }.getOrNull()

    override suspend fun savedTracks(max: Int): List<SavedTrack> {
        val out = ArrayList<SavedTrack>()
        var page = SpotifyParse.savedTracks(api.get("/me/tracks", mapOf("limit" to "50")))
        out += page.items
        while (out.size < max) { val next = page.next ?: break; page = SpotifyParse.savedTracks(api.next(next)); out += page.items }
        return out
    }
}


private object SpotifyApiFields {
private const val TRACK_FIELDS = "type,uri,name,duration_ms,explicit,is_local,external_ids(isrc),artists(name),album(name,images)"
const val ITEM_FIELDS = "next,total,items(is_local,item($TRACK_FIELDS),track($TRACK_FIELDS))"
}
