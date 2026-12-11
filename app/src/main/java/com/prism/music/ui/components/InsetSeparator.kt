package com.prism.music.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Draw inside the row's existing bounds; section owners decide whether a following row exists. */
internal fun Modifier.insetSeparator(enabled: Boolean, background: Color, leading: Dp, trailing: Dp = 16.dp): Modifier =
    if (!enabled) this else drawWithContent {
        drawContent()
        drawInsetSeparator(background, leading.toPx(), trailing.toPx(), size.height)
    }

internal fun DrawScope.drawInsetSeparator(background: Color, leading: Float, trailing: Float, bottom: Float) {
    val thickness = InsetSeparatorPolicy.pixels(density).toFloat()
    val start = leading.roundToInt().coerceAtLeast(0).toFloat()
    val end = trailing.roundToInt().coerceAtLeast(0).toFloat()
    val width = size.width - start - end
    val y = bottom.roundToInt().toFloat() - thickness
    if (width <= 0 || y < 0 || bottom > size.height + .5f) return
    val luminance = background.luminance()
    val ink = (if (InsetSeparatorPolicy.light(luminance)) Color.Black else Color.White).copy(alpha = InsetSeparatorPolicy.opacity(luminance))
    drawRect(ink, Offset(if (layoutDirection == LayoutDirection.Rtl) end else start, y), Size(width, thickness))
}
