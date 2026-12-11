package com.prism.music.playback

/** Frozen auto-length calculation from Prism Mix.kt. Does not pretend to be the full mixer. */
internal object DesktopMixPolicy {
    fun autoLengthMs(ending: Tempo?, next: Tempo?): Long {
        val fade = ending?.fadeOutMs?.takeIf { it >= 0 } ?: return 6000L
        val intro = next?.quietIntroMs?.takeIf { it >= 0 } ?: 0L
        return when {
            fade >= 1500L -> fade
            intro >= 1500L -> minOf(intro, 4000L)
            else -> 1500L
        }.coerceIn(1500L,12000L)
    }
}
