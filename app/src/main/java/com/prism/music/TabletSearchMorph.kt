package com.prism.music

/** Pure tablet-only geometry. The Search cell is part of the closed selection track. */
internal object TabletSearchMorph {
    data class Slots(val cell: Float, val navigation: Float, val search: Float)
    private fun phase(f: Float, from: Float, to: Float) = ((f - from) / (to - from)).coerceIn(0f, 1f)
    fun travel(f: Float) = phase(f, 0f, .30f)
    fun field(f: Float) = phase(f, .30f, 1f)
    fun navigationAlpha(f: Float) = 1f - phase(f, .30f, .78f)
    fun fieldAlpha(f: Float) = phase(f, .35f, .78f)
    fun searchItemAlpha(f: Float) = 1f - phase(f, .30f, .52f)
    fun lensVisibility(f: Float) = 1f - phase(f, .48f, .90f)
    fun readyForRoute(f: Float) = f >= .55f
    fun readyForInput(f: Float) = f >= .75f
    fun closed(f: Float) = f <= .015f
    fun slots(width: Float, tabCount: Int, progress: Float): Slots {
        val w = width.coerceAtLeast(0f)
        val cell = w / tabCount.coerceAtLeast(1)
        val search = cell + (w - cell) * field(progress)
        return Slots(cell, (w - search).coerceAtLeast(0f), search)
    }
    fun lensIndex(primary: Float, search: Int, f: Float) = primary + (search - primary) * travel(f)
}
