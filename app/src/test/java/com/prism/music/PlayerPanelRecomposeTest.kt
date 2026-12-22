package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 (player1-C2): the cover shrinking into the header moves and fades the player; it doesn't compose it again. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class PlayerPanelRecomposeTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(app).build()
        c.player.testPlayer = player
        val song = Song(id = "s0000000001", title = "Midnight Drive", artists = listOf(ArtistRef("The Cruisers")), durationSec = 210)
        c.player.playQueue(listOf(song), 0, QueueSource(QueueKind.ALBUM, "Night Album"))
        c.player.refreshForTest()
    }

    @After fun tearDown() {
        Composer.setTracer(null)
        c.player.testPlayer = null
        player.release()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    @Test fun openingTheQueueDoesNotComposeThePlayerEveryFrame() {
        val phone = WindowLayout(412, 915, landscape = false)
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            PrismTheme(c.settings.current, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalWindowLayout provides phone) {
                    Box(Modifier.fillMaxSize()) { NowPlayingScreen(onCollapse = {}) }
                }
            }
        }
        compose.waitForIdle()
        // Each composable of the player's own function (its body and its lambdas), by how often it ran.
        val runs = HashMap<String, Int>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if ("NowPlayingScreen" in info) runs.merge(info, 1, Int::plus)
            }
            override fun traceEventEnd() {}
            override fun isTraceInProgress() = true
        })
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(app.getString(R.string.up_next)).performClick()
        // Well past the shrink and the fades, a frame at a time: some forty frames.
        repeat(45) { compose.mainClock.advanceTimeByFrame() }
        Composer.setTracer(null)
        val most = runs.values.maxOrNull() ?: 0
        assertTrue("nothing traced", most > 0)
        assertTrue("composed $most times while the queue opened: $runs", most <= 10)
    }
}
