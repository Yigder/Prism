package com.prism.music.data.db

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

// JVM adapter for the existing Prism LyricsRepository DAO contract; Android keeps its Room DAO.
data class LyricsEntity(val songId:String,val source:String,val synced:Boolean,val content:String,val fetchedAt:Long)
data class LyricsStamp(val songId:String,val rowCount:Int,val latest:Long)
interface LyricsDao {
    suspend fun get(songId:String,source:String):LyricsEntity?
    suspend fun allFor(songId:String):List<LyricsEntity>
    suspend fun put(e:LyricsEntity)
    suspend fun clearMisses()
}
internal class DesktopLyricDatabase(private val file:File):LyricsDao {
    @Synchronized private fun <T> tx(action:(Connection)->T):T {
        val parent=file.absoluteFile.parentFile;check(parent.isDirectory||parent.mkdirs()||parent.isDirectory)
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use{c->
            c.createStatement().use{it.execute("PRAGMA busy_timeout=5000")}
            c.autoCommit=false
            try{
                val version=c.createStatement().use{it.executeQuery("PRAGMA user_version").use{r->r.next();r.getInt(1)}}
                require(version in 0..1){"Unknown lyric database version"}
                if(version==0)c.createStatement().use{s->
                    s.execute("CREATE TABLE lyrics(songId TEXT NOT NULL,source TEXT NOT NULL,synced INTEGER NOT NULL,content TEXT NOT NULL,fetchedAt INTEGER NOT NULL,PRIMARY KEY(songId,source))")
                    s.execute("CREATE INDEX lyrics_song ON lyrics(songId,fetchedAt)")
                    s.execute("CREATE TABLE lyric_preferences(namespace TEXT NOT NULL,k TEXT NOT NULL,v TEXT NOT NULL,PRIMARY KEY(namespace,k))")
                    s.execute("PRAGMA user_version=1")
                }
                val result=action(c);c.commit();return result
            }catch(t:Throwable){runCatching{c.rollback()};throw t}
        }
    }
    private fun row(r:java.sql.ResultSet)=LyricsEntity(r.getString(1),r.getString(2),r.getInt(3)!=0,r.getString(4),r.getLong(5))
    override suspend fun get(songId:String,source:String)=tx{c->c.prepareStatement("SELECT songId,source,synced,content,fetchedAt FROM lyrics WHERE songId=? AND source=?").use{s->s.setString(1,songId);s.setString(2,source);s.executeQuery().use{r->if(r.next())row(r)else null}}}
    override suspend fun allFor(songId:String)=tx{c->c.prepareStatement("SELECT songId,source,synced,content,fetchedAt FROM lyrics WHERE songId=? AND content!=''").use{s->s.setString(1,songId);s.executeQuery().use{r->buildList{while(r.next())add(row(r))}}}}
    override suspend fun put(e:LyricsEntity){require(e.content.length<=8_388_608);tx{c->c.prepareStatement("INSERT OR REPLACE INTO lyrics(songId,source,synced,content,fetchedAt) VALUES(?,?,?,?,?)").use{s->s.setString(1,e.songId);s.setString(2,e.source);s.setInt(3,if(e.synced)1 else 0);s.setString(4,e.content);s.setLong(5,e.fetchedAt);s.executeUpdate()}}}
    override suspend fun clearMisses(){tx{c->c.createStatement().use{it.executeUpdate("DELETE FROM lyrics WHERE content=''")}}}
    fun userLyrics(): Map<String, String> = tx { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT songId,content FROM lyrics WHERE source='USER' AND content!='' ORDER BY songId").use { rows ->
                buildMap { while (rows.next()) put(rows.getString(1), rows.getString(2)) }
            }
        }
    }

    fun mergeUserLyrics(values: Map<String, String>) = tx { connection ->
        connection.prepareStatement("INSERT OR IGNORE INTO lyrics(songId,source,synced,content,fetchedAt) VALUES(?,'USER',?,?,?)").use { statement ->
            val now = System.currentTimeMillis()
            for ((id, text) in values) {
                statement.setString(1, id)
                statement.setBoolean(2, com.prism.music.data.lyrics.Lrc.parse(text).isNotEmpty())
                statement.setString(3, text)
                statement.setLong(4, now)
                statement.executeUpdate()
            }
        }
    }

    fun stamps():List<LyricsStamp> = tx{c->c.createStatement().use{s->s.executeQuery("SELECT songId,COUNT(*),MAX(fetchedAt) FROM lyrics WHERE content!='' GROUP BY songId").use{r->buildList{while(r.next())add(LyricsStamp(r.getString(1),r.getInt(2),r.getLong(3)))}}}}
    fun pref(namespace:String,key:String):String?=tx{c->c.prepareStatement("SELECT v FROM lyric_preferences WHERE namespace=? AND k=?").use{s->s.setString(1,namespace);s.setString(2,key);s.executeQuery().use{r->if(r.next())r.getString(1)else null}}}
    fun preferences(namespace:String,values:Map<String,String?>){tx{c->
        c.prepareStatement("DELETE FROM lyric_preferences WHERE namespace=? AND k=?").use{s->for((k,v)in values)if(v==null){s.setString(1,namespace);s.setString(2,k);s.addBatch()};s.executeBatch()}
        c.prepareStatement("INSERT OR REPLACE INTO lyric_preferences(namespace,k,v) VALUES(?,?,?)").use{s->for((k,v)in values)if(v!=null){s.setString(1,namespace);s.setString(2,k);s.setString(3,v);s.addBatch()};s.executeBatch()}
    }}
}
