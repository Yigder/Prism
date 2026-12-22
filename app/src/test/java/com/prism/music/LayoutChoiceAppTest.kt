package com.prism.music

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.data.prefs.NavTab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #895 in Prism itself: a Layout picked applies at once, and the page that was open stays. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class LayoutChoiceAppTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var scenario: ActivityScenario<PrismActivity>? = null

    @Before fun begin() {
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        org.robolectric.Shadows.shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, com.prism.music.playback.PlaybackService::class.java))
        runBlocking {
            c.settings.editNow { it.clear() }
            c.settings.setOnboarded(true); c.settings.setReduceMotion(true)
            c.settings.setNavTabs(listOf(NavTab.HOME, NavTab.LIBRARY, NavTab.SETTINGS))
            withTimeout(10_000) { c.settings.flow.first { it.onboarded && it.reduceMotion && NavTab.SETTINGS in it.navTabs } }
        }
        c.returningUser = true
        com.prism.music.ui.tour.Tour.markSeen(app)
    }

    @After fun end() {
        scenario?.close()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun waitFor(what: String, until: () -> Boolean) =
        runCatching { compose.waitUntil(20_000, until) }.getOrElse { throw AssertionError("never: $what", it) }
    private fun nodes(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
    private fun tap(text: String) = compose.onAllNodes(hasText(text) and hasClickAction()).let { waitFor(text) { it.fetchSemanticsNodes().isNotEmpty() }; it[0].performSemanticsAction(SemanticsActions.OnClick) }

    /** The tabs are a rail: one set, taller than wide. */
    private fun rail(): Boolean? = compose.onAllNodes(hasTestTag(NAV_TABS_TAG)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot?.let { it.height > it.width }

    private fun pick(v: LayoutChoice) = runBlocking { c.settings.setScreenLayout(v) }

    @Test fun thePickAppliesAtOnceAndKeepsThePage() {
        scenario = ActivityScenario.launch(PrismActivity::class.java)
        waitFor("the rail") { rail() == true }
        tap(tr(R.string.settings))
        tap(tr(R.string.tabs_mini_player))
        // The page beside the list: both are there.
        waitFor("the page") { nodes(tr(R.string.height)).isNotEmpty() }
        pick(LayoutChoice.PHONE)
        // Bottom tabs, and the page by itself: the list's other pages are gone.
        waitFor("bottom tabs") { rail() == false }
        waitFor("the page on its own") { nodes(tr(R.string.height)).isNotEmpty() && nodes(tr(R.string.backup_about)).isEmpty() }
        pick(LayoutChoice.AUTOMATIC)
        waitFor("the rail again") { rail() == true }
        compose.waitForIdle()
        assertTrue("still on the page", nodes(tr(R.string.height)).isNotEmpty())
    }
}
