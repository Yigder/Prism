package com.prism.music.ui.theme

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp

/** Backdrop estimates come from the existing page palette, not from pixels containing the glass itself. */
internal val LocalGlassBackdrop = compositionLocalOf<Color?> { null }
internal val LocalAdaptiveGlassDark = compositionLocalOf<Boolean?> { null }
internal class GlassPageRegistry(val currentKey: () -> String?) {
    val colors = mutableStateMapOf<String, Pair<Any, Color>>()
}
internal val LocalGlassPageRegistry = compositionLocalOf<GlassPageRegistry?> { null }

internal data class RootAppearance(val entry: String?, val background: State<Color>, val tone: State<Float>)
internal val LocalRootAppearance = compositionLocalOf<RootAppearance?> { null }
private data class AppearanceTarget(val background: Color, val dark: Boolean)

/** One transition for navigation palette and neutral chrome. The page palette is a stable
 * representative luminance; scrolling artwork is deliberately not a material target. */
@Composable
internal fun rememberRootAppearance(entry: String?, target: Color, reducedMotion: Boolean): RootAppearance {
    var previousDark by remember(entry) { mutableStateOf<Boolean?>(null) }
    val dark = GlassMaterialPolicy.dark(target.luminance(), previousDark)
    SideEffect { previousDark = dark }
    val transition = updateTransition(AppearanceTarget(target, dark), label = "root appearance")
    val bg = transition.animateColor(transitionSpec = { if (reducedMotion) snap() else tween(360) }, label = "page palette") { it.background }
    val tone = transition.animateFloat(transitionSpec = { if (reducedMotion) snap() else tween(360) }, label = "neutral tone") { if (it.dark) 1f else 0f }
    return remember(entry, bg, tone) { RootAppearance(entry, bg, tone) }
}

@Composable
internal fun RegisterGlassPageColor(color: Color) {
    val registry = LocalGlassPageRegistry.current ?: return
    val key = com.prism.music.ui.LocalCollectionEntry.current ?: remember(registry) { registry.currentKey() } ?: return
    val owner = remember { Any() }
    SideEffect { registry.colors[key] = owner to color }
    DisposableEffect(registry, key, owner) {
        onDispose { if (registry.colors[key]?.first === owner) registry.colors.remove(key) }
    }
}

@Composable
internal fun adaptiveGlassDark(backdrop: Color): Boolean {
    var prior by remember { mutableStateOf<Boolean?>(null) }
    val next = GlassMaterialPolicy.dark(backdrop.luminance(), prior)
    SideEffect { if (prior != next) prior = next }
    return next
}

@Composable
internal fun AdaptiveGlassContent(backdrop: Color = LocalGlassBackdrop.current ?: MaterialTheme.colorScheme.background, content: @Composable () -> Unit) {
    val dark = LocalRootAppearance.current?.let { it.tone.value >= .5f } ?: LocalAdaptiveGlassDark.current ?: adaptiveGlassDark(backdrop)
    val ink = if (dark) Color.White else Color.Black
    val base = if (dark) Color(0xFF292929) else Color(0xFFF1F1F1)
    val scheme = MaterialTheme.colorScheme
    val accent = if (dark) readableOn(LocalUserAccent.current, Color(0xFF242426)) else LocalUserAccent.current
    val muted = (if (dark) Color(0xFFEBEBF5) else Color(0xFF3C3C43)).copy(alpha = .60f)
    val colors = remember(scheme, ink, base, accent, muted) {
        scheme.copy(onSurface = ink, onBackground = ink, onSurfaceVariant = muted, primary = accent)
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalAdaptiveGlassDark provides dark, LocalGlassBackdrop provides backdrop,
            LocalContentColor provides ink, content = content)
    }
}
