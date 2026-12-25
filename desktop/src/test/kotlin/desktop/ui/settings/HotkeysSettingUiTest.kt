package desktop.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import com.prism.music.AppContainer
import com.prism.music.ui.theme.LocalContainer
import desktop.data.DesktopSettings
import desktop.os.HotkeyAction
import desktop.os.HotkeyProblem
import desktop.os.Hotkeys
import desktop.os.KeyCombo
import desktop.test.TestSettings
import desktop.ui.theme.PrismDesktopTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

/** 1.9.2: Settings > Keys & mouse > Shortcuts anywhere. No real shortcut is registered: the page only writes settings. */
@OptIn(ExperimentalTestApi::class)
class HotkeysSettingUiTest {
    private companion object {
        const val TAKEN = "Another program already uses these keys. Pick others."
    }

    @get:Rule val rule = createComposeRule()

    @After fun clear() {
        Hotkeys.problems.value = emptyMap()
        Hotkeys.recording.value = false
    }

    private fun press(key: Key, modifiers: List<Key> = emptyList()) {
        rule.onNodeWithTag(HotkeyTags.KEYS).performKeyInput {
            modifiers.forEach { keyDown(it) }
            pressKey(key)
            modifiers.forEach { keyUp(it) }
        }
        rule.waitForIdle()
    }

    /** What Java tells the window, before Compose. */
    private fun java(id: Int, code: Int, modifiers: Int) {
        assertFalse("it only watches", TakenKeys.dispatchKeyEvent(KeyEvent(source, id, 0L, modifiers, code, KeyEvent.CHAR_UNDEFINED)))
        rule.waitForIdle()
    }

    private val source = object : java.awt.Component() {}

    @Test fun theSwitchShowsTheRowsAndADialogSetsAndClearsTheKeys() {
        assumeFalse(desktop.app.Os.isLinux)
        val repo = TestSettings.fresh()
        fun keys() = DesktopSettings.hotkeys(repo.prefsNow.value)
        rule.setContent {
            val st by repo.flow.collectAsState()
            PrismDesktopTheme(settings = st, systemDark = true) {
                CompositionLocalProvider(LocalContainer provides remember { AppContainer() }) { SettingsScreen(repo, SettingsPage.KEYS_MOUSE, {}) }
            }
        }
        rule.waitForIdle()
        fun row(a: HotkeyAction) = rule.onNodeWithTag(HotkeyTags.row(a))
        row(HotkeyAction.PLAY_PAUSE).assertDoesNotExist()
        rule.onNode(isToggleable() and hasText("Use them while another program is in front")).performScrollTo()
            .performTouchInput { click(centerRight - Offset(30f, 0f)) }
        rule.waitUntil(5_000) { repo.prefsNow.value[DesktopSettings.hotkeysOn] == true }
        rule.waitForIdle()
        HotkeyAction.entries.forEach { row(it).assertExists() }

        row(HotkeyAction.PLAY_PAUSE).performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("nothing is held while the dialog listens", Hotkeys.recording.value)
        press(Key.P)
        rule.onNodeWithText("Hold Ctrl, Alt or the Windows key", substring = true).assertExists()
        rule.onNodeWithTag(HotkeyTags.SAVE).assertIsNotEnabled()
        press(Key.P, listOf(Key.CtrlLeft, Key.AltLeft))
        rule.onNodeWithText("Ctrl + Alt + P").assertExists()
        rule.onNodeWithTag(HotkeyTags.SAVE).assertIsEnabled().performClick()
        val set = KeyCombo(KeyCombo.CTRL or KeyCombo.ALT, 0x50)
        rule.waitUntil(5_000) { keys()[HotkeyAction.PLAY_PAUSE] == set }
        rule.waitForIdle()
        assertFalse(Hotkeys.recording.value)

        // The same keys for a second action are refused, naming the first.
        row(HotkeyAction.NEXT).performScrollTo().performClick()
        rule.waitForIdle()
        press(Key.P, listOf(Key.CtrlLeft, Key.AltLeft))
        rule.onNodeWithText("Play/pause already uses these keys.").assertExists()
        rule.onNodeWithTag(HotkeyTags.SAVE).assertIsNotEnabled()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertNull(keys()[HotkeyAction.NEXT])

        // Keys another program holds: only their release arrives here, and the dialog says why nothing was set.
        val ctrlAlt = InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK
        row(HotkeyAction.NEXT).performScrollTo().performClick()
        rule.waitForIdle()
        java(KeyEvent.KEY_RELEASED, KeyEvent.VK_ENTER, 0)
        rule.onNodeWithText(TAKEN).assertDoesNotExist()
        java(KeyEvent.KEY_PRESSED, KeyEvent.VK_CONTROL, InputEvent.CTRL_DOWN_MASK)
        java(KeyEvent.KEY_PRESSED, KeyEvent.VK_ALT, ctrlAlt)
        java(KeyEvent.KEY_RELEASED, KeyEvent.VK_D, ctrlAlt)
        rule.onNodeWithText("Ctrl + Alt + D").assertExists()
        rule.onNodeWithText(TAKEN).assertExists()
        rule.onNodeWithTag(HotkeyTags.SAVE).assertIsNotEnabled()
        java(KeyEvent.KEY_RELEASED, KeyEvent.VK_ALT, InputEvent.CTRL_DOWN_MASK)
        java(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONTROL, 0)
        rule.onNodeWithText(TAKEN).assertExists()
        // The next keys that do arrive take its place.
        java(KeyEvent.KEY_PRESSED, KeyEvent.VK_N, ctrlAlt)
        press(Key.N, listOf(Key.CtrlLeft, Key.AltLeft))
        java(KeyEvent.KEY_RELEASED, KeyEvent.VK_N, ctrlAlt)
        rule.onNodeWithText("Ctrl + Alt + N").assertExists()
        rule.onNodeWithText(TAKEN).assertDoesNotExist()
        rule.onNodeWithTag(HotkeyTags.SAVE).assertIsEnabled()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()

        // Windows said another program has them: the row says so.
        Hotkeys.problems.value = mapOf(HotkeyAction.PLAY_PAUSE to HotkeyProblem.TAKEN)
        rule.waitForIdle()
        val why = rule.onNodeWithText("Another program already uses these keys. Pick others.", useUnmergedTree = true)
        val title = rule.onNodeWithText("Play/pause", useUnmergedTree = true)
        assertEquals("in line with the row's words", title.getUnclippedBoundsInRoot().left.value, why.getUnclippedBoundsInRoot().left.value, 1f)

        row(HotkeyAction.PLAY_PAUSE).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(HotkeyTags.CLEAR).performClick()
        rule.waitUntil(5_000) { keys().isEmpty() }
    }

    @Test fun searchFindsItWhereTheAppRunsOnWindows() {
        val title = com.prism.music.tr(com.prism.music.R.string.d_hotkeys)
        assertEquals("Shortcuts anywhere", title)
        assertTrue(title in SettingsSearch.hiddenHere(linux = true, tray = true))
        assumeFalse(desktop.app.Os.isLinux)
        assertTrue(SettingsSearch.find("shortcuts anywhere").any { it.page == SettingsPage.KEYS_MOUSE })
    }
}
