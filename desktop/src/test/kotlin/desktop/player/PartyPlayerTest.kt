package desktop.player

import com.prism.music.data.model.Song
import com.prism.music.data.prefs.CrossfadeCurve
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player in a Listen together session (1.9.1 N6, [PlayerController.setParty]): 1× and its own pitch, nudged in place by
 * 1% at most, no blends, and the listener's settings back afterwards. Volume 0, a stand-in output at 4× real time.
 */
class PartyPlayerTest {
    @Volatile private var prefs = PlayerPrefs(spatial = false)
    private val players = ArrayList<DesktopPlayer>()
    @After fun close() = players.forEach { it.close() }

    private fun player(opener: TrackOpener) = DesktopPlayer(
        opener, NullOutput(paced = true, bufferFrames = 4800, speed = 4.0), initialVolume = 0f, skipAfterFailureMs = 100,
        tickMs = 50, watch = false, prefs = { prefs },
    ).also { players += it; assertEquals("tests are silent", 0f, it.engine.volume) }

    private fun await(what: String, cond: () -> Boolean) {
        val until = System.nanoTime() + 60_000_000_000L
        while (!cond()) { if (System.nanoTime() > until) throw AssertionError("timed out waiting for: $what"); Thread.sleep(5) }
    }

    private fun song(id: String, seconds: Int = 32) = Song(id, "Made-up $id", durationSec = seconds)
    private val left = Triple(0.5f, 0f, 32.0)
    private val right = Triple(0f, 0.5f, 32.0)
    private val crossfade = MixSettings(on = true, seconds = 3, auto = false, keepAlbums = false, curve = CrossfadeCurve.EQUAL_POWER, skipBlend = true)

    private fun bothHeard(pcm: FloatArray) = (0 until pcm.size / 2).count { pcm[2 * it] > 1e-4f && pcm[2 * it + 1] > 1e-4f }

    @Test fun theListenersSpeedPitchAndBlendsWaitAndComeBack() {
        prefs = PlayerPrefs(spatial = false, speed = 1.5f, semitones = 3, skipSilence = true, mix = crossfade)
        val p = player(CrossfadePlayerTest.SideOpener(mapOf("a" to left, "b" to right, "c" to left)))
        val cap = PlayerTest.Capture(p.engine).also { p.engine.taps += it }
        p.playQueue(listOf(song("a"), song("b"), song("c")))
        await("the listener's own 1.5x") { p.state.value.playing && p.state.value.speed == 1.5f }

        p.setParty(true)
        await("1x") { p.state.value.speed == 1f }
        // Near the first song's end: it runs out and the next one starts, with no blend; a skip doesn't blend either.
        p.seekTo(27_000)
        await("no blend planned, then the next song") { p.state.value.index == 1 && p.positionNow() > 500 }
        assertEquals(-1L, p.state.value.crossfadeAtMs)
        p.next()
        await("the third song") { p.state.value.index == 2 && p.positionNow() > 500 }
        // (At 1.5x before the session only the first song was heard, so anything heard together came in it.)
        assertEquals("no two songs heard at once", 0, bothHeard(cap.samples()))
        assertEquals("the settings themselves weren't touched", 1.5f, prefs.speed)

        p.setParty(false)
        await("the listener's 1.5x again") { p.state.value.speed == 1.5f }
        p.previous(); p.skipTo(0)
        await("the first song") { p.state.value.index == 0 && p.positionNow() > 300 }
        p.seekTo(25_000)
        await("its blend is planned again") { p.state.value.crossfadeAtMs > 0 }
    }

    /** The nudge is made in what plays: no seek, nothing loaded again, no gap, and the song's time runs by just that much. */
    @Test fun aNudgeIsHeardInPlace() {
        val opener = CrossfadePlayerTest.SideOpener(mapOf("a" to Triple(0.5f, 0.5f, 200.0)))
        val p = player(opener)
        val cap = PlayerTest.Capture(p.engine).also { p.engine.taps += it }
        p.partySpeed(1.01) // no session: nothing
        p.playQueue(listOf(song("a", 200)))
        await("playing") { p.state.value.playing && p.positionNow() > 300 }
        p.setParty(true, following = true)
        p.partySpeed(1.01)
        await("a while at it") { cap.frames() > 48000 * 24 }
        val blocks = synchronized(cap) { cap.blocks.toList() }
        val a = blocks.first { it.first >= 48000 * 12 }; val z = blocks.last()
        assertEquals("1% faster", 1.01, (z.third - a.third) / 1e6 / ((z.first - a.first) / 48000.0), 0.001)
        assertEquals("opened once", listOf("a@0"), opener.opens.toList())
        val pcm = cap.samples()
        val quiet = (4800 until pcm.size / 2 - 4800).count { pcm[2 * it] < 0.3f }
        assertEquals("no gap in the sound", 0, quiet)
        assertTrue("it knows when a nudge is heard", p.speedLagMs in 1..60_000)
        p.setParty(false)
        val from = cap.frames()
        await("more") { cap.frames() > from + 48000 * 12 }
        val late = synchronized(cap) { cap.blocks.filter { it.first >= from + 48000 * 6 } }
        assertEquals("1x again", 1.0, (late.last().third - late.first().third) / 1e6 / ((late.last().first - late.first().first) / 48000.0), 0.001)
    }

    /** A guest's song that won't play stays where it is: the host says what's next. The host's own goes on as ever. */
    @Test fun aGuestsFailingSongIsWaitedOut() {
        fun broken() = CrossfadePlayerTest.SlowOpener(CrossfadePlayerTest.SideOpener(mapOf("b" to right)), broken = setOf("a"))
        val guest = player(broken())
        guest.setParty(true, following = true)
        guest.playQueue(listOf(song("a"), song("b")))
        await("it says it won't play") { guest.state.value.skipping }
        assertEquals(0, guest.state.value.index)
        assertNull("no message of its own: the session says it", guest.state.value.error)
        // (Longer than the skip would have taken, by the player's own clock of ticks: it would have moved on by now.)
        Thread.sleep(600)
        assertEquals("still there", 0, guest.state.value.index)
        guest.playQueue(listOf(song("b")))
        await("the host's next song plays") { guest.state.value.current?.id == "b" && guest.positionNow() > 200 }
        assertFalse(guest.state.value.skipping)

        val host = player(broken())
        host.setParty(true)
        host.playQueue(listOf(song("a"), song("b")))
        await("the host skips it") { host.state.value.index == 1 && host.positionNow() > 200 }
    }
}
