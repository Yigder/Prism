package com.prism.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.prism.music.data.db.GenreEntity
import com.prism.music.data.db.PlayEventEntity
import com.prism.music.data.db.toEntity
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.ReplayContent
import com.prism.music.ui.screens.YourTasteScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 (F19), "Your taste": the artists in the order the mixes weigh them, switches that are the ones found elsewhere,
 * what is turned down with a way back, "Start fresh" (only what Prism learned from skips), and a new listener's line.
 * All artists, songs and covers are made up. Pictures go to build/your-taste.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h2600dp-xhdpi", application = PrismApp::class)
class YourTasteTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PrismApp
    private val c get() = app.container

    private fun cover(seed: String): Bitmap {
        val h = (seed.hashCode() and 0x7fffffff) % 360
        fun color(shift: Int, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf(((h + shift) % 360).toFloat(), 0.55f, v))
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, 200f, 200f, Paint().apply { shader = LinearGradient(0f, 0f, 200f, 200f, color(0, 0.9f), color(70, 0.45f), Shader.TileMode.CLAMP) })
        canvas.drawCircle(128f, 80f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x55FFFFFF })
        return bitmap
    }

    @Before fun fakeCovers() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app).components {
                add(Interceptor { chain: Interceptor.Chain -> SuccessResult(cover(chain.request.data.toString()).asImage(), chain.request, DataSource.MEMORY) as ImageResult })
            }.build(),
        )
    }

    private fun song(id: String, title: String, artist: String) =
        Song(id, title, listOf(ArtistRef(artist, "UC" + artist.filter { it.isLetter() })), durationSec = 200, thumbnail = "design://$id")

    /** [plays] counted plays of one song by each artist's [n] songs, and the artist's genre and photo. */
    private fun heard(artist: String, genre: String, plays: Int) = runBlocking {
        val now = System.currentTimeMillis()
        repeat(3) { n ->
            val s = song("$artist-$n", "$artist song ${n + 1}", artist)
            c.db.songs().upsert(s.toEntity())
            repeat(plays) { p -> c.db.plays().insert(PlayEventEntity(songId = s.id, timestamp = now - (p + 1) * 3_600_000L - n, playedMs = 190_000)) }
        }
        c.db.meta().putGenre(GenreEntity("artist3:" + artist.lowercase(), genre, now))
        c.library.artistThumbs.value = c.library.artistThumbs.value + ("UC" + artist.filter { it.isLetter() } to "design://$artist")
    }

    private val paper = song("paper", "Paper Lanterns at Dawn", "Cold Atlas")
    private val low = song("low", "Low Tide", "Velvet Static")

    /** A listener with a history, and something turned down in each way. */
    private fun rich() {
        heard("Mira Vale", "Indie & alternative", 12)
        heard("The Lanterns", "Indie & alternative", 8)
        heard("Ines Calder", "Folk & acoustic", 6)
        heard("Harbor Lights", "Dance & electronic", 4)
        heard("Oslo Rain", "Jazz", 2)
        runBlocking { listOf(paper, low).forEach { c.db.songs().upsert(it.toEntity()) } }
        c.exclusions.setArtist(Excluded("UCKiteTheory", "Kite Theory", "design://kite"), true)
        c.exclusions.setArtistNotNow(Excluded("UCJunoPark", "Juno Park", "design://juno"), true)
        c.library.setDisliked(paper, true)
        c.recFeedback.skipped(low.id, "Velvet Static")
        repeat(3) { c.recFeedback.skipped("glass-$it", "Northern Glass") }
    }

    private fun show(theme: ThemeMode = ThemeMode.LIGHT, fontScale: Float = 1f, replay: Boolean = false) {
        compose.setContent {
            PrismTheme(AppSettings(themeMode = theme), artworkColor = null) {
                val nav = rememberNavController()
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalContainer provides c,
                    LocalNavigator provides remember(nav) { Navigator(nav, {}) },
                    LocalDensity provides Density(density.density, fontScale),
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box { if (replay) ReplayContent(0.dp) else YourTasteScreen(0.dp) }
                    }
                }
            }
        }
    }

    private fun there(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = compose.waitUntil(10_000) { there(text) }
    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
    private fun back(name: String) = compose.onNodeWithContentDescription("${tr(R.string.bring_back)}: $name")
    private fun gone(name: String) = compose.onAllNodes(hasContentDescription("${tr(R.string.bring_back)}: $name")).fetchSemanticsNodes().isEmpty()

    @Test fun artistsAndGenresComeInTheOrderTheMixesWeighThem() {
        rich()
        val weighed = runBlocking { c.forYou.weighedArtists()!! }.artists.map { it.name }
        assertEquals(listOf("Mira Vale", "The Lanterns", "Ines Calder", "Harbor Lights", "Oslo Rain"), weighed)
        show()
        waitFor("Mira Vale")
        val drawn = weighed.map(::top)
        assertEquals(drawn.sorted(), drawn)
        val genres = runBlocking { c.yourMusic.topGenres() }
        assertEquals("Indie & alternative", genres.first())
        waitFor(com.prism.music.data.meta.Genres.shown(genres.first()))
        val rows = genres.take(6).map { top(com.prism.music.data.meta.Genres.shown(it)) }
        assertEquals(rows.sorted(), rows)
    }

    private fun star(artist: String) = compose.onNodeWithContentDescription("$artist: ${tr(R.string.favorite).replace("★", "").trim()}")
    private fun more(artist: String) = compose.onNodeWithContentDescription(tr(R.string.more_for, artist))
    private fun item(artist: String, label: Int) = compose.onNodeWithContentDescription("$artist: ${tr(label)}")

    /** Opens the artist's ⋮, checks what the line shows, and taps it. */
    private fun choose(artist: String, label: Int, wasOn: Boolean) {
        more(artist).performClick()
        compose.waitForIdle()
        if (wasOn) item(artist, label).assertIsOn() else item(artist, label).assertIsOff()
        item(artist, label).performClick()
        compose.waitForIdle()
    }

    @Test fun eachSwitchIsTheSameAsElsewhere() {
        rich()
        show()
        waitFor("Mira Vale")
        val id = "UCMiraVale"
        star("Mira Vale").assertIsOff().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertTrue(c.artistPrefs.favorites.value.any { it.id == id })
        star("Mira Vale").assertIsOn()
        more("Mira Vale").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val days = trp(R.plurals.n_days_left, 30, 30)
        choose("Mira Vale", R.string.not_now, wasOn = false)
        assertTrue(c.exclusions.isArtistNotNow(id, "Mira Vale"))
        assertTrue(there("${tr(R.string.not_now)} · $days"))
        // Changed elsewhere (the artist's menu): the page follows, and "Don't play" replaces "Not now" as everywhere.
        compose.runOnUiThread { c.exclusions.setArtist(Excluded(id, "Mira Vale"), true) }
        compose.waitForIdle()
        more("Mira Vale").performClick()
        compose.waitForIdle()
        item("Mira Vale", R.string.not_now).assertIsOff()
        item("Mira Vale", R.string.don_t_play_this_artist).assertIsOn().performClick()
        compose.waitForIdle()
        assertFalse(c.exclusions.isArtistExcluded(id, "Mira Vale"))
        choose("Mira Vale", R.string.not_now, wasOn = false)
        choose("Mira Vale", R.string.not_now, wasOn = true)
        assertFalse(c.exclusions.isArtistNotNow(id, "Mira Vale"))
        compose.runOnUiThread { c.library.setFavoriteArtist(com.prism.music.data.FavoriteArtist(id, "Mira Vale"), null, false) }
        compose.waitForIdle()
        star("Mira Vale").assertIsOff()
    }

    private fun rows(name: String) = compose.onAllNodes(hasContentDescription("${tr(R.string.bring_back)}: $name")).fetchSemanticsNodes().size

    @Test fun eachIsListedOnceWithItsStrongestReason() {
        rich()
        // Turned off and often skipped; "Not for me", "Not now" and skipped.
        c.exclusions.setArtist(Excluded("UCNorthernGlass", "Northern Glass"), true)
        c.exclusions.setSongNotNow(Excluded(paper.id, paper.title), true)
        c.recFeedback.skipped(paper.id, "Cold Atlas")
        show()
        waitFor("Low Tide")
        assertEquals(1, rows("Northern Glass"))
        assertEquals(1, rows(paper.title))
        assertFalse(there(tr(R.string.taste_skipped_artist)))
        assertTrue(there(tr(R.string.not_for_me)))
        back("Northern Glass").performClick()
        back(paper.title).performClick()
        compose.waitForIdle()
        assertTrue(gone("Northern Glass"))
        assertTrue(gone(paper.title))
        assertFalse(c.exclusions.isArtistExcluded("UCNorthernGlass", "Northern Glass"))
        assertEquals(0.0, c.recFeedback.artistDoubt("Northern Glass"), 0.0)
        assertFalse(c.library.isDisliked(paper.id))
        assertFalse(c.exclusions.isSongNotNow(paper.id))
        assertFalse(c.recFeedback.turnedDown(paper.id, known = false))
    }

    @Test fun aLongListShowsEightThenAll() {
        repeat(20) { c.exclusions.setArtist(Excluded("UC$it", "Muted %02d".format(it)), true) }
        show()
        waitFor(tr(R.string.show_all))
        fun shown() = compose.onAllNodes(hasText(tr(R.string.don_t_play_this_artist))).fetchSemanticsNodes().size
        assertEquals(8, shown())
        assertTrue(there(tr(R.string.exclusions)))
        assertTrue(there(tr(R.string.taste_start_fresh)))
        compose.onNodeWithText(tr(R.string.show_all)).performClick()
        compose.waitForIdle()
        assertEquals(20, shown())
        assertFalse(there(tr(R.string.show_all)))
    }

    @Test fun whatIsTurnedDownCanBeBroughtBack() {
        rich()
        show()
        waitFor("Low Tide")
        for (name in listOf("Kite Theory", "Juno Park", paper.title, "Low Tide", "Northern Glass")) {
            back(name).performClick()
            compose.waitForIdle()
            assertTrue(name, gone(name))
        }
        assertFalse(c.exclusions.isArtistExcluded("UCKiteTheory", "Kite Theory"))
        assertFalse(c.exclusions.isArtistNotNow("UCJunoPark", "Juno Park"))
        assertFalse(c.library.isDisliked(paper.id))
        assertFalse(c.recFeedback.turnedDown(low.id, known = false))
        assertEquals(0.0, c.recFeedback.artistDoubt("Northern Glass"), 0.0)
    }

    @Test fun startFreshAsksAndForgetsOnlyWhatWasLearned() {
        rich()
        runBlocking { c.db.songs().setLiked("Mira Vale-0", true, System.currentTimeMillis()) }
        c.recFeedback.served(listOf("Oslo Rain-0"))
        val plays = runBlocking { c.imports.replay().count(0, Long.MAX_VALUE) }
        show()
        waitFor("Low Tide")
        compose.onNodeWithText(tr(R.string.taste_start_fresh)).performClick()
        waitFor(tr(R.string.taste_start_fresh_text))
        compose.onNodeWithText(tr(R.string.cancel)).performClick()
        compose.waitForIdle()
        assertTrue("cancel forgets nothing", c.recFeedback.turnedDown(low.id, known = false))
        compose.onNodeWithText(tr(R.string.taste_start_fresh)).performClick()
        waitFor(tr(R.string.taste_start_fresh_ask))
        // The dialog's button has the page button's words: the last one is the dialog's.
        val buttons = compose.onAllNodes(hasText(tr(R.string.taste_start_fresh)))
        buttons[buttons.fetchSemanticsNodes().lastIndex].performClick()
        compose.waitForIdle()
        assertTrue(c.recFeedback.skippedSongs().isEmpty())
        assertNull(c.recFeedback.servedDaysAgo("Oslo Rain-0"))
        assertEquals(0.0, c.recFeedback.artistDoubt("Northern Glass"), 0.0)
        assertTrue(gone("Low Tide"))
        // What the listener chose and listened to stays.
        assertTrue(c.exclusions.isArtistExcluded("UCKiteTheory", "Kite Theory"))
        assertTrue(c.exclusions.isArtistNotNow("UCJunoPark", "Juno Park"))
        assertTrue(c.library.isDisliked(paper.id))
        assertEquals(listOf("Mira Vale-0"), runBlocking { c.db.songs().liked().map { it.id } })
        assertEquals(plays, runBlocking { c.imports.replay().count(0, Long.MAX_VALUE) })
    }

    @Test fun aNewListenerGetsOneLine() {
        show()
        waitFor(tr(R.string.taste_empty))
        assertFalse(there(tr(R.string.top_artists)))
        assertFalse(there(tr(R.string.taste_start_fresh)))
    }

    @Test fun replayLeadsToItEvenWithNothingPlayed() {
        show(replay = true)
        waitFor(tr(R.string.taste_title))
    }

    // ------------------------------------------------------------------ pictures

    private fun save(name: String, bitmap: Bitmap) {
        val dir = File("build/your-taste").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The screen down to just below [last]: no long empty area under the content. */
    private fun cropped(last: String): Bitmap {
        val all = compose.onRoot().captureToImage().asAndroidBitmap()
        val bottom = compose.onNodeWithText(last).fetchSemanticsNode().boundsInRoot.bottom
        val room = 32 * app.resources.displayMetrics.density
        return Bitmap.createBitmap(all, 0, 0, all.width, (bottom + room).toInt().coerceAtMost(all.height))
    }

    private fun page(name: String, theme: ThemeMode, fontScale: Float = 1f) {
        rich()
        show(theme, fontScale)
        waitFor("Low Tide")
        compose.waitForIdle()
        save(name, cropped(tr(R.string.taste_start_fresh)))
    }

    @Test fun pictureRichLight() = page("page-light", ThemeMode.LIGHT)
    @Test fun pictureRichDark() = page("page-dark", ThemeMode.DARK)
    @Test @Config(qualifiers = "w360dp-h4600dp-xhdpi") fun pictureRichLargestText() = page("page-light-200", ThemeMode.LIGHT, 2f)
    @Test @Config(qualifiers = "w1280dp-h1900dp-mdpi") fun pictureRichTablet() = page("page-light-tablet", ThemeMode.LIGHT)
    @Test @Config(qualifiers = "ar-ldrtl-w360dp-h2600dp-xhdpi") fun pictureRichRightToLeft() = page("page-light-rtl", ThemeMode.LIGHT)

    private fun newListener(name: String, theme: ThemeMode) {
        show(theme)
        waitFor(tr(R.string.taste_empty))
        save(name, cropped(tr(R.string.taste_empty)))
    }

    @Test @Config(qualifiers = "w360dp-h800dp-xhdpi") fun pictureNewLight() = newListener("new-light", ThemeMode.LIGHT)
    @Test @Config(qualifiers = "w360dp-h800dp-xhdpi") fun pictureNewDark() = newListener("new-dark", ThemeMode.DARK)

    private fun question(name: String, theme: ThemeMode) {
        rich()
        show(theme)
        waitFor("Low Tide")
        compose.onNodeWithText(tr(R.string.taste_start_fresh)).performClick()
        waitFor(tr(R.string.taste_start_fresh_ask))
        save(name, compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
    }

    private fun artistMenu(name: String, theme: ThemeMode) {
        rich()
        c.exclusions.setArtistNotNow(Excluded("UCMiraVale", "Mira Vale"), true)
        show(theme)
        waitFor("Low Tide")
        more("Mira Vale").performClick()
        compose.waitForIdle()
        save(name, compose.onNode(isPopup()).captureToImage().asAndroidBitmap())
    }

    @Test fun pictureArtistMenuLight() = artistMenu("artist-menu-light", ThemeMode.LIGHT)
    @Test fun pictureArtistMenuDark() = artistMenu("artist-menu-dark", ThemeMode.DARK)

    @Test fun pictureStartFreshLight() = question("start-fresh-light", ThemeMode.LIGHT)
    @Test fun pictureStartFreshDark() = question("start-fresh-dark", ThemeMode.DARK)
}
