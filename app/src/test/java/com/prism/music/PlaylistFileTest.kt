package com.prism.music

import com.prism.music.data.PlaylistFile
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringWriter
import java.io.Writer

/** 1.9.2 F6: a playlist saved as a file reads back with the names it had. */
class PlaylistFileTest {
    private val awkward = listOf(
        Song("a", "Hello, \"world\"", listOf(ArtistRef("Tyler, The Creator", null)), AlbumRef("A \"B\", C", null), durationSec = 201),
        Song("b", "\u05e9\u05dc\u05d5\u05dd \u0645\u0631\u062d\u0628\u0627 \ud83c\udfb5", listOf(ArtistRef("One", null), ArtistRef("Two", null))),
        Song("${Song.LOCAL_PREFIX}7", "My file", durationSec = 59),
        Song("${Song.LOCAL_PREFIX}8", "No path"),
        Song("${Song.RSS_PREFIX}x", "Feed episode"),
    )
    private val paths = mapOf("${Song.LOCAL_PREFIX}7" to "/storage/emulated/0/Music/My file.mp3")

    private fun text(format: PlaylistFile.Format): Pair<String, Int> {
        val out = StringWriter()
        val n = PlaylistFile.write(out, format, "Mix, 1", awkward, paths)
        return out.toString() to n
    }

    @Test fun m3u8() {
        val (text, n) = text(PlaylistFile.Format.M3U8)
        assertEquals("the two with nowhere to point to are left out", 3, n)
        assertEquals(
            listOf(
                "#EXTM3U", "#PLAYLIST:Mix, 1",
                "#EXTINF:201,Tyler, The Creator - Hello, \"world\"", "https://music.youtube.com/watch?v=a",
                "#EXTINF:-1,One, Two - ${awkward[1].title}", "https://music.youtube.com/watch?v=b",
                "#EXTINF:59,My file", "/storage/emulated/0/Music/My file.mp3",
            ),
            text.trimEnd('\n').split('\n'),
        )
    }

    /** A plain reader of quoted CSV. */
    private fun rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                quoted && ch == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                !quoted && ch == ',' -> { row += field.toString(); field.clear() }
                !quoted && ch == '\r' -> {}
                !quoted && ch == '\n' -> { row += field.toString(); field.clear(); rows += row; row = mutableListOf() }
                else -> field.append(ch)
            }
            i++
        }
        return rows
    }

    @Test fun csv() {
        val (text, n) = text(PlaylistFile.Format.CSV)
        assertEquals(5, n)
        val rows = rows(text.removePrefix("\uFEFF"))
        assertEquals(listOf("Title", "Artist", "Album", "Length", "Link"), rows[0])
        assertEquals(listOf("Hello, \"world\"", "Tyler, The Creator", "A \"B\", C", "3:21", "https://music.youtube.com/watch?v=a"), rows[1])
        assertEquals(listOf(awkward[1].title, "One, Two", "", "", "https://music.youtube.com/watch?v=b"), rows[2])
        assertEquals("no path in a spreadsheet", listOf("My file", "", "", "0:59", ""), rows[3])
        assertEquals(6, rows.size)
    }

    /** Written as it goes: the file is never a second copy of the list in memory. */
    @Test fun fiveThousandSongsGoOutASongAtATime() {
        val many = (1..5_000).map { Song("s$it", "Song $it", listOf(ArtistRef("Artist", null))) }
        for (format in PlaylistFile.Format.entries) {
            var longest = 0
            val out = object : Writer() {
                override fun write(c: CharArray, off: Int, len: Int) { longest = maxOf(longest, len) }
                override fun flush() {}
                override fun close() {}
            }
            assertEquals(5_000, PlaylistFile.write(out, format, "Big", many, emptyMap()))
            assert(longest < 200) { "$format wrote $longest characters at once" }
        }
    }

    @Test fun fileNames() {
        assertEquals("AC DC  best.m3u8", PlaylistFile.fileName("AC/DC: best", PlaylistFile.Format.M3U8))
        assertEquals("playlist.csv", PlaylistFile.fileName(" ... ", PlaylistFile.Format.CSV))
    }
}
