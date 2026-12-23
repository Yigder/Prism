package com.prism.music.playback

import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.ExplicitFilter
import com.prism.music.data.foryou.PickKind
import com.prism.music.data.foryou.RadioBlend
import com.prism.music.data.foryou.RadioPick
import com.prism.music.data.foryou.RadioRecipe
import com.prism.music.data.foryou.RadioSignals
import com.prism.music.data.foryou.RadioTopUp
import com.prism.music.data.foryou.RadioTune
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.model.SongItem
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.HomeSections
import com.prism.music.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Build a radio" (F17): one radio from up to five picks. It starts on the first pick at once, asks the other picks'
 * radios one after another, and takes each in as it arrives, every pick a fair share ([RadioBlend]). Its chips tune this
 * radio only ([tuneFor]); as it nears its end it goes on from each pick's radio in turn ([turn]). The player's part is
 * only what [PlaybackService.maybeAutoplay] asks of it.
 */
class RadioBuilder(
    private val c: AppContainer,
    private val source: Source = YouTubeSource(c),
    private val online: () -> Boolean = { c.network.isOnline() },
    /** Between one pick's asking and the next. */
    private val pace: Long = PACE_MS,
) {
    /** A pick's songs, and the song whose radio carries it on. */
    class Answer(val songs: List<Song>, val seed: String, val continuation: String?)

    interface Source {
        /** A pick's first songs; null when there's nothing. A refused connection throws [YouTubeRefusedException]. */
        suspend fun fetch(pick: RadioPick): Answer?
        /** Songs asked of the listener's own music, to lean a Familiar radio on. */
        suspend fun own(seed: String): List<Song> = emptyList()
    }

    /** What the sheet was opened with; null while it's closed. */
    private val opened_ = MutableStateFlow<RadioRecipe?>(null)
    val opened: StateFlow<RadioRecipe?> = opened_

    fun open(recipe: RadioRecipe = RadioRecipe(emptyList())) { opened_.value = recipe }
    fun open(pick: RadioPick) = open(RadioRecipe(listOf(pick)))
    fun close() { opened_.value = null }

    private class Run(val recipe: RadioRecipe, val source: QueueSource, var filling: Boolean) {
        /** Per pick, where its radio goes on from: null until it has answered. */
        val seeds = arrayOfNulls<String>(recipe.picks.size)
        val tokens = arrayOfNulls<String>(recipe.picks.size)
        /** Per pick, its songs as tuned, best first. */
        val pools = arrayOfNulls<List<Song>>(recipe.picks.size)
        var at = 0
    }

    @Volatile private var run: Run? = null
    private var job: Job? = null

    /** Keeps [recipe] as [name]; the first radio kept puts the Radios row on Home. */
    fun save(recipe: RadioRecipe, name: String = ""): com.prism.music.data.SavedRadio {
        val kept = c.savedRadios.save(recipe, name)
        val layout = c.settings.current.home.layout
        if (layout.none { it.key == HomeSections.RADIOS }) {
            c.settings.setHomeLayout(HomeSections.withNewSections(layout, listOf(HomeSectionConfig(HomeSections.RADIOS, "Radios"))))
        }
        return kept
    }

    /** Why a radio can't be built now, in the listener's words; null when it can. */
    fun blocked(): String? = when {
        c.queue.followingHost -> tr(R.string.build_radio_listening_along)
        !online() -> tr(R.string.you_re_offline_check_your_connection)
        else -> null
    }

    /**
     * Starts [recipe]'s radio as [name] ([savedId]: a saved one, for its card to show it playing). False when it can't
     * ([blocked]), having said why.
     */
    fun start(recipe: RadioRecipe, name: String? = null, savedId: String? = null): Boolean {
        val first = recipe.picks.firstOrNull() ?: return false
        blocked()?.let { c.player.reportError(it); return false }
        job?.cancel()
        // The radio playing now has all it will get from its picks: autoplay carries it on should the new one never start.
        run?.filling = false
        job = c.scope.launch(Dispatchers.Main.immediate) { build(recipe, name ?: tr(R.string.radio, first.title), "$ORIGIN${savedId ?: System.nanoTime()}") }
        return true
    }

    private suspend fun build(recipe: RadioRecipe, title: String, origin: String) {
        val picks = recipe.picks
        val tune = recipe.tune(c.settings.current.behavior.radioTune)
        var mine: Run? = null
        val before = c.queue.source.value
        // Before this radio has a song: something else the listener has put on since is left playing.
        fun replaced() = mine?.let { run !== it || c.queue.source.value != it.source }
            ?: (c.queue.source.value != before && c.player.player?.playWhenReady == true)
        // A song starts playing now, as "Start radio" does; its radio and the others' come behind it.
        picks.first().song?.let { song ->
            val src = QueueSource(QueueKind.RADIO, title, seedId = song.id, originId = origin)
            mine = Run(recipe, src, filling = true).also { run = it }
            c.player.playRadio(song, from = src)
            settle(src, song.id)
        }
        var refused: String? = null
        for ((i, pick) in picks.withIndex()) {
            if (refused != null) break
            if (i > 0) delay(pace)
            if (replaced()) return
            val answer = try {
                source.fetch(pick)
            } catch (e: CancellationException) {
                throw e
            } catch (e: YouTubeRefusedException) {
                // Never asked again: the picks not asked yet are left out.
                refused = e.message
                null
            } catch (e: Exception) {
                android.util.Log.i("PrismRadio", "built radio: pick ${i + 1} didn't answer: ${e.message}")
                null
            }
            if (replaced()) return
            if (answer == null || answer.songs.isEmpty()) continue
            val pool = pool(pick, answer, tune)
            if (pool.isEmpty()) continue
            val now = mine
            if (now == null) {
                // Nothing playing yet (an artist or genre leads): the radio starts on what came first.
                val src = QueueSource(QueueKind.RADIO, title, seedId = answer.seed, originId = origin)
                val r = Run(recipe, src, filling = true)
                r.put(i, answer, pool)
                mine = r
                run = r
                val first = RadioBlend.mix(r.filled())
                c.player.playQueue(first, 0, src)
                settle(src, first.first().id)
            } else {
                now.put(i, answer, pool)
                apply(now)
            }
        }
        val r = mine
        if (r == null || r.filled().isEmpty()) {
            if (r != null) r.filling = false
            c.player.reportError(refused ?: tr(R.string.couldn_t_start_the_radio))
            return
        }
        r.filling = false
        if (replaced()) return
        // The radio carries on from the first pick that answered.
        r.at = r.seeds.indexOfFirst { it != null }.coerceAtLeast(0)
        r.seeds[r.at]?.let { seed -> if (seed != r.source.seedId) c.queue.reseed(c.queue.source.value, seed) }
        c.queue.autoplayContinuation = r.tokens[r.at]
        c.player.reportError(tr(R.string.radio_started))
    }

    /** Waits for the player to have the new queue (it fades the old one out first, or isn't up yet). */
    private suspend fun settle(src: QueueSource, firstId: String) {
        var waited = 0
        // A song swapped for its other version has another id: that's given a moment, then the queue is taken as it is.
        while (waited++ < SETTLE_TRIES && (c.queue.source.value != src || c.player.player?.currentMediaItem?.mediaId != firstId && waited < SETTLE_TRIES / 3)) delay(SETTLE_STEP_MS)
    }

    private fun Run.put(i: Int, answer: Answer, pool: List<Song>) {
        seeds[i] = answer.seed
        tokens[i] = answer.continuation
        pools[i] = pool
    }

    private fun Run.filled(): List<List<Song>> = pools.filterNotNull()

    /**
     * A pick's songs as they may play: without what's been turned down, excluded or left out for now, what was heard
     * in the last hours, and tuned by the chips. A song pick keeps its own song at the front.
     */
    private suspend fun pool(pick: RadioPick, answer: Answer, tune: RadioTune): List<Song> {
        val behavior = c.settings.current.behavior
        val heardLately = withContext(Dispatchers.IO) {
            runCatching { c.db.plays().eventsSince(System.currentTimeMillis() - REST_MS).map { it.songId }.toSet() }.getOrDefault(emptySet())
        }
        val session = c.sessionHeard
        val rules = RadioTopUp.Rules(
            emptySet(), heardLately, turnedDown = { c.recFeedback.turnedDown(it.id, known = false) },
            allowed = {
                !c.library.isDisliked(it.id) && !c.exclusions.blocks(it) && ExplicitFilter.plays(behavior.explicitContent, it) &&
                    !(behavior.autoplayNoRepeats && session.has(it))
            },
        )
        val own = if (tune.newness < 0f) runCatching { source.own(answer.seed) }.getOrDefault(emptyList()) else emptyList()
        val signals = if (tune.neutral) RadioSignals() else withContext(Dispatchers.IO) { c.discover.radioSignals(own + answer.songs, tune) }
        val batch = RadioTopUp.batch(
            own, answer.songs, songRadio = own.isEmpty(), rules, tune, signals, seed = answer.seed.hashCode().toLong(),
            pushedDown = c.sessionTaste::pushedDown,
        )
        // The listener picked it: it's there whatever was heard or how it's tuned (the explicit filter still counts).
        val song = pick.song?.takeIf { ExplicitFilter.plays(behavior.explicitContent, it) } ?: return batch
        return listOf(song) + batch.filter { it.id != song.id }
    }

    /**
     * Takes what has arrived into the queue: the songs after the next one are drawn again, every pick in turn. What the
     * listener added stays, and so does the next song (its stream may be ready).
     */
    private fun apply(r: Run) {
        val p = c.player.player ?: return
        if (c.queue.source.value != r.source) return
        val cur = p.currentMediaItemIndex
        val queued = c.queue.userQueued.value
        var from = if (p.mediaItemCount <= cur + 1) p.mediaItemCount else cur + 2
        for (i in p.mediaItemCount - 1 downTo from) {
            if (p.getMediaItemAt(i).mediaId !in queued) p.removeMediaItem(i)
        }
        val there = (0 until p.mediaItemCount).mapNotNull { p.getMediaItemAt(it).toSong() }
        val ahead = (p.mediaItemCount - cur - 1).coerceAtLeast(0)
        val add = RadioBlend.mix(r.filled(), there, (RadioTopUp.BATCH - ahead).coerceAtLeast(0))
        if (add.isEmpty()) return
        from = p.mediaItemCount
        val auto = c.queue.autoplayStart.value
        if (auto < 0 || auto > from) c.queue.autoplayStart.value = from
        p.addMediaItems(add.map { it.toMediaItem() })
        c.recFeedback.served(add.map { it.id })
    }

    // ---- what the player asks

    private fun of(source: QueueSource): Run? = run?.takeIf { it.source == source }

    /** True while the picks are still being asked: autoplay waits. */
    fun filling(source: QueueSource): Boolean = of(source)?.filling == true

    /** The tuning for [source]'s top-ups: the chips on top of [saved], or [saved] as it is for any other queue. */
    fun tuneFor(source: QueueSource, saved: RadioTune): RadioTune = of(source)?.recipe?.tune(saved) ?: saved

    /** After a top-up from one pick's radio, the next one is from the next pick's. */
    fun turn(source: QueueSource) {
        val r = of(source) ?: return
        r.tokens[r.at] = c.queue.autoplayContinuation
        val next = (1..r.seeds.size).map { (r.at + it) % r.seeds.size }.firstOrNull { r.seeds[it] != null } ?: return
        if (next == r.at) return
        r.at = next
        c.queue.reseed(c.queue.source.value, r.seeds[next]!!)
        c.queue.autoplayContinuation = r.tokens[next]
    }

    /** Asks YouTube Music, and the listener's own music, for a pick. */
    class YouTubeSource(private val c: AppContainer) : Source {
        override suspend fun fetch(pick: RadioPick): Answer? = withContext(Dispatchers.IO) {
            when (pick.kind) {
                PickKind.SONG -> c.radio(pick.id, "RDAMVM${pick.id}").let { Answer(it.songs, pick.id, it.continuation) }
                PickKind.ARTIST -> {
                    val artist = c.ytm.artist(pick.id)
                    val r = c.radio(artist.radioVideoId, artist.radioPlaylistId, artist.radioParams)
                    r.songs.firstOrNull()?.let { Answer(r.songs, it.id, r.continuation) }
                }
                PickKind.GENRE -> genre(pick.id)
            }
        }

        /** A genre: YouTube Music's own playlist for it, else songs found under its name. */
        private suspend fun genre(name: String): Answer? {
            val playlist = c.ytm.search(name, SearchFilter.FEATURED_PLAYLISTS).items.filterIsInstance<PlaylistItem>().firstOrNull()
            val songs = playlist?.let { c.ytm.playlist(it.id, resolveAlbum = false).songs }?.takeIf { it.isNotEmpty() }
                ?: c.ytm.search(name, SearchFilter.SONGS).items.filterIsInstance<SongItem>().map { it.song }
            if (songs.isEmpty()) return null
            val shuffled = songs.shuffled()
            return Answer(shuffled, shuffled.first().id, null)
        }

        override suspend fun own(seed: String): List<Song> = runCatching {
            c.yourMusic.radio(listOf(seed), emptySet(), 15, offlineOnly = false).map { it.song }
        }.getOrDefault(emptyList())
    }

    companion object {
        /** How a built radio's queue says it came from here ([QueueSource.originId]). */
        const val ORIGIN = "built:"
        private const val PACE_MS = 250L
        private const val SETTLE_STEP_MS = 50L
        private const val SETTLE_TRIES = 100
        /** As autoplay: songs heard in the last hours rest ([PlaybackService]'s own figure). */
        private const val REST_MS = 4 * 3_600_000L
    }
}
