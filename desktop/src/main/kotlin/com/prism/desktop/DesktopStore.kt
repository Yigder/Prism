package com.prism.desktop

import com.prism.music.data.prefs.PrismBackupPolicy
import com.prism.music.data.prefs.PrismGlassAppearance
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.asStateFlow
import java.util.zip.ZipFile

/** No account credentials or Android filesystem paths. Local device data is not an Android backup. */
internal class DesktopStore {
    private val dir=File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "PrismGlass")
    private val file=File(dir,"desktop.properties")
    fun libraryDatabaseFile(): File = File(dir,"library.sqlite3")
    fun lastFmCredentialFile() = File(dir, "credentials/lastfm.dpapi")
    fun spotifyCredentialFile(): File = File(dir,"credentials/spotify.dpapi")
    fun lyricsDatabaseFile():File=File(dir,"lyrics.sqlite3")
    fun cacheDirectory() = File(dir, "cache").apply { mkdirs() }
    fun downloadDirectory() = File(dir, "downloads").apply { mkdirs() }
    private val writer=Executors.newSingleThreadExecutor()
    private val database=DesktopPreferencesDatabase(File(dir,"preferences.sqlite3"))
    private val props=database.initialize(file)
    private val pending=linkedMapOf<String,String>()
    private val mutablePersistenceError=kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val persistenceError=mutablePersistenceError.asStateFlow()
    @Synchronized fun get(key:String, default:String="")=props.getProperty(key,default)
    @Synchronized fun set(key:String,value:String) {
        if(props.getProperty(key)==value && key !in pending)return
        props.setProperty(key,value);pending[key]=value
        writer.execute(::flushPending)
    }
    private fun flushPending() {
        val batch=synchronized(this){pending.toMap()}
        if(batch.isEmpty())return
        try {
            database.writeBatch(batch)
            synchronized(this){batch.forEach{(k,v)->if(pending[k]==v)pending.remove(k)}}
            mutablePersistenceError.value=null
        }catch(e:Exception){mutablePersistenceError.value="Desktop storage could not save changes. Previous data is retained; retry on the next change."}
    }
    fun list(key:String):List<String> = runCatching { Json.parseToJsonElement(get(key,"[]")).jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
    fun list(key:String,value:List<String>)=set(key,JsonArray(value.map { JsonPrimitive(it) }).toString())
    fun number(key:String,default:Float)=get(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: default
    fun flag(key:String,default:Boolean)=get(key,default.toString()).toBooleanStrictOrNull() ?: default
    fun appearance(key:String)=get(key,PrismGlassAppearance.values[key]?.substringAfter(':').orEmpty())
    // Only import supported appearance keys, and only from a recognized native manifest.
    fun importAppearance(zip:File, keys:Set<String>):Map<String,String> = ZipFile(zip).use { z ->
        fun read(name:String):JsonObject { val entry=z.getEntry(name) ?: error("Missing $name"); require(entry.size in 1..1_048_576) { "Invalid backup entry" }; return z.getInputStream(entry).bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject } }
        val m=read("prism-backup.json")
        require(PrismBackupPolicy.native(m["app"]?.jsonPrimitive?.content.orEmpty(),m["format"]?.jsonPrimitive?.intOrNull ?:0,m["versionCode"]?.jsonPrimitive?.intOrNull ?:0,m["appearanceSchema"]?.jsonPrimitive?.intOrNull ?:0) && m["bring"]?.jsonPrimitive?.booleanOrNull != true) { "Legacy/unrecognized backup: desktop appearance was not changed" }
        val v=read("settings.json"); keys.mapNotNull { key -> val tagged=v[key]?.jsonPrimitive?.content ?: return@mapNotNull null; if(PrismBackupPolicy.validTagged(key,tagged) && PrismBackupPolicy.supported(key)) key to tagged.substringAfter(':') else null }.toMap()
    }
    fun close() { writer.execute(::flushPending);writer.shutdown();writer.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS) }
}
