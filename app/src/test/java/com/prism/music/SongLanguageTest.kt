package com.prism.music

import com.prism.music.data.foryou.SongLanguage
import com.prism.music.data.foryou.SongLanguages
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a song could be sung in (1.9.2, R2), and how often the honest answer is "no telling". */
class SongLanguageTest {
    private fun guess(title: String, artist: String = "Someone", lyrics: String? = null, vararg genres: String) =
        SongLanguage.guess(title, artist, lyrics, genres.toList())

    @Test fun latinLettersSayNothing() {
        assertTrue(guess("Tum Hi Ho", "Arijit Singh").isEmpty())
        assertTrue(guess("Dynamite", "BTS").isEmpty())
        assertTrue(guess("Señorita", "Shawn Mendes").isEmpty())
        assertTrue(guess("Ace of Spades", "Motörhead").isEmpty())
        assertTrue(guess("Déjà Vu", "Beyoncé").isEmpty())
        assertTrue(guess("", "").isEmpty())
    }

    @Test fun aWritingOfItsOwnDoes() {
        assertEquals(setOf("ko"), guess("밤편지", "아이유"))
        assertEquals("the artist's name counts too", setOf("ko"), guess("Palette", "아이유 (IU)"))
        assertEquals(setOf("ja"), guess("夜に駆ける", "YOASOBI"))
        assertEquals("characters alone could be either", setOf("zh", "ja"), guess("青花瓷", "周杰倫"))
        assertTrue("hi" in guess("तुम ही हो"))
        assertEquals(setOf("ta"), guess("கண்ணம்மா"))
        assertEquals(setOf("he"), guess("ירושלים של זהב"))
    }

    @Test fun neighborsWithOneAlphabetAreToldApartByTheirOwnLetters() {
        assertEquals(setOf("uk"), guess("Їхав козак за Дунай"))
        assertTrue("ru" in guess("Группа крови", "Кино"))
        assertFalse("uk" in guess("Мы", "Кино"))
        assertEquals(setOf("ur", "pa"), guess("تیرے بن لادن ہے"))
        assertTrue("ar" in guess("حبيبي"))
    }

    // Lines made up for this test.
    private val english = "I was walking in the rain and you were on my mind, all the things that we have said are what I want to find, it is just the way you are when the night is over"
    private val spanish = "Yo no sé por qué tú estás en el mar cuando la luna se va, mi vida es una canción que quiero cantar con los dos y todo sin ti está muy mal"
    private val hindi = "tera mera pyaar hai ye dil ki baat hai, main tu jo mile toh kya baat ho, tere bin main nahi jo tu hai mera, ye dil bhi tera hai, meri jaan se tu ho"
    private val koreanPop = "오늘 밤 너와 나 춤을 춰 끝까지 달려가 baby you and me all night long, 심장이 뛰는 소리를 들어 봐 I just want to be with you and the music is all we have in this night".let { "$it $it" }

    @Test fun savedLyricsSettleIt() {
        assertEquals(setOf("en"), guess("Umbrella Days", lyrics = english))
        assertEquals(setOf("es"), guess("Luna", lyrics = spanish))
        assertTrue("ur" in guess("Tera", lyrics = hindi) && "hi" in guess("Tera", lyrics = hindi))
        assertTrue("romanized Hindi isn't English", "en" !in guess("Tera", lyrics = hindi))
        assertEquals("Korean pop that's half English is both", setOf("ko", "en"), guess("All Night", lyrics = koreanPop))
        assertTrue("a few words aren't enough", guess("La La", lyrics = "la la la oh oh yeah").isEmpty())
        assertTrue("nor nonsense", guess("Oh", lyrics = "oh na na yeah hey ".repeat(20)).isEmpty())
    }

    @Test fun aRegionsOwnGenreCountsAndABroadOneDoesnt() {
        assertEquals(setOf("ko"), guess("Dynamite", "BTS", null, "K-Pop"))
        assertTrue("hi" in guess("Tum Hi Ho", "Arijit Singh", null, "Bollywood", "Music"))
        assertEquals(setOf("ru"), guess("Katya", "Someone", null, "Russian Chanson"))
        for (broad in listOf("Pop", "Indian", "Worldwide", "Asia", "Rock")) assertTrue(broad, guess("X", "Y", null, broad).isEmpty())
    }

    @Test fun onlyTwoKnownLanguagesClash() {
        assertTrue(SongLanguage.clash(setOf("ko"), setOf("hi", "ur")))
        assertFalse("shared", SongLanguage.clash(setOf("ko", "en"), setOf("en")))
        assertFalse("not known", SongLanguage.clash(emptySet(), setOf("en")))
        assertFalse(SongLanguage.clash(setOf("en"), emptySet()))
    }

    @Test fun aSongIsLookedUpOnceAndAgainOnlyWhenNothingWasKnown() = runBlocking {
        var asked = 0
        var saved: String? = null
        val l = SongLanguages(lyrics = { asked++; saved }, genres = { emptyMap() })
        val song = Song("a", "Umbrella Days", listOf(ArtistRef("Someone")))
        assertTrue("the letters alone", l.of(song).isEmpty())
        l.learn(listOf(song, song))
        assertEquals(1, asked)
        l.learn(listOf(song))
        assertEquals("not again", 1, asked)
        saved = english
        l.learn(listOf(song), again = true)
        assertEquals(setOf("en"), l.of(song))
        l.learn(listOf(song), again = true)
        assertEquals("known now", 2, asked)
    }
}
