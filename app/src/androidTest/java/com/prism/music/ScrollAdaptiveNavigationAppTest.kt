package com.prism.music

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real NavHost/playlist gesture smoke tests. Run on a phone-sized Android device. */
@RunWith(AndroidJUnit4::class)
class ScrollAdaptiveNavigationAppTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val shots = ScreenshotOnFailure()

    private fun hasTag(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun awaitCompact(compact: Boolean) {
        compose.waitUntil(10_000) { hasTag(if (compact) "prism:compact-nav" else "prism:expanded-nav") }
        compose.waitForIdle()
    }
    private fun start(enabled: Boolean, reduceMotion: Boolean = false) {
        Fixture.ready()
        Fixture.prismPlaylist("Scroll fixture", Fixture.songs(150))
        runBlocking {
            Fixture.container.settings.editNow {
                it[booleanPreferencesKey("nav_hide_on_scroll")] = enabled
                it[booleanPreferencesKey("reduce_motion")] = reduceMotion
            }
        }
        runBlocking { withTimeout(10_000) { while (Fixture.container.settings.current.navHideOnScroll != enabled) delay(20) } }
        Fixture.launch()
        compose.waitForTab("Library")
        awaitCompact(false)
        compose.tapTab("Library")
        compose.clickWhenFound(hasText("Scroll fixture") and hasClickAction(), 15_000)
        compose.waitForText("Test song 1")
        awaitCompact(false) // nesting alone does not collapse navigation
    }
    private fun downContent() = compose.onRoot().performTouchInput { swipeUp(startY = height * .75f, endY = height * .35f, durationMillis = 450) }
    private fun upContent() = compose.onRoot().performTouchInput { swipeDown(startY = height * .35f, endY = height * .72f, durationMillis = 450) }

    @Test fun scrollManualExpansionAndInactiveSearchRestore() {
        start(true)
        downContent(); awaitCompact(true)
        // The compact active tab expands in place, without popping the playlist.
        compose.clickWhenFound(hasTestTag("prism:expand-nav")); awaitCompact(false)
        downContent(); awaitCompact(true)
        // First Search tap remains on the playlist; X restores the compact presentation.
        compose.clickWhenFound(hasTestTag("prism:search-toggle"))
        compose.waitForText("Search music")
        compose.clickWhenFound(hasTestTag("prism:search-toggle")); awaitCompact(true)
        upContent(); awaitCompact(false)
        compose.onRoot().performTouchInput { swipeLeft(startX = width * .8f, endX = width * .2f, durationMillis = 400) }
        compose.waitForIdle()
        assertTrue(hasTag("prism:expanded-nav"))
    }

    @Test fun disabledAndReducedMotion() {
        start(false, reduceMotion = true)
        downContent(); compose.waitForIdle(); awaitCompact(false)
        upContent(); compose.waitForIdle(); awaitCompact(false)
    }
}
