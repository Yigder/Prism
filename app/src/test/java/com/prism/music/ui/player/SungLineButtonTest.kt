package com.prism.music.ui.player

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.prism.music.AppContainer
import com.prism.music.closeAfterTest
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.Lyrics
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LyricsSource
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #764: scrolled away from the sung line while paused, a small button brings it back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi", application = Application::class)
class SungLineButtonTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made

    @After fun close() { made.closeAfterTest() }

    private val back = "Back to the line being sung"

    @Test fun scrolledAwayWhilePausedTheButtonBringsTheLineBack() = back(controlsOpen = true)

    /** The strip at the foot that brings the controls back lay over the button: the first tap only did that. */
    @Test fun withTheControlsHiddenTheFirstTapBringsTheLineBackToo() = back(controlsOpen = false)

    private fun back(controlsOpen: Boolean) {
        val song = Song("sungline01", "My Song", listOf(ArtistRef("Me")), null, 200)
        // The clock stands at 0, so the first line is the sung one.
        val state = LyricsState(c.lyrics, song, c.scope).apply {
            lyrics = Lyrics(LyricsSource.LRCLIB, false, List(60) { LyricLine(it * 3000L, "Line number $it") })
            source = LyricsSource.LRCLIB
            loading = false
        }
        compose.setContent {
            PrismTheme(AppSettings(), artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c) {
                    LyricsPanel(state, isPlaying = false, controlsOpen = controlsOpen, onRevealControls = {}, onHideControls = {}, modifier = Modifier.fillMaxSize())
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(back).assertDoesNotExist()

        // From the middle: the foot has a strip of its own while the controls are hidden.
        repeat(4) { compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp(startY = height * 0.6f, endY = height * 0.1f) } }
        compose.waitForIdle()
        compose.onNodeWithText("Line number 0").assertDoesNotExist()

        compose.onNodeWithContentDescription(back).assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Line number 0").assertIsDisplayed()
        compose.onNodeWithContentDescription(back).assertDoesNotExist()
    }
}
