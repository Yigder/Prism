package com.prism.music

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.playback.LoopBounds
import com.prism.music.playback.toMediaItem
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.LoopEditor
import com.prism.music.ui.player.LoopSheet
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.player.PlayerOptionsSheet
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * "Loop a part" (1.9.2): the bounds, and on a real player playing silence: the way back at the end, what ends the loop,
 * what it holds off (the next song, a crossfade, the sleep timer's song count) and the player's tag and sheet.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class LoopPartTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private val connection get() = c.player
    private val loop get() = connection.loop
    private lateinit var player: ExoPlayer
    private var casting = false
    private val session = MutableStateFlow(false)
    private var transitions = 0
    private val heard = ArrayList<String>()

    private fun song(n: Int, live: Boolean = false) =
        Song("loop000000$n", listOf("Paper Lanterns", "Night Bus Home", "Salt and Cedar")[n], listOf(ArtistRef("The Made Ups")), durationSec = 20, isLive = live)

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        c.settings.setCanvasUseVideos(false)
        runBlocking { kotlinx.coroutines.withTimeout(10_000) { while (!c.settings.canvasVideosAnswered) kotlinx.coroutines.delay(10) } }
        val quiet = object : NoSampleRenderer() {
            override fun getName() = "none"
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) = Unit
        }
        val silence = object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = this
            override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = this
            override fun getSupportedTypes() = intArrayOf(androidx.media3.common.C.CONTENT_TYPE_OTHER)
            override fun createMediaSource(item: MediaItem): MediaSource = SilenceMediaSource(20_000_000).apply { updateMediaItem(item) }
        }
        player = ExoPlayer.Builder(app, { _, _, _, _, _ -> arrayOf<Renderer>(quiet) }, silence).build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { transitions++ }
        })
        connection.testPlayer = player
        casting = false
        session.value = false
        loop.casting = { casting }
        loop.inSession = { session.value }
        loop.sessions = { session }
        CoroutineScope(Dispatchers.Main).launch { connection.errors.collect { heard += it } }
    }

    @After fun tearDown() {
        loop.end()
        LoopEditor.open = false
        connection.setSleepTimer(0)
        connection.setSleepEndOfSong(false)
        connection.testPlayer = null
        player.release()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun idle(ms: Long = 10) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Waits on the real player's own thread too. */
    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000L
        while (!done()) {
            assertTrue("never: $what (at ${player.currentPosition} ms)", System.nanoTime() < end)
            idle(); Thread.sleep(2)
        }
    }

    private fun play(vararg songs: Song = arrayOf(song(0), song(1)), from: Long = 0, speed: Float = 1f) {
        player.setMediaItems(songs.map { it.toMediaItem() }, 0, from)
        player.setPlaybackSpeed(speed)
        player.prepare()
        player.play()
        until("ready") { player.playbackState == Player.STATE_READY }
        connection.refreshForTest()
        transitions = 0
    }

    // ------------------------------------------------------------ Bounds

    @Test fun theTwoEndsStayThreeSecondsApartAndInTheSong() {
        assertEquals(10_000L to 13_000L, LoopBounds.withStart(10_000, 11_000, 60_000))
        assertEquals("the end can't pass the song's", 57_000L to 60_000L, LoopBounds.withStart(59_000, 20_000, 60_000))
        assertEquals(2_000L to 5_000L, LoopBounds.withEnd(4_000, 5_000, 60_000))
        assertEquals(0L to 3_000L, LoopBounds.withEnd(40_000, 0, 60_000))
        assertEquals(0L to 60_000L, LoopBounds.clamp(-5_000, 90_000, 60_000))
        assertEquals(30_000L to 45_000L, LoopBounds.first(30_000, 60_000))
        assertEquals("near the end", 57_000L to 60_000L, LoopBounds.first(59_500, 60_000))
        assertFalse(LoopBounds.possible(2_999))
        assertTrue(LoopBounds.possible(3_000))
    }

    // ------------------------------------------------------------ Looping

    @Test fun itGoesBackAtTheEndWithoutANewSong() {
        play(speed = 4f)
        assertTrue(loop.set(2_000, 6_000))
        assertTrue(player.pauseAtEndOfMediaItems)
        var rounds = 0
        var last = 0L
        until("round three times") {
            val at = player.currentPosition
            if (at < last - 1_000) rounds++
            last = at
            assertTrue("past the end: $at", at < 8_000)
            rounds >= 3
        }
        assertEquals("no new play and no skip", 0, transitions)
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(loop.on)
        loop.end()
        assertFalse("crossfade and the next song come back", player.pauseAtEndOfMediaItems)
        until("on past the loop's end") { player.currentPosition > 8_000 }
    }

    @Test fun aLoopToTheVeryEndNeverMovesOn() {
        play(from = 15_000, speed = 4f)
        assertTrue(loop.set(15_000, 20_000))
        var rounds = 0
        var last = 0L
        until("round twice") {
            val at = player.currentPosition
            if (at < last - 1_000) rounds++
            last = at
            assertEquals(0, player.currentMediaItemIndex)
            rounds >= 2
        }
        assertEquals(0, transitions)
        assertTrue(player.playWhenReady)
    }

    @Test fun settingItOutsideTheLoopGoesToItsStart() {
        play()
        assertTrue(loop.set(5_000, 9_000))
        assertEquals(5_000L, player.currentPosition)
    }

    // ------------------------------------------------------------ What ends it

    @Test fun aSeekInsideKeepsItAndOneOutsideEndsIt() {
        play()
        loop.set(2_000, 8_000)
        player.seekTo(6_000); idle()
        assertTrue(loop.on)
        player.seekTo(2_000); idle()
        assertTrue(loop.on)
        player.seekTo(12_000); idle()
        assertFalse(loop.on)
        assertFalse(player.pauseAtEndOfMediaItems)
        loop.set(2_000, 8_000)
        player.seekTo(500); idle()
        assertFalse("before it too", loop.on)
    }

    @Test fun anotherSongEndsIt() {
        play()
        loop.set(2_000, 8_000)
        player.seekToNextMediaItem(); idle()
        assertFalse(loop.on)
        assertFalse(player.pauseAtEndOfMediaItems)
    }

    @Test fun aReplacedQueueEndsItEvenWithTheSameSong() {
        play()
        loop.set(2_000, 8_000)
        player.setMediaItems(listOf(song(0).toMediaItem(), song(2).toMediaItem()), 0, 3_000); idle()
        assertFalse(loop.on)
    }

    @Test fun songsAddedOrRemovedAroundItDoNot() {
        play()
        loop.set(2_000, 8_000)
        player.addMediaItem(0, song(2).toMediaItem()); idle()
        player.removeMediaItem(2); idle()
        assertTrue(loop.on)
    }

    // ------------------------------------------------------------ Not offered

    @Test fun notForLiveCastingOrASession() {
        assertTrue(loop.offered(live = false, durationMs = 60_000))
        assertFalse(loop.offered(live = true, durationMs = 60_000))
        assertFalse(loop.offered(live = false, durationMs = 2_000))
        casting = true
        assertFalse(loop.offered(live = false, durationMs = 60_000))
        play()
        assertFalse(loop.set(2_000, 8_000))
        casting = false
        session.value = true
        assertFalse("a guest or a host", loop.set(2_000, 8_000))
        assertFalse(player.pauseAtEndOfMediaItems)
    }

    @Test fun aSessionStartingEndsIt() {
        play()
        assertTrue(loop.set(2_000, 8_000))
        session.value = true
        idle()
        assertFalse(loop.on)
    }

    // ------------------------------------------------------------ Sleep timer

    @Test fun aLoopTakesEndOfSongsPlaceAndSaysSo() {
        play()
        connection.setSleepEndOfSong(true)
        assertTrue(loop.set(2_000, 8_000))
        idle()
        assertFalse(connection.sleepEndOfSong.value)
        assertEquals(listOf(app.getString(R.string.loop_sleep_off)), heard)
        assertTrue("still held at the end", player.pauseAtEndOfMediaItems)
    }

    @Test fun aSongTimerChosenLaterEndsTheLoop() {
        play()
        loop.set(2_000, 8_000)
        connection.setSleepEndOfSong(true)
        assertFalse(loop.on)
        assertTrue(player.pauseAtEndOfMediaItems)
        connection.setSleepEndOfSong(false)
        loop.set(2_000, 8_000)
        connection.setSleepSongs(3)
        assertFalse(loop.on)
        assertEquals(3, connection.sleepSongs.value)
        assertFalse(player.pauseAtEndOfMediaItems)
    }

    @Test fun aTimerInMinutesGoesOnBesideIt() {
        play()
        loop.set(2_000, 8_000)
        connection.setSleepTimer(15)
        assertTrue(loop.on)
        assertTrue(connection.sleepAt.value > 0)
    }

    // ------------------------------------------------------------ The player

    private fun content(dark: Boolean = true, body: @androidx.compose.runtime.Composable () -> Unit) {
        val settings = c.settings.current.copy(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            PrismTheme(settings, artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalWindowLayout provides androidx.compose.ui.platform.LocalConfiguration.current.let { WindowLayout(it.screenWidthDp, it.screenHeightDp, false) }) {
                    Box(Modifier.fillMaxSize()) { body() }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        val roots = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
        val views = roots.map { (it.root as androidx.compose.ui.platform.ViewRootForTest).view.rootView }
        val bitmap = android.graphics.Bitmap.createBitmap(views[0].width, views[0].height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val canvas = android.graphics.Canvas(bitmap)
            views.forEachIndexed { i, v ->
                canvas.save()
                if (i > 0) { canvas.drawColor(0x99000000.toInt()); canvas.translate(0f, (bitmap.height - v.height).toFloat()) }
                v.draw(canvas)
                canvas.restore()
            }
        }
        val dir = File("build/design-previews").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tags() = compose.onAllNodes(hasTestTag("loopChip")).fetchSemanticsNodes().size

    private fun shots(suffix: String) {
        play(from = 5_000)
        // The wide player's moving parts never let the clock settle: it's stepped by hand.
        compose.mainClock.autoAdvance = false
        content { NowPlayingScreen(onCollapse = {}) }
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(0, tags())
        compose.runOnUiThread { assertTrue(loop.set(4_000, 12_000)) }
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(1, tags())
        picture("loop-player$suffix")
    }

    @Test fun theTagShowsTheLoopAndOneTapEndsIt() {
        shots("")
        compose.onNodeWithText(app.getString(R.string.loop_chip, "0:04", "0:12")).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.loop_end)).performClick()
        compose.mainClock.advanceTimeBy(500)
        assertFalse(loop.on)
        assertEquals(0, tags())
    }

    @Test fun at200PercentText() {
        RuntimeEnvironment.setFontScale(2f)
        shots("-200")
    }

    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    @Test fun inLandscape() = shots("-land")

    @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    @Test fun onATablet() = shots("-tablet")

    @Config(qualifiers = "ar-w360dp-h780dp-xhdpi")
    @Test fun rightToLeft() = shots("-rtl")

    private fun sheet(dark: Boolean, suffix: String) {
        play(from = 5_000)
        var shown = true
        content(dark) { if (shown) LoopSheet { shown = false } }
        picture("loop-sheet$suffix")
        compose.onNodeWithText(app.getString(R.string.loop_turn_on)).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(loop.on)
        assertEquals(20_000L, loop.part.value!!.endMs)
    }

    @Test fun theSheetStartsTheLoop() = sheet(dark = true, suffix = "-dark")

    @Test fun theSheetInLight() = sheet(dark = false, suffix = "-light")

    @Test fun theSheetAt200PercentText() {
        RuntimeEnvironment.setFontScale(2f)
        sheet(dark = false, suffix = "-light-200")
    }

    @Test fun theSheetsKeysSaySoWithTheTime() {
        play(from = 5_000)
        content { LoopSheet {} }
        compose.onNodeWithContentDescription(app.getString(R.string.loop_start_later, "0:05")).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(app.getString(R.string.loop_start_later, "0:06")).assertExists()
        assertNull("nothing loops until it's started", loop.part.value)
    }

    @Test fun theMenuHasTheRow() {
        play()
        content { PlayerOptionsSheet(song(0), false, false, true, {}, {}, {}, onToggleStats = {}, onSleepTimer = {}, onCollapse = {}, onDismiss = {}) }
        compose.onNodeWithText(app.getString(R.string.loop_a_part)).performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(LoopEditor.open)
    }

    @Test fun theMenuHasNoRowWhileCasting() {
        casting = true
        play()
        content { PlayerOptionsSheet(song(0), false, false, true, {}, {}, {}, onToggleStats = {}, onSleepTimer = {}, onCollapse = {}, onDismiss = {}) }
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasText(app.getString(R.string.loop_a_part))).fetchSemanticsNodes().size)
    }
}
