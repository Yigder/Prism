package com.prism.music.data.foryou

import com.prism.music.data.model.Song

/**
 * What the listener makes of a radio while it plays (1.9.2), so what comes next goes along with it: the artists whose
 * songs they keep skipping, and the song they liked last. Only for this session: it's in memory, nothing of it is
 * stored, and it starts over after [IDLE_MS] with nothing heard (as [com.prism.music.playback.SessionHeard] does).
 *
 * [RecFeedback] is the slow memory (a song skipped rests for weeks); this is the quick one, about the artist, today.
 */
class SessionTaste(
    /** "Adapt as I listen": off, nothing is noted and nothing is pushed down. */
    private val on: () -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Artist (lower case) -> their songs skipped at once since one was last heard through. */
    private val skips = HashMap<String, MutableSet<String>>()
    private var lastAt = 0L
    /** Liked while a queue was playing, and not followed up by a batch yet. */
    private var likedSong: Song? = null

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
        if (skips.isNotEmpty()) { skips.clear(); version++ }
    }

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

    /** [song] was heard through: its artist is welcome again. */
    @Synchronized fun heardThrough(song: Song) { if (touch()) welcome(song) }

    /** The listener started [song] themselves (tapped it, queued it, started a radio from it): its artist is wanted. */
    @Synchronized fun chosen(song: Song) { if (touch()) welcome(song) }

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

    private fun welcome(song: Song) {
        val theirs = skips.remove(artistOf(song)) ?: return
        if (theirs.size >= ENOUGH_SKIPS) version++
    }

    /** How far [song] is pushed down: 0 not at all, 1 after two of its artist's songs were skipped, 2 after three… */
    @Synchronized fun pushedDown(song: Song): Int {
        if (skips.isEmpty() || !counts()) return 0
        return ((skips[artistOf(song)]?.size ?: 0) - ENOUGH_SKIPS + 1).coerceAtLeast(0)
    }

    companion object {
        /** One skip is a song that didn't suit; two are the artist. */
        const val ENOUGH_SKIPS = 2
        const val IDLE_MS = 6 * 3_600_000L
    }
}
