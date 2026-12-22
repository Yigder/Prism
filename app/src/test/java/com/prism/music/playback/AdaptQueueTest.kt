package com.prism.music.playback

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.time.Duration

/**
 * 1.9.2 (R1 b): two quick skips of an artist put that artist's waiting songs behind the others, in the real service with
 * its real player: only Prism's own recommendations, in one step, with the song playing left alone. (Nothing really plays
 * here, so every Next is a quick skip.)
 */
@RunWith(RobolectricTestRunner::class)
class AdaptQueueTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var ctrl: ServiceController<PlaybackService>? = null

    /** Named by artist: x's are the ones skipped. */
    private val radio = listOf("seed", "x1", "x2", "b", "x3", "c", "d", "x4", "e", "f", "g", "h")
    private val moved = listOf("seed", "x1", "x2", "b", "c", "d", "e", "f", "g", "x3", "h", "x4")

    private fun song(id: String) = Song(id, "Song $id", listOf(ArtistRef(id.trimEnd { it.isDigit() })), durationSec = 200)
    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun clean() {
        File(app.filesDir, "queue.json").delete()
        File(app.filesDir, "queue-place.json").delete()
        c.queue.source.value = QueueSource(QueueKind.OTHER, "")
        c.queue.autoplayStart.value = -1
        c.queue.userQueued.value = emptySet()
        c.queue.smartPicks.value = emptySet()
        c.queue.followingHost = false
    }

    @Before fun setUp() {
        clean()
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @After fun tearDown() {
        ctrl?.let { runCatching { it.destroy() } }
        ctrl = null
        PlaybackServices.running = null
        clean()
        c.settings.setAdaptRadio(true)
        // Back on before the next test reads it.
        repeat(200) { if (!c.settings.current.behavior.adaptRadio) { idle(20); Thread.sleep(10) } }
        idle()
    }

    private fun field(name: String) = PlaybackService::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun mix(s: PlaybackService) = field("mix").get(s) as MixEngine
    private fun mixField(name: String) = MixEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun phase(s: PlaybackService, name: String) = mixField("phase").let { f -> f.set(mix(s), f.type.enumConstants!!.first { it.toString() == name }) }

    private fun start(kind: QueueKind = QueueKind.RADIO, items: List<MediaItem> = radio.map { song(it).toMediaItem() }): PlaybackService {
        val made = Robolectric.buildService(PlaybackService::class.java).create()
        ctrl = made
        idle()
        val s = made.get()
        s.player.setMediaItems(items, 0, 0)
        c.queue.source.value = QueueSource(kind, "Queue")
        (mixField("loop").get(mix(s)) as Job).cancel()
        idle()
        return s
    }

    /** Until the look at the waiting songs is over (it reads from the disk first, off the main thread). */
    private fun settle(s: PlaybackService) {
        repeat(200) {
            idle(50)
            if ((field("adaptJob").get(s) as Job?)?.isActive != true) return
            Thread.sleep(10)
        }
        error("still looking")
    }

    private fun next(s: PlaybackService, times: Int = 1) = repeat(times) { s.player.seekToNextMediaItem() }

    /** Next past the seed, x1 and x2: two x's skipped, "b" playing. */
    private fun skipTwo(s: PlaybackService) { next(s, 3); settle(s) }

    private fun ids(s: PlaybackService) = (0 until s.player.mediaItemCount).map { s.player.getMediaItemAt(it).mediaId }
    private fun order(s: PlaybackService): List<String> {
        val t = s.player.currentTimeline
        val out = ArrayList<String>()
        var i = t.getFirstWindowIndex(s.player.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < t.windowCount) {
            out += s.player.getMediaItemAt(i).mediaId
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, s.player.shuffleModeEnabled)
        }
        return out
    }

    @Test fun twoSkipsPutTheArtistsWaitingSongsBehindTheOthers() {
        val s = start()
        next(s, 2); settle(s)
        assertEquals("one skip moves nothing", radio, ids(s))
        next(s); settle(s)
        assertEquals("b", s.player.currentMediaItem?.mediaId)
        assertEquals(moved, ids(s))
    }

    @Test fun itsOneStepAndTheSongPlayingIsntTouched() {
        val s = start()
        next(s, 2); settle(s)
        next(s)
        idle(0)
        val w = Timeline.Window()
        fun playing() = s.player.currentTimeline.getWindow(s.player.currentMediaItemIndex, w).uid
        val before = playing()
        val heard = mutableListOf<String>()
        s.player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { heard += "transition" }
            override fun onPositionDiscontinuity(a: Player.PositionInfo, b: Player.PositionInfo, reason: Int) { heard += "jump" }
        })
        settle(s)
        assertEquals(moved, ids(s))
        assertEquals("the same item, not one made anew", before, playing())
        assertEquals("b", s.player.currentMediaItem?.mediaId)
        assertEquals(emptyList<String>(), heard)
        // Nothing more to do: another look leaves the queue as it is.
        next(s); settle(s)
        assertEquals(moved, ids(s))
    }

    @Test fun theListenersOwnSongsInBetweenStayWhereTheyAre() {
        // x9 (the very artist skipped) and "own" were added by the listener.
        val items = listOf("seed", "x1", "x2", "b", "x3", "own", "c", "x9", "d", "e", "f").map { song(it).toMediaItem().withQueuedMark(it == "own" || it == "x9") }
        c.queue.userQueued.value = emptySet()
        val s = start(items = items)
        c.queue.userQueued.value = setOf("own", "x9")
        skipTwo(s)
        val now = ids(s)
        assertEquals(listOf("seed", "x1", "x2", "b", "c", "own", "d", "x9", "e", "f", "x3"), now)
        assertTrue("still marked as theirs", s.player.getMediaItemAt(5).queuedMark && s.player.getMediaItemAt(7).queuedMark)
        assertEquals(setOf("own", "x9"), c.queue.userQueued.value)
    }

    @Test fun shuffledOnlyThePlayOrderChanges() {
        val s = start()
        s.player.shuffleModeEnabled = true
        idle()
        s.player.setShuffleOrder(HistoryShuffleOrder(intArrayOf(0, 1, 2, 4, 9, 3, 7, 5, 11, 6, 8, 10)) { s.player.currentMediaItemIndex })
        idle()
        // Playing after two x's: x3; waiting f b x4 c h d e g.
        skipTwo(s)
        assertEquals("the queue itself is as it was", radio, ids(s))
        assertEquals("x3", s.player.currentMediaItem?.mediaId)
        assertEquals(listOf("seed", "x1", "x2", "x3", "f", "b", "c", "h", "d", "e", "g", "x4"), order(s))
    }

    @Test fun songsLandingAtTheSameMomentAreInTheirPlacesOnceEach() {
        val s = start()
        next(s, 3)
        // The top-up lands after the skip and before the waiting songs were looked at.
        s.player.addMediaItems(listOf("i", "x5", "j").map { song(it).toMediaItem() })
        settle(s)
        val now = ids(s)
        assertEquals((radio + listOf("i", "x5", "j")).toSet(), now.toSet())
        assertEquals(15, now.size)
        assertEquals(listOf("seed", "x1", "x2", "b", "c", "d", "e", "f", "g", "h"), now.take(10))
        // And one landing right after: the queue is still whole.
        next(s)
        s.player.addMediaItems(listOf(song("k").toMediaItem()))
        settle(s)
        assertEquals(now + "k", ids(s))
    }

    @Test fun theNextSongStaysWhenItsReady() {
        val s = start()
        s.nextIsReady = { true }
        skipTwo(s)
        assertEquals("x3", ids(s)[4])
        assertEquals(listOf("seed", "x1", "x2", "b", "x3", "c", "d", "e", "f", "g", "h", "x4"), ids(s))
    }

    @Test fun aBlendIsWaitedFor() {
        val s = start()
        next(s, 2); settle(s)
        phase(s, "BLENDING")
        next(s)
        phase(s, "BLENDING") // a skip ends a blend of its own accord; this one is still on
        repeat(20) { idle(200); Thread.sleep(5) }
        assertEquals(radio, ids(s))
        phase(s, "IDLE")
        settle(s)
        assertEquals(moved, ids(s))
    }

    @Test fun aPlaylistIsNeverReorderedOnlyWhatAutoplayPutAfterIt() {
        val s = start(QueueKind.PLAYLIST)
        skipTwo(s)
        assertEquals(radio, ids(s))
        // The same queue with Autoplay's songs from "c" on; skipped among them: x4 and x5.
        val list = listOf("seed", "x9", "a", "x1", "x2", "b", "x3", "c", "d", "e", "f")
        s.player.setMediaItems(list.map { song(it).toMediaItem() }, 0, 0)
        c.queue.source.value = QueueSource(QueueKind.PLAYLIST, "Another")
        c.queue.autoplayStart.value = 3
        s.player.seekTo(2, 0)
        next(s, 3); settle(s)
        assertEquals("b", s.player.currentMediaItem?.mediaId)
        assertEquals(listOf("seed", "x9", "a", "x1", "x2", "b", "c", "d", "e", "f", "x3"), ids(s))
    }

    @Test fun notWithRepeatOneNorFollowingAHostNorSwitchedOff() {
        val s = start()
        s.player.repeatMode = Player.REPEAT_MODE_ONE
        skipTwo(s)
        assertEquals("repeat one", radio, ids(s))
        s.player.repeatMode = Player.REPEAT_MODE_OFF

        c.queue.followingHost = true
        s.player.setMediaItems(radio.map { song(it).toMediaItem() }, 0, 0)
        skipTwo(s)
        assertEquals("a host's queue", radio, ids(s))
        c.queue.followingHost = false

        c.settings.setAdaptRadio(false)
        repeat(200) { if (c.settings.current.behavior.adaptRadio) { idle(20); Thread.sleep(10) } }
        s.player.setMediaItems(radio.map { song(it).toMediaItem() }, 0, 0)
        skipTwo(s)
        assertEquals("switched off", radio, ids(s))
    }
}
