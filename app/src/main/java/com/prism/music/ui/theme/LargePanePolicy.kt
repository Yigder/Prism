package com.prism.music.ui.theme

/** Sizes in dp; all decisions use the remaining content pane, not the full window. */
internal object LargePanePolicy {
    fun sidebarWidth(window: Float): Float = (window * .24f).coerceIn(240f, 300f)
    fun panelWidth(window: Float): Float = (window * .28f).coerceIn(276f, 360f)
    fun dockFraction(window: Float, sidebar: Float, panel: Float): Float = ((window - sidebar - panel - 480f) / 100f).coerceIn(0f, 1f)
    fun mainWidth(window: Float, sidebar: Float, panel: Float): Float = (window - sidebar - panel).coerceAtLeast(0f)
    fun sideCollection(width: Float, landscape: Boolean): Boolean = landscape && width >= 700f
    fun collectionSideWidth(width: Float): Float = (width * .4f).coerceIn(300f, 460f)
    fun heroHeight(width: Float, height: Float, ratio: Float, wide: Boolean): Float =
        if (wide) minOf(width * ratio, (height * .55f).coerceAtLeast(180f), 460f) else width * ratio
    fun heroRatio(width: Float, height: Float, ratio: Float, wide: Boolean): Float =
        if (wide) (heroHeight(width, height, ratio, true) / width.coerceAtLeast(1f)).coerceIn(.001f, ratio.coerceAtLeast(.001f)) else ratio
}
