package desktop.player

import com.prism.music.data.model.Song
import desktop.data.writeWhole
import desktop.offline.LocalLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * I433: keeps the Windows desktop's queue (songs, shuffle order, current song, position, repeat, volume) in a small
 * JSON file in the app's data folder (`queue.json`), written debounced on changes and flushed on close, so quitting
 * and opening Prism again brings the queue back paused where it left off.
 *
 * Where the song is goes in a small file of its own (`queue-place.json`, the phone's idea, #388), so the list isn't
 * written again every few seconds of a song: `queue.json` only when the queue itself changes, and on close.
 *
 * A radio's queue is kept as the plain list of its songs. A Listen Together guest's queue or a party by link's ([isGuest]) and a live
 * station (`song.isLive`) aren't saved: the listener's own queue from before them stays in the file.
 */
class QueueStore(
    private val file: File,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val isGuest: () -> Boolean = { false },
) : AutoCloseable {

    @Serializable
    internal data class SavedQueue(
        val version: Int = VERSION,
        val songs: List<Song>,
        val index: Int,
        val positionMs: Long,
        val shuffle: Boolean = false,
        val order: List<Int> = emptyList(),
        val repeat: String = RepeatMode.OFF.name,
        val volume: Float = 1f,
        /** Which writing of `queue.json` this is; 0 in a file from before 1.9.2. */
        val stamp: Long = 0,
    )

    /** Where in the queue of [stamp] playback was. Never taken for another writing's queue, or for another song. */
    @Serializable
    internal data class SavedPlace(val stamp: Long, val songId: String, val index: Int, val positionMs: Long)

    private val placeFile = File(file.absoluteFile.parentFile, PLACE_FILE_NAME)
    private var lastPosition = 0L

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private var lastWritten: SavedQueue? = null
    private var hadQueue = false
    private var closed = false
    private var watchJob: Job? = null
    private var debounceJob: Job? = null
    @Volatile private var watchedPlayer: PlayerController? = null

    /** Reads the last saved queue from disk, or null if absent, empty, or unreadable. */
    fun load(): ResumeInfo? {
        if (!file.isFile) return null
        val saved = runCatching {
            json.decodeFromString(SavedQueue.serializer(), file.readText(Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (saved.songs.isEmpty()) return null
        val index = saved.index.coerceIn(0, saved.songs.lastIndex)
        if (saved.songs[index].isLive) return null
        val order = saved.order.takeIf { it.size == saved.songs.size && it.toSet() == saved.songs.indices.toSet() }
            ?: saved.songs.indices.toList()
        val repeat = RepeatMode.entries.firstOrNull { it.name == saved.repeat } ?: RepeatMode.OFF
        val position = runCatching { json.decodeFromString(SavedPlace.serializer(), placeFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?.takeIf { it.stamp == saved.stamp && it.index == index && it.songId == saved.songs[index].id }
            ?.positionMs ?: saved.positionMs
        val info = ResumeInfo(
            // One's own files kept before 1.9.2 may carry a tag's closing zero byte in their names, drawn as a box.
            songs = saved.songs.map { s ->
                if (!s.isLocal) s else s.copy(title = LocalLibrary.cleanTag(s.title), artists = s.artists.map { it.copy(name = LocalLibrary.cleanTag(it.name)) }, album = s.album?.let { it.copy(title = LocalLibrary.cleanTag(it.title)) })
            },
            index = index,
            positionMs = position.coerceAtLeast(0L),
            shuffle = saved.shuffle,
            order = order,
            repeat = repeat,
            volume = saved.volume.coerceIn(0f, 1f),
        )
        synchronized(lock) {
            lastWritten = saved
            lastPosition = position
            hadQueue = true
        }
        return info
    }

    /**
     * Watches [player]'s state in [scope] and writes changes after [debounceMs]. Call [close] at shutdown to flush
     * the latest queue and position immediately.
     */
    fun watch(
        player: PlayerController,
        scope: CoroutineScope,
    ) {
        watchedPlayer = player
        watchJob?.cancel()
        watchJob = scope.launch(Dispatchers.IO) {
            var lastKey: StructuralKey? = null
            var lastPosBucket = -1L
            var lastPlaying = false
            player.state.collect { s ->
                if (closed) return@collect
                if (isGuest()) return@collect
                if (!canPersist(s.queue, s.index)) return@collect
                if (s.queue.isEmpty() && !hadQueue) return@collect
                val key = StructuralKey(s.queue, s.index, s.shuffle, s.order, s.repeat, s.volume)
                val posBucket = s.positionMs / POSITION_STEP_MS
                val structuralChanged = key != lastKey
                val pausedNow = lastPlaying && !s.playing
                val posChanged = posBucket != lastPosBucket
                lastPlaying = s.playing
                if (!structuralChanged && !pausedNow && !posChanged) return@collect
                lastKey = key
                lastPosBucket = posBucket
                scheduleSave(scope)
            }
        }
    }

    private fun scheduleSave(scope: CoroutineScope) {
        synchronized(lock) {
            if (closed) return
            debounceJob?.cancel()
            debounceJob = scope.launch(Dispatchers.IO) {
                delay(debounceMs)
                flushFromPlayer()
            }
        }
    }

    /**
     * Writes [info] right now (skips guest and live-station queues): the place alone when the queue is the one on disk,
     * unless [whole]. Returns true if written.
     */
    fun saveNow(info: ResumeInfo?, whole: Boolean = false): Boolean {
        if (isGuest()) return false
        if (info == null || info.songs.isEmpty()) {
            synchronized(lock) {
                if (hadQueue && file.exists()) {
                    runCatching { file.delete() }
                    runCatching { placeFile.delete() }
                    lastWritten = null
                    hadQueue = false
                }
            }
            return false
        }
        if (!canPersist(info.songs, info.index)) return false
        val index = info.index.coerceIn(0, info.songs.lastIndex)
        val saved = SavedQueue(
            songs = info.songs,
            index = index,
            positionMs = info.positionMs.coerceAtLeast(0L),
            shuffle = info.shuffle,
            order = if (info.shuffle) info.order else emptyList(),
            repeat = info.repeat.name,
            volume = info.volume.coerceIn(0f, 1f),
        )
        synchronized(lock) {
            hadQueue = true
            val last = lastWritten
            val sameQueue = last != null && saved.copy(positionMs = last.positionMs, stamp = last.stamp) == last
            if (sameQueue && saved.positionMs == lastPosition && (!whole || saved.positionMs == last!!.positionMs)) return false
            if (sameQueue && !whole) {
                val place = SavedPlace(last!!.stamp, saved.songs[index].id, index, saved.positionMs)
                writeWhole(placeFile, json.encodeToString(SavedPlace.serializer(), place))
            } else {
                val next = saved.copy(stamp = java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE))
                writeWhole(file, json.encodeToString(SavedQueue.serializer(), next))
                lastWritten = next
            }
            lastPosition = saved.positionMs
            return true
        }
    }

    private fun flushFromPlayer(whole: Boolean = false) {
        val player = watchedPlayer ?: return
        val info = snapshotOf(player)
        runCatching { saveNow(info, whole) }
    }

    private fun snapshotOf(player: PlayerController): ResumeInfo? {
        if (player is DesktopPlayer) {
            val base = player.resumeInfo ?: return null
            if (base.songs.isEmpty()) return null
            return base.copy(positionMs = player.positionNow().coerceAtLeast(0L))
        }
        val s = player.state.value
        if (s.queue.isEmpty()) return null
        return ResumeInfo(
            songs = s.queue,
            index = s.index.coerceIn(0, s.queue.lastIndex),
            positionMs = player.positionNow().coerceAtLeast(0L),
            shuffle = s.shuffle,
            order = if (s.shuffle) s.places else emptyList(),
            repeat = s.repeat,
            volume = s.volume,
        )
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            debounceJob?.cancel()
            debounceJob = null
            watchJob?.cancel()
            watchJob = null
        }
        flushFromPlayer(whole = true)
    }

    private data class StructuralKey(
        val queue: List<Song>,
        val index: Int,
        val shuffle: Boolean,
        val order: List<Int>,
        val repeat: RepeatMode,
        val volume: Float,
    )

    companion object {
        const val FILE_NAME = "queue.json"
        const val PLACE_FILE_NAME = "queue-place.json"
        const val VERSION = 1
        const val DEFAULT_DEBOUNCE_MS = 2_000L
        private const val POSITION_STEP_MS = 5_000L

        /** True when this queue can be saved and resumed later (not a live station). */
        fun canPersist(songs: List<Song>, index: Int): Boolean {
            if (songs.isEmpty()) return true
            val current = songs.getOrNull(index.coerceIn(0, songs.lastIndex))
            if (current?.isLive == true) return false
            if (songs.all { it.isLive }) return false
            return true
        }
    }
}
