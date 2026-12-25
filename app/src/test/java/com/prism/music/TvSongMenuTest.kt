package com.prism.music

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.CollectionKind
import com.prism.music.data.model.CollectionPage
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.tv.LocalTvFocusMemory
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.tv.LocalTvSongMenu
import com.prism.music.ui.tv.TAG_ACTIONS
import com.prism.music.ui.tv.TAG_COLLECTION
import com.prism.music.ui.tv.TAG_QUEUE
import com.prism.music.ui.tv.TvCollectionPage
import com.prism.music.ui.tv.TvCollectionScreen
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvNav
import com.prism.music.ui.tv.TvPanel
import com.prism.music.ui.tv.TvQueuePlace
import com.prism.music.ui.tv.TvRoute
import com.prism.music.ui.tv.TvSong
import com.prism.music.ui.tv.TvSongMenu
import com.prism.music.ui.tv.TvSongMenuHost
import com.prism.music.ui.tv.TvTheme
import com.prism.music.ui.tv.tvHoldHint
import com.prism.music.ui.tv.tvSongActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.io.File

/** TV: holding OK (or Menu) on a song opens its actions; a normal OK still plays (1.9.2, TV1). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = Application::class)
class TvSongMenuTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private lateinit var player: ExoPlayer
    private val stack = mutableStateListOf<TvRoute>()
    private val nav = TvNav(stack, TvFocusMemory()) { "" }

    private val songs = (0..3).map {
        Song("s$it", "Song $it", listOf(ArtistRef("Artist $it", "UC$it")), AlbumRef("Album $it", "MPRE$it"), 200)
    }

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()
        player.setShuffleOrder(HistoryShuffleOrder(IntArray(0)) { player.currentMediaItemIndex })
        player.addListener(c.player)
        c.player.testPlayer = player
    }

    @After fun close() {
        c.player.testPlayer = null
        player.release()
        made.closeAfterTest()
    }

    private fun show(content: @androidx.compose.runtime.Composable BoxScope.() -> Unit) {
        compose.setContent {
            TvTheme(AppSettings()) {
                val memory = remember { TvFocusMemory() }
                val menu = remember { TvSongMenu() }
                CompositionLocalProvider(LocalContainer provides c, LocalTvFocusMemory provides memory, LocalTvScreen provides "c", LocalTvSongMenu provides menu) {
                    Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) { content(); TvSongMenuHost(menu) }
                }
            }
        }
    }

    /** The collection page itself (a saved copy, offline), with its songs. */
    private fun showList() {
        c.offline.savePage("PLtv", CollectionPage("PLtv", CollectionKind.PLAYLIST, "A list", "", thumbnail = null, songs = songs))
        c.network.setOfflineMode(true)
        show { TvCollectionPage(PlaylistItem("PLtv", "A list", "", null), nav) }
        compose.waitUntil(10_000) { shown(row(1)) && focusedOn("$TAG_COLLECTION/play") }
    }

    private fun row(i: Int) = "$TAG_COLLECTION/song/$i"
    private fun node(tag: String) = compose.onNode(hasTestTag(tag), useUnmergedTree = true)
    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun says(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun focusedOn(tag: String) = compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun focus(tag: String) { node(tag).requestFocus(); compose.waitForIdle() }
    private fun press(tag: String, key: Key = Key.DirectionCenter) { node(tag).performKeyInput { pressKey(key) }; compose.waitForIdle() }

    /** OK held past its repeats until the panel has focus, then let go. */
    private fun hold(tag: String, first: String = "$TAG_ACTIONS/0") {
        focus(tag)
        node(tag).performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(1_000) }
        compose.waitUntil(5_000) { focusedOn(first) }
        node(first).performKeyInput { advanceEventTime(1_000); keyUp(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun items() = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }

    private fun picture(name: String) {
        val file = File("build/tv1/$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun aNormalOkStillPlays() {
        showList()
        focus(row(1))
        press(row(1))
        assertEquals(listOf<TvRoute>(TvRoute.Player), stack.toList())
        assertEquals("s1", player.currentMediaItem?.mediaId)
        assertEquals(false, shown(TAG_ACTIONS))
    }

    @Test fun aHeldOkOpensTheSongsActionsAndItsReleaseDoesNothing() {
        showList()
        hold(row(1))
        picture("panel-list")
        assertEquals(true, says(tr(R.string.play_next)))
        assertEquals(true, says(tr(R.string.add_to_queue)))
        assertEquals(true, says(tr(R.string.like)))
        assertEquals(true, says(tr(R.string.go_to_album)))
        assertEquals(true, says("Artist 1"))
        // Nothing played, and the first action (Play next) wasn't pressed by the release.
        assertEquals(emptyList<TvRoute>(), stack.toList())
        assertEquals(0, player.mediaItemCount)
        assertEquals(true, focusedOn("$TAG_ACTIONS/0"))
    }

    @Test fun backClosesThePanelFocusReturnsAndOkPlaysAgain() {
        showList()
        hold(row(2))
        back()
        compose.waitUntil(5_000) { focusedOn(row(2)) }
        assertEquals(false, shown(TAG_ACTIONS))
        assertEquals(emptyList<TvRoute>(), stack.toList())
        press(row(2))
        assertEquals("s2", player.currentMediaItem?.mediaId)
    }

    @Test fun releasedBeforeThePanelTakesFocusPlaysNothingEither() {
        showList()
        focus(row(1))
        node(row(1)).performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(1_000); keyUp(Key.DirectionCenter) }
        compose.waitUntil(5_000) { focusedOn("$TAG_ACTIONS/0") }
        assertEquals(0, player.mediaItemCount)
    }

    @Test fun theMenuKeyOpensItAndLeftCloses() {
        showList()
        focus(row(3))
        press(row(3), Key.Menu)
        compose.waitUntil(5_000) { focusedOn("$TAG_ACTIONS/0") }
        press("$TAG_ACTIONS/0", Key.DirectionLeft)
        compose.waitUntil(5_000) { focusedOn(row(3)) }
        assertEquals(false, shown(TAG_ACTIONS))
    }

    @Test fun holdingOnAndOnOpensItOnce() {
        var opened = 0
        var played = 0
        val rows = songs.map { TvSong(it.id, it.title, it.artistText, null) }
        show { TvCollectionScreen("A list", "", null, rows, {}, {}, { played++ }, hold = { _ -> { _ -> opened++ } }) }
        compose.waitUntil(5_000) { focusedOn("$TAG_COLLECTION/play") }
        focus(row(0))
        node(row(0)).performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(3_000); keyUp(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, opened)
        assertEquals(0, played)
    }

    @Test fun playNextGoesRightAfterTheSongPlayingAlsoShuffled() {
        c.player.playQueue(songs, 1, QueueSource(QueueKind.PLAYLIST, "A list", originId = "PLtv"))
        for (shuffle in listOf(false, true)) {
            player.shuffleModeEnabled = shuffle
            val id = "new$shuffle"
            tvSongActions(c, nav, Song(id, "New"), {}).first { it.label == tr(R.string.play_next) }.onClick()
            val next = player.currentTimeline.getNextWindowIndex(player.currentMediaItemIndex, Player.REPEAT_MODE_OFF, shuffle)
            assertEquals(true, next != C.INDEX_UNSET)
            assertEquals(id, player.getMediaItemAt(next).mediaId)
        }
    }

    private fun showQueue(current: Int = 0) {
        val (a, b, x) = Triple(songs[0], songs[1], songs[2])
        c.player.playQueue(listOf(a, b, a, x), current, QueueSource(QueueKind.PLAYLIST, "A list", originId = "PLtv"))
        c.player.refreshForTest()
        show { TvPanel("queue", {}) { TvQueuePlace(nav) } }
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/${current + 1}") }
    }

    /** The panel is on the left in Arabic: Right closes it, Left doesn't. */
    @Test fun rightClosesThePanelInArabic() {
        c.player.playQueue(listOf(songs[0], songs[1]), 0, QueueSource(QueueKind.PLAYLIST, "A list", originId = "PLtv"))
        c.player.refreshForTest()
        var closed = 0
        show {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
                TvPanel("queue", { closed++ }) { TvQueuePlace(nav) }
            }
        }
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/1") }
        press("$TAG_QUEUE/1", Key.DirectionLeft)
        assertEquals(0, closed)
        press("$TAG_QUEUE/1", Key.DirectionRight)
        assertEquals(1, closed)
    }

    @Test fun removeTakesOutThatEntryNotItsDoubleAndFocusGoesToTheNeighbor() {
        showQueue()
        hold("$TAG_QUEUE/2")
        picture("panel-queue")
        assertEquals(true, says(tr(R.string.play_next)))
        assertEquals(false, says(tr(R.string.add_to_queue)))
        focus("$TAG_ACTIONS/1")
        press("$TAG_ACTIONS/1")
        assertEquals(listOf("s0", "s1", "s2"), items())
        c.player.refreshForTest()
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/2") }
        // The last row: focus goes to the one above.
        hold("$TAG_QUEUE/2")
        focus("$TAG_ACTIONS/1")
        press("$TAG_ACTIONS/1")
        assertEquals(listOf("s0", "s1"), items())
        c.player.refreshForTest()
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/1") }
    }

    @Test fun theSongPlayingCantBeRemovedAsOnThePhone() {
        showQueue(current = 1)
        hold("$TAG_QUEUE/1")
        assertEquals(false, says(tr(R.string.remove_from_the_queue)))
        assertEquals(false, says(tr(R.string.play_next)))
        assertEquals(true, says(tr(R.string.like)))
        back()
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/1") }
        assertEquals("only the menu closed: the queue is still there", true, shown(TAG_QUEUE))
        hold("$TAG_QUEUE/1")
        press("$TAG_ACTIONS/0", Key.DirectionLeft)
        compose.waitUntil(5_000) { focusedOn("$TAG_QUEUE/1") }
        assertEquals("Left closes only the menu too", true, shown(TAG_QUEUE))
    }

    @Test fun theHintIsSaidOnce() {
        ShadowToast.reset()
        val hint = tvHoldHint(c)
        hint()
        runBlocking { withTimeout(10_000) { c.settings.flow.first { it.tv.holdHintSeen } } }
        hint()
        // A later run of the TV app remembers it too.
        tvHoldHint(c)()
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(tr(R.string.tv_hold_hint), ShadowToast.getTextOfLatestToast())
    }
}
