package com.prism.music

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.tv.TAG_HOME
import com.prism.music.ui.tv.TvHomeScreen
import com.prism.music.ui.tv.TvItem
import com.prism.music.ui.tv.TvShelf
import com.prism.music.ui.tv.TvTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Prism TV's Home while it loads (found on a slow Android TV 11): Search stands in and has focus; when the rows come it
 * goes, and focus moves to the first card, never left on the side navigation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = android.app.Application::class)
class TvHomeFocusTest {
    @get:Rule val compose = createComposeRule()

    private fun focusedOn(tag: String) =
        compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun whenTheRowsComeFocusMovesFromSearchToTheFirstCard() {
        var shelves by mutableStateOf(emptyList<TvShelf>())
        compose.setContent {
            TvTheme(AppSettings()) {
                CompositionLocalProvider(LocalTvScreen provides "section:HOME") {
                    TvHomeScreen("Good evening", false, { null }, shelves, {}, {}, {}, { _, _ -> }, onSearch = {})
                }
            }
        }
        compose.waitUntil(5_000) { focusedOn("$TAG_HOME/search") }
        shelves = listOf(TvShelf("Quick picks", listOf(TvItem("a", "Song A", "Artist", null), TvItem("b", "Song B", "Artist", null))))
        compose.waitUntil(5_000) { focusedOn("$TAG_HOME/row0/0") }
    }

    /** 1.9.2: with the focus moved on (to the side navigation) before the rows come, the first card leaves it there. */
    @Test fun rowsThatComeAfterTheListenerHasMovedOnLeaveTheFocusAlone() {
        var shelves by mutableStateOf(emptyList<TvShelf>())
        compose.setContent {
            TvTheme(AppSettings()) {
                Row {
                    Box(Modifier.size(48.dp).testTag("side").focusable())
                    CompositionLocalProvider(LocalTvScreen provides "section:HOME") {
                        TvHomeScreen("Good evening", false, { null }, shelves, {}, {}, {}, { _, _ -> }, onSearch = {})
                    }
                }
            }
        }
        compose.waitUntil(5_000) { focusedOn("$TAG_HOME/search") }
        compose.onNodeWithTag("side").requestFocus()
        compose.waitForIdle()
        shelves = listOf(TvShelf("Quick picks", listOf(TvItem("a", "Song A", "Artist", null))))
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        assertTrue("the focus stays where the listener put it", focusedOn("side"))
    }
}
