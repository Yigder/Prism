package com.prism.desktop

/** Index-based edits preserve the identity of the currently audible queue entry, including duplicate tracks. */
internal object DesktopQueuePolicy {
    data class Edit(val queue: List<String>, val index: Int)
    fun append(queue: List<String>, index: Int, key: String): Edit = Edit(queue + key, if (index in queue.indices) index else 0)
    fun move(queue: List<String>, index: Int, from: Int, to: Int): Edit {
        if (from !in queue.indices || to !in queue.indices || index !in queue.indices || from == to) return Edit(queue, index)
        val next = queue.toMutableList().apply { add(to, removeAt(from)) }
        val active = when {
            index == from -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        return Edit(next, active)
    }
    fun removeUpcoming(queue: List<String>, index: Int, at: Int): Edit {
        if (at !in queue.indices || index !in queue.indices || at == index) return Edit(queue, index)
        return Edit(queue.toMutableList().apply { removeAt(at) }, if (at < index) index - 1 else index)
    }
    fun shuffleUpcoming(queue: List<String>, index: Int, random: kotlin.random.Random = kotlin.random.Random.Default): Edit {
        if (index !in queue.indices) return Edit(queue, index)
        return Edit(queue.take(index + 1) + queue.drop(index + 1).shuffled(random), index)
    }
}
