package com.prism.music.ui.theme

/** Independent tablet geometry, in dp. Phones and short landscape retain existing chrome. */
internal object AdaptivePlayerPolicy {
    fun tablet(width: Int, height: Int) = width >= 760 && height >= 480
    fun accountWidth(width: Float) = (width * .26f).coerceIn(220f, 300f)
    fun playerWidth(width: Float) = (width * .30f).coerceIn(240f, 440f)
    fun sideFraction(width: Float) = ((width - 650f) / 100f).coerceIn(0f, 1f)
    fun topRoom(width: Float, mini: Float) = 72f + 66f * (1f-(sideFraction(width)*2f-1f).coerceIn(0f,1f)) * mini.coerceIn(0f,1f)
    // Exact reserved header slots: the nav does not depend on player expansion progress.
    data class HeaderSlots(val nav: Float, val mini: Float, val gap: Float, val stacked: Boolean)
    fun headerSlots(width: Float, playerWidth: Float, reservePlayer: Boolean): HeaderSlots {
        val w = width.coerceAtLeast(0f)
        if (!reservePlayer) return HeaderSlots(w, 0f, 0f, false)
        val m = playerWidth.coerceIn(0f, w)
        val gap = 8f.coerceAtMost(w)
        val stacked = w - m - gap < 340f
        return HeaderSlots(if (stacked) w else (w - m - gap).coerceAtLeast(0f), m, gap, stacked)
    }
    fun workspaceHeaderRoom(width: Float, playerWidth: Float, reservePlayer: Boolean, mini: Float): Float =
        68f + if (headerSlots(width, playerWidth, reservePlayer).stacked) 60f * mini.coerceIn(0f, 1f) else 0f
    fun paneVisibleHeight(fullHeight: Float, capsuleHeight: Float, progress: Float): Float {
        val full = fullHeight.coerceAtLeast(0f)
        val compact = capsuleHeight.coerceIn(0f, full)
        return compact + (full - compact) * progress.coerceIn(0f, 1f)
    }
    fun collectionHeader(width: Float) = (width * .25f).coerceIn(112f, 248f)
    fun cinematicHeight(width: Float, height: Float) = minOf(width / 2.4f, height * .55f, 460f).coerceAtLeast(1f)
}
