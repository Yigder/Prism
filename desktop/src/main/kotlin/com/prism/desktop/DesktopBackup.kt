package com.prism.desktop

import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.PrismBackupPolicy
import com.prism.music.data.prefs.PrismPortablePolicy
import com.prism.music.playback.SongAdjustment
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import com.prism.music.data.db.DesktopLyricDatabase
import com.prism.music.data.lyrics.UserLyricsStore
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Bounded, non-destructive import of portable library information; no raw platform settings or credentials. */
internal class DesktopBackup(private val store:DesktopStore, private val catalog:DesktopCatalog, private val library:DesktopLibrary) {
    private val lyrics = DesktopLyricDatabase(store.lyricsDatabaseFile())
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    data class Imported(val favorites:Set<String>,val history:List<String>,val appearance:Map<String,String>,val rates:Map<String,Double>,val pitches:Map<String,Int>,val playlists:List<DesktopPlaylist>)
    private fun JsonObject.s(k:String)=this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.l(k:String)=this[k]?.jsonPrimitive?.longOrNull ?: 0L
    private fun JsonObject.b(k:String)=this[k]?.jsonPrimitive?.booleanOrNull ?: false
    private fun read(zip:ZipFile,name:String,limit:Int=16*1024*1024):String? {
        val entry=zip.getEntry(name) ?: return null
        require(!entry.isDirectory && entry.size in 0..limit.toLong()) { "Backup entry too large: $name" }
        val bytes=zip.getInputStream(entry).use { it.readNBytes(limit+1) };require(bytes.size<=limit)
        return bytes.toString(Charsets.UTF_8)
    }
    private fun song(o:JsonObject):Song? {
        val id=o.s("id")?.takeIf(DesktopCatalog::isVideoId) ?: return null
        val artists=o.s("artistsJson")?.let { runCatching { json.decodeFromString(ListSerializer(ArtistRef.serializer()),it) }.getOrNull() }
            ?: listOfNotNull(o.s("artistName")?.let { ArtistRef(it,o.s("artistId")) })
        return Song(id,o.s("title")?.takeIf { it.isNotBlank() } ?: return null,artists,o.s("albumTitle")?.let { AlbumRef(it,o.s("albumId")) },o.l("durationSec").coerceIn(0,86400).toInt(),o.s("thumbnail"),o.b("isVideo"))
    }
    fun importBackup(file:File):Imported = ZipFile(file).use { zip ->
        val manifest=json.parseToJsonElement(read(zip,"prism-backup.json",1024*1024) ?: error("Not a Prism backup")).jsonObject
        val format=manifest.l("format").toInt();require(format in 1..2 && (manifest.s("app")?.isNotBlank()==true || manifest.l("versionCode")>0)) { "Unsupported backup format" }
        val native=PrismBackupPolicy.native(manifest.s("app").orEmpty(),format,manifest.l("versionCode").toInt(),manifest.l("appearanceSchema").toInt())
        val songs=LinkedHashMap<String,Song>();val likes=linkedSetOf<String>();val history=LinkedHashMap<String,Long>();val events=ArrayList<DesktopPlay>()
        fun add(o:JsonObject) { song(o)?.let { s -> songs[s.id]=s; if(o.b("liked")) likes.add("ytm:${s.id}"); if(o.l("lastPlayed")>0) history[s.id]=o.l("lastPlayed") } }
        read(zip,"bring/history.json",64*1024*1024)?.let { text ->
            val obj=json.parseToJsonElement(text).jsonObject
            obj["songs"]?.jsonArray?.forEach { add(it.jsonObject) }
            obj["plays"]?.jsonArray?.forEach { val p=it.jsonObject;val id=p.s("songId");if(id!=null && DesktopCatalog.isVideoId(id)) events.add(DesktopPlay(id,p.l("timestamp"),p.l("playedMs"))) }
        }
        // Ordinary Android backup: query an isolated copy, never execute scripts or replace an active database.
        zip.getEntry("databases/prism.db")?.let { entry ->
            require(entry.size in 1..(256L*1024*1024)) { "Android database too large" }
            val dir=Files.createTempDirectory("prism-restore-").toFile()
            try {
                val db=File(dir,"prism.db")
                zip.getInputStream(entry).use { input -> db.outputStream().use { out -> val buffer=ByteArray(65536);var total=0L;while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=256L*1024*1024);out.write(buffer,0,n)} } }
                require(db.inputStream().use { String(it.readNBytes(16),Charsets.US_ASCII) } == "SQLite format 3\u0000")
                Class.forName("org.sqlite.JDBC")
                DriverManager.getConnection("jdbc:sqlite:${db.toURI()}?mode=ro&immutable=1").use { con ->
                    con.createStatement().use { st ->
                        st.execute("PRAGMA query_only=ON");st.execute("PRAGMA trusted_schema=OFF")
                        st.executeQuery("SELECT id,title,artistName,artistId,albumTitle,albumId,durationSec,thumbnail,isVideo,liked,lastPlayed,artistsJson FROM songs WHERE liked=1 OR lastPlayed>0 LIMIT 250000").use { rows ->
                            while(rows.next()) add(buildJsonObject {
                                for(k in listOf("id","title","artistName","artistId","albumTitle","albumId","thumbnail","artistsJson")) rows.getString(k)?.let { put(k,it) }
                                put("durationSec",rows.getLong("durationSec"));put("lastPlayed",rows.getLong("lastPlayed"));put("liked",rows.getBoolean("liked"));put("isVideo",rows.getBoolean("isVideo"))
                            })
                        }
                        st.executeQuery("SELECT songId,timestamp,playedMs FROM play_events LIMIT 500000").use { rows -> while(rows.next()) {val id=rows.getString(1);if(DesktopCatalog.isVideoId(id))events.add(DesktopPlay(id,rows.getLong(2),rows.getLong(3)))} }
                    }
                }
            } finally { dir.deleteRecursively() }
        }
        val playlists=read(zip,"files/library/prism.json",64*1024*1024)?.let { text -> json.parseToJsonElement(text).jsonObject["lists"]?.jsonArray?.mapNotNull { element ->
            val p=element.jsonObject;val id=p.s("id")?.takeIf { it.startsWith("prism:") } ?: return@mapNotNull null;val title=p.s("title") ?: return@mapNotNull null
            val tracks=p["songs"]?.jsonArray?.mapNotNull { runCatching { json.decodeFromJsonElement(Song.serializer(),it) }.getOrNull()?.takeIf { s -> DesktopCatalog.isVideoId(s.id) && !s.isUpload }?.also { s->songs[s.id]=s }?.let { s->"ytm:${s.id}" } }.orEmpty()
            DesktopPlaylist(id,title,tracks,p.l("createdAt"),p.l("updatedAt"))
        } }.orEmpty()
        val tagged=read(zip,"settings.json")?.let { json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
        val appearance=tagged.mapNotNull { (k,v)->v.jsonPrimitive.contentOrNull?.takeIf { PrismPortablePolicy.accepts(k,it,native) }?.let { k to it.substringAfter(':') } }.toMap()
        val adjustments=linkedMapOf<String,String>()
        read(zip,"portable/adjustments.json")?.let { json.parseToJsonElement(it).jsonObject.forEach { (k,v)->v.jsonPrimitive.contentOrNull?.let { adjustments[k]=it } } }
        read(zip,"shared_prefs/song_adjustments.xml")?.let { xml ->
            val factory=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);setFeature("http://xml.org/sax/features/external-general-entities",false);setFeature("http://xml.org/sax/features/external-parameter-entities",false);isExpandEntityReferences=false }
            val list=factory.newDocumentBuilder().parse(xml.byteInputStream()).getElementsByTagName("string")
            for(i in 0 until list.length) {val node=list.item(i) as org.w3c.dom.Element;adjustments[node.getAttribute("name")]=node.textContent}
        }
        val rates=adjustments.filter { (k,v)->PrismPortablePolicy.songKey(k) && SongAdjustment.decode(v).encoded()==v }.mapValues { SongAdjustment.decode(it.value).speed.toDouble() }
        val userLyrics = read(zip, UserLyricsStore.BACKUP_ENTRY, UserLyricsStore.MAX_BACKUP_BYTES)
            ?.let { UserLyricsStore.decodeBackup(it) }.orEmpty()
        // Persist only once all selected entries have parsed successfully.
        catalog.rememberSongs(songs.values.toList());library.mergePlays(events.filter { it.songId in songs });val merged=library.merge(playlists)
        if (userLyrics.isNotEmpty()) lyrics.mergeUserLyrics(userLyrics)
        val existing=runCatching { json.parseToJsonElement(store.get("portableAdjustments","{}" )).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        store.set("portableAdjustments",JsonObject(existing+adjustments.filter { (k,v)->PrismPortablePolicy.songKey(k) && SongAdjustment.decode(v).encoded()==v }.mapValues { JsonPrimitive(it.value) }).toString())
        Imported(likes,history.entries.sortedByDescending { it.value }.map { "ytm:${it.key}" },appearance,rates,adjustments.filterKeys(PrismPortablePolicy::songKey).filterValues{SongAdjustment.decode(it).encoded()==it}.mapValues{SongAdjustment.decode(it.value).pitch},merged)
    }
    fun export(file:File,favorites:Set<String>,history:List<String>,rates:Map<String,Double>,pitches:Map<String,Int>) {
        val playlists=library.playlists();val plays=library.plays();val keys=(favorites+history+playlists.flatMap { it.tracks }+plays.map { "ytm:${it.songId}" }).filter(DesktopCatalog::isOnline).distinct()
        val last=plays.groupBy { it.songId }.mapValues { it.value.maxOf { p->p.timestamp } }
        val songs=keys.mapNotNull(catalog::song).distinctBy { it.id }
        val portableSongs=buildJsonArray { songs.forEach { s->add(buildJsonObject {
            put("id",s.id);put("title",s.title);put("artistName",s.artistText);s.artists.firstOrNull()?.id?.let { put("artistId",it) };s.album?.let { a->put("albumTitle",a.title);a.id?.let { put("albumId",it) } };put("durationSec",s.durationSec);s.thumbnail?.let { put("thumbnail",it) };put("isVideo",s.isVideo);put("liked","ytm:${s.id}" in favorites);put("lastPlayed",last[s.id]?:0L);put("artistsJson",json.encodeToString(ListSerializer(ArtistRef.serializer()),s.artists))
        }) } }
        val settings=buildJsonObject { PrismPortablePolicy.appearance.forEach { key->val value=store.appearance(key);val prefix= com.prism.music.data.prefs.PrismGlassAppearance.values[key]?.substringBefore(':') ?: return@forEach;val tagged="$prefix:$value";if(PrismPortablePolicy.accepts(key,tagged,true))put(key,tagged) } }
        val kept=runCatching { json.parseToJsonElement(store.get("portableAdjustments","{}" )).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        val adjustments=buildJsonObject { kept.forEach { (k,v)->if(PrismPortablePolicy.songKey(k))put(k,v) };rates.filterKeys(PrismPortablePolicy::songKey).forEach { (k,v)->val old=SongAdjustment.decode(kept[k]?.jsonPrimitive?.contentOrNull);put(k,old.copy(speed=v.toFloat().coerceIn(.5f,2f),pitch=(pitches[k]?:old.pitch).coerceIn(-12,12)).encoded()) } }
        val lib=buildJsonObject { putJsonArray("lists") { playlists.forEach { p->add(buildJsonObject { put("id",p.id);put("title",p.title);put("createdAt",p.createdAt);put("updatedAt",p.updatedAt);put("songs",json.encodeToJsonElement(ListSerializer(Song.serializer()),p.tracks.mapNotNull(catalog::song))) }) } } }
        val manifest=buildJsonObject { put("format",2);put("app",PrismBackupPolicy.APP_ID);put("versionCode",7);put("versionName","1.0.6");put("createdAt",System.currentTimeMillis());put("appearanceSchema",PrismBackupPolicy.APPEARANCE_SCHEMA);put("desktopPortableSchema",PrismPortablePolicy.SCHEMA);put("bring",true);putJsonArray("parts"){add("HISTORY");add("LIBRARY");add("SETTINGS")} }
        val temp=File.createTempFile("prism-portable-",".zip",file.absoluteFile.parentFile)
        try { ZipOutputStream(temp.outputStream()).use { zip ->
            fun put(name:String,data:String){zip.putNextEntry(ZipEntry(name));zip.write(data.toByteArray());zip.closeEntry()}
            put("prism-backup.json",manifest.toString())
            val userLyrics = buildJsonObject { lyrics.userLyrics().forEach { (id, text) -> put(id, text) } }
            if (userLyrics.isNotEmpty()) {
                val text = userLyrics.toString()
                require(text.toByteArray().size <= UserLyricsStore.MAX_BACKUP_BYTES) { "User lyrics exceed portable backup size" }
                put(UserLyricsStore.BACKUP_ENTRY, text)
            }
            put("settings.json",settings.toString());put("portable/adjustments.json",adjustments.toString());put("files/library/prism.json",lib.toString());put("bring/history.json",buildJsonObject{put("songs",portableSongs);put("plays",json.encodeToJsonElement(ListSerializer(DesktopPlay.serializer()),plays))}.toString());put("bring/prefs.json","{}")
        };Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING) } finally {temp.delete()}
    }
}
