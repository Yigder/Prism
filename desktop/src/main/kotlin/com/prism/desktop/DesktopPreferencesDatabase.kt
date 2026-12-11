package com.prism.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/** Durable scalar preferences and ordered library lists. The old file is never overwritten or deleted. */
internal class DesktopPreferencesDatabase(private val file: File) {
    private val lists=setOf("library","favorites","history","rates","pitches")
    private fun <T> transaction(block:(Connection)->T):T {
        val dir=requireNotNull(file.absoluteFile.parentFile)
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        return DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use { it.execute("PRAGMA busy_timeout=5000") }
            c.autoCommit=false
            try { val result=block(c);c.commit();result }
            catch(t:Throwable){try{c.rollback()}catch(rollback:Throwable){t.addSuppressed(rollback)};throw t}
        }
    }
    private fun schema(c:Connection,legacy:File?) {
        val version=c.createStatement().use { s->s.executeQuery("PRAGMA user_version").use { r->r.next();r.getInt(1) } }
        check(version in 0..1){"Unsupported desktop preferences schema: $version"}
        if(version==1)return
        check(legacy!=null){"Preferences must be initialized before writing"}
        c.createStatement().use { s->
            s.executeUpdate("CREATE TABLE desktop_values (name TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            s.executeUpdate("CREATE TABLE desktop_list_keys (name TEXT PRIMARY KEY NOT NULL)")
            s.executeUpdate("CREATE TABLE desktop_list_items (name TEXT NOT NULL, ordinal INTEGER NOT NULL CHECK(ordinal>=0), value TEXT NOT NULL, PRIMARY KEY(name,ordinal))")
        }
        val props=Properties().apply{if(legacy.isFile)legacy.inputStream().use{load(it)}}
        write(c,props.stringPropertyNames().associateWith{props.getProperty(it)})
        c.createStatement().use { it.execute("PRAGMA user_version=1") }
    }
    fun initialize(legacy:File):Properties=transaction{c->
        schema(c,legacy)
        val result=Properties()
        c.createStatement().use{s->s.executeQuery("SELECT name,value FROM desktop_values").use{r->while(r.next())result.setProperty(r.getString(1),r.getString(2))}}
        val values=linkedMapOf<String,MutableList<String>>()
        c.createStatement().use{s->s.executeQuery("SELECT name FROM desktop_list_keys").use{r->while(r.next())values[r.getString(1)]=mutableListOf()}}
        c.createStatement().use{s->s.executeQuery("SELECT name,value FROM desktop_list_items ORDER BY name,ordinal").use{r->while(r.next())values.getOrPut(r.getString(1)){mutableListOf()}.add(r.getString(2))}}
        values.forEach{(k,v)->result.setProperty(k,JsonArray(v.map{JsonPrimitive(it)}).toString())}
        result
    }
    fun writeBatch(values:Map<String,String>)=transaction{c->schema(c,null);write(c,values)}
    private fun write(c:Connection,values:Map<String,String>){
        values.forEach{(name,value)->
            if(name in lists){
                // Fail closed on corrupt legacy arrays; the original properties file remains available.
                val items=Json.parseToJsonElement(value).jsonArray.map { element ->
                    val item=element.jsonPrimitive;require(item.isString){"Invalid library list"};item.content
                }
                c.prepareStatement("INSERT OR IGNORE INTO desktop_list_keys(name) VALUES(?)").use{it.setString(1,name);it.executeUpdate()}
                c.prepareStatement("DELETE FROM desktop_list_items WHERE name=?").use{it.setString(1,name);it.executeUpdate()}
                c.prepareStatement("INSERT INTO desktop_list_items(name,ordinal,value) VALUES(?,?,?)").use{s->items.forEachIndexed{i,item->s.setString(1,name);s.setInt(2,i);s.setString(3,item);s.addBatch()};if(items.isNotEmpty())s.executeBatch()}
            }else c.prepareStatement("INSERT INTO desktop_values(name,value) VALUES(?,?) ON CONFLICT(name) DO UPDATE SET value=excluded.value").use{s->s.setString(1,name);s.setString(2,value);s.executeUpdate()}
        }
    }
}
