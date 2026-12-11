package com.prism.desktop

/** Sizes in dp; all decisions use the remaining content pane, not the full window. */
internal object LargePanePolicy {
    /** Dock when space permits; very narrow windows retain a usable browse pane. */
    fun playerWidth(window:Float,left:Float,preferred:Float):Float = minOf(preferred.coerceIn(230f,440f),(window-left).coerceAtLeast(1f))
    fun dockedWidth(window:Float,left:Float,player:Float):Float = minOf(player,(window-left-320f).coerceAtLeast(0f))
    data class Shell(val left: Float, val leftGap: Float, val right: Float, val rightGap: Float, val center: Float, val player: Float) {
        val centerStart get() = left + leftGap
        val centerEnd get() = centerStart + center
    }
    /** All measurements are in the padded root; resize handles live only in the gutters. */
    fun shell(window:Float,sidebar:Float,sidebarProgress:Float,preferredPlayer:Float,playerProgress:Float,immersiveProgress:Float):Shell {
        val width=window.coerceAtLeast(1f)
        val sp=sidebarProgress.coerceIn(0f,1f);val pp=playerProgress.coerceIn(0f,1f);val ip=immersiveProgress.coerceIn(0f,1f)
        val left=(sidebar*sp).coerceIn(0f,(width-1f).coerceAtLeast(0f))
        val lg=(8f*sp).coerceAtMost((width-left-1f).coerceAtLeast(0f))
        val rg=(8f*pp*(1f-ip)).coerceAtMost((width-left-lg-1f).coerceAtLeast(0f))
        val dock=dockedWidth(width-rg,left+lg,playerWidth(width,left+lg,preferredPlayer))*pp
        val center=(width-left-lg-dock-rg).coerceAtLeast(1f)
        return Shell(left,lg,dock,rg,center,dock*(1f-ip)+width*ip)
    }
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
    /** Transient leading pane plus trailing player peek; the player retains its full logical width. */
    data class TabletShell(val left: Float, val leading: Float, val center: Float, val player: Float, val playerShift: Float, val dock: Float)
    fun tabletShell(window: Float, settings: Float, player: Float, immersive: Float): TabletShell {
        val w = window.coerceAtLeast(1f)
        val a = settings.coerceIn(0f, 1f)
        val p = player.coerceIn(0f, 1f)
        val i = immersive.coerceIn(0f, 1f)
        val dock = (w * .30f).coerceIn(240f, 440f).coerceAtMost(w)
        val side = if (w < 680f) w * .80f else dock
        val left = side * a
        val leading = (side + 8f) * a
        val shift = (dock - 52f).coerceAtLeast(0f) * a * p * (1f-i)
        val trailing = ((dock + 8f) * p - shift).coerceAtLeast(0f) * (1f-i)
        return TabletShell(left, leading, (w-leading-trailing).coerceAtLeast(1f), dock*(1f-i)+w*i, shift, dock)
    }

}
