package com.prism.music

import kotlin.math.roundToInt

/** Pure geometry shared with the local regression tests. Fraction is a logical tab index. */
internal object PrismaLens {
    const val WIDTH = 1.12f
    const val HEIGHT = 1.42f
    fun expandedWidth(cell: Float, height: Float, expansion: Float): Float {
        val e = expansion.coerceIn(0f, 1f)
        val resting = (cell - 8f).coerceAtLeast(12f)
        val activeHeight = (height - 10f).coerceAtLeast(32f) * HEIGHT
        val active = maxOf(resting * WIDTH, activeHeight * 1.35f).coerceAtMost(cell * 1.40f)
        return resting + (active - resting) * e
    }
    fun expandedHeight(cell: Float, height: Float, expansion: Float): Float {
        val e = expansion.coerceIn(0f, 1f)
        val resting = (height - 10f).coerceAtLeast(32f)
        val active = minOf(resting * HEIGHT, expandedWidth(cell, height, 1f) / 1.35f)
        return resting + (maxOf(resting, active) - resting) * e
    }
    fun position(x: Float, width: Float, count: Int): Float =
        if (count < 1 || width <= 0f) 0f else (x / (width / count) - .5f).coerceIn(0f, (count - 1).toFloat())
    fun target(position: Float, count: Int): Int = position.roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))
}

