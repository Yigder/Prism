package com.prism.music.data.podcast

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** One show as a subscription list names it: its feed's address, not yet checked, and its title when the list has one. */
data class OpmlFeed(val address: String, val title: String?)

enum class OpmlProblem { TOO_BIG, NOT_A_LIST }

class OpmlException(val problem: OpmlProblem) : Exception(problem.name)

/**
 * Podcast subscription lists (OPML), the file podcast apps move shows with. A list is a file from anywhere, so reading
 * one is bounded ([MAX_BYTES], [MAX_OUTLINES], [MAX_DEPTH]), a document with a DTD is refused as it's met (no entity is
 * ever expanded or fetched; see [RssFeed]), and nothing is fetched here: every address still goes through
 * [RssPodcasts.add] and its checks.
 */
object Opml {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_OUTLINES = 5_000
    const val MAX_DEPTH = 32
    private const val MAX_ADDRESS = 4_096

    /** The list's feeds, in its order, each address once. Folders are outlines around outlines: all are read. */
    fun read(input: InputStream): List<OpmlFeed> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (bytes.size() + n > MAX_BYTES) throw OpmlException(OpmlProblem.TOO_BIG)
            bytes.write(buffer, 0, n)
        }
        val feeds = LinkedHashMap<String, OpmlFeed>()
        try {
            val p = XmlPullParserFactory.newInstance().newPullParser()
            p.setInput(bytes.toByteArray().inputStream(), null)
            var depth = 0
            var outlines = 0
            var rooted = false
            while (true) {
                when (p.nextToken()) {
                    XmlPullParser.END_DOCUMENT -> {
                        if (!rooted || depth != 0) throw OpmlException(OpmlProblem.NOT_A_LIST)
                        break
                    }
                    XmlPullParser.DOCDECL -> throw OpmlException(OpmlProblem.NOT_A_LIST)
                    XmlPullParser.START_TAG -> {
                        if (!rooted && !p.name.equals("opml", ignoreCase = true)) throw OpmlException(OpmlProblem.NOT_A_LIST)
                        rooted = true
                        if (++depth > MAX_DEPTH) throw OpmlException(OpmlProblem.TOO_BIG)
                        if (!p.name.equals("outline", ignoreCase = true)) continue
                        if (++outlines > MAX_OUTLINES) throw OpmlException(OpmlProblem.TOO_BIG)
                        val address = attr(p, "xmlUrl")?.trim()?.take(MAX_ADDRESS)
                        if (address.isNullOrEmpty()) continue
                        val title = (attr(p, "title")?.takeIf { it.isNotBlank() } ?: attr(p, "text"))
                            ?.map { if (it.isISOControl()) ' ' else it }?.joinToString("")?.trim()?.take(RssFeed.MAX_TITLE)
                        feeds.putIfAbsent(address, OpmlFeed(address, title?.ifEmpty { null }))
                    }
                    XmlPullParser.END_TAG -> depth--
                }
            }
        } catch (e: OpmlException) {
            throw e
        } catch (e: Exception) {
            // Broken XML, an unknown encoding, or whatever else trips the parser.
            throw OpmlException(OpmlProblem.NOT_A_LIST)
        }
        return feeds.values.toList()
    }

    private fun attr(p: XmlPullParser, name: String): String? {
        for (i in 0 until p.attributeCount) if (p.getAttributeName(i).equals(name, ignoreCase = true)) return p.getAttributeValue(i)
        return null
    }

    /** [shows] as an OPML 2.0 list, to be saved as UTF-8. */
    fun write(shows: List<RssShow>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n  <head>\n    <title>Prism Music podcasts</title>\n  </head>\n  <body>\n")
        shows.forEach { s ->
            val title = escape(s.title)
            append("    <outline type=\"rss\" text=\"").append(title).append("\" title=\"").append(title)
                .append("\" xmlUrl=\"").append(escape(s.feedUrl)).append("\"/>\n")
        }
        append("  </body>\n</opml>\n")
    }

    /** For an attribute's value; what XML can't hold at all (control characters, half a surrogate pair) is left out. */
    private fun escape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i)
            i += Character.charCount(c)
            when {
                c == '&'.code -> append("&amp;")
                c == '<'.code -> append("&lt;")
                c == '>'.code -> append("&gt;")
                c == '"'.code -> append("&quot;")
                c == '\t'.code || c == '\n'.code || c == '\r'.code -> append(' ')
                c < 0x20 || c in 0xD800..0xDFFF || c == 0xFFFE || c == 0xFFFF -> {}
                else -> appendCodePoint(c)
            }
        }
    }
}
