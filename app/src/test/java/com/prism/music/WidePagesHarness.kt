package com.prism.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpRect
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.rememberWindowLayout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment

/** 1.9.2 S5 (#895): one page drawn on its own in the test's window, with the listener's Phone/Tablet choice. */
abstract class WidePagesHarness {
    @get:Rule val compose = createComposeRule()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    protected val c by made
    @After fun close() = made.closeAfterTest()

    /** Home asks WorkManager about its background jobs, which the test's plain Application doesn't start. */
    @Before fun work() {
        val app = RuntimeEnvironment.getApplication()
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
    }

    /** [settings] null: the app's own, as kept. */
    protected fun show(choice: LayoutChoice = LayoutChoice.AUTOMATIC, settings: AppSettings? = null, page: @Composable () -> Unit) {
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            val kept by c.settings.stored.collectAsState()
            val s = settings ?: kept
            PrismTheme(s, artworkColor = null) {
                CompositionLocalProvider(
                    LocalContainer provides c,
                    LocalNavigator provides nav,
                    LocalAppSettings provides s,
                    LocalWindowLayout provides rememberWindowLayout(choice),
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { page() }
                }
            }
        }
        compose.waitForIdle()
    }

    protected fun song(id: String, title: String) = Song(id, title, listOf(ArtistRef("Mira Vale")), durationSec = 200)

    /** Liked songs "Song 0001" onwards, the first one liked last, so it's first in the list. */
    protected fun like(count: Int) = runBlocking {
        for (i in 1..count) {
            val s = song("s$i", "Song %04d".format(i))
            c.db.songs().upsert(s.toEntity())
            c.db.songs().setLiked(s.id, true, 1_000_000_000L - i)
        }
    }

    protected fun waitForText(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    protected fun bounds(text: String): DpRect = compose.onAllNodes(hasText(text))[0].getBoundsInRoot()
}
