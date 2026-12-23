package com.prism.music.data.foryou

import com.prism.music.data.model.Song

/**
 * What the listener makes of a radio while it plays (1.9.2), so what comes next goes along with it: the artists whose
 * songs they keep skipping, the song they liked last, and the language most of what they hear is in. Only for this
 * session: it's in memory, nothing of it is stored, and it starts over after [IDLE_MS] with nothing heard (as
 * [com.prism.music.playback.SessionHeard] does).
 *
 * [RecFeedback] is the slow memory (a song skipped rests for weeks); this is the quick one, about the artist, today.
 */
class SessionTaste(
    /** "Adapt as I listen": off, nothing is noted and nothing is pushed down. */
    private val on: () -> Boolean = { true },
    /** What a song could be sung in; empty when there's no telling ([SongLanguages.of]). */
    private val languageOf: (Song) -> Set<String> = { emptySet() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Artist (lower case) -> their songs skipped at once since one was last heard through. */
    private val skips = HashMap<String, MutableSet<String>>()
    private var lastAt = 0L
    /** Liked while a queue was playing, and not followed up by a batch yet. */
    private var likedSong: Song? = null
    /** The last [LANGUAGE_SONGS] songs heard through, newest last. */
    private val heard = ArrayDeque<Heard>()
    /** [counts]: whether it speaks for a language ([foreign]). */
    private class Heard(val song: Song, val counts: Boolean)
    /**
     * The songs pushed down for their language. They gather at the end of the queue, and when they're heard all the same,
     * however many in a row, that doesn't make theirs the session's language: only what the radio brings anew, or the
     * listener picks, does.
     */
    private val foreign = HashSet<String>()
    /** A song the listener picked that may be in another language than those before it, and how many were heard since. */
    private var turn: Song? = null
    private var sinceTurn = 0
    /** The session's language as [language] last found it. */
    private var spoken: Set<String> = emptySet()

    /** Goes up when who's pushed down changes: the songs waiting are looked at again then, and only then. */
    @get:Synchronized var version = 0
        private set

    private fun artistOf(song: Song) = song.primaryArtist.trim().lowercase()

    /** Before anything is noted: a session that ended is forgotten first. False with the switch off. */
    private fun touch(): Boolean {
        if (!on()) { forget(); return false }
        val at = now()
        if (at - lastAt >= IDLE_MS) forget()
        lastAt = at
        return true
    }

    private fun forget() {
        likedSong = null
        heard.clear()
        foreign.clear()
        turn = null
        if (skips.isNotEmpty() || spoken.isNotEmpty()) { skips.clear(); spoken = emptySet(); version++ }
    }

    /** The artists (lower case) pushed down for their skips right now. */
    @Synchronized fun pushedArtists(): List<String> = if (counts()) skips.filterValues { it.size >= ENOUGH_SKIPS }.keys.toList() else emptyList()

    /** "Bring back" in "Your taste": today's skips of [artist] are forgotten. */
    @Synchronized fun bringBack(artist: String) = welcome(artist.trim().lowercase())

    /** "Start fresh": the session is forgotten, as after a long break. */
    @Synchronized fun startFresh() = forget()

    /** Whether what was noted still counts. */
    private fun counts() = on() && now() - lastAt < IDLE_MS

    /** A recommended [song] was skipped in its first moments (what counts as that is the player's to say). */
    @Synchronized fun skipped(song: Song) {
        if (!touch()) return
        val artist = artistOf(song).ifBlank { return }
        val theirs = skips.getOrPut(artist) { HashSet() }
        // The same song skipped again (Previous, then Next) says nothing new about the artist.
        if (theirs.add(song.id) && theirs.size >= ENOUGH_SKIPS) version++
    }

    /** [song] was heard through: its artist is welcome again, and it counts towards the session's language. */
    @Synchronized fun heardThrough(song: Song) {
        if (!touch()) return
        welcome(song)
        heard += Heard(song, song.id !in foreign)
        while (heard.size > LANGUAGE_SONGS) heard.removeFirst()
        sinceTurn++
    }

    /**
     * The listener started [song] themselves (tapped it, queued it, started a radio from it): its artist is wanted, and
     * if it's in another language than the session's, that's over ([language]).
     */
    @Synchronized fun chosen(song: Song) {
        if (!touch()) return
        welcome(song)
        foreign -= song.id
        turn = song
        sinceTurn = 0
    }

    /** The songs [language] goes by, to be looked up before it's asked. */
    @Synchronized fun languageSongs(): List<Song> = if (counts()) heard.map { it.song } + listOfNotNull(turn) else emptyList()

    /**
     * What the session is sung in: what [LANGUAGE_AGREE] of the last [LANGUAGE_SONGS] songs heard could all be; empty when
     * they don't agree, so a mixed session has none. A song there's no telling of agrees with nothing. Once the listener
     * picks a song clearly in another language, only what's heard from then on counts.
     */
    @Synchronized fun language(): Set<String> {
        if (!counts()) return emptySet()
        turn?.let { picked ->
            val its = languageOf(picked)
            val before = agreed(heard.dropLast(sinceTurn))
            if (SongLanguage.clash(its, before)) {
                while (heard.size > sinceTurn) heard.removeFirst()
                foreign.clear()
            }
            // Not known yet: asked again next time, when it may be (its lyrics come as it plays).
            if (its.isNotEmpty() || before.isEmpty()) turn = null
        }
        val now = agreed(heard)
        if (now != spoken) { spoken = now; version++ }
        return now
    }

    private fun agreed(songs: List<Heard>): Set<String> {
        if (songs.size < LANGUAGE_AGREE) return emptySet()
        return songs.filter { it.counts }.flatMap { languageOf(it.song) }.groupingBy { it }.eachCount().filterValues { it >= LANGUAGE_AGREE }.keys.toSet()
    }

    /** [song] was liked: its artist is welcome again, and the radio's next batch brings some songs near it. */
    @Synchronized fun liked(song: Song) {
        if (!touch()) return
        welcome(song)
        if (!song.isEpisode && !song.isLive) likedSong = song
    }

    @Synchronized fun unliked(song: Song) { if (likedSong?.id == song.id) likedSong = null }

    /** The song last liked, while a batch still has to go near it: only one of [inQueue] (a like elsewhere isn't about this radio). */
    @Synchronized fun near(inQueue: Set<String>): Song? = likedSong?.takeIf { it.id in inQueue && counts() }

    /** A batch near [song] is in the queue: the next one goes on as before. */
    @Synchronized fun followed(song: Song) { if (likedSong?.id == song.id) likedSong = null }

    private fun welcome(song: Song) = welcome(artistOf(song))

    private fun welcome(artist: String) {
        val theirs = skips.remove(artist) ?: return
        if (theirs.size >= ENOUGH_SKIPS) version++
    }

    /**
     * How far [song] is pushed down: 0 not at all, 1 after two of its artist's songs were skipped, 2 after three…; and
     * [OTHER_LANGUAGE] when it's clearly in another language than the session's.
     */
    @Synchronized fun pushedDown(song: Song): Int {
        if (skips.isEmpty() && spoken.isEmpty() || !counts()) return 0
        val skipped = ((skips[artistOf(song)]?.size ?: 0) - ENOUGH_SKIPS + 1).coerceAtLeast(0)
        if (spoken.isEmpty() || !SongLanguage.clash(languageOf(song), spoken)) return skipped
        foreign += song.id
        return maxOf(skipped, OTHER_LANGUAGE)
    }

    companion object {
        /** One skip is a song that didn't suit; two are the artist. */
        const val ENOUGH_SKIPS = 2
        const val LANGUAGE_SONGS = 5
        const val LANGUAGE_AGREE = 4
        const val OTHER_LANGUAGE = 2
        const val IDLE_MS = 6 * 3_600_000L
    }
}
