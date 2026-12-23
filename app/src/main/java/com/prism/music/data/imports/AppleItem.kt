package com.prism.music.data.imports

import com.prism.music.data.imports.LinkItem.arr
import com.prism.music.data.imports.LinkItem.int
import com.prism.music.data.imports.LinkItem.long
import com.prism.music.data.imports.LinkItem.str
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl

/**
 * Apple Music song and album links, [LinkItem]'s: asked of Apple's public lookup, in the store the link names (an album
 * of another country is often not in the listener's).
 */
object AppleItem : LinkItem.Source(LinkItem.Service.APPLE) {
    override val hosts = setOf("music.apple.com", "itunes.apple.com")

    private val ID = Regex("^(?:id)?(\\d{1,19})$")
    private val COUNTRY = Regex("^[a-z]{2}$")
    /** Apple's own endings on an album's name, which YouTube Music doesn't write. */
    private val RELEASE_KIND = Regex("\\s+-\\s+(?:Single|EP)$")

    override fun ref(url: HttpUrl): LinkItem.Ref? {
        if (url.host !in hosts) return null
        var segs = url.pathSegments.filter { it.isNotBlank() }
        val country = segs.firstOrNull()?.takeIf { COUNTRY.matches(it) }
        if (country != null) segs = segs.drop(1)
        val what = segs.firstOrNull()?.takeIf { it == "album" || it == "song" } ?: return null
        val id = segs.drop(1).lastOrNull()?.let { ID.find(it) }?.groupValues?.get(1) ?: return null
        // "?i=" is the one song picked on an album's page.
        val song = url.queryParameter("i")?.let { ID.find(it) }?.groupValues?.get(1)
        return when {
            what == "song" -> LinkItem.Ref(LinkItem.Kind.TRACK, id, country)
            song != null -> LinkItem.Ref(LinkItem.Kind.TRACK, song, country)
            else -> LinkItem.Ref(LinkItem.Kind.ALBUM, id, country)
        }
    }

    override fun read(ref: LinkItem.Ref, web: LinkItem.Web): LinkItem.Page {
        val store = ref.country?.let { "&country=$it" }.orEmpty()
        return web.read("https://itunes.apple.com/lookup?id=${ref.id}$store") { parsePage(it, ref.kind) }
    }

    private fun parsePage(body: String, kind: LinkItem.Kind): LinkItem.Page {
        val root = LinkItem.json.parseToJsonElement(body.trim()) as? JsonObject ?: return LinkItem.Page.unreadable
        if (root.int("resultCount") == 0) return LinkItem.Page.dead
        val wanted = if (kind == LinkItem.Kind.TRACK) "track" else "collection"
        val found = root.arr("results").firstOrNull { it.str("wrapperType") == wanted } ?: return LinkItem.Page.unreadable
        val title = if (kind == LinkItem.Kind.TRACK) found.str("trackName") else found.str("collectionName")?.replace(RELEASE_KIND, "")
        return LinkItem.item(
            kind, title, listOf(found.str("artistName")),
            durationMs = found.long("trackTimeMillis") ?: 0,
            trackCount = found.int("trackCount") ?: 0,
        )
    }
}
