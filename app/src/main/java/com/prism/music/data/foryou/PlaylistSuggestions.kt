package com.prism.music.data.foryou

import com.prism.music.data.model.Song
import java.util.concurrent.ConcurrentHashMap

/**
 * 1.9.2 R6 (#880): "Suggested songs" at the end of a playlist the listener can change. No recommender of its own:
 * [MixMaker]'s three ways to a new song, asked for a few of the playlist's songs, with the refusals mixes use.
 * Each playlist's answer is kept while the app runs.
 */
class PlaylistSuggestions(
    internal var sources: () -> MixMaker.Sources,
    /** [MixMaker.Taste] with these ids and [LocalRadio.sameSong] keys left out. */
    private val taste: (Set<String>) -> MixMaker.Taste,
) {
    /** The songs shown, the ones waiting to take an added song's place, and what has been offered so far. */
    data class Answer(val rows: List<Song>, val spares: List<Song>, val round: Int, val offered: Set<String>)

    private val answers = ConcurrentHashMap<String, Answer>()
    private val added = ConcurrentHashMap<String, Set<String>>()

    fun kept(id: String): Answer? = answers[id]

    /** What [id] may not be offered: what it holds (the whole list) and what was added to it a moment ago. */
    fun leftOutOf(id: String, playlist: List<Song>): Set<String> = leftOut(playlist) + added[id].orEmpty()

    /** [song] went into [id]: the next spare takes its row. */
    fun added(id: String, song: Song): Answer? {
        added.merge(id, leftOut(listOf(song))) { a, b -> a + b }
        return answers.computeIfPresent(id) { _, a -> swap(a, song) }
    }

    /**
     * Another set for [id], from the seeds of [round]. Null when there's nothing to show (nothing to go from, no answer,
     * an error): what was there stays.
     */
    suspend fun ask(id: String, playlist: List<Song>, round: Int): Answer? {
        val seeds = seeds(playlist, round)
        if (seeds.isEmpty()) return null
        val maker = MixMaker(sources())
        val artists = playlist.mapTo(HashSet()) { it.primaryArtist.lowercase() }
        val found = maker.gather(seeds, RECIPE, artists)
        val out = leftOutOf(id, playlist)
        val taste = taste(out)
        val seed = id.hashCode() * 31L + round
        val before = answers[id]?.offered.orEmpty()
        var picks = maker.draw(found, taste, artists, seed, out + before, POOL)
        // Too few that weren't offered already: the earlier ones may come round again.
        if (picks.size < SHOWN) {
            picks = picks + maker.draw(found, taste, artists, seed, out + picks.map(LocalRadio::sameSong), POOL)
        }
        if (picks.isEmpty()) return null
        val (rows, spares) = spread(picks)
        return Answer(rows, spares, round, before + rows.map(LocalRadio::sameSong)).also { answers[id] = it }
    }

    companion object {
        const val SHOWN = 6
        private const val POOL = 24
        private const val SEEDS = 4
        private const val PER_ARTIST = 2
        private val RECIPE = MixMaker.Recipe("suggested", SHOWN, freshShare = 1.0, seeds = SEEDS, similarArtists = 1)

        /**
         * A song the listener knows but hasn't put in this playlist is welcome here (a mix leaves out what was played,
         * because it offers that as new; a playlist is filled with favorites), so only the playlist's own are left out.
         */
        fun leftOut(playlist: List<Song>): Set<String> {
            val out = HashSet<String>(playlist.size * 2)
            playlist.forEach { out.add(it.id); out.add(LocalRadio.sameSong(it)) }
            return out
        }

        /** Up to four songs to go from, one out of each quarter of the playlist, the next ones at each [round]. */
        fun seeds(songs: List<Song>, round: Int): List<Song> {
            val from = songs.filter { !it.isLocal && !it.isEpisode && !it.isLive }
            if (from.size <= SEEDS) return from
            return (0 until SEEDS).map { i ->
                val start = i * from.size / SEEDS
                val length = (i + 1) * from.size / SEEDS - start
                from[start + (length / 2 + round) % length]
            }
        }

        /** The rows (an artist twice at most) and the rest, in the order they were drawn. */
        private fun spread(picks: List<Song>): Pair<List<Song>, List<Song>> {
            val rows = ArrayList<Song>(SHOWN)
            val rest = ArrayList<Song>()
            val by = HashMap<String, Int>()
            for (s in picks) {
                val artist = s.primaryArtist.lowercase()
                if (rows.size < SHOWN && (by[artist] ?: 0) < PER_ARTIST) {
                    rows.add(s)
                    by.merge(artist, 1, Int::plus)
                } else rest.add(s)
            }
            return rows to rest
        }

        /** [a] with [song] gone and, in its very row, the first spare. */
        fun swap(a: Answer, song: Song): Answer {
            val key = LocalRadio.sameSong(song)
            fun same(s: Song) = s.id == song.id || LocalRadio.sameSong(s) == key
            val spares = a.spares.filterNot(::same)
            val at = a.rows.indexOfFirst(::same)
            if (at < 0) return a.copy(spares = spares)
            val rows = a.rows.toMutableList()
            val next = spares.firstOrNull()
            if (next != null) rows[at] = next else rows.removeAt(at)
            val offered = if (next != null) a.offered + LocalRadio.sameSong(next) else a.offered
            return Answer(rows, spares.drop(1), a.round, offered)
        }

        /**
         * Whether the part belongs on the page: switched on, a list the listener can change ([editable]), all of it
         * here ([whole]) and with something in it, online, and nothing else going on in the list.
         */
        fun belongs(
            on: Boolean, editable: Boolean, whole: Boolean, empty: Boolean, online: Boolean, offlineCopy: Boolean,
            tv: Boolean, selecting: Boolean, rearranging: Boolean, narrowed: Boolean,
        ): Boolean = on && editable && whole && !empty && online && !offlineCopy && !tv && !selecting && !rearranging && !narrowed
    }
}
