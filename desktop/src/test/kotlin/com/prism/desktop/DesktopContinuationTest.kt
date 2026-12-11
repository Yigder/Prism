package com.prism.desktop

import com.prism.desktop.audio.DesktopStemMix
import com.prism.music.data.db.DesktopLyricDatabase
import com.prism.music.data.db.LyricsEntity
import com.prism.music.data.lyrics.Lrc
import com.prism.music.data.lyrics.LyricPreferences
import com.prism.music.data.lyrics.LyricsSyncSession
import com.prism.music.data.lyrics.Ttml
import com.prism.music.data.spotify.Pkce
import com.prism.music.data.spotify.SpotifyOAuth
import com.prism.music.data.spotify.SpotifyStore
import com.prism.music.data.spotify.SpotifyTokens
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class DesktopContinuationTest {
    @Test fun oauthStateAndPkce() {
        val verifier="dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",Pkce.challenge(verifier))
        assertEquals(SpotifyOAuth.Callback.WrongState,SpotifyOAuth.parseCallback("state=bad&code=abc","good"))
        assertEquals(SpotifyOAuth.Callback.Code("abc"),SpotifyOAuth.parseCallback("state=good&code=abc","good"))
        assertEquals(SpotifyOAuth.Callback.Refused("access_denied"),SpotifyOAuth.parseCallback("state=good&error=access_denied","good"))
    }
    @Test fun credentialPersistence() {
        if(!System.getProperty("os.name").startsWith("Windows"))return
        val dir=Files.createTempDirectory("prism-dpapi-test").toFile()
        try {
            val file=dir.resolve("account.dpapi");val store=SpotifyStore(file)
            store.clientId="1".repeat(32);store.saveTokens(SpotifyTokens("test-access-credential","test-refresh-credential",123456L,"scope"));store.userName="Fixture"
            assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("test-access-credential"))
            val restored=SpotifyStore(file);assertEquals("test-refresh-credential",restored.tokens()?.refresh);assertEquals("Fixture",restored.userName)
            restored.clearTokens();assertNull(SpotifyStore(file).tokens())
        }finally{dir.deleteRecursively()}
    }
    @Test fun lyricRepositoryPersistence()=runBlocking {
        val dir=Files.createTempDirectory("prism-lyric-test").toFile()
        try {
            val file=dir.resolve("lyrics.sqlite3");val db=DesktopLyricDatabase(file)
            db.put(LyricsEntity("track","USER",true,"[00:01.00]Example",123L));db.put(LyricsEntity("track","YTMUSIC",false,"",124L))
            val pref=LyricPreferences(db,"choice");pref.edit().putString("track","USER").apply()
            val reopened=DesktopLyricDatabase(file)
            assertEquals("[00:01.00]Example",reopened.get("track","USER")?.content)
            assertEquals(1,reopened.allFor("track").size);assertEquals(1,reopened.stamps().single().rowCount)
            assertEquals("USER",LyricPreferences(reopened,"choice").getString("track",null))
            reopened.mergeUserLyrics(mapOf("track" to "Older backup", "other" to "[00:02.00]New"))
            assertEquals(mapOf("track" to "[00:01.00]Example", "other" to "[00:02.00]New"), reopened.userLyrics())
            reopened.mergeUserLyrics(reopened.userLyrics())
            assertEquals(2, DesktopLyricDatabase(file).userLyrics().size)
            reopened.clearMisses();assertNull(reopened.get("track","YTMUSIC"))
            LyricPreferences(reopened,"choice").edit().remove("track").apply();assertNull(pref.getString("track",null))
        }finally{dir.deleteRecursively()}
    }
    @Test fun originalLyricFormatsAndEditor() {
        val lines=Lrc.parse("[00:01.00]Example\n[00:02.50]Second")
        assertEquals(listOf(1000L,2500L),lines.filterNot{it.isGap}.map{it.timeMs})
        val ttml="""<tt xmlns:itunes="http://example.org" itunes:timing="Word"><body><div><p begin="1.0s" end="2.0s"><span begin="1.0s" end="2.0s">Example</span></p></div></body></tt>"""
        assertEquals("Example",Ttml.parse(ttml).first{!it.isGap}.words.single().text)
        val session=LyricsSyncSession.fromPlainText("Example\nSecond").tap(1000L).tap(2500L)
        assertEquals(listOf(1000L,2500L),Lrc.parse(session.toLrc()).filterNot{it.isGap}.map{it.timeMs})
    }
    @Test fun stemControls() {
        val mix=FloatArray(4800*2){.5f};val voice=FloatArray(mix.size){.2f}
        DesktopStemMix(48000,0f).apply(mix,voice,4800,0f)
        assertTrue(mix.all{kotlin.math.abs(it-.3f)<.00001f})
        val restored=FloatArray(mix.size){.5f};DesktopStemMix(48000,0f).apply(restored,voice,4800,1f)
        assertEquals(.5f,restored.last(),.00001f)
        assertTrue(restored.first()<.31f)
    }
}
