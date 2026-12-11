package com.prism.music.ui.theme

/** Independent tablet geometry, in dp. Phones and short landscape retain existing chrome. */
internal object AdaptivePlayerPolicy {
    fun tablet(width: Int, height: Int) = width >= 760 && height >= 480
    fun accountWidth(width: Float) = playerWidth(width)
    const val OUTER_MARGIN = 8f
    const val PANE_GAP = 8f
    const val CAPSULE_HEIGHT = 52f
    fun playerWidth(width: Float): Float {
        val w = width.coerceAtLeast(0f)
        return (w * .30f).coerceIn(240f, 440f).coerceAtMost((w - PANE_GAP - 240f).coerceAtLeast(0f))
    }
    fun compressedPlayerWidth(width: Float, settingsProgress: Float) =
        width.coerceAtLeast(0f) * (1f - .30f * settingsProgress.coerceIn(0f, 1f))
    fun sideProgress(account: Float, player: Float): Pair<Float, Float> {
        val a = account.coerceIn(0f, 1f)
        val p = player.coerceIn(0f, 1f)
        val total = maxOf(1f, a + p)
        return a / total to p / total
    }
    data class PaneInsets(val leading: Float, val trailing: Float)
    fun paneInsets(width: Float, account: Float, player: Float): PaneInsets {
        val w = width.coerceAtLeast(0f)
        val pane = playerWidth(w) + PANE_GAP
        val (a, p) = sideProgress(account, player)
        return PaneInsets(OUTER_MARGIN + pane * a, OUTER_MARGIN + pane * p)
    }
    // Landscape Settings moves the workspace, not the logical player state. The trailing
    // reservation shrinks only by the amount the actual docked pane moves offscreen.
    data class SlidingWorkspace(val leading: Float, val trailing: Float, val playerShift: Float)
    fun slidingWorkspace(width: Float, account: Float, player: Float): SlidingWorkspace {
        val a = account.coerceIn(0f, 1f)
        val p = player.coerceIn(0f, 1f)
        val side = playerWidth(width)
        val peek = minOf(52f, side)
        val shift = (side + OUTER_MARGIN - peek).coerceAtLeast(0f) * a * p
        return SlidingWorkspace((side + PANE_GAP) * a, ((side + PANE_GAP) * p - shift).coerceAtLeast(0f), shift)
    }
    fun contentInset(width: Float) = (width.coerceAtLeast(0f) * .025f).coerceIn(16f, 24f)
    fun portraitSettingsWidth(width: Float) = width.coerceAtLeast(0f) * .80f
    fun bottomSlots(width: Float, playerWidth: Float, reservePlayer: Boolean): HeaderSlots {
        val w = width.coerceAtLeast(0f)
        if (!reservePlayer) return HeaderSlots(w, 0f, 0f, false)
        val gap = minOf(PANE_GAP, w)
        val mini = playerWidth.coerceIn(0f, w)
        val stacked = w - mini - gap < 280f
        return HeaderSlots(if (stacked) w else w - mini - gap, mini, gap, stacked)
    }
    fun bottomRoom(width: Float, playerWidth: Float, reservePlayer: Boolean, mini: Float) =
        72f + if (bottomSlots(width, playerWidth, reservePlayer).stacked) 60f * mini.coerceIn(0f, 1f) else 0f
    fun compactCollectionPlay(width: Float) = (width * .38f).coerceIn(100f, 140f)
    fun immersiveDragProgress(start: Float, dragPx: Float, travelPx: Float) =
        (start.coerceIn(0f, 1f) - dragPx.coerceAtLeast(0f) / travelPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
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
    fun collectionHeader(width: Float) = (width * .28f).coerceIn(112f, 280f)
    fun cinematicHeight(width: Float, height: Float) = minOf(width * 1.12f, height * .94f).coerceAtLeast(1f)
}
