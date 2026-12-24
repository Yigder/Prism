package desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.sun.jna.Native
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import desktop.os.TaskbarNative
import desktop.os.ThumbBar
import desktop.os.ThumbButton
import desktop.os.ThumbGlyph
import desktop.os.ThumbIcon
import desktop.os.WindowsMedia
import desktop.os.logThumbs
import desktop.os.thumbButtons
import desktop.ui.chrome.ChromeIcons
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Previous, Play/Pause and Next under the preview of [window]'s taskbar button (Windows only). They go with the window:
 * the one the tray opens again gets its own. [onClick] is called on the UI thread.
 */
@Composable
internal fun TaskbarThumbButtons(window: java.awt.Window, playing: Boolean, onClick: (ThumbButton) -> Unit) {
    if (!WindowsMedia.isWindows) return
    val click by rememberUpdatedState(onClick)
    var bar by remember(window) { mutableStateOf<ThumbBar?>(null) }
    DisposableEffect(window) { onDispose { bar?.close() } }
    LaunchedEffect(window) {
        while (!window.isDisplayable) delay(100)
        bar = runCatching { ThumbBar(TaskbarNative(Native.getComponentPointer(window))) { b -> SwingUtilities.invokeLater { click(b) } } }
            .onFailure { logThumbs("start: $it") }.getOrNull()
    }
    val shown = bar ?: return
    // Read again when the window goes to a screen with another scaling.
    val density = LocalDensity.current.density
    val size = thumbIconSize(window.graphicsConfiguration?.defaultTransform?.scaleX ?: density.toDouble())
    val dark = remember(playing, size) { darkTaskbar() }
    val tint = if (dark) Color.White else Color(0xFF1B1B1B)
    val previous = thumbIcon(rememberVectorPainter(ChromeIcons.Previous), size, tint)
    val play = thumbIcon(rememberVectorPainter(ChromeIcons.Play), size, tint)
    val pause = thumbIcon(rememberVectorPainter(ChromeIcons.Pause), size, tint)
    val next = thumbIcon(rememberVectorPainter(ChromeIcons.Next), size, tint)
    LaunchedEffect(shown, playing, previous, play, pause, next) {
        shown.show(
            thumbButtons(playing) {
                when (it) {
                    ThumbGlyph.PREVIOUS -> previous
                    ThumbGlyph.PLAY -> play
                    ThumbGlyph.PAUSE -> pause
                    ThumbGlyph.NEXT -> next
                }
            },
        )
    }
}

/** Windows' small icon: 16 pixels at 100%. */
internal fun thumbIconSize(scale: Double): Int = (16 * scale).roundToInt().coerceIn(16, 64)

@Composable
private fun thumbIcon(painter: Painter, size: Int, tint: Color): ThumbIcon = remember(painter, size, tint) { drawThumbIcon(painter, size, tint) }

internal fun drawThumbIcon(painter: Painter, size: Int, tint: Color): ThumbIcon {
    val bitmap = ImageBitmap(size, size)
    val area = Size(size.toFloat(), size.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), area) {
        with(painter) { draw(area, colorFilter = ColorFilter.tint(tint)) }
    }
    return ThumbIcon(size, bitmap.toAwtImage().getRGB(0, 0, size, size, null, 0, size))
}

/** The preview the buttons sit in follows Windows' own theme (the taskbar's), not the apps'. */
private fun darkTaskbar(): Boolean = runCatching {
    Advapi32Util.registryGetIntValue(
        WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "SystemUsesLightTheme",
    ) == 0
}.getOrDefault(true)
