package desktop.player

import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * I433: Windows desktop keeps the queue (songs, order, shuffle state, current song, position) in `queue.json`
 * debounced on change plus on close, and restores it paused at start; a radio is kept as its list of songs;
 * a Listen Together guest's queue and a live station aren't saved.
 */
class QueueStoreTest {
    private lateinit var dir: File
    private val players = mutableListOf<DesktopPlayer>()

    private fun song(id: String, sec: Int = 20, live: Boolean = false) = Song(
        id = id,
        title = "Song $id",
        artists = listOf(ArtistRef("Artist $id")),
        durationSec = sec,
        isLive = live,
    )

    private fun makePlayer(opener: TrackOpener): DesktopPlayer =
        DesktopPlayer(opener, NullOutput(), watch = false).also { players += it }

    private fun await(why: String, timeoutMs: Long = 5_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(20)
        }
        assertTrue("timed out waiting for: $why", cond())
    }

    @Before fun setUp() {
        dir = Files.createTempDirectory("prism-queue-store").toFile()
    }

    @After fun tearDown() {
        players.forEach { runCatching { it.close() } }
        players.clear()
        dir.deleteRecursively()
    }

    /** 1.9.1 kept a WAV tag's closing zero byte in the names of your own files; the queue it left behind showed boxes. */
    @Test fun ownFilesNamesComeBackWithoutTheirZeroByte() {
        val file = File(dir, QueueStore.FILE_NAME)
        val own = song("x").copy(id = Song.LOCAL_PREFIX + "x", title = "Made-up Tune\u0000", artists = listOf(ArtistRef("Nobody Real\u0000")))
        assertTrue(QueueStore(file).saveNow(ResumeInfo(listOf(own), 0, 0L, false, listOf(0), RepeatMode.OFF, 1f)))
        val back = QueueStore(file).load()!!.songs.single()
        assertEquals("Made-up Tune" to "Nobody Real", back.title to back.artistText)
    }

    @Test fun roundTripPreservesSongsOrderShufflePositionAndRestoresPaused() {
        val file = File(dir, QueueStore.FILE_NAME)
        val store = QueueStore(file)
        val songs = listOf(song("a"), song("b"), song("c"), song("d"))
        val saved = ResumeInfo(
            songs = songs,
            index = 2,
            positionMs = 7_500L,
            shuffle = true,
            order = listOf(2, 0, 3, 1),
            repeat = RepeatMode.ALL,
            volume = 0.7f,
        )
        assertTrue(store.saveNow(saved))
        assertTrue(file.isFile)

        val loaded = QueueStore(file).load()
        assertNotNull(loaded)
        assertEquals(songs, loaded!!.songs)
        assertEquals(2, loaded.index)
        assertEquals(7_500L, loaded.positionMs)
        assertTrue(loaded.shuffle)
        assertEquals(listOf(2, 0, 3, 1), loaded.order)
        assertEquals(RepeatMode.ALL, loaded.repeat)
        assertEquals(0.7f, loaded.volume, 0.001f)

        // Restoring into a fresh DesktopPlayer keeps it paused (never playing by itself) at the saved song & order.
        val c = TestMedia.chirpWebm()
        val opener = PlayerTest.FileOpener(songs.associate { it.id to c })
        val p = makePlayer(opener)
        p.restore(loaded)
        await("restored") { p.state.value.queue.size == 4 && p.state.value.index == 2 }
        assertFalse("must restore paused", p.state.value.playing)
        assertTrue(p.state.value.shuffle)
        assertEquals(listOf(2, 0, 3, 1), p.playOrder())
        assertEquals(7_500.0, p.state.value.positionMs.toDouble(), 100.0)
        assertEquals(RepeatMode.ALL, p.state.value.repeat)
    }

    @Test fun watchDebouncesAndCloseFlushesLatestPosition() {
        val file = File(dir, QueueStore.FILE_NAME)
        val c = TestMedia.chirpWebm()
        val p = makePlayer(PlayerTest.FileOpener(mapOf("a" to c, "b" to c)))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = QueueStore(file, debounceMs = 150L)
        try {
            store.watch(p, scope)
            p.playQueue(listOf(song("a", 20), song("b", 20)), startIndex = 1, startMs = 4_000L)
            await("playing past 4.5 s") { p.positionNow() > 4_500L }
            await("debounced file written") { file.isFile }
            p.pause()
            val posAtClose = p.positionNow()
            store.close()
            val loaded = QueueStore(file).load()
            assertNotNull(loaded)
            assertEquals(listOf("a", "b"), loaded!!.songs.map { it.id })
            assertEquals(1, loaded.index)
            assertEquals(posAtClose.toDouble(), loaded.positionMs.toDouble(), 250.0)
        } finally {
            scope.cancel()
        }
    }

    @Test fun skipsListenTogetherGuestAndLiveStations() {
        val file = File(dir, QueueStore.FILE_NAME)
        val ownSongs = listOf(song("own1"), song("own2"))
        val own = ResumeInfo(ownSongs, 0, 2_000L, false, listOf(0, 1), RepeatMode.OFF, 1f)

        var guest = false
        val store = QueueStore(file, isGuest = { guest })
        assertTrue(store.saveNow(own))

        // Listen Together guest queue must not overwrite the listener's own queue.
        guest = true
        val guestQueue = ResumeInfo(listOf(song("host1")), 0, 9_000L, false, listOf(0), RepeatMode.OFF, 1f)
        assertFalse(store.saveNow(guestQueue))
        assertEquals(listOf("own1", "own2"), QueueStore(file).load()!!.songs.map { it.id })

        // Live station queue is skipped.
        guest = false
        val liveQueue = ResumeInfo(listOf(song("live1", sec = 0, live = true)), 0, 0L, false, listOf(0), RepeatMode.OFF, 1f)
        assertFalse(store.saveNow(liveQueue))
        assertEquals(listOf("own1", "own2"), QueueStore(file).load()!!.songs.map { it.id })
    }

    /** A radio left out of the file brought back the queue from before it: an old list the listener had moved on from. */
    @Test fun aRadiosSongsComeBackNotTheQueueBeforeIt() {
        val file = File(dir, QueueStore.FILE_NAME)
        val c = TestMedia.chirpWebm()
        val p = makePlayer(PlayerTest.FileOpener(listOf("a", "b", "r1", "r2").associateWith { c }))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = QueueStore(file, debounceMs = 50L)
        try {
            store.watch(p, scope)
            p.playQueue(listOf(song("a"), song("b")))
            await("the first queue is written") { QueueStore(file).load()?.songs?.map { it.id } == listOf("a", "b") }
            p.playList(listOf(song("r1"), song("r2")), 0, QueueSource(QueueSource.Kind.RADIO, "r1"))
            await("the radio plays") { p.state.value.queue.map { it.id } == listOf("r1", "r2") }
            store.close()
            assertEquals(listOf("r1", "r2"), QueueStore(file).load()!!.songs.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    /** 1.9.2: the list isn't written again for the position; the position has a small file of its own. */
    @Test fun thePositionAloneDoesntWriteTheQueueAgain() {
        val file = File(dir, QueueStore.FILE_NAME)
        val place = File(dir, QueueStore.PLACE_FILE_NAME)
        fun at(index: Int, ms: Long) = ResumeInfo(listOf(song("a"), song("b")), index, ms, false, listOf(0, 1), RepeatMode.OFF, 1f)
        val store = QueueStore(file)
        store.saveNow(at(0, 1_000))
        val first = file.readText()
        assertTrue(store.saveNow(at(0, 6_000)))
        assertEquals(first, file.readText())
        assertEquals(6_000L, QueueStore(file).load()!!.positionMs)

        // A crash after the next song's queue was written, before its place: the last song's place isn't taken.
        val stale = place.readText()
        store.saveNow(at(1, 0))
        place.writeText(stale)
        assertEquals(0L, QueueStore(file).load()!!.positionMs)
        // Nor a place of the same song from an earlier writing of the queue.
        store.saveNow(at(0, 500))
        place.writeText(stale)
        assertEquals(500L, QueueStore(file).load()!!.positionMs)
        // A file from before 1.9.2 (no stamp, no place file) still opens.
        place.delete()
        file.writeText(file.readText().replace(Regex(",\\s*\"stamp\":\\d+"), ""))
        assertFalse(file.readText().contains("stamp"))
        assertEquals(500L, QueueStore(file).load()!!.positionMs)
    }

    @Test fun missingOrCorruptFileReturnsNull() {
        val file = File(dir, QueueStore.FILE_NAME)
        assertNull(QueueStore(file).load())
        file.writeText("{not valid json")
        assertNull(QueueStore(file).load())
    }

    /** Closed at the very end of the last song: it comes back at its start, so Play plays it instead of ending it again. */
    @Test fun aSongLeftAtItsEndComesBackAtItsStart() {
        val p = makePlayer(PlayerTest.FileOpener(mapOf("a" to TestMedia.chirpWebm())))
        fun left(at: Long) = ResumeInfo(listOf(song("a", 20)), 0, at, false, listOf(0), RepeatMode.OFF, 0f)
        p.restore(left(12_000L))
        await("mid-song, where it was") { p.state.value.positionMs == 12_000L }
        p.restore(left(19_900L))
        await("at its end, from the start") { p.state.value.positionMs == 0L }
        assertFalse(p.state.value.playing)
    }
}
