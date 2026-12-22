package com.prism.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.components.PlaylistPicker
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Add to playlist" offers the account's own playlists before other people's, which stay offered (collaborative ones). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h2000dp-xhdpi", application = android.app.Application::class)
class PlaylistPickOwnFirstTest {
    @get:Rule val compose = createComposeRule()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val container by made

    @org.junit.After fun close() = made.closeAfterTest()

    @Test fun ownPlaylistsComeFirst() {
        kotlinx.coroutines.runBlocking { container.settings.saveAccount("SAPISID=made-up; __Secure-3PAPISID=made-up", "visitor", "user||") }
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            CompositionLocalProvider(LocalContainer provides container, LocalNavigator provides nav) {
                PrismTheme(AppSettings(), artworkColor = null) { PlaylistPicker(Song(id = "dQw4w9WgXcQ", title = "A song")) {} }
            }
        }
        compose.waitForIdle()
        container.library.playlists.value = listOf(
            PlaylistItem("VLPLtheirs", "Their picks", "", null),
            PlaylistItem("VLPLmine", "My own", "", null, owned = true),
        )
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("pick:VLPLtheirs"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        fun top(id: String) = compose.onNodeWithTag("pick:$id", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("VLPLmine") < top("VLPLtheirs"))
    }
}
