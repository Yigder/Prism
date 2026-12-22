package com.prism.music.playback

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.test.core.app.ApplicationProvider
import com.prism.music.FakeYouTube
import com.prism.music.PrismApp
import com.prism.music.data.foryou.Excluded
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
 * R1 with "Not now" (trial merge of `t3/r1r2-192` and `next/192`): the songs a like brings into the next batch, and the
 * radio's own, in the real service with a YouTube that answers from here: nothing the listener left out for 30 days.
 */
@RunWith(RobolectricTestRunner::class)
class NearSongsNotNowTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var ctrl: ServiceController<PlaybackService>? = null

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
        // The test before may have left the switch off.
        c.settings.setAdaptRadio(true)
        val end = System.currentTimeMillis() + 10_000
        while (!c.settings.current.behavior.adaptRadio && System.currentTimeMillis() < end) { idle(); Thread.sleep(5) }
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

    private fun start(kind: QueueKind = QueueKind.RADIO, items: List<MediaItem>): PlaybackService {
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

    private fun ids(s: PlaybackService) = (0 until s.player.mediaItemCount).map { s.player.getMediaItemAt(it).mediaId }

    private fun panel(ids: List<String>) = ids.joinToString(",", """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
        {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"isInfinite":true,"contents":[""", "]}}}}}}]}}}}}") { id ->
        """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"Song $id"}]},"longBylineText":{"runs":[{"text":"${id.trimEnd { it.isDigit() }}"}]},"lengthText":{"runs":[{"text":"3:30"}]}}}"""
    }

    /** The radio nears its end after "liked1" was liked; what the top-up added. */
    private fun added(): List<String> {
        val yt = FakeYouTube(signedIn = false) { endpoint, body ->
            when {
                endpoint != "next" -> 404 to "{}"
                body["videoId"].toString().trim('"') == "liked1" -> 200 to panel(listOf("near1", "gone1", "away1", "near2", "other1"))
                else -> 200 to panel("abcdefghijkl".map { "r${it}1" } + listOf("gone2", "away2"))
            }
        }
        c.javaClass.getDeclaredField("ytm").apply { isAccessible = true }.set(c, yt.ytm)
        val s = start(items = listOf("seed1", "a1", "b1", "liked1", "d1", "e1", "f1").map { song(it).toMediaItem() })
        c.queue.source.value = QueueSource(QueueKind.RADIO, "Radio", seedId = "seed1")
        c.sessionTaste.liked(song("liked1"))
        s.player.seekTo(5, 0)
        val end = System.currentTimeMillis() + 20_000
        while (s.player.mediaItemCount == 7 && System.currentTimeMillis() < end) { idle(20); Thread.sleep(5) }
        return ids(s).drop(7)
    }

    @Test fun songsNearALikeComeInAndNotNowIsKeptOut() {
        val all = added()
        assertEquals("the songs near the like are in: $all", true, all.containsAll(listOf("near1", "gone1", "away1", "gone2", "away2")))
        tearDown(); setUp()
        c.library.setSongNotNow(song("gone1"))
        c.library.setSongNotNow(song("gone2"))
        c.exclusions.setArtistNotNow(Excluded("", "away"), true)
        val now = added()
        assertEquals("near ones still come: $now", true, now.containsAll(listOf("near1", "near2", "other1")))
        assertEquals("nothing left out for now: $now", emptyList<String>(), now.filter { it.startsWith("gone") || it.startsWith("away") })
    }
}
