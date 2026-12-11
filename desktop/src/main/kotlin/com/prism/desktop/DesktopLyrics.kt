package com.prism.desktop

/** Line timing is read from the canonical YouTube Music lyric endpoint's LRC output. */
internal data class DesktopLyrics(val lines: List<Line>, val plain: String?) {
    data class Line(val ms: Long, val text: String)
    fun indexAt(ms: Long): Int = lines.binarySearchBy(ms) { it.ms }.let { if (it >= 0) it else -it - 2 }
    companion object {
        private val tag = Regex("\\[(\\d{1,4}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        fun parse(lrc: String): List<Line> = lrc.lineSequence().flatMap { row ->
            val tags = tag.findAll(row).toList()
            val text = row.substring((tags.lastOrNull()?.range?.last ?: -1) + 1).trim()
            if (text.isBlank()) emptySequence() else tags.asSequence().mapNotNull { match ->
                val min = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val sec = match.groupValues[2].toIntOrNull()?.takeIf { it < 60 } ?: return@mapNotNull null
                val ms = match.groupValues[3].padEnd(3, '0').toIntOrNull() ?: 0
                Line(min * 60_000 + sec * 1_000 + ms, text)
            }
        }.sortedBy { it.ms }.toList()
    }
}
