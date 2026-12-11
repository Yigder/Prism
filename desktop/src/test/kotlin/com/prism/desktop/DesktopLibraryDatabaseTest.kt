package com.prism.desktop

import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer

class DesktopLibraryDatabaseTest {
    private val json = Json { encodeDefaults = true }
    private fun fixture(block: (File) -> Unit) {
        val root = Files.createTempDirectory("prism-library-test").toFile()
        try { block(File(root, "library.sqlite3")) } finally { root.deleteRecursively() }
    }
    private fun playlist(id: String, timestamp: Long, tracks: List<String>) = DesktopPlaylist(id, "Title $id", tracks, 1L, timestamp)
    private fun legacy(playlists: List<DesktopPlaylist>, plays: List<DesktopPlay>) =
        json.encodeToString(ListSerializer(DesktopPlaylist.serializer()), playlists) to
            json.encodeToString(ListSerializer(DesktopPlay.serializer()), plays)

    @Test fun migrationKeepsOrderAndLocalPathsAndDoesNotResurrectDeletedRows() = fixture { db ->
        val p = playlist("p", 2L, listOf("ytm:abcdefghijk", "C:\\Music\\song.mp3", "ytm:abcdefghijk"))
        val e = DesktopPlay("abcdefghijk", 100L, 3500L)
        var migrations = 0
        val repo = DesktopLibrary(db, { migrations++; legacy(listOf(p), listOf(e)) })
        assertEquals(listOf(p), repo.playlists())
        assertEquals(listOf(e), repo.plays())
        assertEquals(emptyList(), repo.remove(p.id))
        val reopened = DesktopLibrary(db, { migrations++; legacy(listOf(p), listOf(e)) })
        assertEquals(emptyList(), reopened.playlists())
        assertEquals(listOf(e), reopened.plays())
        assertEquals(1, migrations)
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c ->
            c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM playlist_tracks").use { r -> r.next(); assertEquals(0, r.getInt(1)) } }
        }
    }

    @Test fun transactionMergeAndTrackEditsUseCurrentData() = fixture { db ->
        val repo = DesktopLibrary(db, { "[]" to "[]" }, now = { 30L })
        val original = playlist("p", 12L, listOf("a", "b"))
        assertEquals(listOf(original), repo.merge(listOf(original)))
        assertEquals(listOf(original), repo.merge(listOf(playlist("p", 12L, listOf("ignored")), playlist("p", 11L, listOf("older")))))
        assertEquals(listOf("a", "b", "c"), repo.addTrack("p", "c").single().tracks)
        assertEquals(listOf("a", "b", "c", "d"), repo.addTrack("p", "d").single().tracks)
        assertEquals(listOf("a", "c", "d"), repo.removeTrack("p", "b").single().tracks)
        assertEquals(listOf("a", "c", "d"), repo.addTrack("p", "a").single().tracks)
        assertTrue(repo.playlists().single().updatedAt > 30L)
        val inserted = DesktopPlay("abcdefghijk", 100L, 500L)
        repo.mergePlays(listOf(inserted, inserted.copy(playedMs = 900L), DesktopPlay("invalid", 0L, -1L)))
        assertEquals(listOf(inserted), repo.plays())
    }

    @Test fun malformedLegacyDoesNotMarkMigrationComplete() = fixture { db ->
        assertFails { DesktopLibrary(db, { "invalid JSON" to "[]" }).playlists() }
        val p = playlist("p", 1L, listOf("song"))
        assertEquals(listOf(p), DesktopLibrary(db, { legacy(listOf(p), emptyList()) }).playlists())
    }
}
