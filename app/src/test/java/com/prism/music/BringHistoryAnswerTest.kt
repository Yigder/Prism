package com.prism.music

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.imports.HistoryImports
import com.prism.music.data.imports.ImportSource
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.BringHistoryScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Bring your history: a file that can't be read says so where it is seen, not below the screen's foot. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi", application = android.app.Application::class)
class BringHistoryAnswerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private val file by lazy { File(RuntimeEnvironment.getApplication().cacheDir, "no-backup.m3u8").apply { writeText("#EXTM3U\n/music/one.mp3\n") } }

    @After fun close() { file.delete(); made.closeAfterTest() }

    private fun wrongFile(fontScale: Float) {
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalDensity provides Density(d.density, fontScale)) {
                PrismTheme(AppSettings(), artworkColor = null) { Box(Modifier.fillMaxSize()) { BringHistoryScreen(80.dp) } }
            }
        }
        compose.waitForIdle()
        c.imports.picked.value = HistoryImports.Picked(ImportSource.CLIENT, listOf(Uri.fromFile(file)))
        val said = tr(R.string.imp_client_cant_read)
        compose.waitUntil(10_000) { compose.onAllNodesWithText(said).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText(said).assertIsDisplayed()
        val foot = compose.onNodeWithText(said).fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("above the bar at the foot: $foot", foot <= with(compose.density) { 560.dp.toPx() })
    }

    @Test fun itIsSeenOnASmallPhone() = wrongFile(1f)
    @Test fun itIsSeenAtTheLargestText() = wrongFile(2f)
}
