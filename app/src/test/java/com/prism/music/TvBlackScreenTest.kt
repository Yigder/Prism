package com.prism.music

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.tv.AmbientHost
import com.prism.music.ui.tv.Idle
import com.prism.music.ui.tv.LocalTvFocusMemory
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.tv.TAG_AMBIENT
import com.prism.music.ui.tv.TAG_PLAYER
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvNav
import com.prism.music.ui.tv.TvPlayerPage
import com.prism.music.ui.tv.TvRoute
import com.prism.music.ui.tv.TvTheme
import kotlinx.coroutines.runBlocking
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

/** 1.9.2 TV5 (#636): "Black screen" in the player's menu, at once, while the music plays on. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = Application::class)
class TvBlackScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private lateinit var player: ExoPlayer
    private val stack = mutableStateListOf<TvRoute>()
    private val nav = TvNav(stack, TvFocusMemory()) { "" }

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()
        player.addListener(c.player)
        c.player.testPlayer = player
        c.player.playQueue(listOf(Song("s0", "Song 0"), Song("s1", "Song 1")), 0, QueueSource(QueueKind.PLAYLIST, "A list", originId = "PLtv"))
        c.player.refreshForTest()
        c.player.playingForTest(true)
        compose.setContent {
            TvTheme(AppSettings()) {
                val memory = remember { TvFocusMemory() }
                CompositionLocalProvider(LocalContainer provides c, LocalTvFocusMemory provides memory, LocalTvScreen provides "p") {
                    AmbientHost(onTv = true) { Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) { TvPlayerPage(nav) } }
                }
            }
        }
        compose.waitUntil(5_000) { focusedOn("$TAG_PLAYER/playpause") }
    }

    @After fun close() {
        Idle.touched()
        c.player.testPlayer = null
        player.release()
        made.closeAfterTest()
    }

    private fun focusedOn(tag: String) = compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun dark() = compose.onAllNodes(hasTestTag(TAG_AMBIENT), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun more() = compose.onNode(hasTestTag("$TAG_PLAYER/more"), useUnmergedTree = true)

    private fun playing(on: Boolean) { compose.runOnUiThread { c.player.playingForTest(on) }; compose.waitForIdle() }

    private fun blackOut() {
        more().requestFocus(); more().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        val item = compose.onAllNodes(hasText(tr(R.string.tv_black_screen)) and hasClickAction()).onFirst()
        item.requestFocus(); item.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    @Test fun theMenusBlackScreenGoesBlackAtOnceAndAKeyBringsThePlayerBack() {
        assertEquals(false, dark())
        blackOut()
        assertEquals(true, dark())
        assertEquals(true, Idle.ambient)
        compose.runOnUiThread { Idle.touched() } // what TvActivity does with the waking key
        compose.waitForIdle()
        assertEquals(false, dark())
        compose.waitUntil(5_000) { focusedOn("$TAG_PLAYER/more") }
    }

    @Test fun theSleepTimersEndLeavesItBlack() {
        compose.runOnUiThread { player.pause() }
        compose.waitForIdle()
        c.player.playingForTest(true)
        blackOut()
        compose.runOnUiThread {
            c.player.setSleepEndOfSong(true)
            c.player.onPlayWhenReadyChanged(false, androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        }
        playing(false)
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals("no light in a dark room", true, dark())
        compose.runOnUiThread { Idle.touched() }
        compose.waitForIdle()
        assertEquals(false, dark())
        compose.runOnUiThread { c.player.onPlayWhenReadyChanged(true, androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }
        assertEquals("playing again", false, c.player.sleepStopped.value)
    }

    @Test fun backWakesItWithoutClosingAnything() {
        blackOut()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(false, dark())
        assertEquals(emptyList<TvRoute>(), stack.toList())
    }

    @Test fun aMomentBetweenSongsKeepsItAndPausedMusicBringsItBack() {
        // Neither playing nor loading, so that only what's said below counts (the made-up song would load for ever).
        compose.runOnUiThread { player.pause() }
        compose.waitForIdle()
        c.player.playingForTest(true)
        blackOut()
        // Each change is taken in (waitForIdle) before the clock moves on, or nothing would see it.
        playing(false)
        compose.mainClock.advanceTimeBy(500)
        playing(true)
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals(true, dark())
        playing(false)
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        assertEquals(
            "playing=${c.player.isPlaying.value} loading=${c.player.buffering.value} asked=${c.player.playAsked.value} black=${Idle.blackScreen} ambient=${Idle.ambient}",
            false, dark(),
        )
    }
}
