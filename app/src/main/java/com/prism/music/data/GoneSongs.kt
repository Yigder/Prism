package com.prism.music.data

import com.prism.music.data.imports.MatchStatus
import com.prism.music.data.imports.TrackMatcher
import com.prism.music.data.imports.TrackToMatch
import com.prism.music.data.model.Song
import kotlinx.coroutines.CancellationException

/**
 * Songs a playlist can't play any more (F13, 1.9.2), and others found in their place. YouTube greys a row the same way
 * whether the song is gone, not out yet or locked to a region, so they're only ever called songs that can't be played
 * here. Nothing is changed by looking: the listener picks, then says yes.
 */
object GoneSongs {
    /** The songs of [songs] that can't be played here: greyed, with no version picked and no copy on the phone. */
    fun of(songs: List<Song>, picked: Set<String>, onPhone: (String) -> Boolean): List<Song> =
        songs.filter { it.unavailable && !it.isLocal && !it.isUpload && !it.isRss && !it.isEpisode && it.id !in picked && !onPhone(it.id) }

    /** A greyed song with a picked version plays as that version, so it isn't greyed (or left out of Play) any more. */
    fun withPicks(songs: List<Song>, picked: Set<String>): List<Song> =
        if (songs.none { it.unavailable && it.id in picked }) songs
        else songs.map { if (it.unavailable && it.id in picked) it.copy(unavailable = false) else it }

    /** What a search turned up for [old]: the [sure] match if there is one, and up to three [choices] to pick from. */
    data class Found(val old: Song, val sure: Song?, val choices: List<Song>)

    /**
     * Looks for another recording of [old]: the song search, judged as an imported song is ([TrackMatcher]); when that
     * finds nothing, the video search, whose finds are never sure ([SongVersions.candidates]). Throws when the song
     * search didn't answer.
     */
    suspend fun find(old: Song, songs: suspend (String) -> List<Song>, videos: suspend (String) -> List<Song>): Found {
        fun usable(list: List<Song>) = list.filter { it.id != old.id && !it.unavailable }
        val track = TrackToMatch(old.title, old.artists.joinToString("; ") { it.name }, old.album?.title, old.durationSec * 1000L)
        val match = TrackMatcher { q -> usable(songs(q)) }.match(track)
        if (match.status == MatchStatus.SURE) return Found(old, match.song, match.candidates)
        if (match.status == MatchStatus.REVIEW) return Found(old, null, match.candidates)
        val others = SongVersions.candidates(old, usable(videos("${old.title} ${old.primaryArtist}".trim())), max = 3)
        return Found(old, null, others)
    }

    /**
     * [list] with each song named in [by] (old id → new song) replaced in its place. A new song that's in the list
     * already, or taken for another one, leaves the old song as it is. Returns the list and the ids replaced.
     */
    fun replaced(list: List<Song>, by: Map<String, Song>): Pair<List<Song>, Set<String>> {
        val taken = list.mapTo(HashSet()) { it.id }
        val done = HashSet<String>()
        val out = list.map { old ->
            val new = by[old.id]
            if (new == null || !taken.add(new.id)) old else new.also { done += old.id }
        }
        return out to done
    }

    /** What changing an owned YouTube playlist takes (a fake in tests). */
    interface Playlist {
        /** Video id → its slot, everything in the playlist. */
        suspend fun slots(): Map<String, String>
        suspend fun add(ids: List<String>)
        suspend fun move(slot: String, before: String)
        suspend fun remove(videoId: String, slot: String)
    }

    /**
     * What replacing in a YouTube playlist did. [done]: old → new, the old one taken out. [atEnd]: of those, old ids whose
     * new song couldn't be moved into its place. [bothThere]: added, but the old one couldn't be taken out. [notAdded]:
     * old songs left as they were. [unread]: the songs were sent but the playlist couldn't be read afterwards, so nothing
     * was taken out.
     */
    data class Outcome(
        val done: List<Pair<Song, Song>> = emptyList(),
        val atEnd: Set<String> = emptySet(),
        val bothThere: List<Pair<Song, Song>> = emptyList(),
        val notAdded: List<Song> = emptyList(),
        val unread: Boolean = false,
        val error: Throwable? = null,
        /** The new songs' slots, for the page. */
        val slots: Map<String, String> = emptyMap(),
    )

    /**
     * Replaces songs in an owned YouTube playlist: the new ones are added first, and an old one is taken out only once the
     * playlist is seen to hold its new one, so it never ends up with fewer songs. A new song the playlist already has
     * leaves the old one alone.
     */
    suspend fun replaceInPlaylist(pairs: List<Pair<Song, Song>>, playlist: Playlist): Outcome {
        val before = attempt { playlist.slots() }.getOrElse { return Outcome(notAdded = pairs.map { it.first }, error = it) }
        val used = HashSet<String>()
        val (todo, skipped) = pairs.partition { (old, new) -> old.id in before && new.id !in before && used.add(new.id) }
        val notAdded = skipped.mapTo(ArrayList()) { it.first }
        if (todo.isEmpty()) return Outcome(notAdded = notAdded)
        val addError = attempt { playlist.add(todo.map { it.second.id }) }.exceptionOrNull()
        val after = attempt { playlist.slots() }.getOrElse { return Outcome(notAdded = notAdded, unread = true, error = addError ?: it) }
        val done = ArrayList<Pair<Song, Song>>()
        val atEnd = HashSet<String>()
        val bothThere = ArrayList<Pair<Song, Song>>()
        val slots = HashMap<String, String>()
        var error = addError
        for ((old, new) in todo) {
            val slot = after[new.id]
            if (slot == null) { notAdded += old; continue }
            slots[new.id] = slot
            val oldSlot = before.getValue(old.id)
            val moved = attempt { playlist.move(slot, oldSlot) }.isSuccess
            val removed = attempt { playlist.remove(old.id, oldSlot) }
            if (removed.isSuccess) {
                done += old to new
                if (!moved) atEnd += old.id
            } else {
                bothThere += old to new
                error = removed.exceptionOrNull()
            }
        }
        return Outcome(done, atEnd, bothThere, notAdded, error = error, slots = slots)
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
