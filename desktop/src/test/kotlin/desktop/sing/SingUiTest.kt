package desktop.sing

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.prism.music.R
import com.prism.music.playback.sing.Separation
import com.prism.music.tr
import desktop.ui.PrismDesktopShell
import desktop.ui.debug.FakePlayer
import desktop.ui.state.SearchSections
import desktop.ui.state.SearchSource
import desktop.ui.theme.PrismDesktopTheme
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Sing's window on the desktop (the phone's Sing sheet): before the model is here it shows the download's size and
 * nothing is downloaded until asked; once it is, Sing turns on and off, and the key moves while it's on. In the full
 * player it opens from the button under the lyrics. Nothing plays and nothing is downloaded here.
 */
class SingUiTest {
    @get:Rule val rule = createComposeRule()
    private val dir: File = Files.createTempDirectory("sing-ui").toFile()
    private val made = ArrayList<DesktopSing>()

    @After fun cleanUp() { made.forEach { it.close() }; dir.deleteRecursively() }

    private fun node(tag: String): SemanticsNodeInteraction = rule.onNodeWithTag(tag, useUnmergedTree = true)
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** A model that isn't here, and (with [ready]) networks that say they are, without loading anything. */
    private fun parts(ready: Boolean): SingParts {
        val networks = object : SingNetworks {
            override val available = ready
            override fun load(way: Separation) = Networks(null, null, null)
            override fun close() {}
        }
        val sing = DesktopSing(dir, SingTestAudio.FakeAudio { SingTestAudio.mixed(48_000) }, networks).also { made += it }
        // An address nothing answers: a click on Download would fail, never reach the internet.
        return SingParts(sing, SingModel(dir, OkHttpClient(), base = "http://127.0.0.1:9"))
    }

    /** While lyric lines are picked, their bar is at the bottom of the lyrics: the Sing button lay over its Cancel. */
    @Test fun theSingButtonGivesWayWhileLinesArePicked() {
        val p = parts(ready = true)
        val start = com.prism.music.data.prefs.AppSettings()
        val s = start.copy(lyrics = start.lyrics.copy(singButton = true))
        val lines = listOf(com.prism.music.data.lyrics.LyricLine(1_000L, "First made-up line"), com.prism.music.data.lyrics.LyricLine(8_000L, "Second made-up line"))
        val lyrics = com.prism.music.data.lyrics.Lyrics(source = com.prism.music.data.prefs.LyricsSource.LRCLIB, synced = true, lines = lines)
        val player = desktop.ui.debug.FakePlayer(desktop.player.PlayerState(queue = listOf(SingTestAudio.song()), index = 0, playing = false, positionMs = 1_000L, durationMs = 60_000L))
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalSing provides p) {
                PrismDesktopTheme(settings = s) {
                    desktop.ui.PrismDesktopShell(
                        player = player, searchSource = desktop.ui.state.SearchSource { desktop.ui.state.SearchSections() },
                        lyricsLoader = desktop.ui.lyrics.LyricsLoader { lyrics }, initialFullPlayerOpen = true,
                    )
                }
            }
        }
        rule.waitForIdle()
        assertTrue(exists(SingTags.BUTTON))
        rule.onNodeWithText("Second made-up line").performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(exists("lyric_pick_cancel"))
        assertTrue("nothing over Cancel", !exists(SingTags.BUTTON))
        node("lyric_pick_cancel").performClick()
        rule.waitForIdle()
        assertTrue(exists(SingTags.BUTTON) && !exists("lyric_pick_cancel"))
    }

    @Test fun beforeTheDownloadItsSizeIsShownAndNothingIsFetched() {
        val p = parts(ready = false)
        rule.setContent { PrismDesktopTheme { SingDialog(p, SingTestAudio.song()) {} } }
        rule.waitForIdle()
        node(SingTags.SIZE).assertTextContains(tr(R.string.d_mb_download_mb_on_this_computer, 36, 39), substring = true)
        assertTrue(exists(SingTags.DOWNLOAD))
        assertFalse("no switch before the download", exists(SingTags.SWITCH))
        assertEquals("nothing downloaded", SingModel.State.Missing, p.model.state.value)
        assertFalse(p.model.dir.exists())
    }

    @Test fun onceReadySingTurnsOnAndTheKeyMoves() {
        val p = parts(ready = true)
        rule.setContent { PrismDesktopTheme { SingDialog(p, SingTestAudio.song()) {} } }
        rule.waitForIdle()
        node(SingTags.STATUS).assertTextContains(tr(R.string.off_the_song_plays_as_it))
        node(SingTags.KEY_UP).assertIsNotEnabled()
        node(SingTags.SWITCH).performClick()
        rule.waitForIdle()
        assertTrue(p.sing.onNow)
        node(SingTags.KEY_UP).assertIsEnabled().performClick()
        node(SingTags.KEY_UP).performClick()
        rule.waitForIdle()
        assertEquals(2, p.sing.semitones.value)
        node(SingTags.KEY).assertTextContains("+2")
        node(SingTags.SWITCH).performClick()
        rule.waitForIdle()
        assertFalse(p.sing.onNow)
    }

    @Test fun theFullPlayerOpensSingFromTheButtonUnderTheLyrics() {
        val p = parts(ready = true)
        val player = FakePlayer().apply { playQueue(listOf(SingTestAudio.song()), 0) }
        rule.setContent {
            CompositionLocalProvider(LocalSing provides p) {
                PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = SearchSource { SearchSections() }) }
            }
        }
        rule.waitForIdle()
        node("player_bar_cover").performClick()
        rule.waitForIdle()
        node(SingTags.BUTTON).performClick()
        rule.waitForIdle()
        assertTrue("Sing's window", exists(SingTags.DIALOG))
    }

    @Test fun withoutSingNothingOffersIt() {
        val player = FakePlayer().apply { playQueue(listOf(SingTestAudio.song()), 0) }
        rule.setContent { PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = SearchSource { SearchSections() }) } }
        rule.waitForIdle()
        node("player_bar_cover").performClick()
        rule.waitForIdle()
        assertFalse(exists(SingTags.BUTTON))
    }
}
