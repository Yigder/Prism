package com.prism.music.data.foryou

import com.prism.music.AppContainer
import com.prism.music.data.ExplicitFilter
import com.prism.music.data.PlayCount
import com.prism.music.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.pow

/**
 * 1.9.2: Home's "For now" row: what this listener usually plays at about this hour, on this kind of day, from the plays
 * kept on this phone. [pick] is the whole choice and has no clock of its own.
 */
object ForNow {
    /** How far from this time of day a play still counts, either way. */
    private const val WINDOW_MIN = 90
    /** Below this many plays in the window, on this many different days, there is nothing to go on. */
    const val MIN_PLAYS = 15
    const val MIN_DAYS = 3
    const val MAX_SONGS = 12
    private const val PER_ARTIST = 2
    /** A play counts half as much after this many days. */
    private const val HALF_LIFE_DAYS = 28.0
    private const val SAME_WEEKDAY = 1.5
    /** How far back, and how many plays at most, are read. */
    private const val DAYS = 180
    private const val LIMIT = 4_000
    private const val DAY = 86_400_000L
    /** A file on the phone this long is taken for a book or a talk, not a song. */
    private const val LONG_FILE_SEC = 20 * 60

    /** How many times the database was asked, for the test that says it isn't while the row is off. */
    @Volatile internal var reads = 0

    data class Play(val song: Song, val at: Long, val heardMs: Long)

    /**
     * Up to [MAX_SONGS] songs from [plays], best first, or none when there isn't enough to go on. Only plays within
     * [WINDOW_MIN] minutes of [now]'s time of day (across midnight too) on the same kind of day (weekday or weekend) in
     * [zone] count, and only real ones: heard for [seconds] (0, "count everything", still leaves out an instant skip).
     * [keep] says which songs may be recommended at all; [playable] which of those can be played now.
     */
    fun pick(
        plays: List<Play>, now: Long, zone: ZoneId, seconds: Int = PlayCount.DEFAULT_SEC,
        keep: (Song) -> Boolean = { true }, playable: (Song) -> Boolean = { true },
    ): List<Song> {
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        val minute = here.hour * 60 + here.minute
        val weekend = here.dayOfWeek.value >= 6
        val real = if (seconds > 0) seconds else PlayCount.DEFAULT_SEC
        val kept = HashMap<String, Boolean>()
        val score = HashMap<String, Double>()
        val latest = HashMap<String, Play>()
        val days = HashSet<java.time.LocalDate>()
        var count = 0
        for (p in plays) {
            if (p.at > now || !PlayCount.counts(p.heardMs, real)) continue
            val t = Instant.ofEpochMilli(p.at).atZone(zone).toLocalDateTime()
            // Wall clock against wall clock, the short way round the day: a change of the clocks doesn't move a habit.
            val off = Math.floorMod(t.hour * 60 + t.minute - minute + 720, 1440) - 720
            if (abs(off) > WINDOW_MIN) continue
            // The day this time of day belonged to: 23:30 on Friday is Saturday's 00:30 an hour early.
            val day = t.minusMinutes(off.toLong()).toLocalDate()
            if ((day.dayOfWeek.value >= 6) != weekend) continue
            if (!kept.getOrPut(p.song.id) { keep(p.song) }) continue
            count++
            days += day
            val age = (now - p.at).toDouble() / DAY
            val weight = 0.5.pow(age / HALF_LIFE_DAYS) * if (day.dayOfWeek == here.dayOfWeek) SAME_WEEKDAY else 1.0
            score.merge(p.song.id, weight, Double::plus)
            if (p.at >= (latest[p.song.id]?.at ?: 0L)) latest[p.song.id] = p
        }
        if (count < MIN_PLAYS || days.size < MIN_DAYS) return emptyList()
        val byArtist = HashMap<String, Int>()
        val out = ArrayList<Song>()
        for (p in latest.values.sortedWith(compareByDescending<Play> { score[it.song.id] }.thenByDescending { it.at }.thenBy { it.song.id })) {
            if (!playable(p.song)) continue
            val artist = p.song.artists.firstOrNull()?.name?.lowercase() ?: p.song.id
            if ((byArtist[artist] ?: 0) >= PER_ARTIST) continue
            byArtist.merge(artist, 1, Int::plus)
            out += p.song
            if (out.size == MAX_SONGS) break
        }
        return out
    }

    /** The row for this phone now: one bounded read of the play history, off the main thread. */
    suspend fun load(c: AppContainer, online: Boolean, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<Song> =
        withContext(Dispatchers.IO) {
            val behavior = c.settings.current.behavior
            val seconds = behavior.playCountSeconds
            reads++
            val rows = c.db.plays().keptSince(now - DAYS * DAY, (if (seconds > 0) seconds else PlayCount.DEFAULT_SEC) * 1000L, LIMIT)
            val songs = HashMap<String, Song>()
            pick(
                rows.map { r -> Play(songs.getOrPut(r.song.id) { r.song.toSong() }, r.playedAt, r.playedFor) },
                now, zone, seconds,
                keep = { s ->
                    !s.isEpisode && !s.isLive && !(s.isLocal && s.durationSec >= LONG_FILE_SEC) &&
                        !c.library.isDisliked(s.id) && !c.exclusions.blocks(s) && !c.exclusions.isSongExcluded(s.id) &&
                        ExplicitFilter.shows(behavior.explicitContent, s)
                },
                playable = { online || c.availableOffline(it.id) },
            )
        }
}
