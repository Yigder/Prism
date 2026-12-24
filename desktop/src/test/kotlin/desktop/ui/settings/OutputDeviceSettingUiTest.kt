package desktop.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.prism.music.AppContainer
import com.prism.music.ui.screens.settings.SettingsTags
import com.prism.music.ui.theme.LocalContainer
import desktop.player.OutputChoice
import desktop.player.OutputChoiceTest
import desktop.test.TestSettings
import desktop.ui.theme.PrismDesktopTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 1.9.2 (PC3): Settings > Player > Output device picks where Prism Music plays, on a made-up computer's devices. */
class OutputDeviceSettingUiTest {
    @get:Rule val rule = createComposeRule()

    private fun show(choice: OutputChoice?) {
        val repo = TestSettings.fresh()
        rule.setContent {
            val st by repo.flow.collectAsState()
            PrismDesktopTheme(settings = st, systemDark = true) {
                CompositionLocalProvider(LocalContainer provides remember { AppContainer() }) {
                    SettingsScreen(repo, SettingsPage.PLAYER, {}, actions = SettingsActions(soundOutput = choice))
                }
            }
        }
        rule.waitForIdle()
    }

    private fun says(text: String) = rule.waitUntil(8_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun aDeviceIsPickedAndTheRowSaysWhenItIsNotConnected() {
        val c = OutputChoiceTest.Computer("Speakers", "Made-up Headset")
        val choice = OutputChoice(null, c::windowsNames, { c.own }, c)
        show(choice)
        fun row() = rule.onNode(hasText("Output device"))
        row().performScrollTo().assertTextContains("Same as Windows")
        row().performClick()
        rule.waitUntil(8_000) { rule.onAllNodesWithTag(SettingsTags.SHEET_OPTION).fetchSemanticsNodes().size == 3 }
        rule.onNode(hasTestTag(SettingsTags.SHEET_OPTION) and hasText("Made-up Headset")).performClick()
        rule.waitForIdle()
        assertEquals("Made-up Headset", choice.picked.value)
        row().assertTextContains("Made-up Headset")
        c.windows.remove("Made-up Headset")
        says("Made-up Headset · Not connected · Playing on Speakers")
        c.windows += "Made-up Headset"
        says("Made-up Headset")
        row().performClick()
        rule.waitForIdle()
        rule.onNode(hasTestTag(SettingsTags.SHEET_OPTION) and hasText("Same as Windows")).performClick()
        rule.waitForIdle()
        assertNull(choice.picked.value)
    }

    @Test fun withNoDevicesToPickFromThereIsNoRow() {
        show(null)
        assertEquals(0, rule.onAllNodesWithText("Output device").fetchSemanticsNodes().size)
    }

    @Test fun searchFindsIt() {
        assertTrue(SettingsSearch.find("output device").any { it.page == SettingsPage.PLAYER && it.title == "Output device" })
    }
}
