package com.prism.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import com.prism.music.ui.collectionForegroundMotion
import com.prism.music.ui.components.LocalHeaderHaze
import com.prism.music.ui.components.LocalHeaderInk
import com.prism.music.ui.theme.GlassSurface
import com.prism.music.ui.theme.LocalHazeState

/** Header-only surface: one glass sample for a connected pair, never another opaque disc inside it. */
@Composable
internal fun CollectionHeaderCapsule(modifier: Modifier = Modifier, content: @Composable RowScope.(Color) -> Unit) {
    val haze = LocalHeaderHaze.current
    val estimatedInk = LocalHeaderInk.current ?: MaterialTheme.colorScheme.onSurface
    val backdrop = if (estimatedInk == Color.White) Color(0xFF202020) else Color(0xFFF0F0F0)
    val shape = RoundedCornerShape(50)
    CompositionLocalProvider(LocalHazeState provides haze, com.prism.music.ui.theme.LocalGlassBackdrop provides backdrop) {
        GlassSurface(modifier.height(42.dp), shape = shape, elevation = 1.dp, adaptive = true) {
            val ink = MaterialTheme.colorScheme.onSurface
            Row(Modifier.height(42.dp), verticalAlignment = Alignment.CenterVertically) { content(ink) }
        }
    }
}

@Composable
internal fun CollectionHeaderGlyph(icon: ImageVector, label: String, ink: Color, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).then(if (icon == com.prism.music.ui.theme.PrismIcons.More) Modifier.testTag("collectionHeaderMore") else Modifier).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp).collectionForegroundMotion(), tint = ink)
    }
}

@Composable
internal fun CollectionBack(modifier: Modifier = Modifier, label: String, onClick: () -> Unit) {
    CollectionHeaderCapsule(modifier) { ink ->
        CollectionHeaderGlyph(com.prism.music.ui.theme.PrismIcons.ArrowBack, label, ink, onClick)
    }
}

/** A hero's decorative image is an independent source, never a source that includes these controls. */
internal val LocalCollectionControlHaze = androidx.compose.runtime.compositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

@Composable
internal fun CollectionGlassAction(icon: ImageVector, label: String, size: androidx.compose.ui.unit.Dp = 42.dp,
    glyph: androidx.compose.ui.unit.Dp = 22.dp, enabled: Boolean = true, selectedColor: Color? = null, onClick: () -> Unit) {
    val heroHaze = LocalCollectionControlHaze.current
    val settings = com.prism.music.ui.theme.LocalAppSettings.current
    val backdrop = com.prism.music.ui.theme.LocalGlassBackdrop.current ?: MaterialTheme.colorScheme.background
    val sample = com.prism.music.ui.theme.glassSamplesThePage(android.os.Build.VERSION.SDK_INT, settings.liquidGlass, settings.frostedGlass)
    val flatHaze = dev.chrisbanes.haze.rememberHazeState()
    Box(Modifier.size(size)) {
        // A flat playlist/collection row has only the known page color under the button.
        if (heroHaze == null && sample) Box(Modifier.matchParentSize().clip(CircleShape).hazeSource(flatHaze).background(backdrop))
        CompositionLocalProvider(LocalHazeState provides (if (sample) heroHaze ?: flatHaze else null)) {
            GlassSurface(Modifier.matchParentSize(), shape = CircleShape, elevation = 1.dp, adaptive = true) {
                val ink = MaterialTheme.colorScheme.onSurface
                val neutral = if (ink == Color.White) Color(0xFF292929) else Color(0xFFF1F1F1)
                val fg = selectedColor?.let { com.prism.music.ui.theme.readableOn(it, neutral) } ?: ink
                Box(Modifier.fillMaxSize().clickable(enabled = enabled, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
                    Icon(icon, label, Modifier.size(glyph), tint = fg.copy(alpha = if (enabled) 1f else .38f))
                }
            }
        }
    }
}

@Composable
internal fun CollectionSideAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    CollectionGlassAction(icon, label, enabled = enabled, onClick = onClick)
}
