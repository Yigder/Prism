package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.HistoryShuffleOrder
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.player.InlineQueue
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The queue goes to Now Playing at a new song only when it was showing it: not when the listener has scrolled away (it
 * used to fly back every few minutes), nor while songs are being picked.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class QueueFollowTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(app).build()
        player.setShuffleOrder(HistoryShuffleOrder(IntArray(0)) { player.currentMediaItemIndex })
        c.player.testPlayer = player
        c.queue.userQueued.value = emptySet()
        c.player.playQueue((0 until 30).map { Song("s$it", "Song $it") }, 0, QueueSource(QueueKind.PLAYLIST, "A playlist", originId = "PLtest"))
        player.seekTo(5, 0)
        c.player.refreshForTest()
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    Box(Modifier.height(600.dp)) { InlineQueue(onRevealPlayer = {}, onHidePlayer = {}) }
                }
            }
        }
        compose.waitForIdle()
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        player.release()
        c.queue.userQueued.value = emptySet()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun scrollTo(item: Int) {
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(item)
        compose.waitForIdle()
    }

    private fun nextSong() {
        player.seekTo(6, 0)
        c.player.refreshForTest()
        compose.waitForIdle()
    }

    private fun top(title: String) = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    @Test fun followsWhenNowPlayingWasOnScreen() {
        // A few played songs above Now Playing, which is still on screen.
        scrollTo(3)
        nextSong()
        assertTrue("the played rows are scrolled past", compose.onAllNodesWithText("Song 2", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun staysWhereTheListenerScrolled() {
        scrollTo(22)
        val before = top("Song 22")
        nextSong()
        assertEquals(before, top("Song 22"), 1f)
    }

    @Test fun staysWhileSongsArePicked() {
        scrollTo(3)
        compose.onNodeWithText("Song 3", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        val before = top("Song 2")
        nextSong()
        assertEquals(before, top("Song 2"), 1f)
    }
}
