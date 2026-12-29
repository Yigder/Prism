package com.prism.music.data.lyrics

import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AccountSettings
import com.prism.music.data.prefs.LyricsSettings
import com.prism.music.data.prefs.LyricsSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** LRCLIB's word-timed lyrics (Lyricsfile 1.0): read as written, and used instead of its lines when they're there. */
class LyricsfileFormatTest {
    private val file = """
        version: '1.0'
        metadata: {title: Test Signal, artist: Fixture, duration_ms: 9000}
        lines:
        - text: A quiet signal
          start_ms: 1100
          end_ms: 3750
          words:
          - {text: 'A ', start_ms: 1120, end_ms: 1377}
          - {text: 'quiet ', start_ms: 1603}
          - {text: signal, start_ms: 2345}
        - text: 'No: glow'
          start_ms: 4000
          words:
          - {text: 'No: ', start_ms: 4025, end_ms: 4490}
          - {text: glow, start_ms: 5101}
        - text: On
          start_ms: 7000
          words: [{text: On, start_ms: 7234}]
        plain: |
          A quiet signal
          No: glow
          On
    """.trimIndent()

    @Test fun wordsKeepTheFilesTimesAndOpenEndsRunToWhatComesNext() {
        val lines = LyricsfileFormat.parse(file)
        assertEquals(listOf("A quiet signal", "No: glow", "On"), lines.map { it.text })
        assertEquals(listOf(1100L to 3750L, 4000L to 7000L, 7000L to 9000L), lines.map { it.timeMs to it.endMs })
        assertEquals(listOf(LyricWord(1120, 1377, "A "), LyricWord(1603, 2345, "quiet "), LyricWord(2345, 3750, "signal")), lines[0].words)
        // "No" and "On" are words here, not YAML's yes and no.
        assertEquals(listOf(LyricWord(7234, 9000, "On")), lines[2].words)
    }

    @Test fun linesAndWordsAreSortedAndWordsOfAnotherLineAreLeftOut() {
        val lines = LyricsfileFormat.parse("""
            version: "1.0"
            lines:
            - {text: late, start_ms: 4000, words: [{text: late, start_ms: 4200, end_ms: 5100}]}
            - {text: one two, start_ms: 900, end_ms: 3000, words: [{text: two, start_ms: 2000}, {text: 'one ', start_ms: 1100}]}
            - {text: bad line, start_ms: 6500, words: [{text: 'bad ', start_ms: 6600}, {text: lime, start_ms: 7200}]}
        """.trimIndent())
        assertEquals(listOf("one two", "late", "bad line"), lines.map { it.text })
        assertEquals(listOf("one ", "two"), lines[0].words.map { it.text })
        assertFalse(lines[2].isWordSynced)
    }

    @Test fun aFileThatCannotBeReadWholeGivesNothing() {
        for (bad in listOf("version: [broken", file.replace("'1.0'", "'2.0'"), "- a list", "", "version: '1.0'\nplain: only text",
            "a: &a [x]\nb: &b [*a, *a]\nversion: '1.0'\nlines: [*b]")) assertTrue(bad, LyricsfileFormat.parse(bad).isEmpty())
    }

    private val lrc = "[00:01.10]A quiet signal\n[00:04.00]No: glow\n[00:07.00]On"
    private val song = Song("signal", "Test Signal", listOf(ArtistRef("Fixture")), null, 9)
    private val rows = java.util.concurrent.ConcurrentHashMap<String, CachedLyrics>()
    private val cache = object : LyricsCache {
        override suspend fun get(songId: String, source: String) = rows["$songId|$source"]
        override suspend fun put(row: CachedLyrics) { rows["${row.songId}|${row.source}"] = row }
        override suspend fun allFor(songId: String) = rows.values.filter { it.songId == songId && it.content.isNotEmpty() }
    }
    private val account = object : AccountSettings {
        override val cookie = ""
        override val authUser = 0
        override val visitorData = ""
        override val dataSyncId = ""
        override val contentCountry = ""
        override val isLoggedIn = false
    }
    private var sources = listOf(LyricsSource.LRCLIB)
    private var asked = 0

    /** Prism's lyrics with an LRCLIB that has [lyricsfile] beside its lines for [song]. */
    private fun lyrics(lyricsfile: String?): LyricsRepository {
        val answer = buildJsonObject {
            put("trackName", JsonPrimitive(song.title)); put("artistName", JsonPrimitive("Fixture")); put("duration", JsonPrimitive(9))
            put("syncedLyrics", JsonPrimitive(lrc)); put("lyricsfile", JsonPrimitive(lyricsfile))
        }.toString()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            assertEquals("lrclib.net", chain.request().url.host)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val settings = object : LyricsSettings {
            override val lyricsSources get() = sources
            override val skipCensored = false
            override val preferSynced = true
            override val embeddedLyrics = false
        }
        return LyricsRepository(http, cache, YouTubeMusic(InnerTube(http, { account })), { settings })
    }

    @Test fun linesSavedBeforeAreAskedForAgainOnceThenComeFromThePhone() = runBlocking {
        cache.put(CachedLyrics(song.id, LyricsSource.LRCLIB.name, true, lrc, 1_798_000_000_000L))
        val repo = lyrics(file)
        val first = repo.auto(song)!!
        assertTrue(first.wordSynced)
        assertEquals(1120L, first.lines.first().words.first().startMs)
        repo.online = { false }
        assertEquals(first, repo.auto(song))
        assertEquals(1, asked)
    }

    @Test fun itsWordsWinOverAHigherSourcesLinesAtTheirOwnTimes() = runBlocking {
        sources = listOf(LyricsSource.APPLE, LyricsSource.LRCLIB)
        cache.put(CachedLyrics(song.id, LyricsSource.APPLE.name, true, lrc, System.currentTimeMillis()))
        val got = lyrics(file).auto(song)!!
        assertEquals(LyricsSource.LRCLIB, got.source)
        assertEquals(1120L, got.lines.first().words.first().startMs)
    }

    @Test fun withoutGoodWordsTheLinesAreKeptAsBefore() = runBlocking {
        // Every word far outside its line.
        val off = file.replace(Regex("(text: [^,]+, start_ms: )(\\d)")) { "${it.groupValues[1]}9${it.groupValues[2]}" }
        for (lyricsfile in listOf(null, "version: [broken", off)) {
            rows.clear()
            val got = lyrics(lyricsfile).auto(song)!!
            assertFalse(got.wordSynced)
            assertEquals(lrc, rows.values.single().content)
        }
    }
}
