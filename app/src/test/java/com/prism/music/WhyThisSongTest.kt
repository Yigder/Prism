package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.foryou.MixMaker
import com.prism.music.data.foryou.Why
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Related
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.components.LocalMixId
import com.prism.music.ui.components.SongActionsSheet
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 (F19), "Why this song?": the reason comes from the pick itself (the mix maker says which song led to it), it is
 * kept with that making of the mix, and the menu only has the row on a mix's page for a song that has one.
 * All artists and songs are made up. Pictures go to build/your-taste.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp-xhdpi", application = PrismApp::class)
class WhyThisSongTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PrismApp
    private val c get() = app.container

    private fun song(id: String, artist: String, title: String = id) = Song(id, title, listOf(ArtistRef(artist, null)), durationSec = 200)

    @Test fun theMakerSaysWhichSongLedToEachNewOne() = runBlocking {
        // Each seed's radio has songs of its own, named after it.
        val youtube = object : MixMaker.Sources {
            override suspend fun radio(seed: Song) = (1..12).map { song("${seed.id}>$it", "Stranger ${seed.id} $it") }
            override suspend fun related(seed: Song) = Related(emptyList(), emptyList())
            override suspend fun artistTop(artist: ArtistItem) = emptyList<Song>()
        }
        val mine = (1..20).map { song("mine$it", "Mira Vale") }
        val taste = MixMaker.Taste(mine.map { MixMaker.Known(it, 0.5) }, emptySet(), refused = { _, _ -> false })
        val mix = MixMaker(youtube).make(MixMaker.Recipe("daily:1", 20, 0.4), taste, "2026-11-02") { true }
        val why = Why.forMix(mix) { Why.BuiltAround(it.primaryArtist) }
        assertEquals(mix.songs.map { it.id }.toSet(), why.keys)
        assertTrue(mix.fresh.isNotEmpty())
        for (s in mix.songs) {
            val expected = if ('>' !in s.id) Why.BuiltAround("Mira Vale") else Why.FoundFrom(s.id.substringBefore('>'))
            assertEquals(expected, why[s.id])
        }
    }

    private fun keep(vararg why: Pair<String, Why>) = runBlocking {
        c.forYou.saveMix("daily:1", "Daily Mix 1", "Mira Vale", listOf("Mira Vale"), 0, listOf(song("a", "Mira Vale"), song("b", "Cold Atlas")), mapOf(*why))
    }

    private fun why(mix: String, song: String) = runBlocking { c.forYou.why(mix, song) }

    @Test fun theReasonStaysWithThatMakingOfTheMix() {
        keep("a" to Why.BuiltAround("Mira Vale"), "b" to Why.FoundFrom("Low Tide: a “quoted” one"))
        assertEquals(Why.BuiltAround("Mira Vale"), why("daily:1", "a"))
        assertEquals(Why.FoundFrom("Low Tide: a “quoted” one"), why("daily:1", "b"))
        assertNull(why("daily:2", "a"))
        assertNull(why("daily:1", "c"))
        // The mix replaced without reasons (a restore, another maker): none are borrowed.
        runBlocking { c.db.mixes().put(c.db.mixes().get("daily:1")!!.copy(createdAt = 5)) }
        assertNull(why("daily:1", "a"))
        keep("a" to Why.TimeOfDay)
        assertEquals(Why.TimeOfDay, why("daily:1", "a"))
        keep()
        assertNull(why("daily:1", "a"))
    }

    private fun menu(song: Song, mix: String?, theme: ThemeMode = ThemeMode.LIGHT) {
        compose.setContent {
            PrismTheme(AppSettings(themeMode = theme), artworkColor = null) {
                val nav = rememberNavController()
                CompositionLocalProvider(
                    LocalContainer provides c,
                    LocalNavigator provides remember(nav) { Navigator(nav, {}) },
                    LocalMixId provides mix,
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { SongActionsSheet(song) {} }
                }
            }
        }
        compose.waitUntil(10_000) { there(tr(R.string.play_next)) }
        // The reason is read off the main thread.
        repeat(20) { Thread.sleep(20); compose.waitForIdle() }
    }

    private fun there(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test fun noRowAwayFromTheMix() {
        keep("a" to Why.BuiltAround("Mira Vale"))
        menu(song("a", "Mira Vale"), mix = null)
        assertTrue(!there(tr(R.string.why_title)))
    }

    @Test fun noRowForASongWithoutAReason() {
        keep("a" to Why.BuiltAround("Mira Vale"))
        menu(song("b", "Cold Atlas"), mix = "daily:1")
        assertTrue(!there(tr(R.string.why_title)))
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dir = File("build/your-taste").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun asked(name: String, theme: ThemeMode) {
        keep("b" to Why.FoundFrom("Paper Lanterns at Dawn"))
        menu(song("b", "Cold Atlas", "Low Tide"), mix = "daily:1", theme = theme)
        compose.waitUntil(10_000) { there(tr(R.string.why_title)) }
        compose.onNodeWithText(tr(R.string.why_title)).performScrollTo()
        compose.waitForIdle()
        // The sheet only, not the empty window above it.
        val sheet = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val density = app.resources.displayMetrics.density
        val top = (compose.onNodeWithText("Low Tide").fetchSemanticsNode().boundsInRoot.top - 40 * density).toInt().coerceAtLeast(0)
        save("menu-$name", Bitmap.createBitmap(sheet, 0, top, sheet.width, sheet.height - top))
        compose.onNodeWithText(tr(R.string.why_title)).performClick()
        compose.waitUntil(10_000) { there(tr(R.string.why_found, "Paper Lanterns at Dawn")) }
        assertTrue(there(tr(R.string.taste_title)))
        save("why-$name", compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
    }

    @Test fun pictureLight() = asked("light", ThemeMode.LIGHT)
    @Test fun pictureDark() = asked("dark", ThemeMode.DARK)
}
