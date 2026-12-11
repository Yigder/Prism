package com.prism.desktop

import com.prism.music.data.db.DesktopLyricDatabase
import com.prism.music.data.lyrics.*
import com.prism.music.data.model.Song
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LyricsSource
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.desktop.audio.FfmpegDecoder
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The real Android LyricsRepository with JVM database, local-file, and preference adapters. */
internal class DesktopLyricsEngine(private val store:DesktopStore,private val catalog:DesktopCatalog,http:OkHttpClient,ytm:YouTubeMusic) {
    private val db=DesktopLyricDatabase(store.lyricsDatabaseFile())
    private val localPaths=java.util.concurrent.ConcurrentHashMap<String,String>()
    private val defaultOrder=LyricsSource.entries.filter{it!=LyricsSource.USER}
    private val repo=LyricsRepository(http,db,ytm){
        val configured=store.list("lyricsSources").mapNotNull{v->LyricsSource.entries.firstOrNull{it.name==v}}.distinct().filter{it!=LyricsSource.USER}
        AppSettings(configured.ifEmpty{defaultOrder},store.flag("lyricsSkipCensored",false),store.flag("lyricsPreferSynced",true))
    }.apply {
        choices=LyricPreferences(db,"choice");searchNames=LyricPreferences(db,"search-as");wordShifts=LyricPreferences(db,"word-shift")
        levelCache=LyricPreferences(db,"level");rowStamps={db.stamps()}
        // The repository's USER path falls back to the SQL DAO; no second writable source of truth.
        fileLyrics={song->localPaths[song.id]?.let(::readLocal)}
    }
    private fun readLocal(key:String):String? {
        val media=File(key);if(!media.isFile)return null
        for(extension in listOf("lrc","ttml","txt")){
            val sidecar=File(media.absoluteFile.parentFile,media.nameWithoutExtension+"."+extension)
            if(sidecar.isFile&&sidecar.length() in 1L..2_097_152L){val text=sidecar.readText(Charsets.UTF_8);if(text.isNotBlank())return text}
        }
        return runCatching{FfmpegDecoder(media.absolutePath).use{it.lyrics}}.getOrNull()
    }
    private fun song(key:String):Song {
        if(DesktopCatalog.isOnline(key))return requireNotNull(catalog.song(key)){"Track metadata is unavailable"}
        val file=File(key);require(file.isFile){"Local audio file unavailable"}
        val hash=MessageDigest.getInstance("SHA-256").digest(file.absolutePath.toByteArray()).joinToString(""){"%02x".format(it)}
        val id=Song.LOCAL_PREFIX+hash;localPaths[id]=key
        return FfmpegDecoder(file.absolutePath).use{d->Song(id,d.title?.takeIf{it.isNotBlank()}?:file.nameWithoutExtension,listOfNotNull(d.artist?.takeIf{it.isNotBlank()}?.let{ArtistRef(it)}),durationSec=d.duration.toInt().coerceAtLeast(0))}
    }
    suspend fun load(key:String,source:LyricsSource?=null,force:Boolean=false):DesktopLyrics=withContext(Dispatchers.IO){
        val song=song(key)
        val value=if(source!=null)repo.fetch(song,source,force)else if(song.isLocal){repo.savedOnly(song)?:repo.fetch(song,LyricsSource.EMBEDDED)}else repo.auto(song,force)
        value?.let{DesktopLyrics.fromOriginal(it)}?:DesktopLyrics(emptyList(),"No lyrics available for this track")
    }
    suspend fun choose(key:String,source:LyricsSource?)=withContext(Dispatchers.IO){val song=song(key);if(source==null)repo.forgetChoice(song)else repo.choose(song,source)}
    suspend fun save(key:String,text:String):DesktopLyrics=withContext(Dispatchers.IO){
        require(text.length in 1..2_097_152);val song=song(key);DesktopLyrics.fromOriginal(requireNotNull(repo.saveUserLyrics(song,text)){"Invalid lyrics"})
    }
    suspend fun deleteUser(key:String)=withContext(Dispatchers.IO){repo.deleteUserLyrics(song(key))}
    suspend fun setSearch(key:String,title:String,artist:String)=withContext(Dispatchers.IO){repo.setSearchAs(song(key),title,artist)}
}
