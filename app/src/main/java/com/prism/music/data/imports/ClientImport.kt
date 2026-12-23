package com.prism.music.data.imports

import android.content.SharedPreferences
import androidx.room.withTransaction
import com.prism.music.data.PrismLibrary
import com.prism.music.data.PrismList
import com.prism.music.data.db.ImportMatchEntity
import com.prism.music.data.db.ImportedPlayEntity
import com.prism.music.data.db.PrismDatabase
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.Song

/**
 * Brings what [ClientBackup] read into Prism (1.9.2). The songs keep their YouTube ids, so nothing is matched or
 * searched. [preview] and [bring] count the same way, so the screen says before what is written after.
 *
 * Plays and likes are written in one transaction, only ever adding: Prism's own plays aren't touched, a song already
 * here keeps what it has, and a second import adds nothing. Playlists ([PrismLibrary], its own file) come after it.
 */
class ClientImport(private val db: PrismDatabase, private val library: PrismLibrary, private val prefs: SharedPreferences) {

    data class Choice(val plays: Boolean = true, val likes: Boolean = true, val playlists: Boolean = true)

    /** What [data][ClientBackup.Data] would add to what's here now. */
    data class News(
        val plays: Int = 0,
        /** Of how many songs those plays are. */
        val songs: Int = 0,
        val firstAt: Long? = null,
        val lastAt: Long? = null,
        val liked: Int = 0,
        /** New playlists, and songs for ones an earlier import made. */
        val playlists: Int = 0,
        val playlistSongs: Int = 0,
        val playlistsGrowing: Int = 0,
        val leftOut: Int = 0,
    ) {
        val isEmpty: Boolean get() = plays == 0 && liked == 0 && playlists == 0 && playlistSongs == 0
    }

    /** [liked]: the songs liked now, latest first, for the account's likes ([HistoryImports.bringClient]). */
    data class Brought(val stats: HistoryImporter.Stats, val liked: List<Song>)

    private class Plays(val rows: List<ImportedPlayEntity>, val alreadyThere: Int, val prismsOwn: Int)

    private class ListPlan(val from: ClientBackup.Playlist, val into: PrismList?, val add: List<Song>)

    suspend fun preview(data: ClientBackup.Data): News {
        val plays = newPlays(data).rows
        val lists = listPlan(data)
        return News(
            plays.size, plays.distinctBy { it.sourceId?.substringBefore('@') }.size,
            plays.minOfOrNull { it.timestamp }, plays.maxOfOrNull { it.timestamp },
            newLikes(data).size,
            lists.count { it.into == null }, lists.filter { it.into != null }.sumOf { it.add.size }, lists.count { it.into != null && it.add.isNotEmpty() },
            data.leftOut,
        )
    }

    /**
     * [keep] gets the songs about to be liked, before the like is written: an import cut off right after it leaves them
     * kept in Prism, not un-liked by the next library sync ([HistoryImports.keptLikes]).
     */
    suspend fun bring(
        data: ClientBackup.Data, choice: Choice, now: Long = System.currentTimeMillis(), keep: (Collection<String>) -> Unit = {},
    ): Brought {
        var stored = 0
        var songCount = 0
        var newSongs = 0
        var alreadyThere = 0
        var prismsOwn = 0
        var liked = emptyList<Song>()
        db.withTransaction {
            if (choice.plays) {
                val plays = newPlays(data)
                alreadyThere = plays.alreadyThere
                prismsOwn = plays.prismsOwn
                val ids = plays.rows.mapNotNull { it.matchedId }.distinct()
                songCount = ids.size
                newSongs = addSongs(ids.mapNotNull { data.songs[it] })
                stored = plays.rows.chunked(500).sumOf { chunk -> db.imports().insertPlays(chunk).count { it >= 0 } }
                remember(plays.rows, data, now)
            }
            if (choice.likes) {
                liked = newLikes(data)
                addSongs(liked)
                keep(liked.map { it.id })
                // The other app's order, latest liked first.
                liked.forEachIndexed { i, s -> db.songs().setLiked(s.id, true, now - i) }
            }
        }
        var made = 0
        var added = 0
        var growing = 0
        if (choice.playlists) listPlan(data).forEach { p ->
            when {
                p.into == null -> {
                    val id = library.create(p.from.name, p.add)
                    prefs.edit().putString(LIST + p.from.id, id).apply()
                    made++
                }
                p.add.isNotEmpty() -> {
                    library.add(p.into.id, p.add)
                    added += p.add.size
                    growing++
                }
            }
        }
        val news = LibraryNews(liked = liked.size, playlists = made, playlistSongs = added, playlistsGrowing = growing)
        return Brought(HistoryImporter.Stats(data.plays.size, stored, alreadyThere, prismsOwn, songCount, newSongs, library = news), liked)
    }

