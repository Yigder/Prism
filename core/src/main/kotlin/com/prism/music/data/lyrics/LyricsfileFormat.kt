package com.prism.music.data.lyrics

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.composer.Composer
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.SequenceNode
import org.yaml.snakeyaml.parser.ParserImpl
import org.yaml.snakeyaml.reader.StreamReader
import org.yaml.snakeyaml.resolver.Resolver

/**
 * Lyricsfile 1.0, LRCLIB's own format with a timing for every word (https://github.com/tranxuanthang/lyricsfile): YAML,
 * times in ms. Stored with a one-line header, like [WordFormat].
 *
 * Only YAML's plain nodes are read, as the text they were written with: nothing in a file is ever turned into an
 * object, and sung words like "no", "on" or "01" stay words.
 */
object LyricsfileFormat {
    const val PREFIX = "LYRICSFILE\n"

    private const val MAX_CHARS = 1_000_000
    /** How long a last line with no end of its own stays, when the file doesn't give the song's length either. */
    private const val LAST_LINE_MS = 5_000L

    /** The file's lines, or none when it isn't a Lyricsfile 1.0 that can be read whole. */
    fun parse(body: String): List<LyricLine> = runCatching {
        val root = compose(body).fields()
        if (root["version"].text() != "1.0") return emptyList()
        val songMs = root["metadata"].fields()["duration_ms"].ms()
        val timed = root["lines"].items().mapNotNull { node ->
            val line = node.fields()
            val start = line["start_ms"].ms() ?: return@mapNotNull null
            val text = line["text"].text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Raw(start, line["end_ms"].ms()?.takeIf { it >= start }, text, line["words"].items().map { it.fields() })
        }.sortedBy { it.start }
        timed.mapIndexed { i, l ->
            // The format leaves an unsaid end open: the line stays until the next one, the last until the song's end.
            val end = l.end ?: maxOf(l.start, timed.getOrNull(i + 1)?.start ?: songMs ?: (l.start + LAST_LINE_MS))
            LyricLine(l.start, l.text.trim(), end, words(l, end))
        }.withInstrumentalGaps()
    }.getOrDefault(emptyList())

    private class Raw(val start: Long, val end: Long?, val text: String, val words: List<Map<String, Node>>)

    /** The line's words in the order they're sung, or none (the line's own timing serves) when they don't add up to its text. */
    private fun words(l: Raw, end: Long): List<LyricWord> {
        val sung = l.words.map { w -> Triple(w["start_ms"].ms() ?: return emptyList(), w["end_ms"].ms(), w["text"].text() ?: return emptyList()) }
            .sortedBy { it.first }
        if (sung.joinToString("") { it.third } != l.text) return emptyList()
        return sung.mapIndexed { i, (from, to, text) -> LyricWord(from, maxOf(from, to ?: sung.getOrNull(i + 1)?.first ?: end), text) }
    }

    private fun compose(body: String): Node? {
        if (body.length > MAX_CHARS) return null
        val limits = LoaderOptions().apply {
            maxAliasesForCollections = 0
            nestingDepthLimit = 12
            codePointLimit = MAX_CHARS
        }
        return Composer(ParserImpl(StreamReader(body), limits), Resolver(), limits).singleNode
    }

    private fun Node?.fields(): Map<String, Node> = (this as? MappingNode)?.value.orEmpty().mapNotNull { f -> f.keyNode.text()?.let { it to f.valueNode } }.toMap()
    private fun Node?.items(): List<Node> = (this as? SequenceNode)?.value.orEmpty()
    private fun Node?.text(): String? = (this as? ScalarNode)?.value
    private fun Node?.ms(): Long? = text()?.toLongOrNull()?.takeIf { it >= 0 }
}
