package com.prism.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable internal data class DesktopSession(val queue: List<String>, val index: Int, val seconds: Double) {
    fun valid() = queue.size in 1..50000 && index in queue.indices && seconds.isFinite() && seconds >= 0 &&
        queue.all { it.isNotBlank() && !it.contains("://") && (!it.startsWith("ytm:") || it.matches(Regex("ytm:[A-Za-z0-9_-]{11}"))) }
    companion object {
        fun decode(value: String): DesktopSession? = runCatching { Json.decodeFromString(serializer(),value) }.getOrNull()?.takeIf { it.valid() }
        fun from(state: DesktopPlayerConnection.State): DesktopSession? = DesktopSession(state.queue,state.index,state.position).takeIf { it.valid() }
    }
    fun encoded() = Json.encodeToString(serializer(),this)
}
