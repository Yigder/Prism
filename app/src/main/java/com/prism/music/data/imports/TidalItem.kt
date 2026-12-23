package com.prism.music.data.imports

import com.prism.music.data.imports.LinkItem.arr
import com.prism.music.data.imports.LinkItem.str
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

/**
 * TIDAL song and album links, [LinkItem]'s: the public page says what it is about in its structured data
 * (`application/ld+json`: name, artists, length), which tells names with dashes apart where the page's title can't.
 */
object TidalItem : LinkItem.Source(LinkItem.Service.TIDAL) {
    override val hosts = setOf("tidal.com", "www.tidal.com", "listen.tidal.com")
    override val accept = "text/html,application/xhtml+xml"

    private val ID = Regex("^\\d{1,19}$")
    private val LD_JSON = Regex(
        """<script\s+type="application/ld\+json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    override fun ref(url: HttpUrl): LinkItem.Ref? {
        if (url.host !in hosts) return null
        var segs = url.pathSegments.filter { it.isNotBlank() }
        if (segs.firstOrNull() == "browse") segs = segs.drop(1)
        // "/album/1/track/2" is a song; a trailing "/u" is the share's own mark.
        if (segs.getOrNull(0) == "album" && segs.getOrNull(2) == "track") segs = segs.drop(2)
        val kind = LinkItem.Kind.entries.firstOrNull { it.path == segs.getOrNull(0) } ?: return null
        val id = segs.getOrNull(1)?.takeIf { ID.matches(it) } ?: return null
        return LinkItem.Ref(kind, id)
    }

    override fun read(ref: LinkItem.Ref, web: LinkItem.Web): LinkItem.Page =
        web.read("https://tidal.com/${ref.kind.path}/${ref.id}") { parsePage(it, ref.kind) }

    private fun parsePage(html: String, kind: LinkItem.Kind): LinkItem.Page {
        val type = if (kind == LinkItem.Kind.TRACK) "MusicRecording" else "MusicAlbum"
        val found = LD_JSON.findAll(html)
            .mapNotNull { m -> runCatching { LinkItem.json.parseToJsonElement(m.groupValues[1].trim()) as? JsonObject }.getOrNull() }
            .firstOrNull { it.str("@type") == type }
            ?: return LinkItem.Page.unreadable
        val length = found.str("duration")?.let { d -> runCatching { java.time.Duration.parse(d).toMillis() }.getOrNull() }
        return LinkItem.item(kind, found.str("name"), found.arr("byArtist").map { it.str("name") }, durationMs = length ?: 0)
    }
}
