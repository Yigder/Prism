package com.prism.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.tv.TAG_SETTINGS
import com.prism.music.ui.tv.TvSetting
import com.prism.music.ui.tv.TvSettingGroup
import com.prism.music.ui.tv.TvSettingsScreen
import com.prism.music.ui.tv.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.9.2, TV Settings: Left from a row keeps the page; a closed picker or explanation gives its row the focus back. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = android.app.Application::class)
class TvSettingsFocusTest {
    @get:Rule val compose = createComposeRule()

    private var group by mutableIntStateOf(0)
    private var panel by mutableStateOf(false)

    private fun show(direction: androidx.compose.ui.unit.LayoutDirection = androidx.compose.ui.unit.LayoutDirection.Ltr) {
        val groups = (0 until 6).map { g -> TvSettingGroup("Page $g", PrismIcons.Info, (0 until 5).map { TvSetting("Setting $g $it", "Value", info = "About") }) }
        compose.setContent {
            TvTheme(AppSettings()) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
                    TvSettingsScreen(groups, group, { group = it }, {}, {}, panelOpen = panel)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNode(hasTestTag("$TAG_SETTINGS/$tag"), useUnmergedTree = true)
    private fun focusedOn(tag: String) =
        compose.onAllNodes(hasTestTag("$TAG_SETTINGS/$tag") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun leftFromARowLowOnThePageStaysOnThatPage() {
        show()
        node("setting/3").requestFocus()
        node("setting/3").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals(0, group)
        assertEquals(true, focusedOn("group/0"))
    }

    /** Right to left, the pages are on the right: Right goes to them. */
    @Test fun rightDoesTheSameInArabic() {
        show(androidx.compose.ui.unit.LayoutDirection.Rtl)
        node("setting/3").requestFocus()
        node("setting/3").performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals(0, group)
        assertEquals(true, focusedOn("group/0"))
    }

    @Test fun aClosedPanelGivesTheFocusBackToWhereItWasOpened() {
        show()
        for (from in listOf("setting/3", "info/2")) {
            node(from).requestFocus()
            compose.waitForIdle()
            panel = true
            compose.waitForIdle()
            // What the closing panel did: the focus fell to the list on the left.
            node("group/2").requestFocus()
            compose.waitForIdle()
            panel = false
            compose.waitUntil(5_000) { focusedOn(from) }
            assertEquals(from, 0, group)
        }
    }
}
