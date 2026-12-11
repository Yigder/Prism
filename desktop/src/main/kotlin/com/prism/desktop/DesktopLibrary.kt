package com.prism.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable internal data class DesktopPlaylist(val id: String, val title: String, val tracks: List<String>, val createdAt: Long, val updatedAt: Long)
@Serializable internal data class DesktopPlay(val songId: String, val timestamp: Long, val playedMs: Long)

internal class DesktopLibrary(private val store:DesktopStore) {
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private val playlistSerializer=ListSerializer(DesktopPlaylist.serializer())
    private val playSerializer=ListSerializer(DesktopPlay.serializer())
    @Synchronized fun playlists():List<DesktopPlaylist> = runCatching { json.decodeFromString(playlistSerializer,store.get("playlists","[]")) }.getOrDefault(emptyList())
    @Synchronized fun merge(values:List<DesktopPlaylist>):List<DesktopPlaylist> {
        val merged=(playlists()+values).groupBy { it.id }.values.map { items -> items.maxBy { it.updatedAt } }.sortedByDescending { it.updatedAt }
        store.set("playlists",json.encodeToString(playlistSerializer,merged));return merged
    }
    @Synchronized fun create(title:String,tracks:List<String>):List<DesktopPlaylist> {
        require(title.isNotBlank());val now=System.currentTimeMillis()
        return merge(listOf(DesktopPlaylist("prism:"+UUID.randomUUID(),title.trim().take(200),tracks.distinct(),now,now)))
    }
    @Synchronized fun update(id:String,tracks:List<String>):List<DesktopPlaylist> {
        val current=playlists().firstOrNull { it.id==id } ?: return playlists()
        return merge(listOf(current.copy(tracks=tracks.distinct(),updatedAt=maxOf(System.currentTimeMillis(),current.updatedAt+1))))
    }
    @Synchronized fun remove(id:String):List<DesktopPlaylist> = playlists().filterNot { it.id==id }.also { store.set("playlists",json.encodeToString(playlistSerializer,it)) }
    @Synchronized fun plays():List<DesktopPlay> = runCatching { json.decodeFromString(playSerializer,store.get("portablePlays","[]")) }.getOrDefault(emptyList())
    @Synchronized fun mergePlays(values:List<DesktopPlay>) {
        val merged=(plays()+values).filter { DesktopCatalog.isVideoId(it.songId) && it.timestamp>0 && it.playedMs in 1..86_400_000L }.distinctBy { it.songId to it.timestamp }.sortedBy { it.timestamp }
        store.set("portablePlays",json.encodeToString(playSerializer,merged))
    }
}
