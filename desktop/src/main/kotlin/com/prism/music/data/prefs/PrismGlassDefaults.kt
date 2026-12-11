package com.prism.music.data.prefs

/** Official Build 7 glass defaults. Existing saved values take precedence. */
object PrismGlassDefaults {
    const val TINT = .50f
    const val BLUR = .20f
    const val WASH = .50f
    const val HIGHLIGHTS = .40f
    const val SHADOW = .60f
    val values = mapOf("glass_frost" to TINT, "glass_blur" to BLUR, "glass_wash" to WASH,
        "glass_highlights" to HIGHLIGHTS, "glass_shadow" to SHADOW)
    fun marker(value: Float, start: Float, end: Float): Float =
        if (!value.isFinite() || !start.isFinite() || !end.isFinite() || end <= start) 0f
        else ((value - start) / (end - start)).coerceIn(0f, 1f)
}
