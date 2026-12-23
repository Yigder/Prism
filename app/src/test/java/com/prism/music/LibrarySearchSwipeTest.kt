package com.prism.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.LibrarySearchScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** I459 (#903): a song among the library search's results swipes to the queue, unless "Swipe song rows to queue" is off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class LibrarySearchSwipeTest {
    @get:Rule val compose = createComposeRule()
    private val c get() = ApplicationProvider.getApplicationContext<PrismApp>().container
    private lateinit var player: ExoPlayer

    @Before fun setUp() {
        player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()
        c.player.testPlayer = player
        runBlocking {
            c.db.songs().upsert(Song("lib_swipe", "Swipeable Library Song", durationSec = 200).toEntity())
            c.db.songs().setLiked("lib_swipe", true, System.currentTimeMillis())
        }
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        player.release()
    }

    /** Swipes the result leftwards (add to queue), ending off the row, and returns what the player holds. */
    private fun swipeResult(rowSwipes: Boolean): List<String> {
        val settings = AppSettings().let { it.copy(behavior = it.behavior.copy(rowSwipes = rowSwipes)) }
        var density = Density(1f)
        compose.setContent {
            PrismTheme(settings, artworkColor = null) {
                density = LocalDensity.current
                val nav = rememberNavController()
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides remember(nav) { Navigator(nav, {}) }) {
                    LibrarySearchScreen("Swipeable", 0.dp)
                }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Swipeable Library Song").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val far = with(density) { 300.dp.toPx() }
        compose.onNodeWithText("Swipeable Library Song").performTouchInput {
            down(Offset(centerX, centerY))
            moveBy(Offset(-viewConfiguration.touchSlop - 1f, 0f))
            repeat(10) { moveBy(Offset(-far / 10, 0f)) }
            up()
        }
        compose.waitForIdle()
        return (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
    }

    @Test fun aSwipeQueuesTheSong() = assertEquals(listOf("lib_swipe"), swipeResult(rowSwipes = true))

    @Test fun offItQueuesNothing() = assertEquals(emptyList<String>(), swipeResult(rowSwipes = false))
}
