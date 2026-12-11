package com.prism.music.ui.theme

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.PrismChromeGeometry
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

@Composable
internal fun ChromeEdgeHeight(compact: State<Float>, search: State<Float>, mini: State<Float>, inset: Dp, session: Boolean): Dp =
    ScrollOpticsPolicy.bottomHeight(PrismChromeGeometry.bounds(360f, compact.value, search.value, mini.value).height, inset.value, session).dp

/** Drawn inside the already-owned page source, so floating optics see its neutral/adaptive color fade. */
@Composable
internal fun ChromeEdgeTint(background: State<Color>, height: Dp, modifier: Modifier = Modifier, top: Boolean = false) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val color = background.value
        drawRect(if (top) Brush.verticalGradient(0f to color.copy(alpha = .80f), .35f to color.copy(alpha = .45f), .70f to color.copy(alpha = .12f), 1f to color.copy(alpha = 0f))
            else Brush.verticalGradient(0f to color.copy(alpha = 0f), .30f to color.copy(alpha = .12f), .65f to color.copy(alpha = .45f), 1f to color.copy(alpha = .80f)))
    }
}

/** A single masked progressive blur of the existing page capture, behind chrome but outside that source. */
@Composable
internal fun ChromeEdgeBlur(haze: HazeState, height: Dp, modifier: Modifier = Modifier, top: Boolean = false) {
    if (Build.VERSION.SDK_INT < 31) return
    val input = remember(haze) { HazeInput.Sources(state = haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    val style = remember(top) {
        HazeBlurStyle {
            blurRadius(20.dp)
            noiseFactor(0f)
            colorEffects(emptyList())
            progressive(HazeProgressive.verticalGradient(startIntensity = if (top) 1f else 0f, endIntensity = if (top) 0f else 1f))
            mask(Brush.verticalGradient(if (top) listOf(Color.Black, Color.Transparent) else listOf(Color.Transparent, Color.Black)))
        }
    }
    Box(modifier.fillMaxWidth().height(height).hazeBlur(input = input, style = style,
        performanceMode = dev.chrisbanes.haze.HazePerformanceMode.Default))
}
