package com.prism.music.ui.components

/** Frozen visual specification; independent platform implementation. */
internal object InsetSeparatorPolicy {
    fun pixels(density: Float): Int = kotlin.math.max(1, kotlin.math.floor(.5f * density + .5f).toInt())
    fun light(luminance: Float): Boolean = luminance > .35f
    fun opacity(luminance: Float): Float = if (light(luminance)) .10f else .12f
    fun hasNext(index: Int, count: Int): Boolean = index >= 0 && index < count - 1
}
