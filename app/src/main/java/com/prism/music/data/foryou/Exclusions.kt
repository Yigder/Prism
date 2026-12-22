package com.prism.music.data.foryou

import android.content.Context
import com.prism.music.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Something left out: an artist (by id where known, and name), a playlist or a song, with what to call it. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Excluded(
    val id: String,
    val name: String,
    val thumbnail: String? = null,
    /** "Not now": when it comes back (ms). 0 (never written) in the for-good lists. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val until: Long = 0,
)

/**
 * What the listener has left out (Settings → Library & Replay → Exclusions):
 * - **Artists not to play**: never in a radio, autoplay, Smart Shuffle, a mix or Smart Downloads (asked for by name,
 *   they still play).
 * - **Playlists and songs left out of your taste**: they play as usual, but their plays don't shape recommendations
 *   (a sleep or kids' playlist, a song played for someone else). Replay still counts them.
 * - **Not now**: songs and artists left out of Prism's picks for 30 days, without counting against taste. In lists of
 *   their own, so an older Prism never reads one as "for good".
 * Kept on the phone (`exclusions` prefs).
 */
class Exclusions(context: Context) {
    private val prefs = context.getSharedPreferences("exclusions", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private fun load(key: String): List<Excluded> =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<List<Excluded>>(it) }.getOrNull() } ?: emptyList()

    init { synchronized(live) { live[this] = true } }

    private val _artists = MutableStateFlow(load(ARTISTS))
    val artists: StateFlow<List<Excluded>> = _artists
    private val _playlists = MutableStateFlow(load(PLAYLISTS))
    val playlists: StateFlow<List<Excluded>> = _playlists
    private val _songs = MutableStateFlow(load(SONGS))
    val songs: StateFlow<List<Excluded>> = _songs
    /** I335: artists on the AI list that the listener put back ("Allow this artist"). Kept on the phone only. */
    private val _aiAllowed = MutableStateFlow(load(AI_ALLOWED))
    val aiAllowed: StateFlow<List<Excluded>> = _aiAllowed

    private val _notNowSongs = MutableStateFlow(load(NOT_NOW_SONGS))
    val notNowSongs: StateFlow<List<Excluded>> = _notNowSongs
    private val _notNowArtists = MutableStateFlow(load(NOT_NOW_ARTISTS))
    val notNowArtists: StateFlow<List<Excluded>> = _notNowArtists
    /** The time "Not now" goes by (tests move it). */
    var clock: () -> Long = System::currentTimeMillis

    /** I335 ("Skip AI-made songs"): set by AppContainer; none until then. */
    @Volatile var aiSongs: AiSongs? = null

    /** Reads them again (after "Bring your Prism" merged a phone's in, 1.8.0). */
    fun reload() {
        _artists.value = load(ARTISTS)
        _playlists.value = load(PLAYLISTS)
        _songs.value = load(SONGS)
        _aiAllowed.value = load(AI_ALLOWED)
        _notNowSongs.value = load(NOT_NOW_SONGS)
        _notNowArtists.value = load(NOT_NOW_ARTISTS)
    }

    private fun save(key: String, flow: MutableStateFlow<List<Excluded>>, list: List<Excluded>) {
        flow.value = list
        prefs.edit().putString(key, json.encodeToString(list)).apply()
        com.prism.music.sync.SyncSignal.changed()
    }

    /** Left out for good replaces "not now". */
    fun setArtist(e: Excluded, excluded: Boolean) {
        if (excluded) setArtistNotNow(e, false)
        save(ARTISTS, _artists, _artists.value.filter { !same(it, e) } + listOfNotNull(e.takeIf { excluded }))
    }
    fun setPlaylist(e: Excluded, excluded: Boolean) = save(PLAYLISTS, _playlists, _playlists.value.filter { it.id != e.id } + listOfNotNull(e.takeIf { excluded }))
    fun setAiAllowed(e: Excluded, allowed: Boolean) = save(AI_ALLOWED, _aiAllowed, _aiAllowed.value.filter { !same(it, e) } + listOfNotNull(e.takeIf { allowed }))
    fun setSong(e: Excluded, excluded: Boolean) = save(SONGS, _songs, _songs.value.filter { it.id != e.id } + listOfNotNull(e.takeIf { excluded }))

    /** "Not now" for a song: until [Excluded.until] if [e] has one (putting one back), else 30 days from now. */
    fun setSongNotNow(e: Excluded, on: Boolean) {
        val rest = _notNowSongs.value.filter { it.id != e.id }
        if (on) save(NOT_NOW_SONGS, _notNowSongs, rest + e.dated())
        else if (rest.size < _notNowSongs.value.size) save(NOT_NOW_SONGS, _notNowSongs, rest)
    }

    /** The same for an artist; it replaces "Don't play this artist". */
    fun setArtistNotNow(e: Excluded, on: Boolean) {
        val rest = _notNowArtists.value.filter { !same(it, e) }
        if (on) {
            if (_artists.value.any { same(it, e) }) setArtist(e, false)
            save(NOT_NOW_ARTISTS, _notNowArtists, rest + e.dated())
        } else if (rest.size < _notNowArtists.value.size) save(NOT_NOW_ARTISTS, _notNowArtists, rest)
    }

    private fun Excluded.dated() = if (until > 0) this else copy(until = clock() + NOT_NOW_DAYS * DAY_MS)

    /**
     * Days until [e] comes back, 0 once it has. A date more than [NOT_NOW_DAYS] (and two days of difference between
     * clocks) ahead means this clock was set back: it counts as over, so nothing stays out for good.
     */
    fun daysLeft(e: Excluded): Int {
        val left = e.until - clock()
        if (left <= 0 || left > (NOT_NOW_DAYS + 2) * DAY_MS) return 0
        return ((left + DAY_MS - 1) / DAY_MS).toInt().coerceAtMost(NOT_NOW_DAYS)
    }

    fun isSongNotNow(id: String) = _notNowSongs.value.any { it.id == id && daysLeft(it) > 0 }
    fun isArtistNotNow(id: String?, name: String?) = _notNowArtists.value.any { daysLeft(it) > 0 && named(it, id, name) }

    /** The songs "not now" at this moment. */
    fun songsNotNow(): Set<String> = _notNowSongs.value.mapNotNullTo(HashSet()) { e -> e.id.takeIf { daysLeft(e) > 0 } }

    private fun named(a: Excluded, id: String?, name: String?) =
        (id != null && a.id == id) || (name != null && a.name.equals(name.trim(), ignoreCase = true))

    fun isArtistExcluded(id: String?, name: String?): Boolean = _artists.value.any { named(it, id, name) }
    fun isPlaylistExcluded(id: String?) = id != null && _playlists.value.any { it.id == id }
    fun isSongExcluded(id: String) = _songs.value.any { it.id == id }

    /**
     * Not to be recommended or played by Prism's own picks: any of its artists is one the listener doesn't want, it or one
     * of them is "not now", or (with "Skip AI-made songs" on, I335) is on the AI artists list.
     */
    fun blocks(song: Song): Boolean = blocksByChoice(song) || isSongNotNow(song.id) ||
        song.artists.any { isArtistNotNow(it.id, it.name) } || aiSongs?.listed(song) == true

    /** Only the artists the listener left out themselves. */
    fun blocksByChoice(song: Song): Boolean = song.artists.any { isArtistExcluded(it.id, it.name) }

    /** A play of [song] from the queue started from [originId] that shouldn't count towards taste. */
    fun outOfTaste(song: Song, originId: String?): Boolean = isSongExcluded(song.id) || isPlaylistExcluded(originId) || blocksByChoice(song)

    private fun same(a: Excluded, b: Excluded) = a.id == b.id || a.name.equals(b.name, ignoreCase = true)

    companion object {
        /** Every Exclusions made in this run (the desktop makes two: Made for you's and smart downloads'). */
        private val live = java.util.WeakHashMap<Exclusions, Boolean>()

        /** Each one reads its file again (sync wrote other devices' exclusions into it). */
        fun reloadAll() { synchronized(live) { live.keys.toList() }.forEach { it.reload() } }

        private const val ARTISTS = "artists"
        private const val PLAYLISTS = "playlists"
        private const val SONGS = "songs"
        private const val AI_ALLOWED = "ai_allowed"
        private const val NOT_NOW_SONGS = "not_now_songs"
        private const val NOT_NOW_ARTISTS = "not_now_artists"
        const val NOT_NOW_DAYS = 30
        private const val DAY_MS = 86_400_000L
    }
}
