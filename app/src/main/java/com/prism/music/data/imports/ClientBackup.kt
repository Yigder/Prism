package com.prism.music.data.imports

import android.database.sqlite.SQLiteDatabase
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

/**
 * A library from another YouTube Music client of the InnerTune family (InnerTune, Metrolist, ArchiveTune, ViVi, Echo;
 * 1.9.2, #470): its backup zip, its database alone, or ViVi's song-totals CSV.
 *
 * Only the database is read. A backup's settings file may hold the account's sign-in: it's never written anywhere or
 * looked at. The database is copied to a private folder, read, and deleted. Nothing here writes to Prism's data
 * ([ClientImport] does).
 */
object ClientBackup {

    class Playlist(val id: String, val name: String, val songIds: List<String>)

    /** [raw]: the time as the app stored it (it tells the same play apart on a second import); [at]: the true time. */
    class Play(val songId: String, val raw: Long, val at: Long, val playedMs: Long)

    class Data(
        val songs: Map<String, Song>,
        /** Liked song ids, the latest liked first. */
        val liked: List<String>,
        val playlists: List<Playlist>,
        val plays: List<Play>,
        /** Plays not taken: no song, an impossible time or length, or one the app itself didn't time. */
        val leftOut: Int = 0,
        /** A file of totals per song (ViVi's CSV): it has no time for any play, so there are none to bring. */
        val totalsOnly: Boolean = false,
    )

    /** Prism can't read this file; [tooBig]: it unpacks to more than any library would. */
    class Unreadable(val tooBig: Boolean = false) : Exception()

    /** What a file may unpack to: [database] and [csv] bytes, and past [freeOfRatio] at most [ratio] times what was read. */
    class Limits(val database: Long = 512L shl 20, val csv: Long = 8L shl 20, val freeOfRatio: Long = 32L shl 20, val ratio: Int = 200)

    private const val DB = "song.db"
    /** How much of a file is looked at to tell what it is. */
    private const val HEAD = 4096
    private const val MAX_ENTRIES = 1_000
    private const val MAX_SONGS = 300_000
    private const val MAX_PLAYS = 1_000_000
    private const val MAX_PLAYLIST_ROWS = 500_000
    private const val MAX_PLAY_MS = 24 * 3_600_000L
    private const val EARLIEST = 1_104_537_600_000L // 2005, before any of these apps
    private const val DAY_MS = 86_400_000L
    /** Metrolist 14.0.0's release (14 Nov 2026, 12:21 UTC): from it on Metrolist stores true UTC. */
    private const val METROLIST_14 = 1_794_658_873_000L
    private val ID = Regex("[A-Za-z0-9_-]{11}")
    private val SQLITE = "SQLite format 3\u0000".toByteArray()

    /** Reads [input]; [work] is a private folder of its own, emptied before and after. */
    fun read(
        input: InputStream,
        work: File,
        log: (String) -> Unit = {},
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        limits: Limits = Limits(),
    ): Data {
        work.deleteRecursively()
        work.mkdirs()
        try {
            val counted = Counting(input)
            val stream = counted.buffered(1 shl 16)
            stream.mark(HEAD)
            val head = ByteArray(HEAD)
            var n = 0
            while (n < head.size) {
                val r = stream.read(head, n, head.size - n)
                if (r < 0) break
                n += r
            }
            stream.reset()
            val db = File(work, DB)
            when {
                n >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte() ->
                    unzip(stream, counted, work, limits)
                head.copyOf(SQLITE.size).contentEquals(SQLITE) -> db.outputStream().use { copy(stream, it, limits.database) }
                // Anything can be picked: a file that doesn't start with the CSV's names isn't read any further.
                !String(head, 0, n).contains("song_id", ignoreCase = true) -> throw Unreadable()
                else -> {
                    val bytes = ByteArrayOutputStream()
                    copy(stream, bytes, limits.csv)
                    return csv(bytes.toString("UTF-8"))
                }
            }
            if (!db.isFile) {
                log("client backup: no database in the zip")
                throw Unreadable()
            }
            return database(db, log, now, zone)
        } catch (e: Unreadable) {
            throw e
        } catch (e: Exception) {
            // The class only: a message could quote the file.
            log("client backup: ${e.javaClass.simpleName}")
            throw Unreadable()
        } finally {
            work.deleteRecursively()
        }
    }

    private class Counting(input: InputStream) : FilterInputStream(input) {
        var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }

    private fun copy(from: InputStream, to: OutputStream?, limit: Long, check: (Long) -> Unit = {}): Long {
        val buffer = ByteArray(1 shl 16)
        var total = 0L
        while (true) {
            val r = from.read(buffer)
            if (r < 0) return total
            total += r
            if (total > limit) throw Unreadable(tooBig = true)
            check(total)
            to?.write(buffer, 0, r)
        }
    }

