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
import androidx.compose.ui.test.performClick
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
import com.prism.music.data.prefs.shows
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
            val lines = (0..24).joinToString("\n") { "[00:%02d.00]%s".format(java.util.Locale.US, it * 2, listOf("We lit the paper lanterns", "and let the river take them", "one by one into the dark", "I still see them glowing")[it % 4]) }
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

    /** The Lyrics gesture is the Lyrics button: on a tablet it closes the lyrics' pane (#891) and brings it back. */
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun theLyricsGestureClosesAndBringsBackTheSidePane() {
        gesture("cover_double_tap", PlayerGesture.LYRICS)
        show(WindowLayout(1280, 800, true))
        assertTrue(bounds("sidePane") != null)
        onCover { doubleClick() }
        assertTrue("closed", bounds("sidePane") == null)
        onCover { doubleClick() }
        assertTrue("and back", bounds("sidePane") != null)
    }

    // ---------------- The cover's size, and nothing on top of anything (S3b)

    private val pictures = File("build/design-previews").apply { mkdirs() }

    private fun picture(name: String) {
        val bmp = compose.onNodeWithTag("playerScreenRoot").captureToImage().asAndroidBitmap()
        File(pictures, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun bounds(tag: String): DpRect? = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).let {
        if (it.fetchSemanticsNodes().isEmpty()) null else it[0].getBoundsInRoot()
    }

    private fun described(id: Int): DpRect? = compose.onAllNodes(hasContentDescription(app.getString(id))).let {
        if (it.fetchSemanticsNodes().isEmpty()) null else it[0].getBoundsInRoot()
    }

    private val DpRect.w get() = (right - left).value
    private val DpRect.h get() = (bottom - top).value

    /** Everything on the cover's side, inside the window and clear of each other; the cover at least [atLeast] dp. */
    private fun measure(width: Int, height: Int, atLeast: Float, name: String?, window: WindowLayout = WindowLayout(width, height, true)) {
        show(window)
        check(width, height, atLeast, name)
    }

    private fun check(width: Int, height: Int, atLeast: Float, name: String?) {
        val art = bounds("wideCover")!!
        val parts = listOfNotNull(
            "cover" to art,
            bounds("playerTitle")?.let { "title" to it },
            bounds("playerArtist")?.let { "artist" to it },
            // The heart beside the title, unless the buttons row has it.
            described(R.string.widget_like)?.takeIf { heart -> bounds("playerActionRow")?.let { heart.top < it.top } ?: true }?.let { "heart" to it },
            described(R.string.song_options)?.let { "menu" to it },
            bounds("volumeBar")?.let { "volume" to it },
            bounds("playerActionRow")?.let { "buttons" to it },
        )
        println("S3 ${name ?: ""} ${width}x$height: cover ${art.w.toInt()}x${art.h.toInt()} dp; " + parts.drop(1).joinToString { (n, r) -> "$n ${r.left.value.toInt()},${r.top.value.toInt()} ${r.w.toInt()}x${r.h.toInt()}" })
        name?.let(::picture)
        // The side pane's tabs: each on one line and inside the window.
        if (bounds("sidePane") != null) listOf("LYRICS", "QUEUE", "STATS").forEach { p ->
            val tab = bounds("paneTab/$p")!!
            assertTrue("the $p tab inside the window on one line: $tab", tab.left.value >= -0.5f && tab.right.value <= width + 0.5f && tab.h < 60f && tab.w > 30f)
        }
        for ((n, r) in parts) {
            assertTrue("$n inside the window: $r", r.left.value >= -0.5f && r.top.value >= -0.5f && r.right.value <= width + 0.5f && r.bottom.value <= height + 0.5f)
        }
        for (i in parts.indices) for (j in i + 1 until parts.size) {
            val (an, a) = parts[i]
            val (bn, b) = parts[j]
            val over = minOf(a.right.value, b.right.value) - maxOf(a.left.value, b.left.value)
            val down = minOf(a.bottom.value, b.bottom.value) - maxOf(a.top.value, b.top.value)
            assertTrue("$an and $bn don't overlap: $a $b", over <= 0.5f || down <= 0.5f)
        }
        // The column the title and artist share: the room they have, however short the words are.
        bounds("playerWords")!!.let { assertTrue("room for the title and artist: ${it.w}", it.w >= 120f) }
        bounds("playerTitle")?.let { assertTrue("the title keeps its height: ${it.h}", it.h >= 20f) }
        bounds("playerArtist")?.let { assertTrue("the artist keeps its height: ${it.h}", it.h >= 16f) }
        assertTrue("the cover is square: $art", kotlin.math.abs(art.w - art.h) < 1f)
        assertTrue("the cover is at least $atLeast dp: ${art.w}", art.w >= atLeast - 0.5f)
    }

    /** With the side pane closed (#891) the player sits in the middle: its cover, title and controls the same way. */
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun size1280PaneClosed() {
        measure(1280, 800, 100f, null)
        compose.onNodeWithTag("paneTab/LYRICS", useUnmergedTree = true).performClick()
        settle()
        assertTrue(bounds("sidePane") == null)
        check(1280, 800, MIN_CLOSED, "s3-1280x800-pane-closed")
    }

    /** Every part switched on: the volume bar is hidden unless asked for. */
    private fun volume() {
        c.settings.setPartShown(PlayerPart.VOLUME, true)
        settled { it.shows(PlayerPart.VOLUME) }
    }

    @Config(qualifiers = "w1000dp-h600dp-land-xhdpi")
    @Test fun size1000WithVolume() { volume(); measure(1000, 600, MIN_VOLUME_1000, "s3-1000x600-volume"); assertTrue(bounds("volumeBar") != null) }

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun size1280WithVolume() { volume(); measure(1280, 800, MIN_VOLUME_1280, "s3-1280x800-volume"); assertTrue(bounds("volumeBar") != null) }

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun size1280WithVolumeLargest() { volume(); largest(); long = true; measure(1280, 800, MIN_LARGE_1280 - 20f, null) }

    private fun largest() {
        RuntimeEnvironment.setFontScale(2f)
        c.settings.setTextScale(1.25f)
        settled { it.textScale == 1.25f }
    }

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun size640() = measure(640, 360, MIN_640, "s3-640x360")
    @Test fun size915() = measure(915, 412, MIN_915, "s3-915x412")
    @Config(qualifiers = "w1000dp-h600dp-land-xhdpi")
    @Test fun size1000() = measure(1000, 600, MIN_1000, "s3-1000x600")
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun size1280() = measure(1280, 800, MIN_1280, "s3-1280x800")
    /** An upright 768 x 884 window keeps the upright player: no two-pane cover there. */
    @Config(qualifiers = "w768dp-h884dp-port-xhdpi")
    @Test fun uprightIsTheUprightPlayer() {
        show(WindowLayout(768, 884, false))
        assertTrue(bounds("wideCover") == null)
    }

    @Config(qualifiers = "w768dp-h884dp-port-xhdpi")
    @Test fun halfOpen() = measure(768, 884, MIN_HALF, null, halfOpenWindow)

    @Config(qualifiers = "w768dp-h884dp-port-xhdpi")
    @Test fun halfOpenLargest() { largest(); long = true; measure(768, 884, MIN_HALF_LARGE, null, halfOpenWindow) }

    private val halfOpenWindow = WindowLayout(768, 884, false, tabletop = true, hinge = androidx.compose.ui.geometry.Rect(0f, 870f, 1536f, 898f))

    @Config(qualifiers = "ar-ldrtl-w640dp-h360dp-land-xhdpi")
    @Test fun rightToLeft640() { largest(); long = true; measure(640, 360, MIN_LARGE_640, "s3-640x360-rtl-largest") }

    @Config(qualifiers = "ar-ldrtl-w1280dp-h800dp-land-xhdpi")
    @Test fun rightToLeft1280() = measure(1280, 800, MIN_1280, "s3-1280x800-rtl")

    private fun controls(style: TransportStyle) {
        c.settings.setTransportStyle(style)
        settled { it.transportStyle == style }
        largest()
    }

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun buttonControls() { controls(TransportStyle.BUTTON); measure(640, 360, MIN_LARGE_640, null) }

    @Config(qualifiers = "w1000dp-h600dp-land-xhdpi")
    @Test fun ringControls() { controls(TransportStyle.OUTLINE); measure(1000, 600, MIN_LARGE_1000, null) }

    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    @Test fun size640Largest() { largest(); long = true; measure(640, 360, MIN_LARGE_640, "s3-640x360-long-largest") }
    @Test fun size915Largest() { largest(); long = true; measure(915, 412, MIN_LARGE_915, "s3-915x412-long-largest") }
    @Config(qualifiers = "w1000dp-h600dp-land-xhdpi")
    @Test fun size1000Largest() { largest(); long = true; measure(1000, 600, MIN_LARGE_1000, "s3-1000x600-long-largest") }
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun size1280Largest() { largest(); long = true; measure(1280, 800, MIN_LARGE_1280, "s3-1280x800-long-largest") }

    private companion object {
        const val MIN_640 = 154f
        const val MIN_915 = 206f
        const val MIN_1000 = 293f
        const val MIN_1280 = 491f
        const val MIN_VOLUME_1000 = 236f
        const val MIN_VOLUME_1280 = 466f
        const val MIN_CLOSED = 447f
        const val MIN_HALF = 403f
        const val MIN_HALF_LARGE = 403f
        const val MIN_LARGE_640 = 128f
        const val MIN_LARGE_915 = 183f
        const val MIN_LARGE_1000 = 173f
        const val MIN_LARGE_1280 = 373f
    }
}

@androidx.compose.runtime.Composable
private fun kotlinx.coroutines.flow.StateFlow<AppSettings>.collectAsStateValue(): AppSettings {
    val s = collectAsState()
    return s.value
}
