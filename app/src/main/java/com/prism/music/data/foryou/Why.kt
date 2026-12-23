package com.prism.music.data.foryou

/**
 * Why a song is in a mix, as the picker knew it when it picked (F19, "Why this song?"). Never worked out afterwards:
 * a song without one here shows no such row.
 */
sealed interface Why {
    /** New from YouTube Music: found by starting from [title], a song the listener knows. */
    data class FoundFrom(val title: String) : Why
    /** One of the listener's own, in a Daily Mix built around its artist. */
    data class BuiltAround(val artist: String) : Why
    /** One of the listener's own, in the time-of-day mix: played at this time of day before. */
    data object TimeOfDay : Why

    val stored: String get() = when (this) {
        is FoundFrom -> "f:$title"
        is BuiltAround -> "a:$artist"
        TimeOfDay -> "t:"
    }

    companion object {
        fun of(stored: String): Why? = when (stored.take(2)) {
            "f:" -> FoundFrom(stored.drop(2))
            "a:" -> BuiltAround(stored.drop(2))
            "t:" -> TimeOfDay
            else -> null
        }

        /** The reasons for [mix]'s songs: [own] says it for the listener's own songs, the rest say their seed. */
        fun forMix(mix: MixMaker.Made, own: (com.prism.music.data.model.Song) -> Why): Map<String, Why> =
            mix.songs.mapNotNull { s ->
                val why = if (s.id in mix.known) own(s) else mix.foundBy[s.id]?.let { FoundFrom(it.title) }
                why?.let { s.id to it }
            }.toMap()
    }
}
