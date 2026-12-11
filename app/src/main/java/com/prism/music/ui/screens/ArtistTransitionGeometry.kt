package com.prism.music.ui.screens

internal object ArtistTransitionGeometry {
    fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t*t*(3f-2f*t) }
    fun moderate(y: Float) = smooth((y - .68f) / .25f)
    fun strong(y: Float) = smooth((y - .82f) / .18f)
    const val ARTIST_HEIGHT_RATIO = 1.08f
    const val ALBUM_HEIGHT_RATIO = 1f
    // The title sits within the start of the visible blend rather than after the photograph.
    fun titleCenter(seam: Float) = seam * .88f
    fun titleTop(seam: Float, titleHeight: Float, minimum: Float) = (titleCenter(seam) - titleHeight / 2f).coerceAtLeast(minimum)
    data class FadeStops(val start: Float, val title: Float, val seam: Float, val end: Float)
    /** Monotone stops even when a tall source extends beyond the measured content. */
    fun fadeStops(rawSeam: Float, imageEnd: Float): FadeStops {
        val start = (rawSeam * .62f).coerceIn(0f, .70f)
        val title = (rawSeam * .76f).coerceIn(start + .001f, .87f)
        val seam = rawSeam.coerceIn(title + .001f, .96f)
        return FadeStops(start, title, seam, imageEnd.coerceIn(seam + .001f, 1f))
    }
    /** Absolute end in header coordinates, with a fully blended guard band. */
    fun fadeEnd(hero: Float, header: Float, guard: Float): Float {
        if (!hero.isFinite() || !header.isFinite() || !guard.isFinite() || hero <= 0f || header <= 0f) return 0f
        return minOf(hero * 1.30f, (header - guard.coerceIn(0f, header)).coerceAtLeast(0f))
    }
    fun headerFadeStops(hero: Float, header: Float, guard: Float): FadeStops {
        val end = fadeEnd(hero, header, guard)
        if (end <= 0f) return FadeStops(0f, 0f, 0f, 0f)
        return fadeStops((hero / end).coerceIn(0f, 1f), 1f)
    }
    /** CPU reference for the same alpha stops passed to the Compose gradient. */
    fun fadeOpacity(y: Float, hero: Float, header: Float, guard: Float): Float {
        val end = fadeEnd(hero, header, guard)
        if (end <= 0f || y >= end) return 1f
        val stops = headerFadeStops(hero, header, guard)
        val at = (y / end).coerceIn(0f, 1f)
        fun interval(a: Float, b: Float, x: Float, z: Float) = x + (z-x) * ((at-a)/(b-a)).coerceIn(0f,1f)
        return when {
            at <= stops.start -> 0f
            at <= stops.title -> interval(stops.start, stops.title, 0f, .35f)
            at <= stops.seam -> interval(stops.title, stops.seam, .35f, .76f)
            else -> interval(stops.seam, stops.end, .76f, 1f)
        }
    }
    fun seam(width: Float, imageWidth: Int, imageHeight: Int) = width * imageHeight.coerceAtLeast(1) / imageWidth.coerceAtLeast(1)
}


private val heroSizeSuffix = Regex("=(?:w[0-9]+-h[0-9]+|s[0-9]+)[^/]*$")
internal fun heroImageUrl(url: String): String = if (
    (url.startsWith("https://") && (url.substringAfter("https://").substringBefore('/').endsWith(".googleusercontent.com") ||
        url.substringAfter("https://").substringBefore('/').endsWith(".ggpht.com"))) && heroSizeSuffix.containsMatchIn(url)
) url.replace(heroSizeSuffix, "=w1440") else url

