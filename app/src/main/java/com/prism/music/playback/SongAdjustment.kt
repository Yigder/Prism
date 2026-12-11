package com.prism.music.playback

internal data class SongAdjustment(val speed: Float = 1f, val pitch: Int = 0) {
    val normal get() = speed == 1f && pitch == 0
    fun encoded() = "$speed:$pitch"
    companion object {
        val NORMAL = SongAdjustment()
        fun decode(text: String?): SongAdjustment {
            val pieces = text?.split(':') ?: return NORMAL
            if (pieces.size != 2) return NORMAL
            val speed = pieces[0].toFloatOrNull()?.takeIf { it.isFinite() && it in .5f..2f } ?: return NORMAL
            val pitch = pieces[1].toIntOrNull()?.takeIf { it in -12..12 } ?: return NORMAL
            return SongAdjustment(speed, pitch)
        }
        // Shared-parameter overlap engine cannot safely mix independently adjusted tracks.
        fun permitsOverlap(a: SongAdjustment, b: SongAdjustment) = a.normal && b.normal
    }
}

/** Actual source identity, not display title, queue occurrence, or download filename. */
internal fun adjustmentKey(id: String, local: Boolean, upload: Boolean, episode: Boolean, live: Boolean): String? =
    if (id.isBlank() || episode || live) null else when {
        local -> "local:$id"
        upload -> "upload:$id"
        else -> "ytm:$id"
    }