    /** The plays not brought before, nor played in Prism itself. */
    private suspend fun newPlays(data: ClientBackup.Data): Plays {
        // By the song and the time as the other app stored it: the same after a change of time zone.
        val have = db.imports().sourceIds(ORIGIN).toHashSet()
        val own = PrismIndex.of(db)
        val seen = HashSet<Pair<Long, String>>()
        val rows = ArrayList<ImportedPlayEntity>()
        var alreadyThere = 0
        var prismsOwn = 0
        data.plays.forEach { p ->
            val song = data.songs[p.songId] ?: return@forEach
            val source = "${p.songId}@${p.raw}"
            val key = ImportKeys.songKey(song.title, song.artistText)
            val played = p.playedMs.coerceAtMost(MAX_PLAY_MS)
            when {
                source in have -> alreadyThere++
                own.absorbs(ParsedPlay(p.at, played, song.title, song.artistText, youtubeId = song.id), key) -> prismsOwn++
                !seen.add(p.at to key) -> alreadyThere++
                else -> rows += ImportedPlayEntity(
                    origin = ORIGIN, timestamp = p.at, playedMs = played, title = song.title, artist = song.artistText,
                    album = song.album?.title, sourceId = source, songKey = key, matchedId = song.id,
                )
            }
        }
        return Plays(rows, alreadyThere, prismsOwn)
    }

    private suspend fun newLikes(data: ClientBackup.Data): List<Song> {
        val songs = data.liked.mapNotNull { data.songs[it] }
        val already = songs.map { it.id }.chunked(500).flatMap { db.songs().getAll(it) }.filter { it.liked }.mapTo(HashSet()) { it.id }
        return songs.filter { it.id !in already }
    }

    /** Rows for songs not here yet; ones that are keep what they have. How many were added. */
    private suspend fun addSongs(songs: List<Song>): Int {
        val have = songs.map { it.id }.chunked(500).flatMap { db.songs().getAll(it) }.mapTo(HashSet()) { it.id }
        val new = songs.filter { it.id !in have }
        new.forEach { db.songs().upsert(it.toEntity()) }
        return new.size
    }

    /**
     * Each new play's song is known, so it's noted as surely matched. One an earlier import was still looking for gets
     * this answer too: left open, the matching job could later take the song back off these plays.
     */
    private suspend fun remember(rows: List<ImportedPlayEntity>, data: ClientBackup.Data, now: Long) {
        val byKey = rows.distinctBy { it.songKey }
        val have = byKey.map { it.songKey }.chunked(500).flatMap { db.imports().matches(it) }.associateBy { it.songKey }
        var answered = false
        val put = byKey.mapNotNull { r ->
            val id = r.matchedId ?: return@mapNotNull null
            val old = have[r.songKey]
            val seconds = data.songs[id]?.durationSec ?: 0
            when {
                old == null -> ImportMatchEntity(
                    r.songKey, r.title, r.artist, r.album, durationMs = seconds * 1000L, youtubeId = id,
                    status = MatchStatus.SURE.name, matchedId = id, checkedAt = now,
                )
                // The listener's picks and "none of these" stay.
                old.status in OPEN -> {
                    answered = true
                    old.copy(status = MatchStatus.SURE.name, matchedId = id, youtubeId = id, candidates = null, checkedAt = now)
                }
                else -> null
            }
        }
        put.chunked(500).forEach { db.imports().putMatches(it) }
        if (answered) ImportSource.entries.forEach { db.imports().linkKnown(it.key) }
    }

    /**
     * What each playlist needs: a new one, songs added to the one an earlier import made, or nothing (one of the same
     * name already has them all). The listener's other playlists are never added to.
     */
    private fun listPlan(data: ClientBackup.Data): List<ListPlan> = data.playlists.mapNotNull { from ->
        val songs = from.songIds.mapNotNull { data.songs[it] }
        if (songs.isEmpty()) return@mapNotNull null
        val made = prefs.getString(LIST + from.id, null)?.let { library.list(it) }
        fun PrismList.missing(): List<Song> {
            val here = this.songs.mapTo(HashSet()) { it.id }
            return songs.filter { it.id !in here }
        }
        when {
            made != null -> ListPlan(from, made, made.missing())
            library.lists.value.any { it.title == from.name && it.missing().isEmpty() } -> null
            else -> ListPlan(from, null, songs)
        }
    }

    companion object {
        val ORIGIN = ImportSource.CLIENT.key
        private val OPEN = setOf(MatchStatus.PENDING.name, MatchStatus.NONE.name, MatchStatus.REVIEW.name)
        private const val MAX_PLAY_MS = 6 * 3_600_000L
        private const val LIST = "client_list:"
    }
}
