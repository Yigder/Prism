package com.prism.music.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.Image
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.prism.music.R

val LocalUserAccent = compositionLocalOf { Color(0xFFFA435C) }

/** Dark, tonal decorative variants for white text, not for genuine artwork. */
fun accentDecor(accent: Color, variant: Int): Color {
    var mix = .25f + Math.floorMod(variant, 5) * .085f
    while (mix < .95f && contrastRatio(lerp(accent, Color.Black, mix), Color.White) < 4.5f) mix += .05f
    return lerp(accent, Color.Black, mix.coerceAtMost(1f))
}
fun accentDecorRun(accent: Color): List<Color> = (0..4).map { accentDecor(accent, it) }

@Composable
fun PrismGlassMark(modifier: Modifier = Modifier, description: String? = null, tint: Color = LocalUserAccent.current) {
    Image(painterResource(R.drawable.prism_glass_monochrome), description, modifier, colorFilter = ColorFilter.tint(tint))
}
