package desktop.sync

import com.prism.music.connect.HandoffSnapshot
import com.prism.music.data.model.Song
import desktop.connect.DesktopHandoff
import desktop.player.DesktopPlayer
import desktop.player.NullOutput
import desktop.player.PlayerController
import desktop.player.PlayerState
import desktop.player.PlayerTest
import desktop.player.TestMedia
import desktop.signin.connect.PairingStore
import desktop.ui.debug.FakePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** This computer's player behind the live view ([DesktopLive]). The link between the two devices: LiveLinkTest. */
class DesktopLiveTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir: File = Files.createTempDirectory("prism-live").toFile()
    private val closing = ArrayList<DesktopPlayer>()

    @After fun tearDown() { closing.forEach { it.close() }; scope.cancel(); dir.deleteRecursively() }

    private fun songs(n: Int) = List(n) { Song("song-00000$it", "Song $it", durationSec = 20) }
    private fun handoff(p: PlayerController) = DesktopHandoff(p, PairingStore(dir), "Prism on TEST-PC", home = { null })
    private fun live(p: PlayerController, startMs: Long = 2_000) = DesktopLive(p, handoff(p), scope, startMs)

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { check(System.currentTimeMillis() < end) { "timed out: $what" }; Thread.sleep(10) }
    }

    @Test fun saysWhatPlays() = runBlocking {
        val p = FakePlayer()
        val live = live(p)
        assertNull(live.now())
        assertFalse(live.playing.value)
        p.playQueue(songs(30), 4, 7_000)
        p.setVolume(0.35f)
        until("playing") { live.playing.value }
        val n = live.now()!!
        assertEquals("Song 4", n.song.title)
        assertTrue(n.playing)
        assertEquals(35, n.volume)
        assertEquals((5..24).map { "Song $it" }, n.coming.map { it.title })
        live.setVolume(80)
        assertEquals(0.8f, p.state.value.volume, 0.001f)
        p.pause()
        until("paused") { !live.playing.value }
        assertTrue(live.playComing { coming -> coming.indexOfFirst { it.title == "Song 9" } })
        assertEquals(9, p.state.value.index)
        assertFalse(live.playComing { null })
    }

    /** Shuffled: the coming songs are the ones that play next, the one picked is that one, and the order goes along whole. */
    @Test fun shuffledItsOwnOrderIsTold() = runBlocking {
        val sound = TestMedia.chirpWebm()
        val list = songs(12)
        val p = DesktopPlayer(PlayerTest.FileOpener(list.associate { it.id to sound }), NullOutput(paced = true), initialVolume = 0f, watch = false).also { closing += it }
        p.playQueue(list, 3)
        p.setShuffle(true)
        until("shuffled") { p.state.value.shuffle && p.state.value.current != null }
        // A song on, so one has been played in the shuffled order.
        p.next()
        until("the next song") { p.state.value.current?.title != "Song 3" }
        val order = p.playOrder()
        val at = order.indexOf(p.state.value.index)
        assertNotEquals("shuffled", list.indices.toList(), order)
        val live = live(p)
        assertEquals(order.drop(at + 1).map { list[it].title }, live.now()!!.coming.map { it.title })
        val s = handoff(p).snapshot()!!
        assertEquals("a permutation of the queue", list.indices.toList(), s.order.sorted())
        assertEquals("what comes, in its order", order.drop(at), s.order.dropWhile { it != s.index })
        assertTrue(live.playComing { 2 })
        until("the one picked") { p.state.value.index == order[at + 3] }
    }

    /** Taking over is done when it's heard, not when it's asked for; a song that never starts is a no. */
    @Test fun takenOverOnlyOnceHeard() = runBlocking {
        val state = MutableStateFlow(PlayerState())
        val p = object : PlayerController by FakePlayer() {
            override val state = state
            override fun playQueue(songs: List<Song>, startIndex: Int, startMs: Long) {
                state.value = PlayerState(queue = songs, index = startIndex, playing = true, buffering = true, positionMs = startMs, playKey = 1)
            }
        }
        val s = HandoffSnapshot(songs(3), 1, 5_000, playing = true)
        val live = live(p, startMs = 600)
        assertEquals("never started", "", live.takeOver(s, "Pixel"))
        val r = scope.async { live(p, startMs = 5_000).takeOver(s, "Pixel") }
        delay(300)
        assertFalse("still loading", r.isCompleted)
        state.value = state.value.copy(buffering = false)
        assertNull(r.await())
    }
}
