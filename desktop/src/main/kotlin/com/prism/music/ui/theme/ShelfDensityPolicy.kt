package com.prism.music.ui.theme

/** Portable, density-independent shelf geometry. Kept in each independent build root. */
internal object ShelfDensityPolicy {
    enum class Kind(val maxFull: Int, val minWidth: Float) {
        SQUARE(6, 112f), ARTIST(7, 96f), WIDE(3, 196f), SONGS(3, 248f)
    }
    const val GAP = 12f
    const val PEEK = .08f
    const val SONG_ROWS = 4
    data class Shelf(val full: Int, val width: Float, val peek: Float)

    fun shelf(available: Float, kind: Kind, count: Int, fontScale: Float = 1f): Shelf {
        val usable = available.takeIf { it.isFinite() }?.coerceAtLeast(1f) ?: 1f
        val scale = fontScale.takeIf { it.isFinite() }?.coerceIn(1f, 2f) ?: 1f
        val minimum = kind.minWidth * scale
        val total = count.coerceAtLeast(1)
        // Prefer fewer readable cards. With few entries, keep regular shelf sizes rather than enlarging a lone tile.
        val capacity = (kind.maxFull downTo 1).firstOrNull { n ->
            (usable - GAP * n) / (n + PEEK) >= minimum
        } ?: 1
        val full = minOf(capacity, total)
        val overflow = total > full
        val width = if (overflow) ((usable - GAP * full) / (full + PEEK)).coerceAtLeast(1f)
            else ((usable - GAP * (capacity - 1)) / capacity).coerceAtLeast(1f)
        // When even a single minimum-width item cannot fit, keep it completely visible.
        if (full == 1 && width < minimum && overflow) return Shelf(1, usable, 0f)
        return Shelf(full, width, if (overflow) PEEK else 0f)
    }

    fun grid(available: Float, kind: Kind, fontScale: Float = 1f, requested: Int = 0): Int {
        val usable = available.takeIf { it.isFinite() }?.coerceAtLeast(1f) ?: 1f
        val scale = fontScale.takeIf { it.isFinite() }?.coerceIn(1f, 2f) ?: 1f
        val cap = if (requested > 0) minOf(kind.maxFull, requested) else kind.maxFull
        return ((usable + GAP) / (kind.minWidth * scale + GAP)).toInt().coerceIn(1, cap)
    }
}
