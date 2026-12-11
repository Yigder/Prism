package com.prism.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

// These types and the public repository API are intentionally unchanged: DesktopBackup and
// existing UI continue using their original data semantics while persistence becomes transactional.
@Serializable internal data class DesktopPlaylist(val id: String, val title: String, val tracks: List<String>, val createdAt: Long, val updatedAt: Long)
@Serializable internal data class DesktopPlay(val songId: String, val timestamp: Long, val playedMs: Long)

/** A normalized, versioned SQLite store for playlists and audible listening history.
 * Call from Dispatchers.IO. Connections are short lived; no JDBC object is held by Compose or the
 * playback callback. Legacy properties are read once, inside the schema creation transaction;
 * their original bytes are deliberately retained for recovery, not written by this repository.
 */
internal class DesktopLibrary(
    private val database: File,
    private val legacy: () -> Pair<String, String>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(store: DesktopStore) : this(store.libraryDatabaseFile(), {
        store.get("playlists", "[]") to store.get("portablePlays", "[]")
    })

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val playlistSerializer = ListSerializer(DesktopPlaylist.serializer())
    private val playSerializer = ListSerializer(DesktopPlay.serializer())

    @Synchronized
    private fun <T> transaction(block: (Connection) -> T): T {
        val parent = requireNotNull(database.absoluteFile.parentFile)
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory) { "Cannot create library directory" }
        DriverManager.getConnection("jdbc:sqlite:${database.absolutePath}").use { c ->
            c.createStatement().use { s ->
                s.execute("PRAGMA foreign_keys = ON")
                s.execute("PRAGMA busy_timeout = 5000")
            }
            c.autoCommit = false
            try {
                migrate(c)
                val result = block(c)
                c.commit()
                return result
            } catch (failure: Throwable) {
                try { c.rollback() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                throw failure
            }
        }
    }

    private fun migrate(c: Connection) {
        val version = c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { r -> r.next(); r.getInt(1) } }
        check(version in 0..SCHEMA_VERSION) { "Unsupported Prism desktop library schema $version" }
        if (version == SCHEMA_VERSION) return
        val (oldPlaylists, oldPlays) = legacy()
        // Fail closed on malformed JSON. In particular, do not mark migration complete or turn
        // a parse error into an empty library. The entire operation can be retried after recovery.
        val playlists = json.decodeFromString(playlistSerializer, oldPlaylists)
        val plays = json.decodeFromString(playSerializer, oldPlays)
        c.createStatement().use { s ->
            s.executeUpdate("CREATE TABLE playlists (id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
            s.executeUpdate("CREATE INDEX playlist_updated_idx ON playlists(updated_at DESC)")
            s.executeUpdate("CREATE TABLE playlist_tracks (playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE, ordinal INTEGER NOT NULL CHECK(ordinal >= 0), track TEXT NOT NULL, PRIMARY KEY(playlist_id, ordinal))")
            s.executeUpdate("CREATE TABLE listening_events (song_id TEXT NOT NULL, played_at INTEGER NOT NULL, played_ms INTEGER NOT NULL, PRIMARY KEY(song_id, played_at))")
            s.executeUpdate("CREATE INDEX listening_time_idx ON listening_events(played_at, song_id)")
        }
        playlists.forEach { mergePlaylist(c, it) }
        // Migration preserves existing records; normal new-event validation remains below.
        insertPlays(c, plays)
        c.createStatement().use { it.execute("PRAGMA user_version = $SCHEMA_VERSION") }
    }

    private fun readPlaylists(c: Connection): List<DesktopPlaylist> {
        val rows = linkedMapOf<String, DesktopPlaylist>()
        c.createStatement().use { s ->
            s.executeQuery("SELECT id,title,created_at,updated_at FROM playlists ORDER BY updated_at DESC,rowid ASC").use { r ->
                while (r.next()) {
                    val id = r.getString(1)
                    rows[id] = DesktopPlaylist(id, r.getString(2), emptyList(), r.getLong(3), r.getLong(4))
                }
            }
        }
        val tracks = mutableMapOf<String, MutableList<String>>()
        c.createStatement().use { s ->
            s.executeQuery("SELECT playlist_id,track FROM playlist_tracks ORDER BY playlist_id,ordinal").use { r ->
                while (r.next()) tracks.getOrPut(r.getString(1)) { mutableListOf() }.add(r.getString(2))
            }
        }
        return rows.values.map { it.copy(tracks = tracks[it.id]?.toList().orEmpty()) }
    }

    private fun readPlaylist(c: Connection, id: String): DesktopPlaylist? {
        val record = c.prepareStatement("SELECT title,created_at,updated_at FROM playlists WHERE id = ?").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r ->
                if (r.next()) DesktopPlaylist(id, r.getString(1), emptyList(), r.getLong(2), r.getLong(3)) else null
            }
        } ?: return null
        val tracks = c.prepareStatement("SELECT track FROM playlist_tracks WHERE playlist_id = ? ORDER BY ordinal").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
        return record.copy(tracks = tracks)
    }

    private fun mergePlaylist(c: Connection, playlist: DesktopPlaylist) {
        // Existing winner is retained on equal timestamps, as in the original maxBy merge.
        val accepted = c.prepareStatement("""
            INSERT INTO playlists(id,title,created_at,updated_at) VALUES(?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET title=excluded.title,created_at=excluded.created_at,updated_at=excluded.updated_at
            WHERE excluded.updated_at > playlists.updated_at
        """.trimIndent()).use { s ->
            s.setString(1, playlist.id); s.setString(2, playlist.title)
            s.setLong(3, playlist.createdAt); s.setLong(4, playlist.updatedAt)
            s.executeUpdate() != 0
        }
        if (!accepted) return
        c.prepareStatement("DELETE FROM playlist_tracks WHERE playlist_id = ?").use { s -> s.setString(1, playlist.id); s.executeUpdate() }
        c.prepareStatement("INSERT INTO playlist_tracks(playlist_id,ordinal,track) VALUES(?,?,?)").use { s ->
            playlist.tracks.forEachIndexed { i, track ->
                s.setString(1, playlist.id); s.setInt(2, i); s.setString(3, track); s.addBatch()
            }
            if (playlist.tracks.isNotEmpty()) s.executeBatch()
        }
    }

    fun playlists(): List<DesktopPlaylist> = transaction(::readPlaylists)
    fun merge(values: List<DesktopPlaylist>): List<DesktopPlaylist> = transaction { c ->
        values.forEach { mergePlaylist(c, it) }
        readPlaylists(c)
    }
    fun create(title: String, tracks: List<String>): List<DesktopPlaylist> {
        require(title.isNotBlank())
        val timestamp = now()
        return merge(listOf(DesktopPlaylist("prism:${UUID.randomUUID()}", title.trim().take(200), tracks.distinct(), timestamp, timestamp)))
    }
    private fun changeTracks(id: String, change: (List<String>) -> List<String>): List<DesktopPlaylist> = transaction { c ->
        val old = readPlaylist(c, id)
        if (old != null) {
            val updated = change(old.tracks).distinct()
            if (updated != old.tracks) {
                check(old.updatedAt < Long.MAX_VALUE) { "Invalid playlist timestamp" }
                mergePlaylist(c, old.copy(tracks = updated, updatedAt = maxOf(now(), old.updatedAt + 1)))
            }
        }
        readPlaylists(c)
    }
    fun update(id: String, tracks: List<String>) = changeTracks(id) { tracks }
    // Resolve against the actual current transaction, not a potentially stale UI snapshot.
    fun addTrack(id: String, track: String) = changeTracks(id) { it + track }
    fun removeTrack(id: String, track: String) = changeTracks(id) { it.filterNot { t -> t == track } }
    fun remove(id: String): List<DesktopPlaylist> = transaction { c ->
        c.prepareStatement("DELETE FROM playlists WHERE id = ?").use { s -> s.setString(1, id); s.executeUpdate() }
        readPlaylists(c)
    }

    fun plays(): List<DesktopPlay> = transaction { c ->
        c.createStatement().use { s ->
            s.executeQuery("SELECT song_id,played_at,played_ms FROM listening_events ORDER BY played_at,rowid").use { r ->
                buildList { while (r.next()) add(DesktopPlay(r.getString(1), r.getLong(2), r.getLong(3))) }
            }
        }
    }
    private fun insertPlays(c: Connection, values: List<DesktopPlay>) {
        if (values.isEmpty()) return
        c.prepareStatement("INSERT OR IGNORE INTO listening_events(song_id,played_at,played_ms) VALUES(?,?,?)").use { s ->
            values.forEach { e -> s.setString(1, e.songId); s.setLong(2, e.timestamp); s.setLong(3, e.playedMs); s.addBatch() }
            s.executeBatch()
        }
    }
    fun mergePlays(values: List<DesktopPlay>) = transaction { c ->
        insertPlays(c, values.filter { DesktopCatalog.isVideoId(it.songId) && it.timestamp > 0 && it.playedMs in 1..86_400_000L })
    }
    private companion object { const val SCHEMA_VERSION = 1 }
}
