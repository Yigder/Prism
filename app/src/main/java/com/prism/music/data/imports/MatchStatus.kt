package com.prism.music.data.imports

/** How far a song's match got ([com.prism.music.data.db.ImportMatchEntity.status]). */
enum class MatchStatus {
    /** Not looked up yet. */
    PENDING,
    /** Found, and sure of it. */
    SURE,
    /** Something was found, but it may be another version or length: the listener picks ("Needs a look"). */
    REVIEW,
    /** Picked by the listener. */
    FIXED,
    /** Nothing found; tried again in a week. */
    NONE,
    /** The listener said none of the candidates is it. */
    SKIPPED;

    val matched: Boolean get() = this == SURE || this == FIXED

    companion object {
        fun of(s: String?): MatchStatus = entries.firstOrNull { it.name == s } ?: PENDING
    }
}