    /** The database (and its write-ahead log) out of a backup zip, within [limits] as it unpacks. */
    private fun unzip(stream: InputStream, counted: Counting, work: File, limits: Limits) {
        ZipInputStream(stream).use { zip ->
            var unpacked = 0L
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw Unreadable(tooBig = true)
                // Exact names only, so nothing else is ever written. Any other entry (the settings) is only unpacked to
                // get past it, as a zip is read in order, and counts against the same limits.
                val wanted = entry.name == DB || entry.name == "$DB-wal"
                val before = unpacked
                val check: (Long) -> Unit = { size ->
                    val all = before + size
                    if (all > limits.freeOfRatio && all / limits.ratio > counted.count) throw Unreadable(tooBig = true)
                }
                unpacked += if (wanted) {
                    File(work, entry.name).outputStream().use { copy(zip, it, limits.database - before, check) }
                } else {
                    copy(zip, null, limits.database - before, check)
                }
            }
        }
    }

    private fun open(file: File, flags: Int): SQLiteDatabase =
        // No-op error handler: the default one deletes files.
        SQLiteDatabase.openDatabase(file.path, null, flags or SQLiteDatabase.NO_LOCALIZED_COLLATORS) {}

    private fun database(file: File, log: (String) -> Unit, now: Long, zone: ZoneId): Data {
        // Read-only; a database still in write-ahead mode may need to be opened for writing (it's our own copy).
        val readOnly = runCatching {
            open(file, SQLiteDatabase.OPEN_READONLY).also { db -> runCatching { tables(db) }.onFailure { db.close() }.getOrThrow() }
        }
        return readOnly.getOrElse { open(file, SQLiteDatabase.OPEN_READWRITE) }.use { read(it, log, now, zone) }
    }

    private fun tables(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun columns(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1)) }
        }

    private fun read(db: SQLiteDatabase, log: (String) -> Unit, now: Long, zone: ZoneId): Data {
        val tables = tables(db)
        val need = mapOf(
            "song" to listOf("id", "title", "liked"),
            "event" to listOf("songId", "timestamp", "playTime"),
            "playlist" to listOf("id", "name"),
            "playlist_song_map" to listOf("playlistId", "songId", "position"),
        )
        if (need.any { (table, cols) -> table !in tables || !columns(db, table).containsAll(cols) }) {
            log("client backup: unknown layout, tables ${tables.take(40).joinToString { it.take(40) }}")
            throw Unreadable()
        }

        val artists = HashMap<String, MutableList<ArtistRef>>()
        if ("artist" in tables && "song_artist_map" in tables) {
            db.rawQuery(
                "SELECT m.songId, a.id, substr(a.name, 1, 300) FROM song_artist_map m JOIN artist a ON a.id = m.artistId ORDER BY m.songId, m.position", null,
            ).use { c ->
                var n = 0
                while (c.moveToNext() && n++ < MAX_PLAYLIST_ROWS) {
                    val name = c.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                    artists.getOrPut(c.getString(0) ?: continue) { ArrayList(2) } += ArtistRef(name, c.getString(1)?.takeIf { it.startsWith("UC") })
                }
            }
        }

        val has = columns(db, "song")
        fun column(name: String, otherwise: String = "NULL") = if (name in has) name else otherwise
        val songs = HashMap<String, Song>()
        val liked = ArrayList<Pair<String, Long>>()
        db.rawQuery(
            "SELECT id, substr(title, 1, 300), liked, ${column("duration", "0")}, substr(${column("thumbnailUrl")}, 1, 1000), " +
                "${column("albumId")}, substr(${column("albumName")}, 1, 300), ${column("likedDate")}, ${column("isVideo", "0")}, ${column("isLocal", "0")} FROM song",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val title = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                // A file on the other phone has no YouTube id to play.
                if (!ID.matches(id) || c.getInt(9) != 0) continue
                if (songs.size >= MAX_SONGS) throw Unreadable(tooBig = true)
                val album = c.getString(6)?.takeIf { it.isNotBlank() }?.let { AlbumRef(it, c.getString(5)) }
                songs[id] = Song(id, title, artists[id].orEmpty(), album, c.getInt(3).coerceAtLeast(0), thumbnail(id, c.getString(4)), c.getInt(8) != 0)
                if (c.getInt(2) != 0) liked += id to c.getLong(7)
            }
        }

        var leftOut = 0
        val plays = ArrayList<Play>()
        val event = columns(db, "event")
        // The phone's wall clock written as if it were UTC, in every app but Metrolist since 14.0. That one stores the true
        // time, though it notes an offset only since 14.2: plays from 14.0 and 14.1 are told by their date in a database
        // with 14.0's own "source" column (older rows were left as they were). playTimeKnown = 0: a row copied from YouTube's history, with no listen of its own.
        db.rawQuery(
            "SELECT songId, timestamp, playTime, ${if ("utcOffsetMinutes" in event) "utcOffsetMinutes" else "NULL"}, " +
                "${if ("playTimeKnown" in event) "playTimeKnown" else "1"} FROM event ORDER BY timestamp",
            null,
        ).use { c ->
            var n = 0
            while (c.moveToNext()) {
                if (++n > MAX_PLAYS) throw Unreadable(tooBig = true)
                val id = c.getString(0)
                val raw = c.getLong(1)
                val ms = c.getLong(2)
                val at = if (!c.isNull(3) || ("source" in event && raw >= METROLIST_14)) raw
                else LocalDateTime.ofInstant(Instant.ofEpochMilli(raw), ZoneOffset.UTC).atZone(zone).toInstant().toEpochMilli()
                if (id == null || id !in songs || c.isNull(1) || ms <= 0 || ms > MAX_PLAY_MS || at < EARLIEST || at > now + DAY_MS || c.getInt(4) == 0) leftOut++
                else plays += Play(id, raw, at, ms)
            }
        }

        val names = LinkedHashMap<String, String>()
        db.rawQuery("SELECT id, substr(name, 1, 300) FROM playlist LIMIT $MAX_PLAYLIST_ROWS", null).use { c ->
            while (c.moveToNext()) names[c.getString(0) ?: continue] = c.getString(1)?.trim().orEmpty()
        }
        val inList = HashMap<String, LinkedHashSet<String>>()
        db.rawQuery("SELECT playlistId, songId FROM playlist_song_map ORDER BY playlistId, position LIMIT $MAX_PLAYLIST_ROWS", null).use { c ->
            while (c.moveToNext()) {
                val song = c.getString(1) ?: continue
                if (song in songs) inList.getOrPut(c.getString(0) ?: continue) { LinkedHashSet() } += song
            }
        }
        val playlists = names.mapNotNull { (id, name) ->
            inList[id]?.takeIf { name.isNotEmpty() }?.let { Playlist(id, name, it.toList()) }
        }
        return Data(songs, liked.sortedByDescending { it.second }.map { it.first }, playlists, plays, leftOut)
    }

    /** The app's own picture link when it's one of YouTube's; the video's picture otherwise (never some other server). */
    private fun thumbnail(id: String, url: String?): String {
        val host = url?.let { runCatching { URI(it).takeIf { u -> u.scheme == "https" }?.host }.getOrNull() }
        val ours = host != null && listOf("ytimg.com", "ggpht.com", "googleusercontent.com").any { host == it || host.endsWith(".$it") }
        return if (ours) url!! else "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    }

    /** ViVi's export: one row per song with its total listening time. Likes and songs come from it; plays can't. */
    private fun csv(text: String): Data {
        val rows = csvRows(text.removePrefix("\uFEFF"))
        val head = rows.firstOrNull()?.map { it.trim().lowercase() }.orEmpty()
        val title = head.indexOf("title")
        val artists = head.indexOf("artists")
        val liked = head.indexOf("liked")
        val id = head.indexOf("song_id")
        val duration = head.indexOf("duration_sec")
        if (title < 0 || artists < 0 || liked < 0 || id < 0) throw Unreadable()
        val songs = LinkedHashMap<String, Song>()
        val likes = ArrayList<String>()
        rows.drop(1).forEach { r ->
            val songId = r.getOrNull(id)?.trim().orEmpty()
            val name = r.getOrNull(title)?.take(300).orEmpty()
            if (!ID.matches(songId) || name.isBlank() || songId in songs) return@forEach
            if (songs.size >= MAX_SONGS) throw Unreadable(tooBig = true)
            // Artists come joined with ", " and no ids.
            val by = r.getOrNull(artists)?.take(300)?.split(", ").orEmpty().filter { it.isNotBlank() }
            songs[songId] = Song(
                songId, name, by.map { ArtistRef(it) },
                durationSec = r.getOrNull(duration)?.toIntOrNull()?.coerceAtLeast(0) ?: 0, thumbnail = thumbnail(songId, null),
            )
            if (r.getOrNull(liked)?.trim().equals("yes", ignoreCase = true)) likes += songId
        }
        return Data(songs, likes, emptyList(), emptyList(), totalsOnly = true)
    }

    /** RFC 4180: quoted fields, doubled quotes, line breaks inside quotes. */
    private fun csvRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                quoted && ch == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                ch == '"' && (quoted || field.isEmpty()) -> quoted = !quoted
                !quoted && ch == ',' -> { row.add(field.toString()); field.clear() }
                !quoted && (ch == '\n' || ch == '\r') -> {
                    if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
                    row = ArrayList(); field.clear()
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }
}
