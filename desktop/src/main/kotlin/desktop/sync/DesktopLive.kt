package desktop.sync

import com.prism.music.connect.HandoffLocal
import com.prism.music.connect.HandoffSnapshot
import com.prism.music.data.model.Song
import com.prism.music.sync.live.LiveLocal
import com.prism.music.sync.live.LiveWire
import desktop.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull

/** This computer's player for the live view ([com.prism.music.sync.live.LiveLink]). The volume is Prism's own, never Windows'. */
class DesktopLive(
    private val player: PlayerController,
    private val handoff: HandoffLocal,
    scope: CoroutineScope,
    private val startMs: Long = START_MS,
) : LiveLocal {
    override val playing: StateFlow<Boolean> = player.state.map { it.playing && it.current != null }
        .stateIn(scope, SharingStarted.Eagerly, player.state.value.let { it.playing && it.current != null })

    override val changes: Flow<Any?> get() = player.state

    override suspend fun now(): LiveLocal.Now? {
        val s = player.state.value
        val song = s.current ?: return null
        return LiveLocal.Now(
            song, s.playing, s.buffering, player.positionNow(), s.durationMs, s.speed, (s.volume * 100 + 0.5f).toInt(),
            coming = player.ahead(LiveWire.MOST_COMING).mapNotNull { s.queue.getOrNull(it) },
        )
    }

    override suspend fun playComing(pick: (List<Song>) -> Int?): Boolean {
        val queue = player.state.value.queue
        val ahead = player.ahead(LiveWire.MOST_COMING).filter { it in queue.indices }
        player.skipTo(pick(ahead.map { queue[it] })?.let(ahead::getOrNull) ?: return false)
        return true
    }

    override suspend fun setVolume(level: Int) = player.setVolume(level / 100f)

    /** The player starts in its own time: here only once the new song is really heard. */
    override suspend fun takeOver(s: HandoffSnapshot, from: String): String? {
        val before = player.state.value.playKey
        handoff.takeOver(s, from)?.let { return it }
        val id = s.songs[s.index].id
        val heard = withTimeoutOrNull(startMs) {
            player.state.first { it.playing && !it.buffering && !it.skipping && (it.playKey != before || it.current?.id == id) }
        }
        return if (heard == null) "" else null
    }

    private companion object {
        /** As long as the phone waits for a song to start (Handoff.START_WAIT_MS). */
        const val START_MS = 12_000L
    }
}
