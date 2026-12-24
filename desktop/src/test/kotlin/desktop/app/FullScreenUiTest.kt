package desktop.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import desktop.player.FileSource
import desktop.player.PlayerState
import desktop.ui.PrismDesktopShell
import desktop.ui.debug.FakePlayer
import desktop.ui.state.SearchSections
import desktop.ui.state.SearchSource
import desktop.ui.theme.PrismDesktopTheme
import desktop.video.LocalMusicVideos
import desktop.video.MusicVideos
import desktop.video.TestMedia
import desktop.video.VideoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Rectangle

/** #901: F11, Esc, the player's menu row and the music video's full screen, on a pretend window. */
@OptIn(ExperimentalTestApi::class)
class FullScreenUiTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun end() = scope.cancel()

    private val start = Rectangle(300, 200, 1200, 760)
    private val screen = Rectangle(0, 0, 1920, 1080)
    private var at = Rectangle(start)
    private val full = FullScreen(now = { Rectangle(at) }, move = { at = it }, screens = { listOf(Screen(screen)) })

    private fun show(player: FakePlayer = FakePlayer.withDemoQueue(), videos: MusicVideos? = null) {
        rule.setContent {
            PrismDesktopTheme {
                CompositionLocalProvider(LocalFullScreen provides full, LocalMusicVideos provides videos) {
                    PrismDesktopShell(player = player, searchSource = SearchSource { SearchSections() }, initialFullPlayerOpen = true)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onNodeWithTag("full_player_view").requestFocus()
        rule.onNodeWithTag("full_player_view").performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun count(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test fun f11FillsTheScreenAndEscLeavesItBeforeThePlayer() {
        show()
        assertEquals(1, count("nav_back"))
        press(Key.F11)
        assertEquals(screen, at)
        assertEquals("the title bar is covered", 0, count("nav_back"))
        press(Key.F11)
        assertEquals(start, at)
        assertEquals(1, count("nav_back"))
        press(Key.F11)
        press(Key.Escape)
        assertEquals(start, at)
        assertEquals("the player stays", 1, count("full_player_view"))
        press(Key.Escape)
        rule.waitUntil(5_000) { count("full_player_view") == 0 }
    }

    @Test fun thePlayersMenuHasTheRow() {
        show()
        rule.onNodeWithTag("full_player_menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("player_menu_full_screen").performClick()
        rule.waitForIdle()
        assertTrue(full.on)
        assertEquals(screen, at)
    }

    @Test fun theVideosFullScreenTakesTheScreenAndEscGivesItBack() {
        val clip = Song("vid1", "Made-up video", isVideo = true)
        val videos = MusicVideos(null, { null }, OkHttpClient(), OkHttpClient(), tmp.root, scope, { AppSettings() })
        videos.opener = { id -> VideoSource.Reader("video $id") { FileSource(TestMedia.mp4) } }
        videos.follow(clip)
        show(FakePlayer(PlayerState(queue = listOf(clip), index = 0)), videos)
        rule.runOnIdle { videos.show(MusicVideos.Where.FULL_WINDOW) }
        rule.waitUntil(15_000) { count(desktop.video.MusicVideoTags.FULL_WINDOW) == 1 }
        rule.waitForIdle()
        assertEquals(screen, at)
        rule.onNodeWithTag(desktop.video.MusicVideoTags.FULL_WINDOW).performKeyInput { pressKey(Key.Escape) }
        rule.waitForIdle()
        assertEquals(MusicVideos.Where.PLAYER, videos.where.value)
        assertEquals(start, at)
        assertFalse(full.on)
        assertEquals(1, count("full_player_view"))
    }
}
