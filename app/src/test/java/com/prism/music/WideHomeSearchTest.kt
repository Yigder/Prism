package com.prism.music

import android.app.Application
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.data.RankedCategories
import com.prism.music.data.db.PlayEventEntity
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.MoodItem
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.ui.Load
import com.prism.music.ui.Loaded
import com.prism.music.ui.screens.HomeScreen
import com.prism.music.ui.screens.SearchLanding
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 S5 (#895): Home's quick tiles and cards, and Search's mood tiles, use a tablet's room. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = Application::class)
class WideHomeSearchTest : WidePagesHarness() {

    /** How many quick tiles the first line of them holds. */
    private fun tilesInALine(choice: LayoutChoice = LayoutChoice.AUTOMATIC): Int {
        runBlocking {
            for (i in 1..12) {
                val s = song("p$i", "Played $i").copy(album = AlbumRef("Record $i", "MPREb_$i"))
                c.db.songs().upsert(s.toEntity())
                c.db.songs().touch(s.id, 1_000_000_000L - i)
                c.db.plays().insert(PlayEventEntity(songId = s.id, timestamp = 1_000_000_000L - i, playedMs = 180_000))
            }
        }
        show(choice) { HomeScreen(0.dp) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("quickTile")).fetchSemanticsNodes().size >= 4 }
        val tiles = compose.onAllNodes(hasTestTag("quickTile")).fetchSemanticsNodes()
        return tiles.count { it.positionInRoot.y == tiles[0].positionInRoot.y }
    }

    @Test fun quickTilesFillAWideTablet() {
        val n = tilesInALine()
        assertTrue("as many as fit ($n)", n >= 4)
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun quickTilesStayTwoUpright() = assertEquals(2, tilesInALine())

    @Test @Config(qualifiers = "w412dp-h915dp-port-mdpi")
    fun quickTilesStayTwoOnAPhone() = assertEquals(2, tilesInALine())

    @Test fun quickTilesStayTwoWithPhoneChosen() = assertEquals(2, tilesInALine(LayoutChoice.PHONE))

    /** Where the offline card's "Turn off" ends: the card's far edge, near enough. */
    private fun offlineCardEnd(choice: LayoutChoice = LayoutChoice.AUTOMATIC): Dp {
        c.settings.setOfflineMode(true)
        compose.waitUntil(5_000) { c.settings.current.behavior.offlineMode }
        show(choice) { HomeScreen(0.dp) }
        waitForText(tr(R.string.turn_off))
        return bounds(tr(R.string.turn_off)).right
    }

    @Test fun homeCardsAreNotStretched() {
        val end = offlineCardEnd()
        assertTrue("within 640 dp and the page's margin ($end)", end <= 656.dp)
    }

    @Test fun homeCardsAsBeforeWithPhoneChosen() {
        val end = offlineCardEnd(LayoutChoice.PHONE)
        assertTrue("the whole width ($end)", end > 1200.dp)
    }

    private fun moods(choice: LayoutChoice = LayoutChoice.AUTOMATIC) {
        val tiles = (1..8).map { MoodItem("m$it", "Mood $it", "p$it", 0xFF6C4AB6) }
        show(choice) {
            SearchLanding(
                emptyList(), Loaded(Load.Ok(RankedCategories(tiles, emptyList())), false) {}, 0.dp, emptyList(),
                {}, {}, {}, {}, {}, {},
            )
        }
        waitForText("Mood 1")
    }

    private fun moodsInALine() = (1..8).count { bounds("Mood $it").top == bounds("Mood 1").top }

    @Test fun moodTilesFillAWideTablet() {
        moods()
        assertTrue("as many as fit (${moodsInALine()})", moodsInALine() >= 4)
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun moodTilesStayTwoUpright() {
        moods()
        assertEquals(2, moodsInALine())
    }

    @Test fun moodTilesStayTwoWithPhoneChosen() {
        moods(LayoutChoice.PHONE)
        assertEquals(2, moodsInALine())
    }
}
