package com.prism.desktop

import com.prism.music.data.lyrics.Lrc
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord

/** Android's canonical LRC parser owns timing, offsets, enhanced words, singer labels and gaps. */
internal data class DesktopLyrics(val lines: List<Line>, val plain: String?,val source:com.prism.music.data.prefs.LyricsSource?=null) {
    data class Line(val ms: Long, val text: String, val endMs: Long = -1, val words: List<LyricWord> = emptyList(), val gap: Boolean = false, val alignEnd: Boolean = false,val background:List<LyricWord> = emptyList())
    fun indexAt(ms: Long): Int {
        // Upper bound selects the last line at a shared timestamp deterministically.
        var lo = 0; var hi = lines.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (lines[mid].ms <= ms) lo = mid + 1 else hi = mid }
        return lo - 1
    }
    companion object {
        private fun line(l: LyricLine) = Line(l.timeMs,l.text,l.endMs,l.words,l.isGap,l.alignEnd,l.background)
        fun fromOriginal(value:com.prism.music.data.lyrics.Lyrics)=if(value.synced)DesktopLyrics(value.lines.map(::line),null,value.source)else DesktopLyrics(emptyList(),value.plain,value.source)
        fun parse(lrc: String): List<Line> = Lrc.parse(lrc).map(::line)
        fun fromText(text: String): DesktopLyrics {
            val normalized=text.removePrefix("\uFEFF")
            if (Lrc.isLrc(normalized)) {
                val parsed=parse(normalized)
                if(parsed.isNotEmpty())return DesktopLyrics(parsed,null)
            }
            return DesktopLyrics(emptyList(),normalized.takeIf{it.isNotBlank()} ?: "No lyrics available for this track")
        }
    }
}
