package com.prism.music.data

import android.content.Context
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.BrowseItem
import com.prism.music.data.model.PlaylistItem
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Where the listener stopped in an album or playlist, for Home's Continue row (1.9.2). Kept on the phone
 * ("continue_places" prefs), written only as songs change.
 *
 * What counts as a list left half-way:
 * - the list itself was played, in its order (not shuffled, not a radio or a mix);
 * - two of its songs have come up one after the other (opening a list and tapping one song leaves nothing);
 * - its last song hasn't come up (that finishes the list, and it leaves the row), nor is it back on its first.
 * Nothing is noted while history is [paused].
 */
class ContinuePlaces(context: Context, private val paused: () -> Boolean = { false }) {
    /** The song ([songId], [index] of [total] songs, from 0) the list [id] stopped at. */
    @Serializable
    data class Place(val id: String, val songId: String, val index: Int, val total: Int, val at: Long)

    /**
     * The list being played: its songs in order, and those of them the queue left out (explicit, greyed, offline). [last]
     * and [running] are where it was when another list took over (see [older]); while it plays, prefs have them.
     */
    @Serializable
    private data class Session(
        val id: String, val originId: String, val title: String, val ids: List<String>, val out: Set<String> = emptySet(),
        val last: Int = -1, val running: Boolean = false,
    )

