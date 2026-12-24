package com.prism.music

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.prism.music.data.foryou.MixMaker
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.CollectionKind
import com.prism.music.data.model.CollectionPage
import com.prism.music.data.model.Related
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.CollectionContent
import com.prism.music.ui.screens.CollectionScreen
import com.prism.music.ui.screens.CollectionType
import com.prism.music.ui.screens.LiveCollection
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 R6 (#880): "Suggested songs" at the end of a playlist, on the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = Application::class)
class SuggestedSongsPageTest {
    @get:Rule val compose = createComposeRule()

    private val made = lazy {
        val app = RuntimeEnvironment.getApplication()
        online(app)
        AppContainer(app)
    }
    private val c by made
    @org.junit.After fun close() = made.closeAfterTest()

    private class Fake(var fails: Boolean = false) : MixMaker.Sources {
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        override suspend fun radio(seed: Song): List<Song> {
            asked.add(seed.id)
            if (fails) throw java.io.IOException("no answer")
            val titles = listOf("Paper Lanterns", "Northbound", "Slow Weather", "Amber Line", "Quiet Harbor", "Daybreak", "Salt Road", "Glass Garden")
            return (0 until 40).map { Song("n$it", "${titles[it % titles.size]} ${it / titles.size + 1}", listOf(ArtistRef("Band ${it}")), durationSec = 200) }
        }
        override suspend fun related(seed: Song): Related {
            if (fails) throw java.io.IOException("no answer")
            return Related(emptyList(), emptyList())
        }
        override suspend fun artistTop(artist: ArtistItem): List<Song> = emptyList()
    }

    private val fake = Fake()
    private fun songs(n: Int) = (1..n).map { Song("p$it", "Track $it", listOf(ArtistRef("Mira Vale")), durationSec = 200) }

    private fun switch(on: Boolean) {
        c.settings.setPlaylistSuggestions(on)
        compose.waitUntil(5_000) { c.settings.current.behavior.playlistSuggestions == on }
    }

    /** (The settings are kept on disk from one test to the next.) */
    private fun setUp(on: Boolean = true) {
        switch(on)
        c.forYou.suggestions.sources = { fake }
    }

    private var fontScale = 1f
    private var look: AppSettings? = null

    private fun content(page: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val nav = Navigator(androidx.navigation.compose.rememberNavController(), openPlayer = {})
            val s by c.settings.flow.collectAsState(c.settings.current)
            val shown = look?.let { s.copy(themeMode = it.themeMode) } ?: s
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalDensity provides Density(d.density, fontScale)) {
                PrismTheme(shown, artworkColor = null) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { page() }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun prism(n: Int, grouped: Boolean = false): String {
        val id = c.prismLibrary.create("Road trip", songs(n))
        if (grouped) c.library.setSort("playlist:$id:genre", "on")
        content { CollectionScreen(CollectionType.PRISM, id, null, 0.dp) }
        return id
    }

    private fun there(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun list() = compose.onAllNodes(hasScrollToIndexAction())[0]
    private fun toEnd(n: Int) { list().performScrollToIndex(n); compose.waitForIdle() }
    private fun rows(id: String) = c.forYou.suggestions.kept(id)!!.rows

    private fun shownSuggestions(id: String, n: Int) {
        toEnd(n)
        compose.waitUntil(5_000) { c.forYou.suggestions.kept(id) != null }
        compose.waitForIdle()
        list().performScrollToNode(hasTestTag("suggestedAdd:${rows(id).last().id}"))
        compose.waitForIdle()
    }

    /** Each suggested song with where its row's button is drawn ("-": it isn't), for a failure's message. */
    private fun drawn(id: String) = rows(id).joinToString { s ->
        val tag = "suggestedAdd:${s.id}"
        "${s.title}: " + if (there(tag)) compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { "${it.top} to ${it.bottom}" } else "-"
    }

    @Test fun nothingIsAskedUntilTheEndOfTheListIsNearlyInView() {
        setUp()
        val id = prism(60)
        assertTrue(fake.asked.isEmpty())
        assertTrue(!there("suggestedSongs"))
        shownSuggestions(id, 60)
        assertEquals(4, fake.asked.size)
        assertTrue(there("suggestedSongs"))
        assertEquals(6, rows(id).size)
    }

    @Test fun switchedOffNothingIsAskedOrDrawn() {
        setUp(on = false)
        prism(3)
        toEnd(3)
        assertTrue(fake.asked.isEmpty())
        assertTrue(!there("suggestedSongs"))
    }

    @Test fun aFailureDrawsNothing() {
        fake.fails = true
        setUp()
        prism(3)
        compose.waitUntil(5_000) { fake.asked.isNotEmpty() }
        compose.waitForIdle()
        assertTrue(!there("suggestedSongs"))
    }

    @Test fun addingPutsTheSongInThePlaylistAndTheSuggestionsStayWhereTheyWere() = addsOne()

    /** Grouped by genre, a song of a genre the list hasn't had brings its title in above, too. */
    @Test fun theSuggestionsStayWhenAGenresTitleComesInWithTheSong() = addsOne(grouped = true) { id, song ->
        c.meta.pageGenres(id).genres[song.id] = "Made-up genre"
    }

    private fun addsOne(grouped: Boolean = false, justBefore: (String, Song) -> Unit = { _, _ -> }) {
        setUp()
        val id = prism(30, grouped)
        shownSuggestions(id, 30)
        val first = rows(id)
        val picked = first[1]
        val before = compose.onNodeWithTag("suggestedRefresh").getUnclippedBoundsInRoot().top
        val drawnBefore = drawn(id)
        justBefore(id, picked)
        compose.onNodeWithTag("suggestedAdd:${picked.id}").performClick()
        compose.waitUntil(5_000) { c.prismLibrary.list(id)!!.songs.any { it.id == picked.id } }
        compose.waitForIdle()
        assertEquals("at the end, where adding puts it", picked.id, c.prismLibrary.list(id)!!.songs.last().id)
        assertTrue("its row is gone", !there("suggestedAdd:${picked.id}"))
        assertEquals(6, rows(id).size)
        val after = compose.onNodeWithTag("suggestedRefresh").getUnclippedBoundsInRoot().top
        assertTrue("the page didn't jump: $before then $after\n$drawnBefore\n${drawn(id)}\nsettings: ${c.settings.prefsNow.value.asMap()}", kotlin.math.abs(after.value - before.value) < 1f)
    }

    @Test fun aSongPutAwayForNowLeavesTheSuggestions() {
        setUp()
        val id = prism(30)
        shownSuggestions(id, 30)
        val (song, byArtist, stays) = rows(id)
        val away = com.prism.music.data.foryou.Excluded(song.id, song.title)
        val artist = com.prism.music.data.foryou.Excluded("", byArtist.artists.first().name)
        try {
            c.exclusions.setSongNotNow(away, true)
            c.exclusions.setArtistNotNow(artist, true)
            compose.waitForIdle()
            assertTrue("the song is gone", !there("suggestedAdd:${song.id}"))
            assertTrue("the artist's song is gone", !there("suggestedAdd:${byArtist.id}"))
            assertTrue("the others stay", there("suggestedAdd:${stays.id}"))
        } finally {
            c.exclusions.setSongNotNow(away, false)
            c.exclusions.setArtistNotNow(artist, false)
        }
    }

    @Test fun refreshShowsAnotherSet() {
        setUp()
        val id = prism(3)
        compose.waitUntil(5_000) { there("suggestedSongs") }
        val first = rows(id)
        list().performScrollToNode(hasTestTag("suggestedRefresh"))
        compose.onNodeWithTag("suggestedRefresh").performClick()
        compose.waitUntil(5_000) { rows(id) != first }
        compose.waitForIdle()
        assertTrue(rows(id).none { it in first })
        assertTrue(!there("suggestedAdd:${first[0].id}"))
    }

    @Test fun someoneElsesPlaylistHasNone() {
        setUp()
        val page = CollectionPage("PLtheirs", CollectionKind.PLAYLIST, "Theirs", "Someone", thumbnail = null, songs = songs(3), owned = false)
        val live = LiveCollection(page, c.scope, null)
        content { CollectionContent(CollectionType.PLAYLIST, live, null, bottomPadding = 0.dp) {} }
        toEnd(3)
        assertTrue(fake.asked.isEmpty())
        assertTrue(!there("suggestedSongs"))
    }

    @Test fun addingToYourYouTubePlaylistSendsItAndShowsItAtTheEnd() {
        val yt = FakeYouTube { endpoint, _ ->
            200 to if (endpoint == "browse/edit_playlist") """{"status":"STATUS_SUCCEEDED","playlistEditResults":[{"playlistEditVideoAddedResultData":{}}]}""" else "{}"
        }
        AppContainer::class.java.getDeclaredField("ytm").apply { isAccessible = true }.set(c, yt.ytm)
        setUp()
        val page = CollectionPage("PLmine", CollectionKind.PLAYLIST, "Mine", "Me", thumbnail = null, songs = songs(3), owned = true, playlistId = "PLmine")
        val live = LiveCollection(page, c.scope, null)
        content { CollectionContent(CollectionType.PLAYLIST, live, null, bottomPadding = 0.dp) {} }
        shownSuggestions("PLmine", 3)
        val picked = rows("PLmine")[0]
        list().performScrollToNode(hasTestTag("suggestedAdd:${picked.id}"))
        compose.onNodeWithTag("suggestedAdd:${picked.id}").performClick()
        // The answer comes back from another thread onto the main looper, which waitUntil alone leaves waiting.
        val until = System.currentTimeMillis() + 5_000
        while (live.songs.value.size != 4) {
            assertTrue("added; sent ${yt.sent.map { it.first }}", System.currentTimeMillis() < until)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(10)
        }
        compose.waitForIdle()
        assertEquals(picked.id, live.songs.value.last().id)
        assertEquals(1, yt.sentTo("browse/edit_playlist").size)
        assertTrue(yt.sentTo("browse/edit_playlist")[0].toString().contains(picked.id))
        assertTrue(!there("suggestedAdd:${picked.id}"))
    }

    // ------------------------------------------------------------------ Pictures, to look at

    private fun picture(name: String, scale: Float, theme: ThemeMode) {
        fontScale = scale
        look = AppSettings(themeMode = theme)
        setUp()
        val id = prism(4)
        shownSuggestions(id, 4)
        val dir = File("build/suggested-songs").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun drawnPhoneLight() = picture("360-light", 1f, ThemeMode.LIGHT)
    @Test fun drawnPhoneDark() = picture("360-dark", 1f, ThemeMode.DARK)
    @Test fun drawnPhoneLargestLight() = picture("360-large-light", 2f, ThemeMode.LIGHT)
    @Test fun drawnPhoneLargestDark() = picture("360-large-dark", 2f, ThemeMode.DARK)
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi") fun drawnWideLight() = picture("1280-light", 1f, ThemeMode.LIGHT)
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi") fun drawnWideDark() = picture("1280-dark", 1f, ThemeMode.DARK)
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi") fun drawnWideLargestLight() = picture("1280-large-light", 2f, ThemeMode.LIGHT)
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi") fun drawnWideLargestDark() = picture("1280-large-dark", 2f, ThemeMode.DARK)
}
