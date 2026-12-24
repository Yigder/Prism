package desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.prism.music.data.prefs.SettingsRepository
import desktop.data.DesktopSettings
import desktop.data.hotkeysToHold
import desktop.os.HotkeyAction
import desktop.os.HotkeyService
import desktop.os.Hotkeys
import desktop.os.WindowsHotkeyNative
import desktop.os.WindowsMedia
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Keeps Windows' shortcuts as Settings has them, until the app closes (Windows only). [onAction]: on the UI thread. */
@Composable
internal fun GlobalShortcuts(prefs: SettingsRepository, onAction: (HotkeyAction) -> Unit) {
    if (!WindowsMedia.isWindows) return
    val act by rememberUpdatedState(onAction)
    val service = remember { HotkeyService(::WindowsHotkeyNative) { action -> SwingUtilities.invokeLater { act(action) } } }
    DisposableEffect(service) { onDispose { service.close() } }
    LaunchedEffect(service) {
        combine(prefs.prefsNow.map(DesktopSettings::hotkeysToHold).distinctUntilChanged(), Hotkeys.recording) { b, recording -> b to recording }
            .collect { (bindings, recording) -> service.apply(bindings, recording) }
    }
}
