package com.prism.music.data

import com.prism.music.playback.DjFlow
import com.prism.music.playback.DjSequencer
import com.prism.music.playback.DjTrack
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/**
 * "Smooth order" for a whole playlist (F15, 1.9.2): DJ mode's ordering ([DjSequencer]) over every scanned song. Its
 * cost grows with the cube of the length, so a long list is ordered in stretches of [WINDOW] songs (what DJ mode
 * orders at a time), each following on from the last. For Build up and Wind down the list is first laid out by energy,
 * so the curve holds across stretches; Steady keeps the list's own rough shape.
 */
object SmoothOrder {
    const val WINDOW = 40

    /**
     * [items] in their new order: those [track] knows about (scanned) arranged for [flow], then the others as they were.
     * Every item exactly once, and the same list always gives the same order. Stops when its coroutine is cancelled.
     */
    suspend fun <T> order(items: List<T>, flow: DjFlow, track: (T) -> DjTrack?): List<T> {
        val tracks = items.map(track)
        val known = items.indices.filter { tracks[it] != null }
        val rest = items.indices.filter { tracks[it] == null }
        if (known.size < 2) return known.map { items[it] } + rest.map { items[it] }
        // Each track carries its place, which is how it's found again (two songs can look alike).
        var list = known.map { tracks[it]!!.copy(id = it.toString()) }
        if (flow != DjFlow.STEADY && list.size > WINDOW) {
            val energy = DjSequencer.energies(listOf(NONE) + list)
            val calmFirst = list.indices.sortedBy { energy[it + 1] }
            list = (if (flow == DjFlow.BUILD) calmFirst else calmFirst.asReversed()).map { list[it] }
        }
        val out = ArrayList<DjTrack>(list.size)
        var before = NONE
        for (stretch in list.chunked(WINDOW)) {
            coroutineContext.ensureActive()
            out += DjSequencer.order(before, stretch, flow)
            before = out.last()
        }
        return out.map { items[it.id.toInt()] } + rest.map { items[it] }
    }

    /** What the first stretch follows: a song nothing is known about. */
    private val NONE = DjTrack("", null, null, null, null)
}
