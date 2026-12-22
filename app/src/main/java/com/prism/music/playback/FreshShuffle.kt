package com.prism.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.AppContainer
import com.prism.music.data.HistoryPause
import com.prism.music.data.prefs.ShuffleOrderPick
import kotlin.random.Random

/**
 * Shuffle's "Fresh first" (1.9.2): songs heard in the last few days lean toward the end of the order. It leans and never
 * bans: every song gets a random place, and a recently heard one has some added to it, more the more recently it was
 * heard. Nothing is left out or doubled.
 */
object FreshShuffle {
    /** How far back a play counts as recent. */
    const val WINDOW_MS = 3L * 24 * 60 * 60 * 1000

    /** Fewer songs than this are shuffled plain: there's nowhere to push anything to. */
    const val MIN_SONGS = 10

    /** What a song heard just now has added to its random place (0 to 1), and one heard [WINDOW_MS] ago. */
    private const val JUST_NOW = 0.8
    private const val WINDOW_END = 0.3

    /**
     * [songs] in a new random order. [heardAt] says when each was last played (0: never). With fewer than [MIN_SONGS],
     * or nothing heard lately, it is a plain shuffle.
     */
    fun <T> order(songs: List<T>, heardAt: (T) -> Long, now: Long, random: Random = Random.Default): List<T> {
        val lean = songs.size >= MIN_SONGS
        return songs.map { song ->
            val at = if (lean) heardAt(song) else 0L
            val age = (now - at).coerceAtLeast(0)
            val added = if (at <= 0 || age >= WINDOW_MS) 0.0 else JUST_NOW - (JUST_NOW - WINDOW_END) * age / WINDOW_MS
            song to random.nextDouble() + added
        }.sortedBy { it.second }.map { it.first }
    }

    /** Whether "Fresh first" applies: picked, and history not paused. */
    fun on(c: AppContainer): Boolean = c.settings.current.behavior.let { it.shuffleOrder == ShuffleOrderPick.FRESH && !HistoryPause.paused(it) }
}

/**
 * The songs still to come of a shuffled queue, leaned again ([FreshShuffle]): after a new order, and after more of a
 * long list has arrived. What the listener lined up or placed, Smart Shuffle's picks and a next song that's about to
 * start stay where they are. Call on the player's thread; the history is read off it.
 */
@OptIn(UnstableApi::class)
suspend fun ExoPlayer.leanShuffleFresh(c: AppContainer) {
    if (!FreshShuffle.on(c)) return
    val now = System.currentTimeMillis()
    val heard = c.library.playedSince(now - FreshShuffle.WINDOW_MS)
    if (heard.isEmpty() || !shuffleModeEnabled) return
    val order = shuffleOrder as? HistoryShuffleOrder ?: return
    val timeline = currentTimeline
    val ahead = ArrayList<Int>()
    var i = currentMediaItemIndex
    while (i != C.INDEX_UNSET && ahead.size < timeline.windowCount) {
        i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        if (i != C.INDEX_UNSET) ahead += i
    }
    val queued = queuedTest(c.queue.userQueued.value, ahead)
    val soon = duration > 0 && duration - currentPosition < SOON_MS
    val keep = ahead.takeWhile(queued).size + if (soon) 1 else 0
    val picks = c.queue.smartPicks.value
    val places = ahead.drop(keep).filter { at -> !queued(at) && getMediaItemAt(at).let { !it.placedMark && it.mediaId !in picks } }
    if (places.size < FreshShuffle.MIN_SONGS) return
    setShuffleOrder(order.dealt(places, FreshShuffle.order(places, { heard[getMediaItemAt(it).mediaId] ?: 0L }, now)))
}
