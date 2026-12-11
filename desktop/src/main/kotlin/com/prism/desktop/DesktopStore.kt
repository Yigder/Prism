package com.prism.desktop

import com.prism.music.data.prefs.PrismBackupPolicy
import com.prism.music.data.prefs.PrismGlassAppearance
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** No account credentials or Android filesystem paths. Local device data is not an Android backup. */
internal class DesktopStore {
    private val dir=File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "PrismGlass")
    private val file=File(dir,"desktop.properties")
    fun cacheDirectory() = File(dir, "cache").apply { mkdirs() }
    fun downloadDirectory() = File(dir, "downloads").apply { mkdirs() }
    private val writer=Executors.newSingleThreadExecutor()
    private val props=Properties().apply { if(file.isFile) runCatching { file.inputStream().use { load(it) } } }
    @Synchronized fun get(key:String, default:String="")=props.getProperty(key,default)
    @Synchronized fun set(key:String,value:String) { props.setProperty(key,value); val snapshot=Properties().apply { putAll(props) }; writer.submit { runCatching { dir.mkdirs(); val temp=File(dir,"desktop.tmp"); temp.outputStream().use { snapshot.store(it,"Prism Glass desktop") }; try { Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE) } catch(_:java.nio.file.AtomicMoveNotSupportedException) { Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING) } } } }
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
    fun close() { writer.shutdown(); writer.awaitTermination(2,java.util.concurrent.TimeUnit.SECONDS) }
}
