package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.Descriptions
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.player.PlayerOptionsSheet
import com.prism.music.ui.player.askDescription
import com.prism.music.ui.player.chapterLineDraws
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** #168: the chapter playing by the seek bar, the list a tap opens, and the ⋯ menu's row; nothing for ordinary songs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
class ChapterPlayerTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private lateinit var player: ExoPlayer
    private val asked = mutableListOf<String>()
    private var real = askDescription
    private val set = Song("vset0000001", "Summer set, the whole evening", listOf(ArtistRef("A DJ")), durationSec = 3600)
    private val list = "0:00 Warm up\n12:30 Sunset on the roof with a very long chapter name that goes on\n41:00 Encore"

    @Before fun setUp() {
        Descriptions.clear()
        real = askDescription
        askDescription = { _, id -> asked += id; list }
        runBlocking { c.settings.editNow { it.clear() } }
        // Canvas asks its one question over the player otherwise.
        c.settings.setCanvasUseVideos(false)
        runBlocking { kotlinx.coroutines.withTimeout(10_000) { while (!c.settings.canvasVideosAnswered) kotlinx.coroutines.delay(10) } }
        player = ExoPlayer.Builder(app).build()
        c.player.testPlayer = player
    }

    @After fun tearDown() {
        askDescription = real
        c.player.testPlayer = null
        player.release()
        Descriptions.clear()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun play(song: Song) {
        c.player.playQueue(listOf(song), 0, QueueSource(QueueKind.LIBRARY, "Songs"))
        c.player.refreshForTest()
    }

    private fun content(body: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            PrismTheme(c.settings.current, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalWindowLayout provides WindowLayout(412, 892, false)) {
                    Box(Modifier.fillMaxSize()) { body() }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun show() = content { NowPlayingScreen(onCollapse = {}) }
    private fun lines() = compose.onAllNodes(hasTestTag("chapterLine")).fetchSemanticsNodes()
    private fun said() = lines().single().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
    private fun tick(ms: Long = 1000) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
    private fun at(ms: Long) { compose.runOnUiThread { player.seekTo(ms) }; tick() }
    private fun named(chapter: String) = app.getString(R.string.chapter_named, chapter)

    private fun picture(name: String) {
        val roots = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
        val views = roots.map { (it.root as androidx.compose.ui.platform.ViewRootForTest).view.rootView }
        val bitmap = android.graphics.Bitmap.createBitmap(views[0].width, views[0].height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val canvas = android.graphics.Canvas(bitmap)
            views.forEachIndexed { i, v ->
                canvas.save()
                // A sheet's window sits at the bottom of the screen.
                if (i > 0) { canvas.drawColor(0x99000000.toInt()); canvas.translate(0f, (bitmap.height - v.height).toFloat()) }
                v.draw(canvas)
                canvas.restore()
            }
        }
        val dir = File("build/design-previews").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun theLineFollowsThePlayheadAndATapInTheListGoesThere() {
        Descriptions.put(set.id, list)
        play(set)
        show()
        assertEquals(named("Warm up"), said())
        picture("t6-player")
        at(13 * 60_000L)
        assertTrue(said().startsWith(named("Sunset on the roof")))
        compose.onNodeWithTag("chapterLine").performClick()
        tick()
        compose.onNodeWithText("Encore").assertExists()
        compose.onNodeWithText("41:00").assertExists()
        picture("t6-sheet")
        compose.onNodeWithText("Encore").performClick()
        tick()
        assertEquals(41 * 60_000L, player.currentPosition)
        assertEquals(named("Encore"), said())
        assertEquals("nothing asked: the description was already here", emptyList<String>(), asked)
    }

    @Test fun theLineIsNotDrawnAgainEachTick() {
        Descriptions.put(set.id, list)
        play(set)
        show()
        at(60_000)
        val drawn = chapterLineDraws
        for (i in 1..8) at(60_000 + i * 5_000L)
        assertEquals(drawn, chapterLineDraws)
        at(42 * 60_000L)
        assertTrue(chapterLineDraws > drawn)
    }

    @Test fun nothingForASongOrAVideoWithoutChapters() {
        val song = Song("s0000000001", "An ordinary song", listOf(ArtistRef("Someone")), durationSec = 200)
        Descriptions.put(song.id, "0:00 a\n1:00 b\n2:00 c")
        play(song)
        show()
        tick(10_000)
        assertEquals(0, lines().size)
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun aLongVideoNeverSeenIsAskedForOnce() {
        play(set)
        show()
        assertEquals(0, lines().size)
        tick(5_000)
        compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); lines().isNotEmpty() }
        tick(20_000)
        assertEquals(listOf(set.id), asked)
    }

    @Test fun notAskedInPerformanceMode() {
        c.settings.setPerformanceMode(true)
        runBlocking { kotlinx.coroutines.withTimeout(10_000) { while (!c.settings.current.performanceMode) kotlinx.coroutines.delay(10) } }
        play(set.copy(id = "vset0000002"))
        show()
        tick(20_000)
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun aYouTubeEpisodeHasThemAndTheMenuRowOpensTheSameList() {
        val episode = Song("vepi0000001", "Episode 4", listOf(ArtistRef("A Show")), durationSec = 3600, isEpisode = true)
        Descriptions.put(episode.id, list)
        play(episode)
        content { PlayerOptionsSheet(episode, false, false, false, {}, {}, {}, onToggleStats = {}, onSleepTimer = {}, onCollapse = {}, onDismiss = {}) }
        compose.onNodeWithText(app.getString(R.string.chapters)).performScrollTo().performClick()
        tick()
        compose.onNodeWithText("Encore").performClick()
        tick()
        assertEquals(41 * 60_000L, player.currentPosition)
    }

    @Test fun theMenuHasNoRowWithoutChapters() {
        play(set)
        Descriptions.put(set.id, "No list here.")
        content { PlayerOptionsSheet(set, false, false, false, {}, {}, {}, onToggleStats = {}, onSleepTimer = {}, onCollapse = {}, onDismiss = {}) }
        assertEquals(0, compose.onAllNodes(hasText(app.getString(R.string.chapters))).fetchSemanticsNodes().size)
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun onASmallScreenTheLineIsOneLineInsideTheScreen() {
        Descriptions.put(set.id, list)
        play(set)
        show()
        at(13 * 60_000L)
        for (node in lines()) {
            val b = node.boundsInRoot
            assertTrue("inside the screen: $b", b.left >= 0 && b.right <= 640 && b.height <= 80)
        }
        picture("t6-small")
    }
}
