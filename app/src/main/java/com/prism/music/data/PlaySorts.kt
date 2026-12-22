package com.prism.music.data

/** What a playlist's "Least played" and "Not played lately" sorts (1.9.2) go by: each played song's plays and latest one. */
data class PlayData(val plays: Map<String, Int> = emptyMap(), val lastAt: Map<String, Long> = emptyMap())

/** The two sorts. Songs never played come first in both, and ties stay in the list's own order. */
object PlaySorts {
    fun <T> leastPlayed(songs: List<T>, id: (T) -> String, data: PlayData): List<T> =
        songs.sortedWith(compareBy<T> { data.plays[id(it)] ?: 0 }.thenBy { id(it) in data.lastAt })

    fun <T> notPlayedLately(songs: List<T>, id: (T) -> String, data: PlayData): List<T> =
        songs.sortedBy { data.lastAt[id(it)] ?: 0L }
}
