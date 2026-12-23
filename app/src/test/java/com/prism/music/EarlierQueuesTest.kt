package com.prism.music

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.Backup
import com.prism.music.data.BackupPart
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.EarlierQueue
import com.prism.music.playback.EarlierQueues
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.PlaybackService
import com.prism.music.playback.PlaybackServices
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.playback.SavedQueue
import com.prism.music.ui.player.InlineQueue
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.9.2, F14 "Earlier queues": a queue that something new replaces is kept, and a tap brings it back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class EarlierQueuesTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer
    private var service: ServiceController<PlaybackService>? = null
    private val dir get() = File(app.filesDir, "earlier-queues")

    private fun songs(name: String, n: Int) = (0 until n).map { Song("$name$it", "$name song $it") }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, ok: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!ok()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < until)
            idle()
            Thread.sleep(20)
        }
    }

    private fun clean() {
        File(app.filesDir, "queue.json").delete()
        dir.deleteRecursively()
        c.queue.source.value = QueueSource(QueueKind.OTHER, "")
        c.queue.autoplayStart.value = -1
        c.queue.userQueued.value = emptySet()
        c.queue.smartShuffle.value = false
        c.queue.smartPicks.value = emptySet()
        c.queue.partySource = null
        c.queue.followingHost = false
    }

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        clean()
        player = ExoPlayer.Builder(app).build()
        player.setShuffleOrder(HistoryShuffleOrder(IntArray(0)) { player.currentMediaItemIndex })
        c.player.testPlayer = player
    }

    @After fun tearDown() {
        service?.let { runCatching { it.destroy() } }
        PlaybackServices.running = null
        c.player.testPlayer = null
        player.release()
        idle()
        clean()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun settle() {
        runBlocking { c.player.earlier.settled() }
        idle()
    }

    private fun play(name: String, n: Int = 4, at: Int = 0, shuffle: Boolean = false) {
        c.player.playQueue(songs(name, n), at, QueueSource(QueueKind.PLAYLIST, name, originId = "PL$name"), shuffle)
        idle()
    }

    /** A second song heard, at [positionMs] into it. */
    private fun listen(index: Int = 1, positionMs: Long = 0) {
        c.queue.heardSong(player.currentMediaItem!!.mediaId)
        player.seekTo(index, positionMs)
        c.queue.heardSong(player.currentMediaItem!!.mediaId)
    }

    private fun kept(): List<EarlierQueue> {
        settle()
        return dir.listFiles().orEmpty().filter { it.name.endsWith(".json") }
            .mapNotNull { runCatching { InnerTube.json.decodeFromString(EarlierQueue.serializer(), it.readText()) }.getOrNull() }
            .sortedByDescending { it.at }
    }

    private fun names() = kept().map { it.name }

    private fun order(): List<Int> {
        val t = player.currentTimeline
        val out = ArrayList<Int>()
        var i = t.getFirstWindowIndex(player.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < t.windowCount) {
            out += i
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return out
    }

    @Test fun aUsedQueueIsKeptWithItsPlaceShuffleAndRepeat() {
        play("alpha", at = 2, shuffle = true)
        player.repeatMode = Player.REPEAT_MODE_ALL
        val order = order()
        listen(order[1], 42_000)
        play("beta")
        val e = kept().single()
        assertEquals("alpha", e.name)
        assertEquals(order[1], e.queue.index)
        assertEquals(42_000L, e.queue.positionMs)
        assertEquals(Player.REPEAT_MODE_ALL, e.queue.repeat)
        assertTrue(e.queue.shuffle)
        assertEquals(order, e.queue.shuffleOrder)
    }

    @Test fun aQueueNobodyUsedOrOfOneSongIsNotKept() {
        play("alpha")
        play("one", n = 1)
        play("beta")
        assertEquals(emptyList<String>(), names())
        // Changed by hand counts as used.
        c.player.addToQueue(Song("extra", "Extra"))
        play("gamma")
        assertEquals(listOf("beta"), names())
    }

    @Test fun theSameListAgainUpdatesItsEntry() {
        play("alpha"); listen(1)
        play("beta"); listen(1)
        play("alpha"); listen(2)
        play("gamma")
        assertEquals(listOf("alpha", "beta"), names())
        assertEquals(2, kept().first().queue.index)
    }

    @Test fun theLastFiveAreKept() {
        for (i in 1..7) {
            play("list$i")
            listen(1)
        }
        assertEquals(listOf("list6", "list5", "list4", "list3", "list2"), names())
    }

    @Test fun aPartyOrAHostsQueueIsNotKept() {
        play("alpha"); listen(1)
        c.queue.partySource = c.queue.source.value
        play("beta"); listen(1)
        c.queue.partySource = null
        c.queue.followingHost = true
        play("gamma")
        assertEquals(emptyList<String>(), names())
    }

    @Test fun aSwipedAwayQueueIsKept() {
        play("alpha"); listen(1)
        c.player.stop()
        assertEquals(listOf("alpha"), names())
    }

    @Test fun aLongQueueIsCutAroundTheSongItStoppedAt() {
        val all = songs("long", 2_500)
        val order = (0 until 2_500).shuffled(kotlin.random.Random(3))
        val q = SavedQueue(all, index = order[2_400], positionMs = 9, title = "Long", shuffle = true, shuffleOrder = order, autoplayStart = 2_450, placed = listOf(order[2_400]))
        val cut = EarlierQueues.cutAround(q, 2_000)
        assertEquals(2_000, cut.songs.size)
        assertEquals(all[order[2_400]].id, cut.songs[cut.index].id)
        // The order they play in is the same, only shorter.
        assertEquals(order.subList(500, 2_500).map { all[it].id }, cut.shuffleOrder.map { cut.songs[it].id })
        assertEquals(cut.songs.count { it.id.removePrefix("long").toInt() < 2_450 }, cut.autoplayStart)
        assertEquals(listOf(cut.index), cut.placed)

        val plain = EarlierQueues.fromSaved(
            InnerTube.json.encodeToString(SavedQueue.serializer(), SavedQueue(all, 2_100, 0, "Long")), "Autoplay", 1,
        )!!
        assertTrue(plain.cut)
        assertEquals("long2100", plain.queue.songs[plain.queue.index].id)
    }

    @Test fun aDamagedFileIsPassedOverAndLeftAlone() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        val good = dir.listFiles()!!.single()
        File(dir, "9999999999999-1.json").writeText("not json")
        File(dir, "9999999999999-2.json").writeText(good.readText().take(40))
        File(app.filesDir, "queue.json").writeText("the queue there is")
        c.player.earlier.reload()
        settle()
        assertEquals(listOf("alpha"), c.player.earlier.rows.value.map { it.name })
        assertNull(runBlocking { c.player.earlier.read("9999999999999-1.json") })
        listen(1)
        play("gamma")
        assertEquals(listOf("beta", "alpha"), names())
        assertEquals("not json", File(dir, "9999999999999-1.json").readText())
    }

    @Test fun aTapBringsOneBackAndKeepsTheOneItReplaces() {
        play("alpha", at = 1)
        listen(2, 42_000)
        play("beta")
        settle()
        c.player.playEarlier(c.player.earlier.rows.value.single().id)
        waitFor("alpha back") { player.currentMediaItem?.mediaId == "alpha2" && player.playWhenReady }
        waitFor("the swap") { c.player.earlier.rows.value.map { it.name } == listOf("beta") }
        assertEquals(42_000L, player.currentPosition)
        assertEquals(4, player.mediaItemCount)
        // beta, one song heard and untouched, is kept all the same: nothing is lost to a tap.
        assertEquals(listOf("beta"), names())
        val saved = InnerTube.json.decodeFromString(SavedQueue.serializer(), File(app.filesDir, "queue.json").readText())
        assertEquals("alpha2", saved.songs[saved.index].id)
        c.player.earlier.clear()
        assertEquals(emptyList<String>(), names())
    }

    /** With the service up, what's heard is noted by it. */
    @Test fun theServiceNotesWhatIsHeard() {
        c.player.testPlayer = null
        val s = Robolectric.buildService(PlaybackService::class.java).create()
        service = s
        idle()
        val p = s.get().player
        c.player.testPlayer = p
        play("alpha")
        p.play()
        idle()
        p.seekTo(1, 0)
        idle()
        assertTrue(c.queue.heard!!.containsAll(listOf("alpha0", "alpha1")))
        play("beta")
        assertEquals(listOf("alpha"), names())
    }

    @Test fun goesInTheBackupBesideTheQueue() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        File(app.filesDir, "queue.json").writeText("{}")
        assertEquals(Backup.filePart("queue.json"), Backup.filePart("earlier-queues"))
        val taken = Backup.filesToBackUp(app.filesDir.parentFile!!, app.filesDir, setOf(BackupPart.HISTORY))
        assertTrue(taken.toString(), taken.any { it.parentFile == dir })
    }

    /** In the app: the queue sheet lists it, and a tap brings it back at its song and place. */
    @Test fun theQueueSheetListsItAndATapBringsItBack() {
        play("alpha")
        listen(2, 42_000)
        play("beta")
        settle()
        c.player.refreshForTest()
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    Box(Modifier.height(600.dp)) { InlineQueue(onRevealPlayer = {}, onHidePlayer = {}) }
                }
            }
        }
        compose.waitUntil(15_000) { c.player.earlier.rows.value.isNotEmpty() }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Earlier queues"))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("alpha song 2", substring = true))
        compose.onNodeWithText("alpha", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("earlierQueue").performClick()
        // The entry is read off the main thread; what follows it is posted back to the looper.
        compose.waitUntil(15_000) { idle(); player.currentMediaItem?.mediaId == "alpha2" }
        assertEquals(42_000L, player.currentPosition)
    }
}
