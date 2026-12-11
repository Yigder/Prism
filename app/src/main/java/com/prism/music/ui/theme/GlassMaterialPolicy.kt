package com.prism.music.ui.theme

import com.prism.music.data.prefs.PrismGlassDefaults

/** Schmitt trigger for a neutral optical material. Inputs are linear relative luminance. */
internal object GlassMaterialPolicy {
    fun unit(value: Float, fallback: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else fallback
    const val SHADOW_RADIUS_DP = 10f
    const val SHADOW_OFFSET_DP = 2f
    fun shadowAlpha(slider: Float, darkTone: Float): Float = unit(slider, PrismGlassDefaults.SHADOW) * (.30f - .15f * unit(darkTone, 0f))
    fun washAlpha(wash: Float, lens: Boolean): Float = if (lens) .12f + unit(wash, PrismGlassDefaults.WASH) * .48f else unit(wash, PrismGlassDefaults.WASH) * .66f
    fun specular(base: Float, highlights: Float): Float = (base * unit(highlights, PrismGlassDefaults.HIGHLIGHTS) * 2.2f).coerceIn(0f, 1f)
    data class Edges(val specular: Float, val rim: Float, val sides: Float, val shadow: Float,
                     val ambient: Float, val outline: Float, val outlineEnds: Float)
    private val clearDark = Edges(.52f, .55f, .10f, .18f, .22f, .26f, 0f)
    private val clearLight = Edges(.55f, 1f, .05f, .10f, .30f, .32f, 0f)
    private val regularDark = Edges(.48f, .45f, .10f, .22f, .12f, .28f, .10f)
    private val regularLight = Edges(.48f, .70f, .05f, .14f, .15f, .32f, .42f)
    fun edges(dark: Boolean, clear: Boolean): Edges = when {
        clear && dark -> clearDark
        clear -> clearLight
        dark -> regularDark
        else -> regularLight
    }
    fun calibratedHighlight(seed: Float, slider: Float): Float = (seed * unit(slider, PrismGlassDefaults.HIGHLIGHTS) / .65f).coerceIn(0f, 1f)
    fun blurRadius(maxDp: Float, scale: Float): Float = maxDp.coerceAtLeast(0f) * (if (scale.isFinite()) scale.coerceIn(0f, 1f) else PrismGlassDefaults.BLUR)
    fun remaining(start: Float, fraction: Float): Float = start * (1f - if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f)
    fun dark(luminance: Float, previous: Boolean?): Boolean = when (previous) {
        true -> luminance < .42f
        false -> luminance < .27f
        null -> luminance < .35f
    }
    /** Visible fraction of a sheet; rounded to avoid redundant native blur radius changes. */
    fun sheetExposure(windowHeight: Float, top: Float, sheetHeight: Float): Float {
        if (!windowHeight.isFinite() || !top.isFinite() || !sheetHeight.isFinite() || sheetHeight <= 0f) return 0f
        return ((windowHeight - top) / sheetHeight).coerceIn(0f, 1f)
    }
}
