package com.prism.music.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.playback.together.TogetherState
import com.prism.music.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** "Loop a part" (1.9.2): the stretch of the song on now that repeats. Never saved. */
data class LoopPart(val songId: String, val videoId: String?, val startMs: Long, val endMs: Long)

/** Where a loop's two ends may be: at least [MIN_MS] apart and inside the song. */
object LoopBounds {
    const val MIN_MS = 3_000L
    /** A new loop runs this long from where the song is. */
    const val FIRST_MS = 15_000L
    /** A seek this far outside the loop is still in it (the clock's rounding). */
    private const val SLACK_MS = 500L

    fun possible(durationMs: Long) = durationMs >= MIN_MS

    /** [startMs] and [endMs] made valid: inside 0..[durationMs], the start giving way before the 3 seconds do. */
    fun clamp(startMs: Long, endMs: Long, durationMs: Long): Pair<Long, Long> {
        val end = endMs.coerceIn(MIN_MS.coerceAtMost(durationMs), durationMs)
        val start = startMs.coerceIn(0, (end - MIN_MS).coerceAtLeast(0))
        return start to end
    }

    /** The loop offered when the sheet opens at [positionMs]. */
    fun first(positionMs: Long, durationMs: Long): Pair<Long, Long> {
        val start = positionMs.coerceIn(0, (durationMs - MIN_MS).coerceAtLeast(0))
        return clamp(start, start + FIRST_MS, durationMs)
    }

    /** "Start here": the end moves on when it's too near. */
    fun withStart(startMs: Long, endMs: Long, durationMs: Long): Pair<Long, Long> {
        val start = startMs.coerceIn(0, (durationMs - MIN_MS).coerceAtLeast(0))
        return clamp(start, maxOf(endMs, start + MIN_MS), durationMs)
    }

    /** "End here": the start moves back when it's too near. */
    fun withEnd(startMs: Long, endMs: Long, durationMs: Long): Pair<Long, Long> = clamp(startMs, endMs, durationMs)

    fun holds(positionMs: Long, loop: LoopPart) = positionMs >= loop.startMs - SLACK_MS && positionMs <= loop.endMs + SLACK_MS
}

/**
 * Runs the loop on the phone's own player. The way back is a [PlayerMessage] at the loop's end, delivered on the player's
 * own thread, so nothing polls and the restart is one ordinary seek. The player is also told to pause at the song's end
 * ([Player] pauseAtEndOfMediaItems, through [PlayerConnection.applyPauseAtEnd]): a loop that runs to the last moment can't
 * slip into the next song, and no crossfade or Mix move starts from this one (the same switch as the sleep timer's).
 */
class PartLooper(private val c: AppContainer, private val connection: PlayerConnection) : Player.Listener {
    private val _part = MutableStateFlow<LoopPart?>(null)
    val part: StateFlow<LoopPart?> = _part
    val on: Boolean get() = _part.value != null

    private var player: ExoPlayer? = null
    private var message: PlayerMessage? = null
    private var watch: Job? = null

    /** Tests replace these: casting and a Listen together session can't be had in one. */
    internal var casting: () -> Boolean = { c.castingNow }
    internal var inSession: () -> Boolean = { c.together.state.value !is TogetherState.Idle }
    internal var sessions: () -> Flow<Boolean> = { c.together.state.map { it !is TogetherState.Idle } }

    /**
     * Whether "Loop a part" is offered for a song: not a live stream, not while casting (the speaker or TV plays by its own
     * clock), and not in a Listen together session at all: a guest follows the host, and a host's jump back every few
     * seconds would pull every guest along.
     */
    fun offered(live: Boolean, durationMs: Long): Boolean =
        !live && !casting() && !inSession() && LoopBounds.possible(durationMs)

    /** Loops [startMs]..[endMs] of the song on now; false when it can't be done. Changes the loop when one is on. */
    fun set(startMs: Long, endMs: Long): Boolean {
        val p = connection.player ?: return false
        val item = p.currentMediaItem ?: return false
        val song = item.toSong() ?: return false
        val duration = connection.duration
        // (A skip-blend under way is between two songs.)
        if (!offered(song.isLive, duration) || c.mixState.blend.value != null) return false
        val (start, end) = LoopBounds.clamp(startMs, endMs, duration)
        val new = _part.value == null
        if (new) {
            // "End of song" and "After N songs" would wait forever for a song that doesn't end: the loop, chosen now,
            // takes their place, and says so. A timer in minutes goes on.
            if (connection.sleepEndOfSong.value || connection.sleepSongs.value > 0) {
                connection.setSleepEndOfSong(false)
                connection.reportError(tr(R.string.loop_sleep_off))
            }
            player = p
            p.addListener(this)
            watch = connection.scope.launch { sessions().first { it }; end() }
        }
        _part.value = LoopPart(item.mediaId, item.videoModeId, start, end)
        if (new) connection.applyPauseAtEnd()
        arm()
        if (p.currentPosition < start || p.currentPosition >= end - END_ROOM_MS) p.seekTo(start)
        return true
    }

    fun end() {
        if (_part.value == null) return
        _part.value = null
        message?.cancel()
        message = null
        watch?.cancel()
        watch = null
        player?.removeListener(this)
        player = null
        connection.applyPauseAtEnd()
    }

    /** The message at the loop's end, made afresh: the player forgets it when the song's item is replaced. */
    private fun arm() {
        val p = player ?: return
        val loop = _part.value ?: return
        message?.cancel()
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val at = if (duration == null) loop.endMs else minOf(loop.endMs, duration - END_ROOM_MS)
        message = p.createMessage { _, _ -> if (_part.value === loop) again() }
            .setLooper(p.applicationLooper)
            .setPosition(p.currentMediaItemIndex, at.coerceAtLeast(0))
            .setDeleteAfterDelivery(false)
            .send()
    }

    /** Back to the start. */
    private fun again() {
        val p = player ?: return
        val loop = _part.value ?: return
        if (!isSong(p.currentMediaItem, loop) || casting() || inSession()) return end()
        p.seekTo(loop.startMs)
    }

    private fun isSong(item: MediaItem?, loop: LoopPart) = item != null && item.mediaId == loop.songId && item.videoModeId == loop.videoId

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val loop = _part.value ?: return
        // The same song put in its own place (a new cover, say) goes on looping; any other change, a new queue too, ends it.
        val inPlace = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && isSong(mediaItem, loop) &&
            connection.swapping(loop.songId)
        if (inPlace) arm() else end()
    }

    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
        val loop = _part.value ?: return
        if (isSong(player?.currentMediaItem, loop)) arm()
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val loop = _part.value ?: return
        // A seek inside the loop keeps it, one outside ends it. (A move to another song is a transition.)
        if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
            !LoopBounds.holds(newPosition.positionMs, loop)
        ) end()
    }

    /** The song's end got there before the message (the file was shorter than it said): round again from there. */
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM || !on) return
        again()
        player?.play()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_ENDED || !on) return
        again()
        player?.play()
    }

    private companion object {
        /** The message is this far before the file's end at the latest, so it gets there first. */
        const val END_ROOM_MS = 200L
    }
}
