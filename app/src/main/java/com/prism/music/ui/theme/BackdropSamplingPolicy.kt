package com.prism.music.ui.theme

import kotlin.math.ceil
import kotlin.math.floor

/** Mean linear luminance of a clipped region in a tiny, pre-chrome page sample. */
internal object BackdropSamplingPolicy {
    fun mean(values: FloatArray, width: Int, height: Int, left: Float, top: Float, right: Float, bottom: Float): Float? {
        if (width <= 0 || height <= 0 || values.size != width * height ||
            !left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite() ||
            right <= left || bottom <= top || right <= 0f || bottom <= 0f || left >= 1f || top >= 1f) return null
        val l = floor(left.coerceIn(0f, 1f) * width).toInt().coerceIn(0, width - 1)
        val t = floor(top.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
        val r = ceil(right.coerceIn(0f, 1f) * width).toInt().coerceIn(l + 1, width)
        val b = ceil(bottom.coerceIn(0f, 1f) * height).toInt().coerceIn(t + 1, height)
        var total = 0f; var count = 0
        for (y in t until b) for (x in l until r) {
            val v = values[y * width + x]
            if (v.isFinite()) { total += v.coerceIn(0f, 1f); count++ }
        }
        return if (count > 0) total / count else null
    }
}
