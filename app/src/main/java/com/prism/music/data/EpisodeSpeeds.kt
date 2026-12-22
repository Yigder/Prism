package com.prism.music.data

import android.content.Context
import com.prism.music.data.model.Song

/**
 * The speed each podcast show plays at: the one last picked while one of its episodes played, kept for good. An episode
 * of a show never set (or of no known show) plays at the speed last picked in this run, 1× after a start. Kept beside
 * [EpisodeProgress], in its own small prefs file, by show id ([Song.podcastId]); as text, so Prism for Windows' file
 * stand-in holds it too.
 */
class EpisodeSpeeds(context: Context) {
    private val prefs = context.getSharedPreferences("episode_speed", Context.MODE_PRIVATE)

    /** The speed last picked in this run. */
    @Volatile
    var last = 1f
        private set

    private fun showOf(song: Song?) = song?.takeIf { it.isEpisode }?.podcastId

    private fun speedIn(stored: Any?) = (stored as? String)?.toFloatOrNull()?.takeIf { it in 0.25f..4f }

    /** The speed [song]'s show plays at. Any thread. */
    fun of(song: Song?): Float = showOf(song)?.let { speedIn(prefs.getString(it, null)) } ?: last

    /** Every show's stored speed, by show id (for Prism for Windows' player, which takes them with its settings). */
    fun all(): Map<String, Float> = prefs.all.mapNotNull { (show, v) -> speedIn(v)?.let { show to it } }.toMap()

    /** [speed] was picked while [song] played. */
    fun pick(song: Song?, speed: Float) {
        last = speed
        showOf(song)?.let { prefs.edit().putString(it, speed.toString()).apply() }
    }
}
