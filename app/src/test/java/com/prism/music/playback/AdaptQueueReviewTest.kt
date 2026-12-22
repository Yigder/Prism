package com.prism.music.playback

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.meta.PairSource
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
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
 * 1.9.2, the second read of "Adapt as I listen": what isn't the listener's choice must not count as one, and what isn't a
 * skip must not count as one. Each test says what should hold; those that fail on `t3/r1r2-192` are the review's findings.
 */
@RunWith(RobolectricTestRunner::class)
class AdaptQueueReviewTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var ctrl: ServiceController<PlaybackService>? = null

    /** Named by artist: x's are the ones skipped. */
    private val radio = listOf("seed", "x1", "x2", "b", "x3", "c", "d", "x4", "e", "f", "g", "h")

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
        c.player.testPlayer = null
        clean()
        c.settings.setAdaptRadio(true)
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

    /** How far the session pushes down the artist [a]. */
    private fun down(a: String) = c.sessionTaste.pushedDown(song("${a}99"))

    /** Waits (the service's own looper and the lookups off it) until [what]. */
    private fun soon(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { idle(20); if (done()) return; Thread.sleep(5) }
        error("never came: $what")
    }

    /** What the engine does at a hand-over: says so, and seeks. */
    private fun handOver(s: PlaybackService, to: Int) {
        mixField("handingOver").set(mix(s), true)
        try { s.player.seekTo(to, 0L) } finally { mixField("handingOver").set(mix(s), false) }
    }

    @Test fun aRadiosVideoGivingWayToItsSongIsntTheListenersChoice() {
        val video = Song("VYOjWnS4cMY", "This Is America (Official Video)", listOf(ArtistRef("x")), durationSec = 245, isVideo = true)
        val its = Song("3P3w9Y50cxU", "This Is America", listOf(ArtistRef("x")), durationSec = 226)
        c.plays.learn(video.id, its, PairSource.VIDEO_MATCH)
        val s = start(items = listOf(song("seed"), song("x1"), song("x2"), song("b"), video, song("x4"), song("c"), song("d")).map { it.toMediaItem() })
        c.player.attach(s)
        next(s, 2)
        s.player.seekTo(4, 0) // (Straight to it: as the next one, this rig's "offline" keeps its song from being looked up.)
        assertEquals("two of theirs skipped", 1, down("x"))
        soon("the video's song") { s.player.currentMediaItem?.mediaId == its.id }
        settle(s)
        assertEquals("Prism swapped it, nobody chose it", 1, down("x"))
    }

    @Test fun takingThePlayingSongOutDoesntChooseTheNextOne() {
        val s = start()
        s.nextIsReady = { true }
        skipTwo(s)
        assertEquals("x3", ids(s)[4])
        assertEquals(1, down("x"))
        c.player.testPlayer = s.player
        c.player.removeAt(3)
        settle(s)
        assertEquals("x3", s.player.currentMediaItem?.mediaId)
        assertEquals("x3 came up by itself", 1, down("x"))
    }

    @Test fun takingOutOneOfTheirSongsAsItPlaysDoesntMakeTheArtistWelcome() {
        // x1, x2 skipped; x3 comes up next all the same and is taken out ("Not for me"): x5 follows.
        val s = start(items = listOf("seed", "x1", "x2", "x3", "x5", "b", "c", "d").map { song(it).toMediaItem() })
        s.nextIsReady = { true }
        next(s, 3)
        c.player.testPlayer = s.player
        c.player.removeForUndo(3)
        settle(s)
        assertEquals("x5", s.player.currentMediaItem?.mediaId)
        assertEquals("still pushed down", true, down("x") >= 1)
    }

    @Test fun songsThatWontPlayArentSkips() {
        val list = listOf("local:a1", "local:x1", "local:x2", "local:b1", "local:x3", "local:c1").map {
            Song(it, it, listOf(ArtistRef(it.substringAfter(':').take(1))), durationSec = 200)
        }
        val s = start(items = list.map { it.toMediaItem().buildUpon().setUri("file:///not/here/${it.id.takeLast(2)}.m4a").build() })
        s.player.playWhenReady = true
        s.player.prepare()
        soon("the song after theirs", 60_000) { s.player.currentMediaItemIndex == 3 }
        assertEquals("the listener skipped nothing", 0, down("x"))
    }

    @Test fun aSongDraggedToItsPlaceStaysThere() {
        val s = start(items = listOf("seed", "x1", "x2", "y1", "b", "x3", "c", "y2", "x4", "d", "e", "f", "g", "h").map { song(it).toMediaItem() })
        next(s, 3); settle(s)
        assertEquals("y1", s.player.currentMediaItem?.mediaId)
        // The listener drags x3 up: after the song that follows y2.
        c.player.testPlayer = s.player
        val at = ids(s).indexOf("y2") + 1
        c.player.move(ids(s).indexOf("x3"), at + 1)
        val put = ids(s)
        assertEquals("x3", put[at + 1])
        repeat(at + 1 - s.player.currentMediaItemIndex - 1) { next(s); settle(s) }
        assertEquals("the song after y2", put[at], s.player.currentMediaItem?.mediaId)
        assertEquals("where the listener put it", put, ids(s))
    }

    @Test fun aBlendIsntASkip() {
        // Scrubbed (or taken up again) near their end, the songs were heard for a moment only before the blend moved on.
        val s = start()
        listOf(1, 2, 3).forEach { handOver(s, it) }
        assertEquals("they ended by themselves", 0, down("x"))
    }

    @Test fun goingBackIsntASkip() {
        // From the third x back to the first.
        val s = start(items = listOf("seed", "x1", "x2", "x3", "b", "x4", "c", "d").map { song(it).toMediaItem() })
        s.player.seekTo(3, 0)
        s.player.seekToPreviousMediaItem()
        s.player.seekToPreviousMediaItem()
        settle(s)
        assertEquals("x1", s.player.currentMediaItem?.mediaId)
        assertEquals("they went back for one of theirs", 0, down("x"))
    }

    @Test fun aSongTappedInTheQueueIsChosen() {
        val s = start()
        skipTwo(s)
        assertEquals(1, down("x"))
        c.player.testPlayer = s.player
        c.player.skipTo(ids(s).indexOf("x3"))
        settle(s)
        assertEquals("x3", s.player.currentMediaItem?.mediaId)
        assertEquals("the listener picked one of theirs", 0, down("x"))
    }

    // What else moves the playing song without the listener, and what still counts as their pick.

    @Test fun aQueuePutInByPrismIsntChosenOneTheListenerPlaysIs() {
        val s = start()
        skipTwo(s)
        // As a restored or handed-over queue comes in.
        s.player.setMediaItems(listOf("x6", "c", "d").map { song(it).toMediaItem() }, 0, 0)
        settle(s)
        assertEquals("nobody chose it", 1, down("x"))
        c.player.testPlayer = s.player
        c.player.playQueue(listOf(song("x7"), song("c")), 0, QueueSource(QueueKind.PLAYLIST, "List"))
        soon("their list") { s.player.currentMediaItem?.mediaId == "x7" }
        assertEquals("the listener started it", 0, down("x"))
    }

    @Test fun aSongTappedInTheCarsQueueIsChosen() {
        val s = start()
        skipTwo(s)
        val session = field("sessionPlayer").get(s) as Player
        session.seekToDefaultPosition(ids(s).indexOf("x3"))
        settle(s)
        assertEquals("x3", s.player.currentMediaItem?.mediaId)
        assertEquals("picked", 0, down("x"))
    }

    @Test fun aHostsMovesArentSkips() {
        val s = start()
        c.queue.followingHost = true
        next(s, 3)
        c.queue.followingHost = false
        assertEquals("the host moved on", 0, down("x"))
    }

    @Test fun previousRoundTheEndIsntASkip() {
        val s = start(items = listOf("x1", "b", "x2").map { song(it).toMediaItem() })
        s.player.repeatMode = Player.REPEAT_MODE_ALL
        s.player.seekToPreviousMediaItem()
        assertEquals("x2", s.player.currentMediaItem?.mediaId)
        s.player.seekToPreviousMediaItem()
        assertEquals("b", s.player.currentMediaItem?.mediaId)
        assertEquals("they went back", 0, down("x"))
    }

    @Test fun aMovedSongStaysMovedThroughUndoAndTheSavedQueue() {
        val s = start()
        c.player.testPlayer = s.player
        c.player.move(ids(s).indexOf("x3"), 2)
        assertEquals(true, s.player.getMediaItemAt(2).placedMark)
        assertEquals("not one of \"Next in queue\"", false, s.player.getMediaItemAt(2).queuedMark)
        c.player.removeForUndo(2)!!()
        idle()
        assertEquals(true, s.player.getMediaItemAt(2).placedMark)
        val back = resumptionOf(queueTextOf(s.player, c.queue)(), null)!!
        val items = queueItems(back.songs, back.marked, back.placed)
        assertEquals(listOf("x3"), items.filter { it.placedMark }.map { it.mediaId })
    }

    @Test fun shuffledTheOrderStaysWholeThroughTopUpRemovalAndUndo() {
        val s = start()
        c.player.testPlayer = s.player
        s.player.shuffleModeEnabled = true
        idle()
        s.player.setShuffleOrder(HistoryShuffleOrder(intArrayOf(0, 1, 2, 4, 9, 3, 7, 5, 11, 6, 8, 10)) { s.player.currentMediaItemIndex })
        idle()
        next(s, 3)
        s.player.addMediaItems(listOf("i", "x5", "j").map { song(it).toMediaItem() })
        val back = c.player.removeForUndo(ids(s).indexOf("c"))
        settle(s)
        back!!()
        next(s); settle(s)
        assertEquals("every song once", (radio + listOf("i", "x5", "j")).sorted(), order(s).sorted())
        assertEquals("what was played stays in front", listOf("seed", "x1", "x2", "x3"), order(s).take(4))
        val here = order(s).indexOf(s.player.currentMediaItem?.mediaId)
        s.player.seekToPreviousMediaItem()
        assertEquals("Previous goes to the song before", "x3", s.player.currentMediaItem?.mediaId)
        assertEquals(4, here)
    }
}
