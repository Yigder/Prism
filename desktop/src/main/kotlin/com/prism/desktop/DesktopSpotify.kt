package com.prism.desktop

import com.prism.music.data.spotify.*
import com.prism.music.data.imports.*
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.model.SongItem
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.awt.Desktop
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import com.sun.net.httpserver.HttpServer

/** Original Prism OAuth, API pacing, pagination and sure-match policy, with desktop platform boundaries. */
internal class DesktopSpotify(private val store: SpotifyStore, private val catalog: DesktopCatalog) {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).build()
    private val api = SpotifyApi(http,store)
    private val library = ApiLibrary(api)
    private val gate=Mutex()
    val clientId get()=store.clientId
    val account get()=store.userName
    val connected get()=store.connected
    data class Imported(val playlists: List<DesktopPlaylist>, val favorites: List<String>, val history: List<String>, val top: List<String>, val matched: Int, val unmatched: Int)
    suspend fun connect(clientId:String):SpotifyProfile = gate.withLock {
        require(SpotifyOAuth.validClientId(clientId)) { "Invalid Spotify developer client ID" }
        val verifier=Pkce.verifier();val state=Pkce.state()
        val redirect=SpotifyOAuth.REDIRECT_TO_REGISTER
        val answer=CompletableDeferred<SpotifyOAuth.Callback>()
        val server=withContext(Dispatchers.IO){HttpServer.create(InetSocketAddress("127.0.0.1",SpotifyOAuth.PORT),4)}
        try {
            server.createContext("/callback") { exchange ->
                try {
                    val result=if(exchange.requestMethod=="GET" && exchange.requestURI.path=="/callback" && exchange.requestURI.rawQuery.orEmpty().length<=8192)
                        runCatching{SpotifyOAuth.parseCallback(exchange.requestURI.rawQuery,state)}.getOrDefault(SpotifyOAuth.Callback.Invalid)
                    else SpotifyOAuth.Callback.Invalid
                    val good=result is SpotifyOAuth.Callback.Code || result is SpotifyOAuth.Callback.Refused
                    val msg=if(good)"Spotify answered. Return to Prism Glass." else "Not a valid Prism Glass sign-in response."
                    val bytes=msg.toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.set("Cache-Control","no-store")
                    exchange.responseHeaders.set("Content-Type","text/plain; charset=utf-8")
                    exchange.sendResponseHeaders(if(good)200 else 400,bytes.size.toLong())
                    exchange.responseBody.use{it.write(bytes)}
                    if(good)answer.complete(result)
                } finally { exchange.close() }
            }
            server.start()
            withContext(Dispatchers.IO){
                check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)){"No default browser"}
                Desktop.getDesktop().browse(URI(SpotifyOAuth.authorizeUrl(clientId,redirect,state,Pkce.challenge(verifier))))
            }
            val response=withTimeout(180_000){answer.await()}
            if(response !is SpotifyOAuth.Callback.Code)throw IllegalStateException("Spotify authorization declined")
            withContext(Dispatchers.IO){
                store.clientId=clientId;store.clearTokens()
                try {api.exchange(clientId,response.code,redirect,verifier)}
                catch(t:Throwable){store.clearTokens();throw t}
            }
        } finally { server.stop(0) }
    }
    suspend fun disconnect()=gate.withLock {withContext(Dispatchers.IO){store.clearTokens()}}
    suspend fun playlists():List<SpotifyPlaylist> = gate.withLock {withContext(Dispatchers.IO){library.playlists(100)}}
    suspend fun importSelected(selected: SpotifyPlaylist?, likes:Boolean, recent:Boolean, top:Boolean, progress:(String)->Unit):Imported=gate.withLock {withContext(Dispatchers.IO){
        check(store.connected){"Connect Spotify first"}
        val saved=if(likes)library.savedTracks(5000).take(5000) else emptyList()
        val plays=if(recent)SpotifyParse.recentlyPlayed(api.get("/me/player/recently-played",mapOf("limit" to "50")))else emptyList()
        val topTracks=if(top)SpotifyParse.topTracks(api.get("/me/top/tracks",mapOf("limit" to "50","time_range" to "medium_term")))else emptyList()
        val items=if(selected!=null)library.playlistItems(selected.id,100)else emptyList()
        val matcher=TrackMatcher { q -> catalog.music.search(q,SearchFilter.SONGS).items.filterIsInstance<SongItem>().map{it.song} }
        val all=(items+saved.map{it.track}+plays.map{it.track}+topTracks).distinctBy{it.uri}
        val matched=linkedMapOf<String,String>()
        for((index,track) in all.withIndex()) {
            currentCoroutineContext().ensureActive()
            progress("Matching ${index+1} of ${all.size}")
            val result=matcher.match(TrackToMatch(track.title,track.artist,track.album,track.durationMs,0,track.isrc))
            if(result.status==MatchStatus.SURE) result.song?.let { song ->
                withContext(Dispatchers.IO){catalog.rememberSongs(listOf(song)).firstOrNull()}?.let{matched[track.uri]=it}
            }
        }
        fun keys(tracks:List<SpotifyTrack>)=tracks.mapNotNull{matched[it.uri]}.distinct()
        val now=System.currentTimeMillis()
        // Explicit import only: never infer elapsed listening time or remove existing local likes.
        // Use a new local playlist, not a destructive mirror of a Spotify list with unresolved songs.
        val lists=buildList {
            if(selected!=null) add(DesktopPlaylist("prism:"+java.util.UUID.randomUUID(),selected.name,keys(items),now,now))
            if(top && keys(topTracks).isNotEmpty()) add(DesktopPlaylist("prism:"+java.util.UUID.randomUUID(),"Spotify top tracks",keys(topTracks),now,now))
        }
        Imported(lists,keys(saved.map{it.track}),keys(plays.sortedByDescending{it.playedAt}.map{it.track}),keys(topTracks),matched.size,all.size-matched.size)
    }}
}
