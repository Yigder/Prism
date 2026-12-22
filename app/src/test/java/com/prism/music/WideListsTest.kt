package com.prism.music

import android.app.Application
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.prism.music.data.local.LocalMusic
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.ui.screens.LibraryScreen
import com.prism.music.ui.screens.LibraryScrollMemory
import com.prism.music.ui.screens.SearchScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 S5 (#895): song lists in two columns where there's about 840 dp of room, and as before where there isn't. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = Application::class)
class WideListsTest : WidePagesHarness() {

    @After fun forget() = LibraryScrollMemory.clear()

    private val songsTab = AppSettings().let { it.copy(library = it.library.copy(startTab = "SONGS")) }

    private fun library(choice: LayoutChoice = LayoutChoice.AUTOMATIC, songs: Int = 6) {
        like(songs)
        show(choice, songsTab) { LibraryScreen(0.dp) }
        waitForText("Song 0001")
    }

    private fun assertTwoColumns() {
        val first = bounds("Song 0001")
        val second = bounds("Song 0002")
        assertEquals("the second song is on the first's line", first.top.value, second.top.value, 1f)
        assertTrue("and right of it (${first.left} / ${second.left})", second.left - first.left > 500.dp)
        assertTrue("the third begins the next line", bounds("Song 0003").top > first.top)
        assertEquals(first.left.value, bounds("Song 0003").left.value, 1f)
    }

    private fun assertOneColumn() {
        val first = bounds("Song 0001")
        val second = bounds("Song 0002")
        assertTrue("one column", second.top > first.top)
        assertEquals(first.left.value, second.left.value, 1f)
    }

    @Test fun librarySongsAreInTwoColumnsOnAWideTablet() {
        library()
        assertTwoColumns()
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun uprightTabletStaysOneColumn() {
        library()
        assertOneColumn()
    }

    @Test @Config(qualifiers = "w412dp-h915dp-port-mdpi")
    fun phoneStaysOneColumn() {
        library()
        assertOneColumn()
    }

    @Test @Config(qualifiers = "w915dp-h470dp-land-mdpi")
    fun phoneOnItsSideStaysOneColumn() {
        library()
        assertOneColumn()
    }

    @Test fun phoneChosenStaysOneColumn() {
        library(LayoutChoice.PHONE)
        assertOneColumn()
    }

    @Test fun twoThousandSongsComposeOnlyWhatShowsAndTheFastScrollerReachesTheLast() {
        library(songs = 2000)
        val composed = compose.onAllNodes(hasText("Song ", substring = true)).fetchSemanticsNodes().size
        assertTrue("only the songs on screen ($composed)", composed in 10..80)
        compose.mainClock.autoAdvance = false
        compose.onAllNodes(hasTestTag("libraryGrid:SONGS"))[0].performTouchInput { swipeUp() }
        compose.mainClock.advanceTimeBy(400)
        val thumb = compose.onAllNodes(hasContentDescription(tr(R.string.scroll_through_the_list)))[0]
        thumb.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 200f)) }
            up()
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        waitForText("Song 2000")
    }

    private fun track(i: Int) = LocalMusic.Track(
        song = song("${com.prism.music.data.model.Song.LOCAL_PREFIX}$i", "Tune %03d".format(i)),
        uri = Uri.parse("content://media/external/audio/media/$i"),
        albumId = i.toLong(), trackNumber = 1, year = 2025, addedAt = 1_700_000_000L + i, mime = "audio/flac", size = 1_000_000L,
    )

    /** Offline, Search lists what's on the phone. */
    private fun searchThePhone(choice: LayoutChoice = LayoutChoice.AUTOMATIC) {
        c.settings.setOfflineMode(true)
        compose.waitUntil(5_000) { c.settings.current.behavior.offlineMode }
        c.localMusic.setTracksForTest((1..6).map(::track))
        show(choice) { SearchScreen(0.dp) }
        compose.onNode(hasSetTextAction()).performTextInput("Tune")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText("Tune 001")
    }

    @Test fun songResultsAreInTwoColumnsOnAWideTablet() {
        searchThePhone()
        val first = bounds("Tune 001")
        val second = bounds("Tune 002")
        assertEquals(first.top.value, second.top.value, 1f)
        assertTrue(second.left - first.left > 500.dp)
    }

    @Test fun songResultsStayOneColumnWithPhoneChosen() {
        searchThePhone(LayoutChoice.PHONE)
        assertTrue(bounds("Tune 002").top > bounds("Tune 001").top)
        assertEquals(bounds("Tune 001").left.value, bounds("Tune 002").left.value, 1f)
    }
}
