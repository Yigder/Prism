package com.prism.music.playback

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.innertube.InnerTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/** A queue that something else replaced (1.9.2, F14): what queue.json would have held, and what it's listed as. */
@Serializable
internal data class EarlierQueue(
    val name: String,
    /** When it was replaced. */
    val at: Long,
    /** Longer than [EarlierQueues.MAX_SONGS]: only the songs around the one it stopped at are kept. */
    val cut: Boolean = false,
    val kind: String = "",
    val originId: String? = null,
    val seedId: String? = null,
    val queue: SavedQueue,
) {
    val source: QueueSource
        get() = QueueSource(QueueKind.entries.firstOrNull { it.name == kind } ?: QueueKind.OTHER, queue.title, seedId = seedId, originId = originId)

    /** The list's own songs, without what Autoplay added after them. */
    private val ownIds: Set<String>
        get() = queue.songs.let { s -> if (queue.autoplayStart in 1..s.size) s.subList(0, queue.autoplayStart) else s }.mapTo(HashSet()) { it.id }

    /** The same list as [other]: one entry for it, not two. A queue restored after a restart has lost its list's id. */
    fun sameList(other: EarlierQueue): Boolean {
        val id = originId ?: seedId
        if (id != null && kind == other.kind && queue.title == other.queue.title && id == (other.originId ?: other.seedId)) return true
        return queue.title == other.queue.title && ownIds == other.ownIds
    }
}

/** One row of "Earlier queues" in the queue sheet: its name, the song it stopped at, when. */
data class EarlierRow(val id: String, val name: String, val song: String, val at: Long, val cut: Boolean)

/**
 * The last [KEPT] queues something else replaced, a file each in [dir], newest first. Written only when a queue is
 * replaced, one write at a time, off the main thread, to a temporary file that is then renamed ([writeAtomically]). A file
 * that can't be read is left alone and passed over. queue.json is none of its business.
 */
internal class EarlierQueues(private val dir: File, private val scope: CoroutineScope) {
    private val disk = Dispatchers.IO.limitedParallelism(1)

    /** What the queue sheet lists, as of the last [reload] or change. */
    val rows = MutableStateFlow<List<EarlierRow>>(emptyList())

    fun reload() {
        scope.launch(disk) { publish(load()) }
    }

    /** [make] puts the entry together (off the main thread); it replaces the entry of the same list. */
    fun keep(make: () -> EarlierQueue?) {
        scope.launch(disk) { runCatching { make()?.let(::put) } }
    }

    /** Null when it's gone, unreadable or empty (which, put on the player, would empty the queue). */
    suspend fun read(id: String): EarlierQueue? = withContext(disk) { decode(File(dir, id))?.takeIf { it.queue.songs.isNotEmpty() } }

    fun remove(id: String) {
        scope.launch(disk) {
            File(dir, id).delete()
            publish(load())
        }
    }

    fun clear() {
        scope.launch(disk) {
            dir.listFiles()?.forEach { it.delete() }
            publish(load())
        }
    }

    /** Tests: returns once everything asked before it is on disk. */
    internal suspend fun settled() = withContext(disk) {}

    private fun decode(file: File): EarlierQueue? =
        runCatching { InnerTube.json.decodeFromString(EarlierQueue.serializer(), file.readText()) }.getOrNull()

    private fun load(): List<Pair<File, EarlierQueue>> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { f -> decode(f)?.takeIf { it.queue.songs.isNotEmpty() }?.let { f to it } }
            .sortedWith(compareByDescending<Pair<File, EarlierQueue>> { it.second.at }.thenByDescending { it.first.name })

    private fun put(entry: EarlierQueue) {
        dir.mkdirs()
        // What a write cut short left behind: each file has a name of its own, so no later write takes its place.
        dir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
        val old = load()
        // The new one first: a write that fails leaves what was there.
        val file = File(dir, "${entry.at}-${System.nanoTime()}.json")
        writeAtomically(file, InnerTube.json.encodeToString(EarlierQueue.serializer(), entry))
        val (same, others) = old.partition { it.second.sameList(entry) }
        (same + others.drop(KEPT - 1)).forEach { it.first.delete() }
        publish(listOf(file to entry) + others)
    }

    private fun publish(all: List<Pair<File, EarlierQueue>>) {
        rows.value = all.take(KEPT).map { (file, e) ->
            EarlierRow(file.name, e.name, e.queue.songs.getOrNull(e.queue.index)?.title.orEmpty(), e.at, e.cut)
        }
    }

