package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.PlayerPart
import com.prism.music.data.prefs.shows
import com.prism.music.playback.PlaybackService
import com.prism.music.playback.PlaybackServices
import com.prism.music.playback.toMediaItem
import com.prism.music.playback.videoModeId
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 S2: the full-screen video's controls, for a car holder: Previous and Next beside play / pause, "back to the song",
 * every button large enough, and nothing on top of anything else.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class FullscreenVideoControlsTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer
    private val songs = listOf(
        Song("s0000000002", "First", listOf(ArtistRef("B")), durationSec = 200),
        // The one playing: the long title is what has to stay clear of the buttons.
        Song("s0000000001", "You Spin Me Round (Like a Record), the Extended Twelve Inch Mix Nobody Has Room For", listOf(ArtistRef("Dead or Alive and a Very Long List of Friends Who Played on It")), durationSec = 245),
        Song("s0000000003", "Third", listOf(ArtistRef("C")), durationSec = 200),
    )

    @Before fun setUp() {
        SidewaysVideo.stayInPlayer = false
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(app).build()
        c.player.testPlayer = player
        player.setMediaItems(songs.mapIndexed { i, s -> s.toMediaItem("v000000000$i") }, 1, 0)
        c.player.refreshForTest()
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        c.player.playingForTest(false)
        player.release()
        SidewaysVideo.stayInPlayer = false
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun settled(until: (AppSettings) -> Boolean) = runBlocking { withTimeout(10_000) { c.settings.flow.first(until) } }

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

    private fun text(id: Int) = app.getString(id)
    private val previous get() = text(R.string.widget_previous)
    private val next get() = text(R.string.widget_next)
    private val playPause get() = text(R.string.play_pause)
    private val backToSong get() = text(R.string.back_to_the_song)
    private val exitFull get() = text(R.string.exit_full_screen)

    private fun has(description: String) = compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
    /** The touch target: the smallest thing with a click that is, or holds, the words (a transport glyph has them on its icon). */
    private fun bounds(description: String): DpRect {
        val words = hasContentDescription(description)
        val found = compose.onAllNodes(hasClickAction() and (words or hasAnyDescendant(words)), useUnmergedTree = true)
        val all = found.fetchSemanticsNodes().indices.map { found[it].getBoundsInRoot() }
        return all.minBy { (it.right - it.left).value * (it.bottom - it.top).value }
    }
    private fun tap(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        c.player.refreshForTest()
        compose.waitForIdle()
    }

    private val DpRect.w get() = (right - left).value
    private val DpRect.h get() = (bottom - top).value
    /** The clear space between two boxes, along whichever way they're apart. */
    private fun gap(a: DpRect, b: DpRect) = maxOf((b.left - a.right).value, (a.left - b.right).value, (b.top - a.bottom).value, (a.top - b.bottom).value)

    /** Drawn in software: the video's TextureView can't be captured here, everything around and over it can. */
    private fun picture(name: String) {
        val view = (compose.onAllNodes(isRoot())[0].fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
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

    private fun assertLayout(width: Int, height: Int, fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        show(width, height)
        if (fontScale == 1f) picture("s2-full-${width}x$height")
        else picture("s2-full-${width}x$height-large")
        val top = listOf(backToSong, text(R.string.fill), exitFull).filter { has(it) }
        val all = listOf(backToSong, if (has(text(R.string.fill))) text(R.string.fill) else text(R.string.fit_video), exitFull, previous, playPause, next)
        val boxes = all.map { it to bounds(it) }
        for ((name, b) in boxes) assertTrue("$name is at least 56 dp to touch: ${b.w} x ${b.h}", b.w >= 55.9f && b.h >= 55.9f)
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            assertTrue("${boxes[i].first} and ${boxes[j].first} are 8 dp apart: ${boxes[i].second} ${boxes[j].second}", gap(boxes[i].second, boxes[j].second) >= 7.9f)
        }
        val play = bounds(playPause)
        assertTrue("play / pause is the biggest", boxes.all { it.second.w <= play.w })
        val title = compose.onNodeWithTag("fullscreenTitle", useUnmergedTree = true).getBoundsInRoot()
        for ((name, b) in boxes) assertTrue("the title ($title) doesn't run under $name ($b)", gap(title, b) >= 0f)
        val bar = compose.onNodeWithTag("progressBar", useUnmergedTree = true).getBoundsInRoot()
        for ((name, b) in boxes) assertTrue("the scrubber ($bar) is clear of $name ($b)", gap(bar, b) >= 0f)
        assertEquals("the three at the top are there", 3, top.size + if (has(text(R.string.fit_video))) 1 else 0)
    }

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallScreen() = assertLayout(640, 360, 1f)

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun smallScreenLargestText() = assertLayout(640, 360, 2f)

    @Test fun phone() = assertLayout(915, 412, 1f)
    @Test fun phoneLargestText() = assertLayout(915, 412, 2f)

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun carScreen() = assertLayout(1280, 800, 1f)

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun carScreenLargestText() = assertLayout(1280, 800, 2f)

    @Test fun nextAndPreviousMoveTheQueue() {
        show()
        assertEquals(1, player.currentMediaItemIndex)
        tap(next)
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue("still full screen on the next video", has(exitFull))
        tap(previous)
        assertEquals(1, player.currentMediaItemIndex)
    }

    @Test fun previousAndNextSwitchedOffAreHiddenHereToo() {
        c.settings.setPartShown(PlayerPart.PREV_NEXT, false)
        settled { !it.shows(PlayerPart.PREV_NEXT) }
        show()
        assertTrue(has(playPause))
        assertFalse(has(previous))
        assertFalse(has(next))
    }

    /** Using a control starts the 3.5 s again, and they don't fade from under a finger. */
    @Test fun theControlsStayUpWhileUsed() {
        show()
        compose.mainClock.autoAdvance = false
        fun wait(ms: Long) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
        compose.runOnUiThread { c.player.playingForTest(true) }
        wait(3000)
        compose.onNodeWithContentDescription(next).performClick()
        wait(3000)
        assertTrue("6 s in, 3 s after the tap: still up", has(next))
        wait(1500)
        assertFalse("and they fade 3.5 s after it", has(next))
        compose.onNodeWithTag("playerScreenRoot").performTouchInput { down(androidx.compose.ui.geometry.Offset(width * 0.3f, height * 0.3f)); up() }
        wait(1000)
        assertTrue("a tap brings them back", has(next))
        compose.onNodeWithContentDescription(playPause).performTouchInput { down(center) }
        wait(6000)
        assertTrue("held, they stay", has(next))
        compose.onNodeWithContentDescription(playPause).performTouchInput { up() }
        wait(3000)
        assertTrue(has(next))
        wait(1500)
        assertFalse(has(next))
    }

    /** The same call as the Song / Video switch: the video is no longer wanted, and full screen closes. */
    @Test fun backToTheSongTurnsTheVideoOff() {
        c.player.testPlayer = null
        val service = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val svc = service.get()
            c.player.attach(svc)
            svc.player.setMediaItems(listOf(songs[1].toMediaItem("v0000000000")), 0, 0)
            svc.videoWanted = true
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            c.player.refreshForTest()
            show()
            assertTrue(has(exitFull))
            compose.onNodeWithContentDescription(backToSong).performClick()
            compose.waitForIdle()
            assertFalse("the video is off", svc.videoWanted)
            assertEquals(null, svc.player.currentMediaItem?.videoModeId)
            assertFalse("and full screen is closed", has(exitFull))
        } finally {
            c.player.detach()
            runCatching { service.destroy() }
            PlaybackServices.running = null
        }
    }
}
