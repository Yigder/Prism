package com.prism.music.ui.player

import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord

/**
 * When the words of a lyric card are sung (1.9.2): which frame of its video shows how much of each line. Only times and
 * letters in, only numbers out; nothing here draws.
 *
 * The video starts [LEAD_MS] before the first word and ends [TAIL_MS] after the last. A pick longer than [MOST_MS] ends
 * after the last word that is sung whole by then: the words after it stay quiet.
 */
internal class LyricVideoPlan private constructor(private val lines: List<Line>, private val startMs: Long, val durationMs: Long) {
    /** One line's words in the order they are written: where each begins and ends in the text, and when. */
    private class Line(val length: Int, val from: IntArray, val to: IntArray, val start: LongArray, val end: LongArray, val count: Int)

    val frames: Int = ((durationMs * FPS + 999) / 1000).toInt()

    /** When [frame] is shown, from the start of the video. */
    fun timeUs(frame: Int): Long = frame * 1_000_000L / FPS

    /** How many letters of [line] are sung by [frame], with a part of the letter being sung. Never goes back. */
    fun sung(line: Int, frame: Int): Float {
        val l = lines[line]
        val now = startMs + frame * 1000L / FPS
        var i = l.count - 1
        while (i >= 0 && l.start[i] > now) i--
        if (i < 0) return 0f
        if (now >= l.end[i]) return if (i == l.from.size - 1) l.length.toFloat() else l.to[i].toFloat()
        return l.from[i] + (l.to[i] - l.from[i]) * ((now - l.start[i]) / (l.end[i] - l.start[i]).toFloat())
    }

    companion object {
        const val FPS = 30
        const val MOST_MS = 15_000L
        const val LEAD_MS = 600L
        const val TAIL_MS = 1_000L

        /** The least a whole word stays up when the video is cut off. */
        private const val LEAST_TAIL_MS = 250L

        /**
         * The plan for the card's [texts], sung as [lines] (one for each, in the same order). Null when there is no video
         * to make: a line without word times, or words that aren't the ones on the card.
         */
        fun of(texts: List<String>, lines: List<LyricLine>): LyricVideoPlan? {
            if (texts.isEmpty() || texts.size != lines.size) return null
            val all = texts.zip(lines).map { (text, line) -> line(text, line.words) ?: return null }
            val start = all.minOf { it.start[0] } - LEAD_MS
            val cutoff = start + MOST_MS - LEAST_TAIL_MS
            val kept = all.map { l -> Line(l.length, l.from, l.to, l.start, l.end, l.end.count { it <= cutoff }) }
            val last = kept.filter { it.count > 0 }.maxOfOrNull { it.end[it.count - 1] } ?: return null
            return LyricVideoPlan(kept, start, minOf(last + TAIL_MS - start, MOST_MS))
        }

        private fun line(text: String, words: List<LyricWord>): Line? {
            val spoken = words.filter { it.text.isNotBlank() }
            if (spoken.isEmpty() || spoken.any { it.startMs < 0 }) return null
            val n = spoken.size
            val from = IntArray(n)
            val to = IntArray(n)
            var at = 0
            for ((i, w) in spoken.withIndex()) {
                val word = w.text.trim()
                // Right after the one before it (words come in syllables too), or where a new word begins: not in the middle
                // of another word, which would be some other text's.
                var found = text.indexOf(word, at)
                while (found > at && text[found - 1].isLetterOrDigit()) found = text.indexOf(word, found + 1)
                if (found < 0) return null
                from[i] = found
                at = found + word.length
                to[i] = at
            }
            // Words are sung in the order they are written: one timed before the word in front of it starts with that word,
            // and one still going when the next begins ends there. So what is sung only ever grows.
            val start = LongArray(n) { spoken[it].startMs }
            for (i in 1 until n) start[i] = maxOf(start[i], start[i - 1])
            val end = LongArray(n) { maxOf(spoken[it].endMs, start[it]) }
            for (i in 0 until n - 1) end[i] = minOf(end[i], start[i + 1])
            return Line(text.length, from, to, start, end, n)
        }
    }
}
