package com.prism.music.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One chapter of an episode or a long video (#168): where it starts and what it's called. */
@Serializable
data class Chapter(val startMs: Long, val title: String)

/**
 * Reads chapters out of what others wrote: a description's time stamps, a podcast feed's lists. All of it is someone
 * else's text, so the work is bounded ([MAX_TEXT], [MAX_LINE], [MAX]) and nothing is matched against an unbounded line.
 */
object Chapters {
    const val MAX = 500
    const val MAX_TITLE = 100
    const val MAX_TEXT = 100_000
    /** A longer line is prose, not a chapter. */
    private const val MAX_LINE = 300
    /** YouTube's own rule for a list in a description. */
    private const val MIN_STAMPS = 3
    private const val MIN_CHAPTER_MS = 10_000L

    private const val STAMP = """[\[(【]?[ \t]?(?:(\d{1,2}):)?(\d{1,3}):(\d{2})(?!\d|:\d)[ \t]?[\])】]?"""
    /** Bullets, dashes, emoji and "1." or "2)" numbering before a stamp. */
    private val LEAD = Regex("""^(?:[\s\p{Pd}\p{So}\p{Sk}\p{Cf}️•*·‣⁃>|#~+_]|\d{1,3}[.)](?=\s))*""")
    private val STAMP_FIRST = Regex("^$STAMP")
    private val STAMP_LAST = Regex("""(?<![\d:])$STAMP[ \t.]?$""")
    /** What stands between a stamp and its name. */
    private const val JOINERS = " \t-–—―−‐‑‒:.|·•>»→=_/\\,;~@"

    private class Line(val startMs: Long, val title: String)

    /**
     * The chapters a description lists, or none: at least three stamps, the first at 0:00, rising, each chapter 10 s or
     * longer, none past [lengthSec] (0: unknown). The name may follow the stamp or come before it, as the 0:00 line does.
     */
    fun parse(description: String?, lengthSec: Long = 0): List<Chapter> {
        val text = description?.take(MAX_TEXT) ?: return emptyList()
        if ("0:00" !in text) return emptyList()
        val first = ArrayList<Line>()
        val last = ArrayList<Line>()
        for (raw in text.lineSequence()) {
            if (raw.length > MAX_LINE) continue
            val line = raw.trim()
            if (':' !in line) continue
            if (first.size <= MAX) stampFirst(line)?.let { first += it }
            if (last.size <= MAX) stampLast(line)?.let { last += it }
        }
        // One shape for the whole list, the one 0:00 is written in: a sentence ending in a time doesn't join a list of the other.
        val lines = when {
            first.any { it.startMs == 0L } -> first
            last.any { it.startMs == 0L } -> last
            else -> return emptyList()
        }
        val list = lines.subList(lines.indexOfFirst { it.startMs == 0L }, lines.size).take(MAX)
        if (list.size < MIN_STAMPS) return emptyList()
        for (i in 1 until list.size) if (list[i].startMs - list[i - 1].startMs < MIN_CHAPTER_MS) return emptyList()
        if (lengthSec > 0 && list.last().startMs > lengthSec * 1000 - MIN_CHAPTER_MS) return emptyList()
        return list.map { Chapter(it.startMs, it.title) }
    }

    private fun stampFirst(line: String): Line? {
        val rest = line.substring(LEAD.find(line)?.value?.length ?: 0)
        val m = STAMP_FIRST.find(rest) ?: return null
        val ms = millis(m) ?: return null
        var after = rest.substring(m.value.length)
        // "0:00s" or "1:30pm" is no stamp.
        if (after.firstOrNull()?.isLetterOrDigit() == true && m.value.last().isDigit()) return null
        after = after.trimStart { it in JOINERS }
        // A range ("0:00 - 3:15 Intro"): the name follows its end.
        STAMP_FIRST.find(after)?.let { after = after.substring(it.value.length).trimStart { c -> c in JOINERS } }
        return Line(ms, name(after) ?: return null)
    }

    private fun stampLast(line: String): Line? {
        val m = STAMP_LAST.find(line) ?: return null
        val ms = millis(m) ?: return null
        val before = line.substring(0, m.range.first).let { it.substring(LEAD.find(it)?.value?.length ?: 0) }
            .trimEnd { it in JOINERS }
        // "see you at 3:15" is a sentence, not a name.
        if (before.endsWith(" at", ignoreCase = true)) return null
        return Line(ms, name(before) ?: return null)
    }

    private fun millis(m: MatchResult): Long? {
        val (h, min, sec) = m.destructured
        val s = sec.toInt()
        val minutes = min.toInt()
        if (s > 59 || h.isNotEmpty() && minutes > 59) return null
        return ((h.toIntOrNull() ?: 0) * 3600L + minutes * 60L + s) * 1000
    }

    /** A chapter's name as it's shown: one line, no control or direction characters, at most [MAX_TITLE]; null if empty. */
    fun name(raw: String): String? {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length && out.length < MAX_TITLE) {
            val cp = raw.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp).toByte()
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                // (The joiner that makes one emoji of several stays.)
                cp == 0x200D -> out.appendCodePoint(cp)
                type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE ||
                    type == Character.PRIVATE_USE || type == Character.UNASSIGNED -> {}
                else -> out.appendCodePoint(cp)
            }
        }
        return out.toString().trim().takeIf { it.isNotEmpty() }
    }

    /**
     * A feed's own list (Podlove's, or Podcasting 2.0's) put in order: one chapter per start, none without a name, none
     * past [lengthSec] (0: unknown). Fewer than two is no list.
     */
    fun tidy(chapters: List<Chapter>, lengthSec: Long = 0): List<Chapter> = chapters
        .filter { it.startMs >= 0 && (lengthSec <= 0 || it.startMs < lengthSec * 1000) }
        .sortedBy { it.startMs }
        .distinctBy { it.startMs }
        .take(MAX)
        .takeIf { it.size >= 2 }.orEmpty()

    /** A Podlove start time: "01:02:03.500", "02:03" or "123.5" (seconds). */
    fun time(text: String?): Long? {
        val s = text?.trim()?.takeIf { it.isNotEmpty() && it.length <= 20 } ?: return null
        val parts = s.split(':')
        if (parts.size > 3) return null
        var total = 0.0
        for (part in parts) {
            val v = part.toDoubleOrNull()?.takeIf { it >= 0 && it < 1_000_000 } ?: return null
            total = total * 60 + v
        }
        return (total * 1000).toLong()
    }

    /** Podcasting 2.0's chapters file. A chapter marked out of the table of contents ("toc": false) isn't listed. */
    fun fromJson(json: String, lengthSec: Long = 0): List<Chapter> = try {
        val list = (Json.parseToJsonElement(json) as? JsonObject)?.get("chapters") as? JsonArray
        tidy(
            list.orEmpty().take(MAX * 2).mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                if ((o["toc"] as? JsonPrimitive)?.content == "false") return@mapNotNull null
                val start = (o["startTime"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it >= 0 && it < 1_000_000 }
                    ?: return@mapNotNull null
                val title = (o["title"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::name) ?: return@mapNotNull null
                Chapter((start * 1000).toLong(), title)
            },
            lengthSec,
        )
    } catch (e: Exception) {
        emptyList()
    } catch (e: StackOverflowError) {
        // Nested thousands deep, by hand.
        emptyList()
    }

    /** Which chapter is playing at [positionMs]: the last one started; -1 before the first. */
    fun indexAt(chapters: List<Chapter>, positionMs: Long): Int {
        var low = 0
        var high = chapters.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) / 2
            if (chapters[mid].startMs <= positionMs) { found = mid; low = mid + 1 } else high = mid - 1
        }
        return found
    }
}

/**
 * Videos' descriptions, from the answers Prism asked for anyway (the player answer that brought the stream), kept for
 * the run so their chapters need no request of their own. "" means asked and nothing to read.
 */
object Descriptions {
    private const val KEPT = 100
    private const val MAX_KEPT = 20_000

    private val kept = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > KEPT
    }
    private val _changes = MutableStateFlow(0)
    /** Goes up as a description arrives. */
    val changes: StateFlow<Int> = _changes

    fun put(videoId: String, description: String) {
        val useful = if ("0:00" in description) description.take(MAX_KEPT) else ""
        synchronized(kept) {
            if (kept[videoId] == useful) return
            // A later, poorer answer doesn't take back a list an earlier one brought.
            if (useful.isEmpty() && !kept[videoId].isNullOrEmpty()) return
            kept[videoId] = useful
        }
        _changes.value++
    }

    fun of(videoId: String): String? = synchronized(kept) { kept[videoId] }

    fun clear() = synchronized(kept) { kept.clear() }
}
