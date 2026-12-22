package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.player.PlayerScrubber
import com.prism.music.ui.player.TransportRow
import com.prism.music.ui.player.formatTime
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The progress bar fills and seeks left to right in every language, but in right-to-left ones its times were mirrored
 * (time played stood under the bar's end) and so were Previous and Next, whose glyphs don't turn round. Pictures of
 * both directions go to build/player-rtl.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class PlayerRtlTest {
    @get:Rule val compose = createComposeRule()
    private val c get() = ApplicationProvider.getApplicationContext<PrismApp>().container

    private fun walk(name: String) {
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c) {
                PrismTheme(AppSettings(showTrackLength = false), artworkColor = null) {
                    Column(Modifier.background(Color(0xFF14141C)).padding(30.dp).testTag("page")) {
                        PlayerScrubber(60_000, 200_000)
                        TransportRow(isPlaying = true, isLoading = false, previousEnabled = true, nextEnabled = true)
                    }
                }
            }
        }
        compose.waitForIdle()
        val dir = File("build/player-rtl").apply { mkdirs() }
        val shot: Bitmap = compose.onNodeWithTag("page").captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fun left(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot().left
        assertTrue("$name: time played under the bar's start", left(formatTime(60_000)) < left("−" + formatTime(140_000)))
        fun button(id: Int) = compose.onNodeWithContentDescription(tr(id), useUnmergedTree = true).getBoundsInRoot().left
        assertTrue("$name: Previous before Next", button(R.string.widget_previous) < button(R.string.widget_next))
    }

    @Test fun english() = walk("english")

    @Config(qualifiers = "+ar-ldrtl")
    @Test fun arabic() = walk("arabic")
}
