package com.prism.music.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.prism.music.ui.theme.contrastRatio
import com.prism.music.ui.theme.readableOn
import com.prism.music.ui.theme.LocalRootAppearance

@Composable
internal fun MenuAppearance(surface: Color, opacity: Float, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val under = LocalRootAppearance.current?.background?.value ?: scheme.background
    val background = surface.copy(alpha = opacity.coerceIn(0f, 1f)).compositeOver(under)
    val ink = if (contrastRatio(Color.White, background) >= 4.5f) Color.White else Color.Black
    val secondary = readableOn(lerp(ink, background, .20f), background)
    val accent = readableOn(scheme.primary, background)
    val error = readableOn(scheme.error, background)
    val group = lerp(background, ink, .10f)
    val colors = scheme.copy(surface = background, onSurface = ink, onBackground = ink,
        onSurfaceVariant = secondary, primary = accent, error = error, surfaceContainerHigh = group,
        surfaceContainer = group, outline = secondary, outlineVariant = lerp(background, ink, .18f))
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}
