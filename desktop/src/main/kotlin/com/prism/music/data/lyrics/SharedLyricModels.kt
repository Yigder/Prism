package com.prism.music.data.lyrics

data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long = -1,
    val words: List<LyricWord> = emptyList(),
    /** Second voice in a duet; drawn right-aligned. */
    val alignEnd: Boolean = false,
    /** An instrumental break between lines. */
    val isGap: Boolean = false,
    /** Background vocals sung with the line ("(Back to let you know)"), word-timed; drawn smaller under it (#66). */
    val background: List<LyricWord> = emptyList(),
) {
    val isWordSynced: Boolean get() = words.isNotEmpty()

    /** The background vocals as a line of their own, for drawing; null when there are none. */
    val backgroundLine: LyricLine? get() = if (background.isEmpty()) null else
        LyricLine(background.first().startMs, background.joinToString("") { it.text }.trim(), background.last().endMs, background, alignEnd)
}

