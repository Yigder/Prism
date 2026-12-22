package desktop.ui.lyrics

import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord

/**
 * Index of the current lyric line at [positionMs], or `-1` before the first timed line (or when empty/plain).
 * Matches the phone player's `indexAt` rule: the last line whose `timeMs` is in `0..positionMs`.
 */
fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty() || positionMs < 0L) return -1
    var idx = -1
    for (i in lines.indices) {
        val t = lines[i].timeMs
        if (t in 0L..positionMs) {
            idx = i
        } else if (t > positionMs) {
            break
        }
    }
    return idx
}

/**
 * Progress of a single timed [word] at [positionMs], in `0f..1f`.
 * Returns `0f` before [LyricWord.startMs], `1f` at or after [LyricWord.endMs] (or when `endMs <= startMs`
 * once `positionMs >= startMs`), and linear interpolation in between.
 */
fun wordProgress(word: LyricWord, positionMs: Long): Float {
    if (positionMs < word.startMs) return 0f
    if (word.endMs <= word.startMs || positionMs >= word.endMs) return 1f
    val span = (word.endMs - word.startMs).toFloat()
    return ((positionMs - word.startMs).toFloat() / span).coerceIn(0f, 1f)
}