    private val prefs = context.getSharedPreferences("continue_places", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val places_ = MutableStateFlow(
        read(PLACES, ListSerializer(Place.serializer())).orEmpty().associateBy { it.id },
    )
    /** By the album's or playlist's id. */
    val places: StateFlow<Map<String, Place>> = places_
    private val hidden_ = MutableStateFlow(read(HIDDEN, MapSerializer(String.serializer(), Long.serializer())).orEmpty())
    /** Episodes taken off the row, with how far they had got by then ([EpisodeProgress.Entry.updatedAt]). */
    val hiddenEpisodes: StateFlow<Map<String, Long>> = hidden_
    private var session = read(SESSION, Session.serializer())
    /** The lists played before it, newest first: one of them can come back from Earlier queues and go on where it was. */
    private var older = read(OLDER, ListSerializer(Session.serializer())).orEmpty()

    private fun <T> read(key: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    /** A list starts playing: [songs] (ids, in its order). Anything but an album or a playlist played in order is left alone. */
    fun begin(source: QueueSource, songs: List<String>, shuffle: Boolean) {
        val item = source.page
        val id = when {
            item is AlbumItem -> item.id
            item is PlaylistItem && !item.isMix && !com.prism.music.data.foryou.MadeForYou.isMadeForYouPlaylist(item.id) -> item.id
            else -> null
        }
        if (id == null || shuffle || source.kind != QueueKind.ALBUM && source.kind != QueueKind.PLAYLIST) return
        takeOver(Session(id, source.originId.orEmpty(), source.title, songs))
    }

    /** [s] is the list being played from now on; the one before it stays among the [older] ones. */
    private fun takeOver(s: Session) {
        val before = session?.copy(last = prefs.getInt(LAST, -1), running = prefs.getBoolean(RUNNING, false))
        older = (listOfNotNull(before) + older).filter { it.id != s.id }.take(OLDER_KEPT)
        prefs.edit().putString(OLDER, json.encodeToString(ListSerializer(Session.serializer()), older))
            .putInt(LAST, s.last).putBoolean(RUNNING, s.running).apply()
        keep(s)
    }

    /** Of the list's songs, only [queued] went into the queue: the others are stepped over, not skipped by the listener. */
    fun queued(source: QueueSource, queued: List<String>) {
        val s = session?.takeIf { playing(it, source) } ?: return
        val there = queued.toHashSet()
        val out = s.ids.filterNotTo(HashSet()) { it in there }
        if (out != s.out) keep(s.copy(out = out))
    }

    /** A long list's later songs, as they join the queue. */
    fun more(source: QueueSource, songs: List<String>) {
        val s = session?.takeIf { playing(it, source) } ?: return
        keep(s.copy(ids = s.ids + songs))
    }

    private fun keep(s: Session) {
        session = s
        prefs.edit().putString(SESSION, json.encodeToString(Session.serializer(), s)).apply()
    }

    /** Whether [source] is [s]'s queue. A queue brought back after Prism closed has only its title left. */
    private fun playing(s: Session, source: QueueSource): Boolean = when (source.kind) {
        QueueKind.ALBUM, QueueKind.PLAYLIST -> source.originId.orEmpty() == s.originId && (s.originId.isNotEmpty() || source.title == s.title)
        QueueKind.OTHER -> source.title == s.title
        else -> false
    }

    /**
     * The song [songId] came up in [source]'s queue. [filling]: more of the list is still on its way, so its last song
     * so far isn't its end.
     */
    fun heard(source: QueueSource, songId: String, shuffled: Boolean, filling: Boolean) {
        val s = session?.takeIf { playing(it, source) }
            // An earlier queue brought back: its list goes on from where it was.
            ?: older.firstOrNull { playing(it, source) && songId in it.ids }?.also(::takeOver) ?: return
        if (shuffled || paused()) {
            prefs.edit().putInt(LAST, -1).apply()
            return
        }
        val last = prefs.getInt(LAST, -1)
        var next = last + 1
        while (next < s.ids.size && s.ids[next] != songId && s.ids[next] in s.out) next++
        val followed = last >= 0 && s.ids.getOrNull(next) == songId
        // A song of the listener's own, or an autoplay suggestion, isn't in the list: where it got to stays.
        val i = if (followed) next else s.ids.indexOf(songId).takeIf { it >= 0 } ?: return
        val running = followed || prefs.getBoolean(RUNNING, false)
        prefs.edit().putInt(LAST, i).putBoolean(RUNNING, running).apply()
        if (!running) return
        if (i == 0 || i >= s.ids.lastIndex && !filling) save(places_.value - s.id)
        else save(places_.value + (s.id to Place(s.id, songId, i, s.ids.size, System.currentTimeMillis())))
    }

    /** Taken off the row by the listener: it comes back only once it's played again. */
    fun remove(id: String) {
        if (session?.id == id) {
            session = null
            prefs.edit().remove(SESSION).apply()
        }
        if (older.any { it.id == id }) {
            older = older.filter { it.id != id }
            prefs.edit().putString(OLDER, json.encodeToString(ListSerializer(Session.serializer()), older)).apply()
        }
        save(places_.value - id)
    }

    fun hideEpisode(id: String, updatedAt: Long) {
        hidden_.value = (hidden_.value + (id to updatedAt)).entries.sortedByDescending { it.value }.take(KEEP).associate { it.key to it.value }
        prefs.edit().putString(HIDDEN, json.encodeToString(MapSerializer(String.serializer(), Long.serializer()), hidden_.value)).apply()
    }

    private fun save(next: Map<String, Place>) {
        if (next == places_.value) return
        val kept = next.values.sortedByDescending { it.at }.take(KEEP)
        prefs.edit().putString(PLACES, json.encodeToString(ListSerializer(Place.serializer()), kept)).apply()
        places_.value = kept.associateBy { it.id }
    }

    private companion object {
        const val PLACES = "places"
        const val HIDDEN = "hidden_episodes"
        const val SESSION = "session"
        const val OLDER = "sessions_older"
        /** As many as Earlier queues keeps. */
        const val OLDER_KEPT = 5
        const val LAST = "session_last"
        const val RUNNING = "session_running"
        const val KEEP = 30
    }
}

/** A card of Home's Continue row: an album or playlist with its [place], or a podcast [episode] with what's left of it. */
data class ContinueCard(
    val item: BrowseItem,
    val at: Long,
    val place: ContinuePlaces.Place? = null,
    val episode: EpisodeProgress.Entry? = null,
)

object ContinueRow {
    private const val MOST = 12

    /**
     * The row, newest first, from what's on the phone: of the [recent]ly opened lists those with a place (and still
     * [there]), and the unfinished episodes not taken off.
     */
    fun cards(
        recent: List<BrowseItem>,
        places: Map<String, ContinuePlaces.Place>,
        episodes: List<EpisodeProgress.Entry>,
        hidden: Map<String, Long>,
        there: (BrowseItem) -> Boolean,
    ): List<ContinueCard> = (
        recent.mapNotNull { item -> places[item.id]?.takeIf { there(item) }?.let { ContinueCard(item, it.at, place = it) } } +
            episodes.filter { e -> e.updatedAt > (hidden[e.song.id] ?: Long.MIN_VALUE) }
                .map { ContinueCard(com.prism.music.data.model.SongItem(it.song), it.updatedAt, episode = it) }
        ).sortedByDescending { it.at }.take(MOST)

    /** Where [place]'s list, now [songs], carries on: at its song wherever it moved to, else the nearest place. */
    fun resumeAt(songs: List<String>, place: ContinuePlaces.Place): Int =
        songs.indexOf(place.songId).takeIf { it >= 0 } ?: place.index.coerceIn(0, (songs.size - 1).coerceAtLeast(0))

    /** Whole minutes left of [episode], at least one. */
    fun minutesLeft(episode: EpisodeProgress.Entry): Int = ((episode.leftMs + 59_999) / 60_000).toInt().coerceAtLeast(1)
}
