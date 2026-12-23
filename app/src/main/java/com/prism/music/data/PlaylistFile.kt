package com.prism.music.data

import com.prism.music.data.model.Song
import java.io.Writer

/** A playlist as a file (1.9.2): M3U8 for players, CSV for spreadsheets. Written a song at a time. */
object PlaylistFile {
    enum class Format(val extension: String, val mime: String) {
        // A plain file: asked for by its own type, some file pickers add a second ending.
        M3U8("m3u8", "application/octet-stream"),
        CSV("csv", "text/csv"),
    }

    /** [name] as a file's name. */
    fun fileName(name: String, format: Format): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trimStart('.').take(80).trim().ifEmpty { "playlist" } + "." + format.extension

    /** Writes [songs] to [out]; [paths] are the phone's own files', by id. Returns how many went in. */
    fun write(out: Writer, format: Format, name: String, songs: List<Song>, paths: Map<String, String>): Int =
        if (format == Format.M3U8) m3u8(out, name, songs, paths) else csv(out, songs)

    private fun link(s: Song) = if (s.isLocal || s.isRss) null else "https://music.youtube.com/watch?v=${s.id}"

    private fun String.oneLine() = replace('\r', ' ').replace('\n', ' ')

    /** A song with no place to point to (an episode from a feed, a file whose path isn't known) is left out. */
    private fun m3u8(out: Writer, name: String, songs: List<Song>, paths: Map<String, String>): Int {
        var written = 0
        out.write("#EXTM3U\n#PLAYLIST:${name.oneLine()}\n")
        for (s in songs) {
            val place = (if (s.isLocal) paths[s.id] else link(s)) ?: continue
            val artists = s.artists.joinToString(", ") { it.name }
            val label = if (artists.isBlank()) s.title else "$artists - ${s.title}"
            out.write("#EXTINF:${s.durationSec.takeIf { it > 0 } ?: -1},${label.oneLine()}\n${place.oneLine()}\n")
            written++
        }
        return written
    }

    private fun csv(out: Writer, songs: List<Song>): Int {
        fun row(vararg fields: String) = out.write(fields.joinToString(",", postfix = "\r\n") { "\"" + it.replace("\"", "\"\"") + "\"" })
        // The mark that tells a spreadsheet the file is UTF-8.
        out.write("\uFEFF")
        row("Title", "Artist", "Album", "Length", "Link")
        for (s in songs) {
            val length = s.durationSec.takeIf { it > 0 }?.let { "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }.orEmpty()
            row(s.title, s.artists.joinToString(", ") { it.name }, s.album?.title.orEmpty(), length, link(s).orEmpty())
        }
        return songs.size
    }
}
