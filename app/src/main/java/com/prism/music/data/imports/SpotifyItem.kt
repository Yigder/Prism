package com.prism.music.data.imports

import com.prism.music.data.imports.LinkItem.arr
import com.prism.music.data.imports.LinkItem.int
import com.prism.music.data.imports.LinkItem.long
import com.prism.music.data.imports.LinkItem.o
import com.prism.music.data.imports.LinkItem.str
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

/**
 * Spotify's song and album links (#800), [LinkItem]'s: the title, artist and length are read from the link's public embed
 * page. Playlist links are [SpotifyLink]'s.
 */
object SpotifyItem : LinkItem.Source(LinkItem.Service.SPOTIFY) {
    override val hosts = setOf("open.spotify.com", "play.spotify.com")
    override val shortHosts = setOf("spotify.link", "spoti.fi", "spotify.app.link")
    override val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    override val accept = "text/html,application/xhtml+xml"

    private val ID = Regex("^[A-Za-z0-9]{15,32}$")
    private val URI_IN_TEXT = Regex("spotify:(track|album):([A-Za-z0-9]{15,32})(?![A-Za-z0-9])")
    private val PLAYLIST_IN_TEXT = Regex("spotify:(?:user:[^:\\s]+:)?playlist:|(?:open|play)\\.spotify\\.com/\\S*playlist/", RegexOption.IGNORE_CASE)
    private val NEXT_DATA = Regex(
        """<script\s+id="__NEXT_DATA__"\s+type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    override fun ref(url: HttpUrl): LinkItem.Ref? {
        if (url.host !in hosts) return null
        val segs = url.pathSegments.filter { it.isNotBlank() }.dropWhile { it == "embed" || it.startsWith("intl-") }
        val kind = LinkItem.Kind.entries.firstOrNull { it.path == segs.getOrNull(0) } ?: return null
        val id = segs.getOrNull(1)?.takeIf { ID.matches(it) } ?: return null
        return LinkItem.Ref(kind, id)
    }

    /** The song or album a Spotify link or URI names. */
    override fun parse(input: String?): LinkItem.Ref? {
        URI_IN_TEXT.find(input.orEmpty())?.let { m ->
            return LinkItem.Ref(LinkItem.Kind.entries.first { it.path == m.groupValues[1] }, m.groupValues[2])
        }
        return super.parse(input)
    }

    /** Null, too, when the text holds a playlist link. */
    override fun findIn(text: String?): String? {
        if (text.isNullOrBlank() || PLAYLIST_IN_TEXT.containsMatchIn(text)) return null
        URI_IN_TEXT.find(text)?.let { return it.value }
        return super.findIn(text)
    }

    override fun elsewhere(url: HttpUrl): LinkItem.Outcome? =
        if (url.host in hosts && "playlist" in url.pathSegments) LinkItem.Outcome.Playlist(url.toString()) else null

    override fun read(ref: LinkItem.Ref, web: LinkItem.Web): LinkItem.Page =
        web.read("https://open.spotify.com/embed/${ref.kind.path}/${ref.id}") { parsePage(it, ref.kind) }

    private fun parsePage(html: String, kind: LinkItem.Kind): LinkItem.Page {
        val unreadable = LinkItem.Page.unreadable
        val data = NEXT_DATA.find(html)?.groupValues?.get(1) ?: return unreadable
        val props = (LinkItem.json.parseToJsonElement(data) as? JsonObject)?.o("props")?.o("pageProps") ?: return unreadable
        // A link to nothing still answers 200, and says so here.
        if (props.int("status") == 404) return LinkItem.Page.dead
        val entity = props.o("state")?.o("data")?.o("entity") ?: return unreadable
        if (entity.str("type") != kind.path) return unreadable
        val artists = if (kind == LinkItem.Kind.TRACK) {
            entity.arr("artists").map { it.str("name") }
        } else {
            // "A,\u00a0B": Spotify joins an album's artists with a comma and a no-break space.
            entity.str("subtitle").orEmpty().split(",\u00a0")
        }
        return LinkItem.item(
            kind, entity.str("name") ?: entity.str("title"), artists,
            durationMs = entity.long("duration") ?: 0,
            trackCount = entity.arr("trackList").size,
        )
    }
}
