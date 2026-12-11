package com.prism.music.data.lyrics

/** One sung word (or syllable) with its own timing, for word-by-word highlighting. */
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

internal val creditLine = Regex(
    "^(\\s*(lyrics?|words|composed|composer|written|writer|produced|producer|arranged|music|mixed|mastered|vocals?)\\s*(by)?\\s*[:：]|.*(作词|作曲|编曲|制作人|制作|混音|母带|和声|吉他|贝斯|鼓)\\s*[:：]).*",
    RegexOption.IGNORE_CASE,
)

object Lrc {
    private val tag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val meta = Regex("^\\[(ar|ti|al|by|offset|length|re|ve|id|au|la|tool|#):.*]$", RegexOption.IGNORE_CASE)
    private val offsetTag = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)
    /** A word's start in enhanced LRC: "[00:12.00]<00:12.00>Word <00:12.48>by". */
    private val wordTag = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")

    fun isLrc(text: String) = tag.containsMatchIn(text)

    private fun ms(min: String, sec: String, frac: String): Long =
        min.toLong() * 60_000 + sec.toLong() * 1000 + when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }

    /** Enhanced LRC's line as its words ("Word " keeps the space after it), each to the next one's start; empty for a plain line. */
    private fun words(content: String, lineEndMs: Long): List<LyricWord> {
        val tags = wordTag.findAll(content).toList()
        if (tags.isEmpty()) return emptyList()
        return tags.mapIndexedNotNull { i, m ->
            val text = content.substring(m.range.last + 1, tags.getOrNull(i + 1)?.range?.first ?: content.length)
            if (text.isEmpty()) return@mapIndexedNotNull null
            val start = ms(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            val next = tags.getOrNull(i + 1)?.let { ms(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
            LyricWord(start, maxOf(start, next ?: lineEndMs), text)
        }
    }

    /** An ID tag's value ("[ti:Thriller(Single Version)]" → "Thriller(Single Version)"), or null. */
    fun metaTag(text: String, name: String): String? =
        Regex("^\\[${Regex.escape(name)}:(.*)]\\s*$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(text)?.groupValues?.get(1)?.trim()

    /**
     * Apple Music's singer label at a line's start ("v1: ", "v2:"), after a first word stamp in enhanced LRC (#555).
     * Group 1 keeps that stamp, group 2 is the voice.
     */
    private val singerLabel = Regex("^(<[^>]*>)?\\s*v(\\d{1,4})\\s*:\\s*")

    fun parse(text: String): List<LyricLine> {
        // Time, content and the voice singing it (null until a singer label appears).
        val raw = mutableListOf<Triple<Long, String, Int?>>()
        // [offset:+500] means the lyrics come 500 ms sooner than their stamps say. It used to be skipped
        // with the other tags, which left every line of such a file that much late (or early).
        var offset = 0L
        // The singer of the last labelled line: a file that labels only where the voice changes keeps it (#555).
        var voice: Int? = null
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            offsetTag.find(line)?.let { offset = it.groupValues[1].toLongOrNull() ?: 0L; continue }
            if (line.isEmpty() || meta.matches(line)) continue
            val stamps = tag.findAll(line).toList()
            if (stamps.isEmpty()) continue
            var content = line.substring(stamps.last().range.last + 1).trim()
            singerLabel.find(content)?.let { m ->
                voice = m.groupValues[2].toInt()
                content = m.groupValues[1] + content.substring(m.range.last + 1)
            }
            if (creditLine.matches(content.replace(wordTag, ""))) continue
            for (m in stamps) raw += Triple(ms(m.groupValues[1], m.groupValues[2], m.groupValues[3]), content, voice)
        }
        val sorted = raw.map { (t, s, v) -> Triple((t - offset).coerceAtLeast(0), s, v) }.sortedBy { it.first }
        // Only a song with more than one singer is drawn as a duet, v1 (else whoever sings first) on the left:
        // a one-singer file tagged v2 or Apple's group voice v1000 sat wholly on the right (mirrors Ttml, #613).
        val voices = sorted.mapNotNull { it.third }.distinct()
        val mainVoice = if (voices.size < 2) null else voices.firstOrNull { it == 1 } ?: voices.first()
        return sorted.mapIndexed { i, (t, s, v) ->
            val end = sorted.getOrNull(i + 1)?.first ?: (t + 5000)
            val text = s.replace(wordTag, "")
            // Enhanced LRC ([words]), as [com.prism.music.data.local.LyricsTags] writes it into files: the stamps never show.
            val words = if (text.length == s.length) emptyList() else words(s, end + offset).map { w ->
                w.copy(startMs = (w.startMs - offset).coerceAtLeast(0), endMs = (w.endMs - offset).coerceAtLeast(0))
            }
            val other = mainVoice != null && v != null && v != mainVoice
            LyricLine(t, text.trim(), end, words = words, alignEnd = other && text.isNotBlank(), isGap = text.isBlank())
        }.withLeadingGap()
    }

    fun plainLines(text: String) = text.lines().map { LyricLine(-1, it.trim(), isGap = it.isBlank()) }
}

/** An intro before the first sung line reads as an instrumental break. */
internal fun List<LyricLine>.withLeadingGap(): List<LyricLine> {
    val first = firstOrNull { !it.isGap } ?: return this
    return if (first.timeMs > 3000 && firstOrNull()?.isGap != true) listOf(LyricLine(0, "", first.timeMs, isGap = true)) + this else this
}

