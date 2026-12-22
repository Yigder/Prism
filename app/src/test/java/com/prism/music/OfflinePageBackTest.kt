package com.prism.music

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.ArtistScreen
import com.prism.music.ui.screens.CollectionScreen
import com.prism.music.ui.screens.CollectionType
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A page that couldn't load still has its Back button (1.9.2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = Application::class)
class OfflinePageBackTest {
    @get:Rule val compose = createComposeRule()

    private val made = lazy {
        val app = RuntimeEnvironment.getApplication()
        online(app)
        AppContainer(app)
    }
    private val c by made
    @org.junit.After fun close() = made.closeAfterTest()

    private fun backFrom(page: @androidx.compose.runtime.Composable () -> Unit) {
        val yt = FakeYouTube { _, _ -> 500 to "{}" }
        AppContainer::class.java.getDeclaredField("ytm").apply { isAccessible = true }.set(c, yt.ytm)
        lateinit var controller: NavHostController
        compose.setContent {
            controller = rememberNavController()
            val nav = Navigator(controller, openPlayer = {})
            CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    NavHost(controller, "home") { composable("home") {}; composable("page") { page() } }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { controller.navigate("page") }
        val retry = tr(R.string.try_again)
        val until = System.currentTimeMillis() + 10_000
        while (compose.onAllNodes(androidx.compose.ui.test.hasText(retry)).fetchSemanticsNodes().isEmpty()) {
            assertTrue("the error page came up", System.currentTimeMillis() < until)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(10)
        }
        compose.onNode(hasContentDescription(tr(R.string.back))).performClick()
        compose.waitForIdle()
        assertEquals("home", controller.currentDestination?.route)
    }

    @Test fun albumPage() = backFrom { CollectionScreen(CollectionType.ALBUM, "MPREb_madeup", null, 0.dp) }

    @Test fun artistPage() = backFrom { ArtistScreen("UCmadeup", 0.dp) }
}
