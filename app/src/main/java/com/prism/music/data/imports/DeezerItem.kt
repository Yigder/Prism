package com.prism.music.data.imports

import com.prism.music.data.imports.LinkItem.arr
import com.prism.music.data.imports.LinkItem.int
import com.prism.music.data.imports.LinkItem.long
import com.prism.music.data.imports.LinkItem.o
import com.prism.music.data.imports.LinkItem.str
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

/** Deezer song and album links, [LinkItem]'s: asked of Deezer's public API. */
object DeezerItem : LinkItem.Source(LinkItem.Service.DEEZER) {
    override val hosts = setOf("www.deezer.com", "deezer.com")
    override val shortHosts = setOf("link.deezer.com")

    private val ID = Regex("^\\d{1,19}$")
    /** Deezer's "no data": a link to nothing still answers 200. */
    private const val NO_DATA = 800

    override fun ref(url: HttpUrl): LinkItem.Ref? {
        if (url.host !in hosts) return null
        var segs = url.pathSegments.filter { it.isNotBlank() }
        if (segs.firstOrNull()?.length == 2) segs = segs.drop(1) // the site's language: /fr/track/…
        val kind = LinkItem.Kind.entries.firstOrNull { it.path == segs.getOrNull(0) } ?: return null
        val id = segs.getOrNull(1)?.takeIf { ID.matches(it) } ?: return null
        return LinkItem.Ref(kind, id)
    }

    override fun read(ref: LinkItem.Ref, web: LinkItem.Web): LinkItem.Page =
        web.read("https://api.deezer.com/${ref.kind.path}/${ref.id}") { parsePage(it, ref.kind) }

    private fun parsePage(body: String, kind: LinkItem.Kind): LinkItem.Page {
        val found = LinkItem.json.parseToJsonElement(body) as? JsonObject ?: return LinkItem.Page.unreadable
        found.o("error")?.let { e -> return if (e.int("code") == NO_DATA) LinkItem.Page.dead else LinkItem.Page.unreadable }
        val main = found.o("artist")?.str("name")
        // A song's featured artists help the match; an album is by its one.
        val artists = if (kind == LinkItem.Kind.TRACK) listOf(main) + found.arr("contributors").map { it.str("name") } else listOf(main)
        return LinkItem.item(
            kind, found.str("title"), artists,
            durationMs = (found.long("duration") ?: 0) * 1000,
            trackCount = found.int("nb_tracks") ?: 0,
        )
    }
}
