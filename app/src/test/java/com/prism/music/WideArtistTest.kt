package com.prism.music

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import com.prism.music.data.ArtistOpened
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.ArtistPage
import com.prism.music.data.model.Shelf
import com.prism.music.data.model.SongItem
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.ui.screens.ArtistContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 S5 (#895): on a wide tablet the artist stays on the left while their music scrolls on the right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = Application::class)
class WideArtistTest : WidePagesHarness() {

    private fun artist() = ArtistPage(
        id = "UCnova", name = "Nova", description = "Long bio about Nova and their catalog.", thumbnail = null,
        subscribers = "1M monthly audience", radioPlaylistId = null, shufflePlaylistId = null,
        shelves = listOf(
            Shelf(title = "Songs", items = (1..5).map { SongItem(song("s$it", "Track $it")) }),
            Shelf(title = "Albums", items = (1..4).map { AlbumItem("al$it", "Album $it", "Album • ${2024 - it}", null) }),
            Shelf(title = "Singles & EPs", items = (1..4).map { AlbumItem("sg$it", "Single $it", "Single • ${2023 - it}", null) }),
            Shelf(title = "Fans might also like", items = (1..4).map { ArtistItem("ar$it", "Peer $it", "", null) }),
        ),
    )

    private fun page(choice: LayoutChoice = LayoutChoice.AUTOMATIC) {
        show(choice) { ArtistContent(ArtistOpened(artist(), kept = false), bottomPadding = 0.dp) {} }
    }

    private fun sides() = compose.onAllNodes(hasTestTag("artistSide")).fetchSemanticsNodes().size
    private fun listLeft() = compose.onNodeWithTag("artistList").getBoundsInRoot().left

    @Test fun besideOnAWideTablet() {
        page()
        assertEquals(1, sides())
        assertTrue("the list begins past the artist (${listLeft()})", listLeft() >= 320.dp)
        assertEquals("one header, not two", 1, compose.onAllNodes(hasTestTag("artistHero")).fetchSemanticsNodes().size)
        compose.onNodeWithTag("artistList").performScrollToKey("similar")
        compose.waitForIdle()
        compose.onNodeWithTag("artistHero").assertIsDisplayed()
    }

    private fun assertStacked() {
        assertEquals(0, sides())
        assertEquals(0f, listLeft().value, 0f)
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun uprightTabletAsBefore() {
        page()
        assertStacked()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-port-mdpi")
    fun phoneAsBefore() {
        page()
        assertStacked()
    }

    @Test fun phoneChosenAsBefore() {
        page(LayoutChoice.PHONE)
        assertStacked()
    }
}
