package com.prism.music.playback

import android.content.Context
import com.prism.music.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-thread owner; reads cached state synchronously at media transitions. Writes coalesce per drag. */
internal class SongAdjustmentStore(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("song_adjustments", Context.MODE_PRIVATE)
    private val pending = mutableMapOf<String, SongAdjustment>()
    private var writeJob: Job? = null
    private val decoded = object : android.util.LruCache<String, Pair<String, SongAdjustment>>(128) {}
    fun key(song: Song?) = song?.let { adjustmentKey(it.id, it.isLocal, it.isUpload, it.isEpisode, it.isLive) }
    fun get(song: Song?): SongAdjustment {
        val key = key(song) ?: return SongAdjustment.NORMAL
        pending[key]?.let { return it }
        val encoded = prefs.getString(key, null) ?: return SongAdjustment.NORMAL
        decoded.get(key)?.let { if (it.first == encoded) return it.second }
        return SongAdjustment.decode(encoded).also { decoded.put(key, encoded to it) }
    }
    fun set(song: Song?, value: SongAdjustment) {
        val key = key(song) ?: return
        if (get(song) == value) return
        pending[key] = value
        writeJob?.cancel()
        writeJob = scope.launch { delay(350); flush() }
    }
    fun flush() {
        if (pending.isEmpty()) return
        val editor = prefs.edit()
        pending.forEach { (key, value) -> if (value.normal) editor.remove(key) else editor.putString(key, value.encoded()) }
        editor.apply()
        pending.clear()
    }
}
