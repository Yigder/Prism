package com.prism.music

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.player.SingButton
import com.prism.music.ui.player.SingUi
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.9.2: Sing's button gone while its slider is held (the next song can't be sung) lets go of it: it stayed "held", and the word under the bar with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp", application = Application::class)
class SingButtonHeldTest {
    @get:Rule val compose = createComposeRule()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    @After fun close() { TestHooks.singEngineFails = false; SingUi.holding = false; SingUi.quiet(); made.closeAfterTest() }

    private var shown by mutableStateOf(true)

    private fun held() {
        // The engine counts as on the phone, so holding opens the slider and not the download.
        TestHooks.singEngineFails = true
        compose.setContent {
            PrismTheme(AppSettings(), artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c) {
                    Box(Modifier.testTag("spot")) { if (shown) SingButton(Song("s1", "A song", listOf(ArtistRef("Someone")))) {} }
                }
            }
        }
        compose.onNodeWithTag("spot").performTouchInput { down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200); move() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("held", SingUi.holding)
    }

    @Test fun theButtonGoneWhileHeldLetsGo() {
        held()
        shown = false
        compose.waitForIdle()
        assertFalse(SingUi.holding)
    }

    @Test fun lettingGoOfItStillLetsGo() {
        held()
        compose.onNodeWithTag("spot").performTouchInput { up() }
        compose.waitForIdle()
        assertFalse(SingUi.holding)
    }
}
