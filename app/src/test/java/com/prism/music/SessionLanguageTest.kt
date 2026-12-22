package com.prism.music

import com.prism.music.data.foryou.SessionTaste
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

/** 1.9.2 (R2): when a session has a language, and when it hasn't. Songs here are named by what they're in: "hi1", "ko+en2", "?3". */
class SessionLanguageTest {
    private var time = 1_000L
    private var n = 0
    private val taste = SessionTaste(
        languageOf = { s -> s.id.takeWhile { !it.isDigit() }.split('+').filter { it != "?" }.toSet() }, now = { time },
    )
    private fun song(lang: String) = (n++).let { Song("$lang$it", "Song $it", listOf(ArtistRef("Artist $it")), durationSec = 200) }
    private fun hear(vararg langs: String) = langs.forEach { taste.heardThrough(song(it)) }
    private fun pushed(lang: String): Boolean { taste.language(); return taste.pushedDown(song(lang)) > 0 }

    @Test fun fourOfTheLastFiveMakeALanguage() {
        hear("hi", "hi", "hi")
        assertEquals("three aren't enough", emptySet<String>(), taste.language())
        hear("hi")
        assertEquals(setOf("hi"), taste.language())
        assertEquals(true, pushed("ko"))
        assertEquals("its own", false, pushed("hi"))
        assertEquals("no telling passes", false, pushed("?"))
        assertEquals("partly in it passes", false, pushed("hi+en"))
    }

    @Test fun oneStraySongChangesNothing() {
        hear("hi", "hi", "hi", "hi", "en")
        assertEquals(setOf("hi"), taste.language())
        hear("hi", "hi")
        assertEquals(setOf("hi"), taste.language())
    }

    @Test fun aMixedSessionHasNone() {
        hear("hi", "hi", "hi", "hi")
        assertEquals(setOf("hi"), taste.language())
        hear("en", "ko")
        assertEquals("switched off by itself", emptySet<String>(), taste.language())
        assertEquals(false, pushed("ko"))
        hear("hi", "en", "ko", "es", "hi", "en")
        assertEquals(emptySet<String>(), taste.language())
    }

    /** Pushed back, they gather at the end of the queue and may come in a row before the next batch lands. */
    @Test fun songsPushedBackThatComeAllTheSameDontTurnTheSession() {
        hear("ko", "ko", "ko", "ko", "ko")
        assertEquals(setOf("ko"), taste.language())
        val waiting = List(8) { song("ja") }
        assertEquals(List(8) { SessionTaste.OTHER_LANGUAGE }, waiting.map(taste::pushedDown))
        waiting.forEachIndexed { k, s ->
            taste.heardThrough(s)
            assertEquals("after ${k + 1}, not Japanese", false, "ja" in taste.language())
        }
        assertEquals("Korean songs aren't pushed down for it", false, pushed("ko"))
        hear("ja", "ja", "ja", "ja")
        assertEquals("what the radio brings anew does count", setOf("ja"), taste.language())
    }

    @Test fun songsThereIsNoTellingOfAgreeWithNothing() {
        hear("hi", "hi", "hi", "?", "?")
        assertEquals(emptySet<String>(), taste.language())
    }

    @Test fun koreanPopHalfInEnglishKeepsBoth() {
        hear("ko+en", "ko+en", "ko", "ko+en", "ko+en")
        assertEquals(setOf("ko", "en"), taste.language())
        assertEquals(false, pushed("en"))
        assertEquals(true, pushed("ja"))
    }

    @Test fun pickingASongInAnotherLanguageEndsItAtOnce() {
        hear("hi", "hi", "hi", "hi", "hi")
        assertEquals(setOf("hi"), taste.language())
        taste.chosen(song("ko"))
        assertEquals(emptySet<String>(), taste.language())
        assertEquals("what they went to isn't pushed down", false, pushed("ko"))
        hear("ko", "ko", "ko", "ko")
        assertEquals("theirs four songs later", setOf("ko"), taste.language())
        assertEquals(true, pushed("hi"))
    }

    @Test fun pickingOneInTheSameLanguageOrOfNoneKnownKeepsIt() {
        hear("hi", "hi", "hi", "hi")
        taste.chosen(song("hi"))
        assertEquals(setOf("hi"), taste.language())
        taste.chosen(song("?"))
        assertEquals(setOf("hi"), taste.language())
    }

    @Test fun aSkippedArtistInAnotherLanguageIsPushedByWhicheverIsMore() {
        hear("hi", "hi", "hi", "hi")
        taste.language()
        val ko = song("ko")
        assertEquals(SessionTaste.OTHER_LANGUAGE, taste.pushedDown(ko))
        repeat(4) { k -> taste.skipped(Song("ko9$k", "s", ko.artists)) }
        assertEquals(3, taste.pushedDown(ko))
        time += SessionTaste.IDLE_MS
        assertEquals("over with the session", 0, taste.pushedDown(ko))
    }
}
