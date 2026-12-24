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
import com.prism.music.data.HistoryPause
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.local.LocalMusic
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.EarlierQueue
import com.prism.music.playback.EarlierQueues
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.PlaybackService
import com.prism.music.playback.PlaybackServices
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueuePlace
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
        // (By name: the time and then a counter, as two may be kept within the same millisecond.)
        return dir.listFiles().orEmpty().filter { it.name.endsWith(".json") }.sortedByDescending { it.name }
            .mapNotNull { runCatching { InnerTube.json.decodeFromString(EarlierQueue.serializer(), it.readText()) }.getOrNull() }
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

    // ------------------------------------------------------------ While history is paused

    private fun pauseHistory(until: Long) {
        c.settings.setHistoryPausedUntil(until)
        waitFor("history paused until $until") { c.settings.current.behavior.historyPausedUntil == until }
    }

    @Test fun nothingIsKeptWhileHistoryIsPaused() {
        play("alpha")
        listen()
        play("beta")
        listen()
        pauseHistory(HistoryPause.FOREVER)
        play("gamma")
        listen()
        play("delta")
        assertEquals("only what was kept before", listOf("alpha"), names())
        pauseHistory(0)
        listen()
        play("epsilon")
        assertEquals(listOf("delta", "alpha"), names())
    }

    /** Neither is the one it takes over from written down, nor does the one tapped get lost. */
    @Test fun aTapWhileHistoryIsPausedLeavesTheListAsItIs() {
        play("alpha", at = 1)
        listen(2, 42_000)
        play("beta")
        settle()
        pauseHistory(HistoryPause.FOREVER)
        c.player.playEarlier(c.player.earlier.rows.value.single().id)
        waitFor("alpha back") { player.currentMediaItem?.mediaId == "alpha2" && player.playWhenReady }
        waitABit()
        assertEquals(listOf("alpha"), names())
        assertEquals(42_000L, kept().single().queue.positionMs)
        pauseHistory(0)
        play("gamma")
        assertEquals("one entry for it, not two", listOf("alpha"), names())
    }

    @Test fun songsHeardWhileHistoryIsPausedDoNotCount() {
        c.player.testPlayer = null
        val p = serviceUp()
        c.player.testPlayer = p
        pauseHistory(HistoryPause.FOREVER)
        play("alpha")
        p.play()
        idle()
        p.seekTo(1, 0)
        idle()
        assertEquals(emptySet<String>(), c.queue.heard!!.toSet())
        pauseHistory(0)
        play("beta")
        assertEquals(emptyList<String>(), names())
    }

    // ------------------------------------------------------------ 1.9.2, second read

    /** No player yet: what's asked waits for it. */
    private fun noPlayerYet() {
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, PlaybackServices.target(app)))
        c.player.testPlayer = null
    }

    private fun serviceUp(): ExoPlayer {
        val s = Robolectric.buildService(PlaybackService::class.java).create()
        service = s
        idle()
        return s.get().player
    }

    private fun savedAs(name: String, index: Int) = File(app.filesDir, "queue.json").apply {
        writeText(InnerTube.json.encodeToString(SavedQueue.serializer(), SavedQueue(songs(name, 4), index, 0, name)))
    }

    private fun waitABit() = repeat(40) { idle(); Thread.sleep(20) }

    /** A tap while another new queue still waits on its fade-out: that one is what gets kept, not the old songs under its name. */
    @Test fun aTapWhileANewQueueFadesInKeepsTheNewOne() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        var waiting: (() -> Unit)? = null
        c.player.testQueueFade = { waiting = it }
        try {
            play("gamma")
            c.player.playEarlier(c.player.earlier.rows.value.single().id)
            waitABit()
            assertEquals("beta0", player.currentMediaItem?.mediaId)
            waiting!!()
        } finally { c.player.testQueueFade = null }
        waitFor("alpha back") { player.currentMediaItem?.mediaId == "alpha1" }
        waitABit()
        val e = kept().single()
        assertEquals("gamma", e.name)
        assertEquals("gamma0", e.queue.songs.first().id)
    }

    /** The entry is read off the main thread: what's tapped meanwhile is the later wish. */
    @Test fun somethingTappedWhileItIsReadWins() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        c.player.playEarlier(c.player.earlier.rows.value.single().id)
        play("gamma")
        waitABit()
        assertEquals("gamma0", player.currentMediaItem?.mediaId)
        assertEquals(listOf("alpha"), names())
    }

    /** Prism was killed in the middle of a song, and something new is asked for before the player is up. */
    @Test fun afterAKillItIsKeptAtTheNewerPlace() {
        savedAs("alpha", 1).setLastModified(System.currentTimeMillis() - 60_000)
        val place = File(app.filesDir, "queue-place.json")
        place.writeText(InnerTube.json.encodeToString(QueuePlace.serializer(), QueuePlace("alpha2", 2, 42_000)))
        noPlayerYet()
        try {
            play("beta")
            val e = kept().single()
            assertEquals("alpha", e.name)
            assertEquals(2, e.queue.index)
            assertEquals(42_000L, e.queue.positionMs)
        } finally {
            c.player.attachForTest(player)
            place.delete()
        }
    }

    /** At a party the listener's own queue is the saved one; a new queue of theirs would write over it. */
    @Test fun theQueueAPartyPutAsideIsKeptWhenSomethingElseIsPutOn() {
        fun party() {
            // (As Together does: at a party already, the saved queue is left alone.)
            if (!c.queue.partyHolds) c.player.saveLineUp()
            c.queue.partySource = QueueSource(QueueKind.OTHER, "Sam's")
            c.player.follow(songs("host", 3), 0, "Sam's", playing = false)
            assertTrue(c.queue.partyHolds)
        }
        play("alpha"); listen(2, 42_000)
        party()
        // Swiped away at the party: it comes back when the party ends, so it isn't listed.
        c.player.stop()
        assertEquals(emptyList<String>(), names())
        party()
        play("beta")
        val e = kept().single()
        assertEquals("alpha", e.name)
        assertEquals(2, e.queue.index)
        assertEquals(42_000L, e.queue.positionMs)
    }

    /** The service comes up with the saved queue's name after the new queue set its own. */
    @Test fun aQueueStartedBeforeThePlayerWasUpKeepsItsName() {
        savedAs("alpha", 1)
        noPlayerYet()
        play("beta")
        val p = serviceUp()
        assertEquals("beta0", p.currentMediaItem?.mediaId)
        assertEquals(QueueSource(QueueKind.PLAYLIST, "beta", originId = "PLbeta"), c.queue.source.value)
        p.seekTo(1, 0)
        idle()
        play("gamma")
        assertEquals(listOf("beta", "alpha"), names())
    }

    /** The same for another device's playback carried on here. */
    @Test fun soDoesOneTakenOverFromAnotherDevice() {
        savedAs("alpha", 1)
        noPlayerYet()
        c.player.takeOver(songs("beta", 3), 1, 5_000, playing = false, order = null, repeat = Player.REPEAT_MODE_OFF, title = "From the TV")
        val p = serviceUp()
        assertEquals("beta1", p.currentMediaItem?.mediaId)
        assertEquals("From the TV", c.queue.source.value.title)
        assertEquals(listOf("alpha"), names())
    }

    @Test fun aTapBeforeThePlayerIsUpKeepsTheSavedQueue() {
        play("alpha"); listen(2, 42_000)
        play("beta")
        settle()
        savedAs("gamma", 0)
        noPlayerYet()
        c.player.playEarlier(c.player.earlier.rows.value.single().id)
        waitABit()
        val p = serviceUp()
        waitFor("alpha back") { p.currentMediaItem?.mediaId == "alpha2" && p.currentPosition == 42_000L }
        waitFor("the swap") { c.player.earlier.rows.value.map { it.name } == listOf("gamma") }
    }

    /** The entry goes only once queue.json has the queue: a full disk must not lose it. */
    @Test fun anEntryStaysWhenTheQueueCouldNotBeSaved() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        val id = c.player.earlier.rows.value.single().id
        c.player.testPlayer = null
        val p = serviceUp()
        val file = File(app.filesDir, "queue.json").apply { deleteRecursively(); mkdirs(); resolve("in the way").writeText("") }
        try {
            c.player.playEarlier(id)
            waitFor("alpha back") { p.currentMediaItem?.mediaId == "alpha1" }
            waitABit()
            assertTrue(File(dir, id).exists())
        } finally { file.deleteRecursively() }
    }

    /** As when a list is played: a file of the phone's under a new number plays from where it is now. */
    @Test fun aPhoneFileWithANewIdIsFoundAgain() {
        fun <T> field(name: String): kotlinx.coroutines.flow.MutableStateFlow<T> {
            @Suppress("UNCHECKED_CAST")
            return LocalMusic::class.java.getDeclaredField(name).apply { isAccessible = true }.get(c.localMusic) as kotlinx.coroutines.flow.MutableStateFlow<T>
        }
        val old = (1..3).map { Song(Song.LOCAL_PREFIX + it, "File $it") }
        c.player.playQueue(old, 0, QueueSource(QueueKind.LIBRARY, "Files"))
        idle(); listen(1, 5_000)
        play("beta")
        settle()
        val tracks = field<List<LocalMusic.Track>>("_tracks"); val scanned = field<Boolean>("_scanned")
        try {
            tracks.value = (1..3).map { LocalMusic.Track(Song(Song.LOCAL_PREFIX + (it + 90), "File $it"), android.net.Uri.parse("content://media/external/audio/media/${it + 90}"), 1, 1, 2000, 1, "audio/mpeg", 1) }
            scanned.value = true
            c.player.playEarlier(c.player.earlier.rows.value.single().id)
            waitFor("the files back") { player.currentMediaItem?.mediaId.orEmpty().startsWith(Song.LOCAL_PREFIX) }
            assertEquals(Song.LOCAL_PREFIX + 92, player.currentMediaItem?.mediaId)
            assertEquals(5_000L, player.currentPosition)
        } finally { tracks.value = emptyList(); scanned.value = false }
    }

    /** What a write cut short left behind goes with the next one (each has a name of its own, so nothing writes over it). */
    @Test fun halfWrittenFilesDoNotPileUp() {
        dir.mkdirs()
        val half = File(dir, "123-4.json.tmp").apply { writeText("{\"name\":") }
        play("alpha"); listen(1)
        play("beta")
        assertEquals(listOf("alpha"), names())
        assertTrue(!half.exists())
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

    /** Five long queues are a lot to read: the sheet reads them once, then goes by what changes. */
    @Test fun openingTheSheetAgainReadsNothing() {
        play("alpha"); listen(1)
        play("beta")
        settle()
        val file = dir.listFiles()!!.single()
        val shown = c.player.earlier.rows.value
        assertEquals("alpha", shown.single().name)
        file.writeText(file.readText().replace("\"name\":\"alpha\"", "\"name\":\"read again\""))
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    Box(Modifier.height(600.dp)) { InlineQueue(onRevealPlayer = {}, onHidePlayer = {}) }
                }
            }
        }
        compose.waitForIdle()
        waitABit()
        assertEquals(shown, c.player.earlier.rows.value)
    }
}
