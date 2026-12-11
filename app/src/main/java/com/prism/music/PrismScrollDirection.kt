package com.prism.music

import kotlin.math.abs

/** Prism's signed scroll accumulator, with density-independent hysteresis and gesture boundaries.
 * Only actual content consumption is accepted by the root NestedScrollConnection. No snapshot
 * state is written until presentation changes. Negative finger deltas move deeper into content.
 */
internal class PrismScrollDirection(private val thresholdPx: Float) {
    private var accumulated = 0f
    fun reset() { accumulated = 0f }

    fun consume(x: Float, y: Float, userInput: Boolean, allowed: Boolean, compact: Boolean): Boolean? {
        if (!allowed || !userInput || !x.isFinite() || !y.isFinite()) { reset(); return null }
        if (y == 0f) { if (x != 0f) reset(); return null }
        if (abs(x) >= abs(y)) { reset(); return null }
        // Ignore movement already in the current presentation direction; only intentional reversal counts.
        if ((y < 0f) == compact) { reset(); return null }
        accumulated = if ((accumulated < 0f) == (y < 0f)) accumulated + y else y
        if (abs(accumulated) < thresholdPx) return null
        reset()
        return y < 0f
    }
}

/** Original Prism key takes precedence; the former Build 2 toggle is a migration fallback. */
internal fun compactOnScrollPreference(saved: Boolean?, legacy: Boolean?): Boolean = saved ?: legacy ?: true
