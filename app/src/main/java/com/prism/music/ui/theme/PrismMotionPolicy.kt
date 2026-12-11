package com.prism.music.ui.theme

/** Platform-independent motion constants for new sidebars/panels. Existing phone specs stay unchanged. */
internal object PrismMotionPolicy {
    const val SIDEBAR_COLLAPSED_DP = 76f
    const val SIDEBAR_EXPANDED_DP = 224f
    const val PANEL_MS = 280
    const val SELECTION_MS = 180
    fun width(from: Float, to: Float, progress: Float): Float = from + (to - from) * GlassMaterialPolicy.unit(progress, 0f)
    fun labelAlpha(progress: Float): Float = ((GlassMaterialPolicy.unit(progress, 0f) - .2f) / .8f).coerceIn(0f, 1f)
}
