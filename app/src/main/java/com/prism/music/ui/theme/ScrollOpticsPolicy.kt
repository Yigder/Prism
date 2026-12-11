package com.prism.music.ui.theme

/** Scroll-position driven only. No animation clock, palette extraction, or media state. */
internal object ScrollOpticsPolicy {
    fun heroProgress(scrollPx: Float, heroPx: Float): Float =
        if (heroPx.isFinite() && heroPx > 0f && scrollPx.isFinite()) (scrollPx / heroPx).coerceIn(0f, 1f) else 0f
    fun heroBlur(progress: Float): Float {
        val t = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        return when {
            t <= .25f -> t * 12f
            t <= .50f -> 3f + (t - .25f) * 28f
            t <= .75f -> 10f + (t - .50f) * 40f
            else -> 20f + (t - .75f) * 32f
        }
    }
    fun topFade(progress: Float): Float {
        val t = ((progress - .62f) / .38f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    // Fade begins 52dp above the highest floating control. Controls are 8dp from safe bottom.
    fun bottomHeight(chromeDp: Float, insetDp: Float, session: Boolean): Float =
        chromeDp.coerceAtLeast(0f) + insetDp.coerceAtLeast(0f) + 60f + if (session) 42f else 0f
    fun bottomOpacity(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return when {
            t <= .30f -> t * .12f / .30f
            t <= .65f -> .12f + (t - .30f) * .33f / .35f
            else -> .45f + (t - .65f) * .35f / .35f
        }
    }
}
