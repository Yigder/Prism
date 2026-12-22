package com.prism.music.ui.player

import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.lyrics.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lyric card's video (1.9.2): which frame shows how much of each line. Every line here is made up. */
class LyricVideoPlanTest {
    private fun line(vararg words: Triple<String, Long, Long>) =
        LyricLine(words[0].second, words.joinToString("") { it.first }.trim(), words = words.map { LyricWord(it.second, it.third, it.first) })

    private fun plan(vararg lines: LyricLine) = LyricVideoPlan.of(lines.map { it.text }, lines.toList())

    /** The frame shown [ms] after the first word began. */
    private fun at(ms: Long) = ((LyricVideoPlan.LEAD_MS + ms) * LyricVideoPlan.FPS / 1000).toInt()

    /** Never back, never past the end, whatever the times are. */
    private fun LyricVideoPlan.steady(line: Int, length: Int) {
        val all = (0 until frames).map { sung(line, it) }
        assertTrue("only grows: $all", all.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(all.all { it in 0f..length.toFloat() })
    }

    @Test fun theWordsFillAsTheyAreSung() {
        val p = plan(line(Triple("Paper ", 10_000, 11_000), Triple("lanterns", 12_000, 13_000)), line(Triple("glow", 14_000, 15_000)))!!
        // 0.6 s before the first word, 5 s of song, 1 s after.
        assertEquals(6_600, p.durationMs)
        assertEquals(198, p.frames)
        assertEquals(0f, p.sung(0, 0), 0f)
        assertEquals(0f, p.sung(0, at(0)), 0f)
        assertEquals(2.5f, p.sung(0, at(500)), 0.01f)
        assertEquals("a gap waits at the word's end", 5f, p.sung(0, at(1_500)), 0f)
        assertEquals(6f + 4f, p.sung(0, at(2_500)), 0.01f)
        assertEquals("the second line hasn't begun", 0f, p.sung(1, at(3_500)), 0f)
        assertEquals(14f, p.sung(0, at(3_000)), 0f)
        assertEquals(4f, p.sung(1, p.frames - 1), 0f)
        assertEquals(1_000_000L, p.timeUs(30))
        p.steady(0, 14); p.steady(1, 4)
    }

    @Test fun oddTimesStillFillInOrder() {
        // Overlapping, out of order, no length at all, an end before its start.
        val text = line(Triple("one ", 1_000, 5_000), Triple("two ", 2_000, 3_000), Triple("three ", 1_500, 1_800), Triple("four ", 4_000, 4_000), Triple("five", 5_000, 4_500))
        val p = plan(text)!!
        p.steady(0, text.text.length)
        assertEquals(text.text.length.toFloat(), p.sung(0, p.frames - 1), 0f)
        // "three" is timed before "two": both have begun at 2 s, and "one", timed to 5 s, gave way to them.
        assertTrue(p.sung(0, at(990)) in 2f..3f)
        assertEquals(13f, p.sung(0, at(1_000)), 0f)
        // Two lines sung over each other each fill by their own times.
        val duet = plan(line(Triple("ahead", 1_000, 3_000)), line(Triple("behind", 2_000, 4_000)))!!
        assertEquals(3.75f, duet.sung(0, at(1_500)), 0.1f)
        assertEquals(1.5f, duet.sung(1, at(1_500)), 0.1f)
    }

    @Test fun aLongPickEndsOnAWholeWord() {
        val words = Array(30) { Triple("w$it ", it * 1_000L, it * 1_000L + 900) }
        val long = line(*words)
        val p = plan(long)!!
        assertTrue("${p.durationMs}", p.durationMs in 14_000..LyricVideoPlan.MOST_MS)
        assertTrue(p.frames <= 450)
        p.steady(0, long.text.length)
        val end = p.sung(0, p.frames - 1)
        assertEquals("ends on a whole word", end, end.toInt().toFloat(), 0f)
        assertTrue(long.text[end.toInt()] == ' ')
        // Nothing half sung on the way out: the last frames stand still.
        assertEquals(end, p.sung(0, p.frames - 5), 0f)
        // Two lines far apart: the first is sung whole, the second stays to come.
        val apart = plan(line(Triple("near", 0, 1_000)), line(Triple("far", 60_000, 61_000)))!!
        assertEquals(2_600, apart.durationMs)
        assertEquals(4f, apart.sung(0, apart.frames - 1), 0f)
        assertEquals(0f, apart.sung(1, apart.frames - 1), 0f)
    }

    @Test fun rightToLeftWordsAreCountedInReadingOrder() {
        val arabic = line(Triple("\u0633\u0637\u0631 ", 0, 1_000), Triple("\u0645\u062E\u062A\u0631\u0639", 1_000, 2_000))
        val p = plan(arabic)!!
        assertEquals(1.5f, p.sung(0, at(500)), 0.01f)
        assertEquals(4f + 2.5f, p.sung(0, at(1_500)), 0.01f)
    }

    @Test fun noWordTimesNoVideo() {
        val timed = line(Triple("sung", 0, 1_000))
        assertNotNull(plan(timed))
        assertNull("one line without them is enough", LyricVideoPlan.of(listOf("sung", "plain"), listOf(timed, LyricLine(1_000, "plain"))))
        assertNull("a translation is on the card", LyricVideoPlan.of(listOf("gesungen"), listOf(timed)))
        assertNull("nor is part of it", LyricVideoPlan.of(listOf("unsung"), listOf(timed)))
        assertNull(LyricVideoPlan.of(listOf("sung"), emptyList()))
        assertNull(LyricVideoPlan.of(emptyList(), emptyList()))
        assertNull("one word longer than a video", plan(line(Triple("aaah", 0, 20_000))))
        assertNull(plan(line(Triple(" ", 0, 1_000))))
        // Text the words don't cover (an exclamation mark, a second voice in brackets) fills with the last word.
        val more = LyricVideoPlan.of(listOf("sung (oh)!"), listOf(timed))!!
        assertEquals(10f, more.sung(0, more.frames - 1), 0f)
        // Syllables of one word, after a voice in brackets the words leave out and that has the same letters in it.
        val parts = LyricVideoPlan.of(listOf("(aglow) glowing"), listOf(line(Triple("glow", 0, 1_000), Triple("ing", 1_000, 2_000))))!!
        assertEquals(12f, parts.sung(0, at(1_000)), 0f)
        assertEquals(15f, parts.sung(0, at(2_000)), 0f)
    }
}
