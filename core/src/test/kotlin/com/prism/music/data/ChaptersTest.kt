package com.prism.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #168: chapters read out of a description, a Podlove time and a Podcasting 2.0 file; refusals and hostile text. */
class ChaptersTest {
    private fun read(text: String, length: Long = 0) = Chapters.parse(text, length).map { it.startMs / 1000 to it.title }
    private val three = listOf(0L to "Intro", 75L to "The middle", 600L to "The end")

    @Test fun youTubesOwnShape() = assertEquals(three, read("My album\n\n0:00 Intro\n1:15 The middle\n10:00 The end\n\nThanks!", 900))

    @Test fun manyShapes() {
        listOf(
            "00:00 - Intro\n01:15 - The middle\n10:00 - The end",
            "[0:00] Intro\n[1:15] The middle\n[10:00] The end",
            "(00:00) Intro\r\n(01:15) The middle\r\n(10:00) The end",
            "• 0:00 Intro\n• 1:15 The middle\n• 10:00 The end",
            "1. 0:00 – Intro\n2. 1:15 — The middle\n3. 10:00 ― The end",
            "▶ 0:00 | Intro\n▶ 1:15 | The middle\n▶ 10:00 | The end",
            "0:00: Intro\n\n1:15: The middle\n\n\n10:00: The end",
            "Intro 0:00\nThe middle 1:15\nThe end 10:00",
            "Intro - (0:00)\nThe middle - [1:15]\nThe end - 10:00",
            "0:00 - 1:15 Intro\n1:15 - 10:00 The middle\n10:00 - 12:00 The end",
            "0:00:00 Intro\n0:01:15 The middle\n0:10:00 The end",
        ).forEach { assertEquals(it, three, read(it, 900)) }
        assertEquals(listOf(0L to "One", 3723L to "Two", 4500L to "Three"), read("0:00 One\n1:02:03 Two\n75:00 Three", 5000))
    }

    @Test fun refusals() {
        // Fewer than three, not starting at 0:00, too short, backwards, past the end.
        assertEquals(emptyList<Any>(), read("0:00 Intro\n1:15 The middle"))
        assertEquals(emptyList<Any>(), read("0:10 Intro\n1:15 The middle\n10:00 The end"))
        assertEquals(emptyList<Any>(), read("0:00 Intro\n0:05 The middle\n10:00 The end"))
        assertEquals(emptyList<Any>(), read("0:00 Intro\n10:00 The end\n1:15 The middle"))
        assertEquals(emptyList<Any>(), read("0:00 Intro\n1:15 The middle\n10:00 The end", 500))
        assertEquals(emptyList<Any>(), read("0:00 Intro\n1:75 Not a time\n10:00 The end"))
        assertEquals(emptyList<Any>(), read("No stamps at all"))
        assertEquals(emptyList<Chapter>(), Chapters.parse(null))
        // Times inside sentences are not chapters.
        assertEquals(three, read("0:00 Intro\nat 3:15 we talk about it, then more\n1:15 The middle\n10:00 The end\nsee you at 3:15", 900))
        assertEquals(emptyList<Any>(), read("We start at 0:00 and\nat 3:15 we talk\nand at 10:00 we stop"))
    }

    @Test fun namesAreClean() {
        val names = Chapters.parse("0:00 A\u202Eevil\u0007 name\n1:00   spaced    out  \n2:00 " + "x".repeat(250)).map { it.title }
        assertEquals(listOf("Aevil name", "spaced out", "x".repeat(100)), names)
    }

    @Test fun hostileTextIsBounded() {
        val started = System.nanoTime()
        assertEquals(emptyList<Chapter>(), Chapters.parse("0:00 " + "1:".repeat(50_000)))
        assertEquals(emptyList<Chapter>(), Chapters.parse("0:00\n" + ("1. ".repeat(99) + "\n").repeat(300)))
        assertEquals(emptyList<Chapter>(), Chapters.parse(("a 0:00" + " -".repeat(140) + "x\n").repeat(400)))
        val many = buildString { for (i in 0 until 900) append("${i * 10 / 60}:${(i * 10 % 60).toString().padStart(2, '0')} c$i\n") }
        assertEquals(Chapters.MAX, Chapters.parse(many).size)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $ms ms", ms < 5_000)
    }

    @Test fun podloveTimes() {
        assertEquals(3_723_500L, Chapters.time("01:02:03.500"))
        assertEquals(123_000L, Chapters.time("02:03"))
        assertEquals(12_500L, Chapters.time("12.5"))
        assertNull(Chapters.time("-3"))
        assertNull(Chapters.time("a:b"))
        assertNull(Chapters.time("NaN"))
    }

    @Test fun theJsonFile() {
        val json = """{"version":"1.2.0","chapters":[{"startTime":90,"title":"Second"},{"startTime":0,"title":"First","img":"x"},
            {"startTime":40,"title":"Hidden","toc":false},{"startTime":50},{"startTime":5000,"title":"Past"},{"startTime":-1,"title":"No"}]}"""
        assertEquals(listOf(Chapter(0, "First"), Chapter(90_000, "Second")), Chapters.fromJson(json, 600))
        assertEquals(emptyList<Chapter>(), Chapters.fromJson("not json"))
        assertEquals(emptyList<Chapter>(), Chapters.fromJson("[".repeat(100_000)))
        assertEquals(emptyList<Chapter>(), Chapters.fromJson("""{"chapters":{}}"""))
    }

    @Test fun whichOneIsPlaying() {
        val list = listOf(Chapter(0, "a"), Chapter(10_000, "b"), Chapter(20_000, "c"))
        assertEquals(listOf(-1, 0, 0, 1, 2, 2), listOf(-1L, 0, 9_999, 10_000, 20_000, 99_999).map { Chapters.indexAt(list, it) })
        assertEquals(-1, Chapters.indexAt(emptyList(), 0))
    }

    @Test fun descriptionsAreKeptAndAListIsNotTakenBack() {
        Descriptions.clear()
        Descriptions.put("v", "0:00 a\n1:00 b\n2:00 c")
        Descriptions.put("v", "nothing here")
        assertEquals("0:00 a\n1:00 b\n2:00 c", Descriptions.of("v"))
        Descriptions.put("w", "nothing here")
        assertEquals("", Descriptions.of("w"))
        repeat(200) { Descriptions.put("x$it", "") }
        assertNull(Descriptions.of("v"))
    }
}
