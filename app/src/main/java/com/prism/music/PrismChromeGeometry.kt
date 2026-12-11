package com.prism.music

/** Dp-space bounds for the shared bottom controls. Pure, so the layout endpoints can be tested without Android. */
internal object PrismChromeGeometry {
    data class Bounds(val height: Float, val navWidth: Float, val searchWidth: Float,
                      val miniX: Float, val miniY: Float, val miniWidth: Float, val miniHeight: Float)
    private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    // Preserve the pre-Search tab geometry. Only the mini-player lifts before the field grows.
    private fun liftPhase(compact: Float, mini: Float): Float = .5f * compact.coerceIn(0f, 1f) * mini.coerceIn(0f, 1f)
    fun compactForDisplay(compact: Float, search: Float, mini: Float = 1f): Float {
        val c = compact.coerceIn(0f, 1f)
        val lift = liftPhase(c, mini)
        return if (search <= 0f) c else if (lift <= 0f) 0f else c * (1f - smooth(search / lift))
    }
    fun searchForDisplay(compact: Float, search: Float, mini: Float = 1f): Float {
        val lift = liftPhase(compact, mini)
        return smooth((search - lift) / (1f - lift))
    }
    fun horizontalProgress(compact: Float): Float = smooth(compact / .72f)
    fun bounds(width: Float, compact: Float, search: Float, visibleMini: Float): Bounds {
        val c = compactForDisplay(compact, search, visibleMini)
        val s = searchForDisplay(compact, search, visibleMini)
        val m = visibleMini.coerceIn(0f, 1f)
        val available = (width - 72f).coerceAtLeast(0f)
        val compactWidth = minOf(64f, available)
        val across = horizontalProgress(c)
        // Maintain a vertical gap until the mini's left edge clears the collapsing capsule.
        // After that, descend into the same row: no rectangular intersections during the morph.
        val down = smooth((c - .72f) / .28f)
        val miniHeight = 56f + 8f * down
        // Close the eight-dp vertical gap while shrinking horizontally, then finish the
        // descent after the three components have cleared each other.
        val verticalGap = 8f * (1f - across)
        val total = 64f + (miniHeight + verticalGap) * (1f - down) * m
        val tabAcross = horizontalProgress(compact)
        return Bounds(total, (available + (compactWidth - available) * tabAcross) * (1f - s), available * s,
            (compactWidth + 8f) * across, -(miniHeight + 8f) * (1f - m),
            (width - (compactWidth + 80f) * across).coerceAtLeast(1f), miniHeight)
    }
    fun direction(from: Int, to: Int, popping: Boolean): Int =
        if (from >= 0 && to >= 0 && from != to) if (to > from) 1 else -1 else if (popping) -1 else 1
}
