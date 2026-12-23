package com.prism.music.data.foryou

import com.prism.music.data.model.Song
import kotlinx.serialization.Serializable

/** What a built radio (F17) is made of: up to [RadioRecipe.MAX] picks and the feel chosen with chips. */
@Serializable
data class RadioPick(
    val kind: PickKind,
    /** The song's or artist's id; a genre's name. */
    val id: String,
    val title: String,
    val subtitle: String = "",
    val thumbnail: String? = null,
    /** A song pick's song, so the radio can start on it at once. */
    val song: Song? = null,
) {
    /** Two picks of the same thing are one. */
    val key: String get() = "${kind.name}:${id.lowercase()}"
}

enum class PickKind { SONG, ARTIST, GENRE }

/** [this] song as a pick of a built radio. */
fun Song.radioPick() = RadioPick(PickKind.SONG, id, title, artistText, thumbnail, this)

/** A feel to lean the radio towards. Familiar and New to me exclude each other, and so do Calm and Energetic. */
enum class RadioChip { FAMILIAR, NEW, DEEP, CALM, ENERGETIC }

@Serializable
data class RadioRecipe(val picks: List<RadioPick>, val chips: Set<RadioChip> = emptySet()) {
    /** This radio's tuning: [saved] (the listener's own sliders), changed only on the axes a chip names. */
    fun tune(saved: RadioTune): RadioTune = RadioTune(
        newness = when {
            RadioChip.FAMILIAR in chips -> -STRENGTH
            RadioChip.NEW in chips -> STRENGTH
            else -> saved.newness
        },
        depth = if (RadioChip.DEEP in chips) STRENGTH else saved.depth,
        energy = when {
            RadioChip.CALM in chips -> -STRENGTH
            RadioChip.ENERGETIC in chips -> STRENGTH
            else -> saved.energy
        },
    )

    companion object {
        const val MAX = 5
        const val STRENGTH = 0.8f

        /** [chips] with [chip] turned on or off, the one it excludes going off. */
        fun toggled(chips: Set<RadioChip>, chip: RadioChip): Set<RadioChip> {
            if (chip in chips) return chips - chip
            val other = when (chip) {
                RadioChip.FAMILIAR -> RadioChip.NEW
                RadioChip.NEW -> RadioChip.FAMILIAR
                RadioChip.CALM -> RadioChip.ENERGETIC
                RadioChip.ENERGETIC -> RadioChip.CALM
                RadioChip.DEEP -> null
            }
            return chips - setOfNotNull(other) + chip
        }

        /** [picks] with [pick] added, unless it's there already or there are [MAX]. */
        fun added(picks: List<RadioPick>, pick: RadioPick): List<RadioPick> =
            if (picks.size >= MAX || picks.any { it.key == pick.key }) picks else picks + pick
    }
}

/** Puts the picks' songs into one radio, each pick in turn, so every one gets a fair share. */
object RadioBlend {
    /**
     * Up to [size] songs from [pools] (one per pick, best first), taken in turn. Never a song of [taken] (the queue's) or one
     * twice, an artist [RadioTopUp.PER_ARTIST] times at most, and not twice running where it can be helped.
     */
    fun mix(pools: List<List<Song>>, taken: List<Song> = emptyList(), size: Int = RadioTopUp.BATCH): List<Song> {
        val ids = taken.mapTo(HashSet()) { it.id }
        val same = taken.mapTo(HashSet()) { LocalRadio.sameSong(it) }
        val count = HashMap<String, Int>()
        val out = ArrayList<Song>()
        var last = taken.lastOrNull()?.primaryArtist?.lowercase()
        val left = pools.map { it.toMutableList() }
        fun free(s: Song) = s.id !in ids && LocalRadio.sameSong(s) !in same &&
            count.getOrDefault(s.primaryArtist.lowercase(), 0) < RadioTopUp.PER_ARTIST
        var added = true
        while (out.size < size && added) {
            added = false
            for (pool in left) {
                if (out.size >= size) break
                val i = pool.indexOfFirst { free(it) && it.primaryArtist.lowercase() != last }
                    .takeIf { it >= 0 } ?: pool.indexOfFirst(::free)
                if (i < 0) continue
                val s = pool.removeAt(i)
                ids += s.id
                same += LocalRadio.sameSong(s)
                last = s.primaryArtist.lowercase()
                count.merge(last!!, 1, Int::plus)
                out += s
                added = true
            }
        }
        return out
    }
}

/** The genres "Build a radio" offers before the listener's own plays have any ([com.prism.music.data.meta.Genres] names). */
val STARTER_GENRES = listOf("Pop", "Hip-hop", "Rock", "Indie & alternative", "Jazz", "Classical")