    companion object {
        const val KEPT = 5
        const val MAX_SONGS = 2_000

        /**
         * The queue on [player] as an entry to keep, or null when it isn't one: a party's or a host's, a single song, or one
         * nobody did anything with (no second song heard, nothing changed by hand). [force]: kept without that last test.
         * Main thread; only what the player has to be asked for is read here ([queueTextOf]), the rest by the result.
         */
        fun snapshot(player: ExoPlayer, q: QueueState, autoplayTitle: String, force: Boolean = false): (() -> EarlierQueue?)? {
            if (q.partyHolds || q.followingHost || player.mediaItemCount < 2) return null
            if (!force && !used(player, q)) return null
            val text = queueTextOf(player, q)
            val source = q.source.value
            val at = System.currentTimeMillis()
            // A live stream has no place to go back to.
            val live = player.currentMediaItem?.toSong()?.isLive == true
            return {
                val saved = InnerTube.json.decodeFromString(SavedQueue.serializer(), text())
                entry(if (live) saved.copy(positionMs = 0) else saved, source, autoplayTitle, at)
            }
        }

        /** More than one song heard, or changed by hand. A queue restored after a restart goes by where it got to. */
        private fun used(player: Player, q: QueueState): Boolean {
            if (q.changedByHand) return true
            q.heard?.let { return it.size > 1 }
            return q.userQueued.value.isNotEmpty() ||
                player.currentMediaItemIndex != player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled) ||
                (0 until player.mediaItemCount).any { player.getMediaItemAt(it).placedMark }
        }

        /** The queue saved as queue.json's [text], at the newer [place] if there is one ([savedPlace]); null when it wasn't used. */
        fun fromSaved(text: String, autoplayTitle: String, at: Long, place: QueuePlace? = null): EarlierQueue? {
            val q = runCatching { InnerTube.json.decodeFromString(SavedQueue.serializer(), text) }.getOrNull()?.let { q ->
                val (index, position) = PlaceKeeper.start(q.songs.map { it.id }, q.index, q.positionMs, place, placeIsNewer = true)
                q.copy(index = index, positionMs = position)
            } ?: return null
            val first = if (q.shuffle) q.shuffleOrder.firstOrNull() ?: 0 else 0
            if (q.index == first && q.queued.isEmpty() && q.marked.isEmpty() && q.placed.isEmpty()) return null
            return entry(q, QueueSource(QueueKind.OTHER, q.title), autoplayTitle, at)
        }

        private fun entry(saved: SavedQueue, source: QueueSource, autoplayTitle: String, at: Long): EarlierQueue? {
            if (saved.songs.size < 2) return null
            val q = cutAround(saved, MAX_SONGS)
            // A lone song's queue is called "Autoplay": its first song says more.
            val name = source.title.takeUnless { it.isBlank() || it == autoplayTitle } ?: q.songs.first().title
            return EarlierQueue(name, at, cut = q.songs.size < saved.songs.size, kind = source.kind.name, originId = source.originId, seedId = source.seedId, queue = q)
        }

        /** [q] with at most [max] songs: those around the one it stopped at, in the order they play. */
        fun cutAround(q: SavedQueue, max: Int): SavedQueue {
            val n = q.songs.size
            if (n <= max) return q
            val shuffled = q.shuffle && q.shuffleOrder.size == n
            val order = if (shuffled) q.shuffleOrder else (0 until n).toList()
            val from = (order.indexOf(q.index).coerceAtLeast(0) - max / 2).coerceIn(0, n - max)
            val window = order.subList(from, from + max)
            val items = window.sorted()
            val now = HashMap<Int, Int>(max * 2).apply { items.forEachIndexed { new, old -> put(old, new) } }
            val songs = items.map { q.songs[it] }
            val ids = songs.mapTo(HashSet()) { it.id }
            return q.copy(
                songs = songs,
                index = now[q.index] ?: 0,
                shuffleOrder = if (shuffled) window.map { now.getValue(it) } else emptyList(),
                autoplayStart = if (q.autoplayStart < 0) -1 else items.count { it < q.autoplayStart },
                marked = q.marked.mapNotNull { now[it] },
                placed = q.placed.mapNotNull { now[it] },
                queued = q.queued.filter { it in ids },
                smartPicks = q.smartPicks.filter { it in ids },
            )
        }
    }
}
