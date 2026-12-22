package com.prism.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpRect
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.db.LyricsEntity
import com.prism.music.data.prefs.LyricsSource
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.PlayerGesture
import com.prism.music.data.prefs.PlayerPart
import com.prism.music.data.prefs.TransportStyle
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 S3 (#366, #479): the two-pane player in landscape. Its cover takes the listener's own gestures, as the upright
 * one does (before: a fixed sideways swipe and a double tap), and is larger, with the title beside or under it in full.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class WideCoverTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer
    private var closed = 0

    /** A made-up cover, drawn here: no network and no real album art. */
    private val cover: String by lazy {
        val f = File(app.cacheDir, "wide-cover.png")
        val bmp = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 900f, 900f, intArrayOf(0xFF2A1459.toInt(), 0xFFD6437A.toInt(), 0xFFF5A742.toInt()), null, Shader.TileMode.CLAMP)
        }
        Canvas(bmp).apply {
            drawRect(0f, 0f, 900f, 900f, paint)
            paint.shader = null
            paint.color = 0xFFFFE9B0.toInt(); drawCircle(600f, 330f, 150f, paint)
            paint.color = 0xFF1C7C8C.toInt(); drawCircle(140f, 940f, 420f, paint)
            paint.color = 0xFF0E2E4A.toInt(); drawCircle(760f, 1020f, 390f, paint)
        }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        "file://${f.absolutePath.replace('\\', '/').let { if (it.startsWith("/")) it else "/$it" }}"
    }

    private var long = false
    private fun song(n: Int) = Song(
        "w000000000$n",
        if (long) "Everything Everywhere We Ever Wanted to Be (Extended Midnight Version) [2024 Remaster]" else listOf("Paper Lanterns", "Northern Lights", "Slow Light")[n],
        listOf(ArtistRef("Ava Lune")), durationSec = 245, thumbnail = cover,
    )

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(app).build()
        c.player.testPlayer = player
    }

    @After fun tearDown() {
        c.player.testPlayer = null
        player.release()
        runBlocking {
            (0..2).forEach { if (liked("w000000000$it")) c.library.toggleLike(song(it)) }
            c.settings.editNow { it.clear() }
        }
    }

    private fun liked(id: String) = id in c.library.likedIds.value

    private fun settled(until: (AppSettings) -> Boolean) = runBlocking { withTimeout(10_000) { c.settings.flow.first(until) } }

    private fun play() {
        val songs = (0..2).map(::song)
        runBlocking {
            val lines = (0..24).joinToString("\n") { "[00:%02d.00]%s".format(it * 2, listOf("We lit the paper lanterns", "and let the river take them", "one by one into the dark", "I still see them glowing")[it % 4]) }
            songs.forEach { c.db.lyrics().put(LyricsEntity(it.id, LyricsSource.LRCLIB.name, true, lines, System.currentTimeMillis())) }
        }
        c.player.playQueue(songs, 1, QueueSource(QueueKind.LIBRARY, "Songs"))
        c.player.refreshForTest()
    }

    private fun show(window: WindowLayout = WindowLayout(915, 412, true)) {
        play()
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            val s = c.settings.flow.collectAsStateValue()
            PrismTheme(s, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalWindowLayout provides window) {
                    Box(Modifier.fillMaxSize().testTag("playerScreenRoot")) { NowPlayingScreen(onCollapse = { closed++ }) }
                }
            }
        }
        settle()
    }

    private fun settle() {
        repeat(12) {
            Thread.sleep(40)
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
        }
    }

    // ---------------- The cover's gestures (S3a)

    private fun gesture(which: String, g: PlayerGesture) {
        c.settings.setGesture(which, g)
        settled { s ->
            with(s.gestures) { mapOf("cover_tap" to coverTap, "cover_double_tap" to coverDoubleTap, "cover_long_press" to coverLongPress, "cover_swipe_left" to coverSwipeLeft, "cover_swipe_right" to coverSwipeRight, "cover_swipe_up" to coverSwipeUp)[which] == g }
        }
    }

    private fun onCover(act: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("wideCover", useUnmergedTree = true).performTouchInput(act)
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        c.player.refreshForTest()
        settle()
    }

    private val current get() = c.player.currentSong.value?.id

    @Test fun aTapDoesWhatsSet() {
        gesture("cover_tap", PlayerGesture.PLAY_PAUSE)
        show()
        compose.runOnUiThread { player.pause() }
        c.player.refreshForTest()
        settle()
        onCover { click() }
        assertTrue("a tap on the cover plays or pauses", player.playWhenReady)
    }

    @Test fun aDoubleTapDoesWhatsSetForTheSongShowing() {
        gesture("cover_double_tap", PlayerGesture.LIKE)
        show()
        onCover { doubleClick() }
        assertTrue("the song is liked", liked("w0000000001"))
        compose.runOnUiThread { c.player.next() }
        c.player.refreshForTest()
        settle()
        onCover { doubleClick() }
        assertTrue("and after a skip the new one, not the first", liked("w0000000002") && liked("w0000000001"))
    }

    @Test fun aLongPressDoesWhatsSet() {
        gesture("cover_long_press", PlayerGesture.LIKE)
        show()
        onCover { longClick() }
        assertTrue(liked("w0000000001"))
    }

    @Test fun theSwipesDoWhatsSet() {
        gesture("cover_swipe_left", PlayerGesture.LIKE)
        gesture("cover_swipe_right", PlayerGesture.NONE)
        show()
        onCover { swipeRight(left, right) }
        assertEquals("Nothing set to the right: the song stays", "w0000000001", current)
        onCover { swipeLeft(right, left) }
        assertEquals("the song stays: left likes it", "w0000000001", current)
        assertTrue(liked("w0000000001"))
    }

    @Test fun theDefaultSwipesStillSkip() {
        show()
        onCover { swipeLeft(right, left) }
        assertEquals("w0000000002", current)
    }

    @Test fun aSwipeUpDoesWhatsSetAndASwipeDownCloses() {
        gesture("cover_swipe_up", PlayerGesture.LIKE)
        show()
        onCover { swipeUp(bottom, top) }
        assertTrue("swipe up", liked("w0000000001"))
        onCover { swipeDown(top, top + 600f) }
        assertEquals("swipe down closes the player", 1, closed)
    }
}

@androidx.compose.runtime.Composable
private fun kotlinx.coroutines.flow.StateFlow<AppSettings>.collectAsStateValue(): AppSettings {
    val s = collectAsState()
    return s.value
}
