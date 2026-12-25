package com.prism.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.tv.LocalTvFocusMemory
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.Load
import com.prism.music.ui.tv.TAG_ARTIST
import com.prism.music.ui.tv.TvArtistScreen
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvItem
import com.prism.music.ui.tv.TvShelf
import com.prism.music.ui.tv.TvTheme
import com.prism.music.ui.tv.rememberTvLoad
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.9.2, TV: Back to an artist page from a row low on it returns there, not to the top. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = android.app.Application::class)
class TvKeptPageTest {
    @get:Rule val compose = createComposeRule()

    private fun focusedOn(tag: String) =
        compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun backFromALowRowReturnsToItWithoutLoadingAgain() {
        val memory = TvFocusMemory()
        var shown by mutableStateOf(true)
        var loads = 0
        val shelves = (0 until 4).map { r -> TvShelf("Row $r", (0 until 3).map { TvItem("$r-$it", "Item $r $it", "Artist", null) }) }
        compose.setContent {
            TvTheme(AppSettings()) {
                val holder = rememberSaveableStateHolder()
                CompositionLocalProvider(LocalTvFocusMemory provides memory, LocalTvScreen provides "artist:a") {
                    if (shown) holder.SaveableStateProvider("artist:a") {
                        val load = rememberTvLoad("a", true, memory, "artist:a") { loads++; shelves }
                        TvArtistScreen("Mira Vale", null, null, (load.state as? Load.Ok)?.value.orEmpty(), {}, {}, {}, { _, _ -> })
                    }
                }
            }
        }
        compose.waitUntil(5_000) { focusedOn("$TAG_ARTIST/play") }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("$TAG_ARTIST/row0/0"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        // Down to the last row, one row at a time (rows off screen aren't there yet).
        val key = androidx.compose.ui.input.key.Key.DirectionDown
        repeat(4) {
            compose.onAllNodes(isFocused(), useUnmergedTree = true)[0].performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
        val low = (0 until 3).map { "$TAG_ARTIST/row3/$it" }.first { focusedOn(it) }
        shown = false
        compose.waitForIdle()
        memory.opening("artist:a")
        shown = true
        compose.waitUntil(5_000) { focusedOn(low) }
        assertEquals("the kept page shows, nothing asked again", 1, loads)
    }

    @Test fun aClosedPagesContentIsLetGo() {
        val memory = TvFocusMemory()
        val nav = com.prism.music.ui.tv.TvNav(androidx.compose.runtime.mutableStateListOf(), memory) { "section:HOME" }
        val artist = com.prism.music.ui.tv.TvRoute.Artist("a")
        nav.go(artist)
        memory.kept[artist.key] = "page"
        nav.go(com.prism.music.ui.tv.TvRoute.SendLog)
        nav.back()
        assertEquals("under the page that closed", "page", memory.kept[artist.key])
        nav.back()
        assertEquals(0, memory.kept.size)
    }
}
