package com.prism.music

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.prism.music.data.PrismLibrary
import com.prism.music.data.db.ImportMatchEntity
import com.prism.music.data.db.PlayEventEntity
import com.prism.music.data.db.PrismDatabase
import com.prism.music.data.db.toEntity
import com.prism.music.data.imports.ClientBackup
import com.prism.music.data.imports.ClientImport
import com.prism.music.data.imports.ImportKeys
import com.prism.music.data.imports.ImportSource
import com.prism.music.data.imports.MatchStatus
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Moving in from another client of the InnerTune family (1.9.2, #470). Every database and file here is made up, in the
 * shape of those apps' own tables.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
// Android's own SQLite, so write-ahead mode behaves as on a phone.
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class ClientImportTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val dir = File(context.cacheDir, "client-test").apply { deleteRecursively(); mkdirs() }
    private val work = File(dir, "work")
    private val db = Room.inMemoryDatabaseBuilder(context, PrismDatabase::class.java).allowMainThreadQueries().build()
    private val library = PrismLibrary(File(dir, "library").apply { mkdirs() })
    private val importer = ClientImport(db, library, context.getSharedPreferences("client-test", Context.MODE_PRIVATE))
    private val zone = ZoneId.of("America/New_York")
    private val log = ArrayList<String>()

    @After fun close() { db.close() }

    private val a = "aaaaaaaaaaa"
    private val b = "bbbbbbbbbbb"
    private val c = "ccccccccccc"

    private fun utc(text: String): Long = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = utc("2026-12-01T00:00:00")

    private fun read(file: File, at: ZoneId = zone, limits: ClientBackup.Limits = ClientBackup.Limits()) =
        file.inputStream().use { ClientBackup.read(it, work, { m -> log += m }, now, at, limits) }

    /** The tables these apps share; [metrolist] adds its event columns, [liked] the newer apps' likedDate. */
    private fun database(name: String, liked: Boolean = true, metrolist: Boolean = false, fill: SQLiteDatabase.() -> Unit = {}): File {
        val file = File(dir, name).apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            d.execSQL("CREATE TABLE song (id TEXT PRIMARY KEY, title TEXT, duration INTEGER, thumbnailUrl TEXT, albumId TEXT, albumName TEXT, liked INTEGER, totalPlayTime INTEGER, isLocal INTEGER DEFAULT 0${if (liked) ", likedDate INTEGER" else ""})")
            d.execSQL("CREATE TABLE artist (id TEXT PRIMARY KEY, name TEXT)")
            d.execSQL("CREATE TABLE song_artist_map (songId TEXT, artistId TEXT, position INTEGER)")
            d.execSQL("CREATE TABLE event (id INTEGER PRIMARY KEY AUTOINCREMENT, songId TEXT, timestamp INTEGER, playTime INTEGER${if (metrolist) ", playTimeKnown INTEGER DEFAULT 1, utcOffsetMinutes INTEGER" else ""})")
            d.execSQL("CREATE TABLE playlist (id TEXT PRIMARY KEY, name TEXT)")
            d.execSQL("CREATE TABLE playlist_song_map (id INTEGER PRIMARY KEY AUTOINCREMENT, playlistId TEXT, songId TEXT, position INTEGER)")
            d.fill()
        }
        return file
    }

    private fun SQLiteDatabase.song(id: String, title: String, artist: String, liked: Boolean = false, local: Boolean = false) {
        execSQL("INSERT INTO song (id, title, duration, liked, totalPlayTime, isLocal) VALUES (?, ?, 200, ?, 0, ?)", arrayOf<Any>(id, title, if (liked) 1 else 0, if (local) 1 else 0))
        execSQL("INSERT OR IGNORE INTO artist VALUES (?, ?)", arrayOf<Any>("UC$artist", artist))
        execSQL("INSERT INTO song_artist_map VALUES (?, ?, 0)", arrayOf<Any>(id, "UC$artist"))
    }

    private fun SQLiteDatabase.event(id: String, at: Long, ms: Long = 180_000) =
        execSQL("INSERT INTO event (songId, timestamp, playTime) VALUES (?, ?, ?)", arrayOf<Any>(id, at, ms))

    private fun SQLiteDatabase.playlist(id: String, name: String, vararg songs: String) {
        execSQL("INSERT INTO playlist VALUES (?, ?)", arrayOf<Any>(id, name))
        songs.forEachIndexed { i, s -> execSQL("INSERT INTO playlist_song_map (playlistId, songId, position) VALUES (?, ?, ?)", arrayOf<Any>(id, s, i)) }
    }

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>): File {
        val file = File(dir, name)
        ZipOutputStream(file.outputStream()).use { z -> entries.forEach { (n, bytes) -> z.putNextEntry(ZipEntry(n)); z.write(bytes); z.closeEntry() } }
        return file
    }

    /** InnerTune's, ViVi's and Echo's backup: the settings, then song.db. */
    private fun backup(): File {
        val songs = database("song.db", liked = false) {
            song(a, "Alpha", "Ann", liked = true)
            song(b, "Beta", "Bob")
            song("LA123456789", "A file", "Cat", local = true)
            event(a, utc("2026-03-01T12:00:00"))
            event(b, utc("2026-03-02T12:00:00"), ms = 9 * 3_600_000L)
            event(a, utc("2040-01-01T00:00:00")) // the future
            event(a, utc("1970-01-02T00:00:00"))
            event(a, utc("2026-03-03T12:00:00"), ms = 0)
            event(a, utc("2026-03-04T12:00:00"), ms = 30 * 3_600_000L)
            event("zzzzzzzzzzz", utc("2026-03-05T12:00:00")) // no such song
            event("LA123456789", utc("2026-03-06T12:00:00"))
            playlist("LP1", "Road", b, a, "LA123456789")
            playlist("LP2", "Empty")
        }
        return zip("vivi.backup", "settings.preferences_pb" to "not for reading".toByteArray(), "song.db" to songs.readBytes())
    }

    @Test fun `a backup brings plays, likes and playlists, counted first and only once`() = runBlocking {
        val data = read(backup())
        val news = importer.preview(data)
        assertEquals(listOf(2, 2, 1, 1, 6), listOf(news.plays, news.songs, news.liked, news.playlists, news.leftOut))
        assertFalse(work.exists())
        assertEquals(0, db.imports().sourceIds(ImportSource.CLIENT.key).size)

        val brought = importer.bring(data, ClientImport.Choice(), now)
        assertEquals(listOf(2, 1, 1), listOf(brought.stats.stored, brought.stats.library.liked, brought.stats.library.playlists))
        assertEquals(listOf(a), brought.liked.map { it.id })
        assertTrue(db.songs().get(a)!!.liked)
        assertEquals("Ann", db.songs().get(a)!!.primaryArtist)
        assertEquals(listOf(b, a), library.lists.value.single().songs.map { it.id })
        val summary = db.imports().summariesFlowOnce()
        // 12:00 on the other phone's clock in New York is 17:00 UTC; nine hours of one play is held to six.
        assertEquals(utc("2026-03-01T17:00:00"), summary.firstAt)
        assertEquals(2, summary.matched)
        assertEquals(180_000 + 6 * 3_600_000L, summary.ms)
        assertEquals(MatchStatus.SURE.name, db.imports().match(ImportKeys.songKey("Alpha", "Ann"))!!.status)

        // Again, and from another time zone: nothing.
        val again = read(backup(), ZoneId.of("Asia/Tokyo"))
        assertTrue(importer.preview(again).isEmpty)
        val second = importer.bring(again, ClientImport.Choice(), now)
        assertEquals(0, second.stats.stored)
        assertTrue(second.stats.library.isEmpty)
        assertEquals(1, library.lists.value.size)
        assertEquals(2, db.imports().summariesFlowOnce().plays)
    }

    private suspend fun com.prism.music.data.db.ImportDao.summariesFlowOnce() =
        summariesFlow().first().single()

    @Test fun `Metrolist's true times are kept, its remote history rows left out, from a bare database`() {
        val file = database("metrolist.db", metrolist = true) {
            song(a, "Alpha", "Ann")
            execSQL("INSERT INTO event (songId, timestamp, playTime, utcOffsetMinutes) VALUES (?, ?, 1000, -300)", arrayOf<Any>(a, utc("2026-03-01T12:00:00")))
            event(a, utc("2026-04-01T12:00:00"))
            execSQL("INSERT INTO event (songId, timestamp, playTime, playTimeKnown) VALUES (?, ?, 1000, 0)", arrayOf<Any>(a, utc("2026-05-01T12:00:00")))
        }
        val data = read(file)
        assertEquals(listOf(utc("2026-03-01T12:00:00"), utc("2026-04-01T16:00:00")), data.plays.map { it.at })
        assertEquals(1, data.leftOut)
    }

    @Test fun `Metrolist 14's plays without an offset are true times, the ones before it and other apps' are not`() {
        val plays: SQLiteDatabase.() -> Unit = {
            song(a, "Alpha", "Ann")
            event(a, utc("2026-11-10T12:00:00"))
            event(a, utc("2026-11-20T12:00:00"))
        }
        val metrolist = database("metrolist14.db") {
            execSQL("ALTER TABLE event ADD COLUMN source TEXT NOT NULL DEFAULT 'LOCAL'")
            plays()
        }
        assertEquals(listOf(utc("2026-11-10T17:00:00"), utc("2026-11-20T12:00:00")), read(metrolist).plays.map { it.at })
        assertEquals(listOf(utc("2026-11-10T17:00:00"), utc("2026-11-20T17:00:00")), read(database("other.db", fill = plays)).plays.map { it.at })
    }

    @Test fun `a database still in write-ahead mode is read with its log`() {
        val file = database("wal.db") {}
        val live = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        live.enableWriteAheadLogging()
        live.rawQuery("PRAGMA wal_autocheckpoint = 0", null).use { it.moveToFirst() }
        live.song(a, "Alpha", "Ann", liked = true)
        val log = File(file.path + "-wal")
        assertTrue(log.isFile)
        val zipped = zip("archivetune.backup", "song.db" to file.readBytes(), "song.db-wal" to log.readBytes(), "settings.xml" to "<x/>".toByteArray())
        live.close()
        assertEquals(listOf(a), read(zipped).liked)
    }

    @Test fun `an unknown layout or a file that is no database is refused, naming tables only`() {
        val missing = File(dir, "missing.db")
        SQLiteDatabase.openOrCreateDatabase(missing, null).use {
            it.execSQL("CREATE TABLE song (id TEXT, title TEXT)")
            it.execSQL("INSERT INTO song VALUES ('secretsecre', 'A private title')")
        }
        assertFalse(assertThrows(ClientBackup.Unreadable::class.java) { read(missing) }.tooBig)
        assertTrue(log.single().contains("song"))
        assertFalse(log.single().contains("private"))
        assertThrows(ClientBackup.Unreadable::class.java) { read(File(dir, "junk").apply { writeText("not, a, library\n1,2,3\n") }) }
        assertThrows(ClientBackup.Unreadable::class.java) { read(File(dir, "broken.db").apply { writeBytes("SQLite format 3\u0000nonsense".toByteArray()) }) }
        assertThrows(ClientBackup.Unreadable::class.java) { read(zip("none.zip", "settings.preferences_pb" to ByteArray(10))) }
        assertFalse(work.exists())
    }

    @Test fun `a zip that unpacks to 200 MB is refused while it unpacks`() {
        for (entry in listOf("song.db", "settings.preferences_pb")) {
            val bomb = File(dir, "bomb.zip")
            ZipOutputStream(bomb.outputStream()).use { z ->
                z.putNextEntry(ZipEntry(entry))
                val block = ByteArray(1 shl 20)
                repeat(200) { z.write(block) }
                z.closeEntry()
            }
            assertTrue(assertThrows(ClientBackup.Unreadable::class.java) { read(bomb) }.tooBig)
            assertFalse(work.exists())
        }
        // Too big for its kind, however it packs.
        assertTrue(assertThrows(ClientBackup.Unreadable::class.java) { read(backup(), limits = ClientBackup.Limits(database = 1_000)) }.tooBig)
    }

    @Test fun `a picked file of another kind is not read into memory`() {
        val video = File(dir, "video.mp4").apply { writeBytes(ByteArray(4 shl 20) { 'a'.code.toByte() }) }
        var left = 0
        video.inputStream().use { file ->
            assertThrows(ClientBackup.Unreadable::class.java) { ClientBackup.read(file, work, { m -> log += m }, now, zone) }
            left = file.available()
        }
        assertTrue("$left bytes left unread", left > (3 shl 20))
        // ViVi's names, but larger than a phone with little memory could hold.
        val huge = File(dir, "huge.csv").apply { writeText("Title,Artists,Liked,Song_ID\n" + "x".repeat(9 shl 20)) }
        assertTrue(assertThrows(ClientBackup.Unreadable::class.java) { read(huge) }.tooBig)
    }

    @Test fun `ViVi's totals CSV brings likes and no plays`() = runBlocking {
        val csv = File(dir, "vivi.csv").apply {
            writeText(
                "Title,Artists,Duration_sec,Played_minutes,Played_hours,Played_ms,Liked,Song_ID\n" +
                    "\"One, \"\"Two\"\"\",\"Ann, Bob\",200,10,0.1,600000,Yes,$a\n" +
                    "Beta,Bob,100,1,0.0,60000,No,$b\n" +
                    "Bad,Bob,100,1,0.0,60000,Yes,short\n",
            )
        }
        val data = read(csv)
        assertTrue(data.totalsOnly)
        assertEquals(listOf(a), data.liked)
        assertEquals("One, \"Two\"", data.songs.getValue(a).title)
        assertEquals("Ann", data.songs.getValue(a).primaryArtist)
        assertEquals(1, importer.bring(data, ClientImport.Choice()).stats.library.liked)
        assertTrue(importer.preview(data).isEmpty)
    }

    @Test fun `what is here already stays as it was`() = runBlocking {
        val mine = Song(a, "My title", listOf(ArtistRef("Ann")))
        db.songs().upsert(mine.toEntity().copy(liked = true, likedAt = 5))
        db.plays().insert(PlayEventEntity(songId = a, timestamp = utc("2026-03-01T17:00:30"), playedMs = 100_000))
        library.create("Road", listOf(Song(c, "Gamma", emptyList())))
        val match = ImportMatchEntity(ImportKeys.songKey("Beta", "Bob"), "Beta", "Bob", status = MatchStatus.PENDING.name)
        db.imports().putMatches(listOf(match))

        val brought = importer.bring(read(backup()), ClientImport.Choice(), now)
        assertEquals("the play Prism made itself counts once", 1, brought.stats.prismsOwn)
        assertEquals("My title", db.songs().get(a)!!.title)
        assertEquals(5, db.songs().get(a)!!.likedAt)
        assertEquals(0, brought.liked.size)
        assertEquals(listOf(listOf(c), listOf(b, a)), library.lists.value.sortedBy { it.songs.size }.map { l -> l.songs.map { it.id } })
        assertEquals(b, db.imports().match(match.songKey)!!.matchedId)
    }

    @Test fun `new likes are kept through library sync before they are written`() = runBlocking {
        db.songs().upsert(Song(b, "Beta", listOf(ArtistRef("Bob"))).toEntity().copy(liked = true, likedAt = 5))
        val file = database("likes.db") { song(a, "Alpha", "Ann", liked = true); song(b, "Beta", "Bob", liked = true) }
        val kept = ArrayList<String>()
        importer.bring(read(file), ClientImport.Choice(), now) { ids ->
            assertTrue(db.inTransaction())
            kept += ids
        }
        // Not the one the listener had liked themselves: the account knows that one.
        assertEquals(listOf(a), kept)
    }

    @Test fun `a failure part way writes nothing`() = runBlocking {
        db.songs().upsert(Song(a, "Alpha", listOf(ArtistRef("Ann"))).toEntity())
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER stop BEFORE UPDATE OF liked ON songs BEGIN SELECT RAISE(ABORT, 'stop'); END")
        val data = read(backup())
        assertTrue(runCatching { importer.bring(data, ClientImport.Choice(), now) }.isFailure)
        assertEquals(0, db.imports().sourceIds(ImportSource.CLIENT.key).size)
        assertNull(db.songs().get(b))
        assertNull(db.imports().match(ImportKeys.songKey("Alpha", "Ann")))
        assertTrue(library.lists.value.isEmpty())
    }
}
