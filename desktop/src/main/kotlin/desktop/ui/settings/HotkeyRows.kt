package desktop.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.data.prefs.SettingsRepository
import com.prism.music.tr
import com.prism.music.ui.screens.settings.LinkRow
import desktop.data.setHotkey
import desktop.os.HotkeyAction
import desktop.os.HotkeyProblem
import desktop.os.HotkeyRefusal
import desktop.os.Hotkeys
import desktop.os.KeyCombo

/** Test tags of "Shortcuts anywhere". */
object HotkeyTags {
    fun row(action: HotkeyAction) = "hotkey_row_${action.name}"
    const val KEYS = "hotkey_keys"
    const val SAVE = "hotkey_save"
    const val CLEAR = "hotkey_clear"
}

/** One row for each action: its keys, and why they don't work when they don't. A click asks for new ones. */
@Composable
internal fun HotkeyRows(prefs: SettingsRepository, keys: Map<HotkeyAction, KeyCombo>) {
    val problems by Hotkeys.problems.collectAsState()
    var asking by remember { mutableStateOf<HotkeyAction?>(null) }
    HotkeyAction.entries.forEach { action ->
        val set = keys[action]
        val problem = problems[action].takeIf { set != null }
        val why: (@Composable ColumnScope.() -> Unit)? = if (problem == null) null else {
            {
                Text(
                    tr(if (problem == HotkeyProblem.TAKEN) R.string.d_hotkeys_taken else R.string.d_hotkeys_failed),
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
        }
        LinkRow(
            action.label, Modifier.testTag(HotkeyTags.row(action)), value = set?.shown() ?: tr(R.string.d_hotkeys_not_set),
            changed = set != null,
            below = why,
        ) { asking = action }
    }
    asking?.let { action -> HotkeyDialog(action, keys, onSave = { prefs.setHotkey(action, it) }) { asking = null } }
}

/** Java's codes of the keys that only modify: Shift, Ctrl, Alt, AltGr; and the Windows key's two. */
internal val MODIFIER_CODES = setOf(16, 17, 18, 65406)
internal val WINDOWS_CODES = setOf(157, 524)

/** The pressed keys as a combination; [win]: the Windows key is down (Java doesn't count it as a modifier). */
private fun pressed(event: KeyEvent, win: Boolean): Pair<Int, Int?> {
    var mods = 0
    if (event.isCtrlPressed) mods = mods or KeyCombo.CTRL
    if (event.isAltPressed) mods = mods or KeyCombo.ALT
    if (event.isShiftPressed) mods = mods or KeyCombo.SHIFT
    if (win || event.isMetaPressed) mods = mods or KeyCombo.WIN
    return mods to KeyCombo.windowsKey(event.key.nativeKeyCode)
}

@Composable
private fun HotkeyDialog(action: HotkeyAction, keys: Map<HotkeyAction, KeyCombo>, onSave: (KeyCombo?) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf<KeyCombo?>(null) }
    var refusal by remember { mutableStateOf<HotkeyRefusal?>(null) }
    var win by remember { mutableStateOf(false) }
    val taken by TakenKeys.seen.collectAsState()
    val focus = remember { FocusRequester() }
    // Nothing is registered while this is open: Windows would keep a registered press from reaching it.
    DisposableEffect(Unit) {
        Hotkeys.recording.value = true
        TakenKeys.start()
        onDispose {
            TakenKeys.stop()
            Hotkeys.recording.value = false
        }
    }
    // The Windows key let go over the Start menu it opened: that is never told here.
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (!focused) {
            win = false
            TakenKeys.forget()
        }
    }
    val other = typed?.let { t -> keys.entries.firstOrNull { it.value == t && it.key != action }?.key }
    val why = when {
        taken != null -> tr(R.string.d_hotkeys_taken)
        refusal == HotkeyRefusal.NO_MODIFIER -> tr(R.string.d_hotkeys_need_modifier)
        refusal == HotkeyRefusal.F_NO_MODIFIER -> tr(R.string.d_hotkeys_need_modifier_f)
        refusal == HotkeyRefusal.KEY -> tr(R.string.d_hotkeys_other_key)
        other != null -> tr(R.string.d_hotkeys_used_by, other.label)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.label) },
        text = {
            // In here: the dialog's words are placed after the code around them has run.
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(
                Modifier.fillMaxWidth().heightIn(min = 112.dp).testTag(HotkeyTags.KEYS).focusRequester(focus)
                    .onPreviewKeyEvent { event ->
                        val code = event.key.nativeKeyCode
                        if (code in WINDOWS_CODES) {
                            win = event.type == KeyEventType.KeyDown
                            return@onPreviewKeyEvent true
                        }
                        if (event.type != KeyEventType.KeyDown || code in MODIFIER_CODES) return@onPreviewKeyEvent false
                        val (mods, key) = pressed(event, win)
                        // Tab and Esc alone stay the dialog's: on to its buttons, and out.
                        if ((code == 9 || code == 27) && mods and (KeyCombo.SHIFT.inv()) == 0) return@onPreviewKeyEvent false
                        val combo = key?.let { KeyCombo(mods, it) }
                        refusal = if (combo == null) HotkeyRefusal.KEY else combo.refusal()
                        typed = combo.takeIf { refusal == null }
                        true
                    }
                    .focusable(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(tr(R.string.d_hotkeys_press))
                Text((taken ?: typed ?: keys[action])?.shown() ?: tr(R.string.d_hotkeys_not_set), style = MaterialTheme.typography.titleLarge)
                if (why != null) Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(typed); onDismiss() }, enabled = typed != null && other == null && taken == null, modifier = Modifier.testTag(HotkeyTags.SAVE)) {
                Text(tr(R.string.save))
            }
        },
        dismissButton = {
            Row {
                if (keys[action] != null) TextButton(onClick = { onSave(null); onDismiss() }, modifier = Modifier.testTag(HotkeyTags.CLEAR)) {
                    Text(tr(R.string.clear))
                }
                TextButton(onClick = onDismiss) { Text(tr(R.string.cancel)) }
            }
        },
    )
}
