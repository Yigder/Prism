package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.playback.toMediaItem
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.player.SidewaysVideo
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 S1 (#884, #422): the video in the two-pane player has its own Full screen button. Before, only the upright player
 * drew the video's buttons, so a car screen or a tablet on a stand (never turned upright) kept a small video for good once
 * its full screen was left.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class WideVideoButtonsTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer
    private val track = Song("s0000000001", "You Spin Me Round (Like a Record)", listOf(ArtistRef("Ninja Sex Party")), durationSec = 245)

    @Before fun setUp() {
        SidewaysVideo.stayInPlayer = false
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(app).build()
        c.player.testPlayer = player
        c.player.playQueue(listOf(track), 0, QueueSource(QueueKind.LIBRARY, "Songs"))
        c.player.refreshForTest()
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        player.release()
        SidewaysVideo.stayInPlayer = false
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun settled(until: (AppSettings) -> Boolean) = runBlocking { withTimeout(10_000) { c.settings.flow.first(until) } }

    private fun video(on: Boolean) {
        compose.runOnUiThread {
            player.setMediaItem(track.toMediaItem(if (on) "v0000000001" else null))
            c.player.refreshForTest()
        }
        compose.waitForIdle()
    }

    private fun show(width: Int = 915, height: Int = 412) {
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            PrismTheme(c.settings.current, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalWindowLayout provides WindowLayout(width, height, true)) {
                    Box(Modifier.fillMaxSize().testTag("playerScreenRoot")) { NowPlayingScreen(onCollapse = {}) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun has(description: String) = compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
    private fun tap(description: String) { compose.onNodeWithContentDescription(description).performClick(); compose.waitForIdle() }
    private val fullScreen get() = app.getString(R.string.full_screen)
    private val exitFull get() = app.getString(R.string.exit_full_screen)

    /** Drawn in software: the video's TextureView can't be captured here, everything around and over it can. */
    private fun picture(name: String) {
        val view = (compose.onAllNodes(androidx.compose.ui.test.isRoot())[0].fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val videos = mutableListOf<android.view.View>()
            fun find(v: android.view.View) { if (v is android.view.TextureView) videos += v; if (v is android.view.ViewGroup) (0 until v.childCount).forEach { find(v.getChildAt(it)) } }
            find(view)
            videos.forEach { it.visibility = android.view.View.INVISIBLE }
            view.draw(android.graphics.Canvas(bitmap))
            videos.forEach { it.visibility = android.view.View.VISIBLE }
        }
        val dir = File("build/design-previews").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Leave the full screen the sideways video filled by itself; the button must bring it back, again and again. */
    private fun leaveAndReturn(width: Int, height: Int) {
        video(true)
        show(width, height)
        assertTrue("a sideways video fills the screen by itself", has(exitFull))
        tap(exitFull)
        assertTrue("the video in the two-pane player has a Full screen button", has(fullScreen))
        val b = compose.onNodeWithContentDescription(fullScreen).getBoundsInRoot()
        assertTrue("at least 48 dp to touch: $b", (b.right - b.left).value >= 48f && (b.bottom - b.top).value >= 48f)
        picture("s1-wide-${width}x$height")
        tap(fullScreen)
        assertTrue("it fills the screen", has(exitFull))
        tap(exitFull)
        assertTrue("and the button is there again", has(fullScreen))
        video(false)
        assertTrue("a song has no video buttons", !has(fullScreen) && !has(exitFull))
        video(true)
        assertTrue("the next video stays in the player (#422) with its button", has(fullScreen) && !has(exitFull))
    }

    @Test fun phoneOnItsSide() = leaveAndReturn(915, 412)

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun carScreenOrTabletOnAStand() = leaveAndReturn(1280, 800)

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallScreen() = leaveAndReturn(640, 360)

    @Test fun halfOpenFoldableToo() {
        video(true)
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            PrismTheme(c.settings.current, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav,
                    LocalWindowLayout provides WindowLayout(840, 900, false, tabletop = true)) {
                    NowPlayingScreen(onCollapse = {})
                }
            }
        }
        compose.waitForIdle()
        if (has(exitFull)) tap(exitFull)
        assertTrue(has(fullScreen))
    }

    /** "The video's buttons wait for a tap": a tap on the video shows them, the next one hides them. */
    @Test fun hiddenButtonsComeWithATap() {
        c.settings.setVideoButtonsHide(true)
        settled { it.view.videoButtonsHide }
        SidewaysVideo.stayInPlayer = true
        video(true)
        show()
        fun tapVideo() {
            compose.onNodeWithTag("wideVideo", useUnmergedTree = true).performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, height / 3f)) }
            compose.mainClock.advanceTimeBy(600) // past the double tap's wait
            compose.waitForIdle()
        }
        assertTrue("hidden until a tap", !has(fullScreen))
        tapVideo()
        assertTrue("a tap shows them", has(fullScreen))
        tapVideo()
        assertTrue("another hides them", !has(fullScreen))
        assertTrue(compose.onAllNodes(hasTestTag("wideVideo"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }
}
