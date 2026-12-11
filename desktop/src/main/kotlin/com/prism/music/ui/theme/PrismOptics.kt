package com.prism.music.ui.theme

import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.OpticalSizePoint
import dev.chrisbanes.haze.glass.OpticalSizeValue

/** Shared Android/JVM optical configuration. */
internal fun liquidOptics(clear: Boolean, scale: Float): GlassOptics {
    fun radius(dp: Float) = GlassMaterialPolicy.blurRadius(dp, scale).dp
    return if (clear) GlassOptics.clear.copy(
        refractionStrength = .85f, refractionHeightFraction = .35f,
        refractionDisplacement = 56.dp, refractionDetailIntensity = .76f,
        refractionProfile = RefractionProfile.Edge(28.dp),
        depth = OpticalSizeValue.Fixed(1f), blurRadius = OpticalSizeValue.Fixed(radius(8f)),
    ) else GlassOptics.regular.copy(
        refractionStrength = .7f, refractionHeightFraction = .15f,
        refractionDisplacement = 48.dp, refractionDetailIntensity = 0f,
        refractionProfile = RefractionProfile.Edge(20.dp),
        depth = OpticalSizeValue.Fixed(1f),
        blurRadius = OpticalSizeValue.Responsive(
            OpticalSizePoint(64.dp, radius(20f)), OpticalSizePoint(176.dp, radius(24f)), OpticalSizePoint(220.dp, radius(25f)),
        ),
    )
}

