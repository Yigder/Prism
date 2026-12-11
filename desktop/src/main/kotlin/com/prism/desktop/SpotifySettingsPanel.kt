package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.data.spotify.*
import kotlinx.coroutines.*

@Composable internal fun SpotifySettingsPanel(service:DesktopSpotify?,reduced:Boolean,onImported:suspend(DesktopSpotify.Imported)->Unit) {
    Text("Spotify",style=MaterialTheme.typography.titleMedium)
    if(service==null){Text("Protected account storage unavailable. Existing credentials were not overwritten.");return}
    val scope=rememberCoroutineScope()
    var client by remember(service){mutableStateOf(service.clientId)}
    var account by remember(service){mutableStateOf(service.account)}
    var connected by remember(service){mutableStateOf(service.connected)}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var busy by remember{mutableStateOf(false)}
    var lists by remember(service){mutableStateOf<List<SpotifyPlaylist>>(emptyList())}
    var selected by remember{mutableStateOf<SpotifyPlaylist?>(null)}
    var choose by remember{mutableStateOf(false)}
    var likes by remember{mutableStateOf(false)}
    var recent by remember{mutableStateOf(false)}
    var top by remember{mutableStateOf(false)}
    fun run(action:suspend()->Unit){if(busy)return;busy=true;job=scope.launch{
        try{action()}catch(e:CancellationException){status="Cancelled";throw e}catch(e:SpotifyError.RateLimited){status="Spotify rate limited. Retry in ${e.retryAfterMs/1000} seconds."}catch(e:SpotifyError.Forbidden){status="Spotify denied this request for your developer app or playlist."}catch(e:Exception){status="Spotify operation failed (${e.javaClass.simpleName})."}finally{connected=service.connected;account=service.account;busy=false}
    }}
    Text("Official Spotify developer app (PKCE). Register ${SpotifyOAuth.REDIRECT_TO_REGISTER} as a redirect URI.")
    Text("Manual import: up to 5,000 playlist items or likes and 50 recent or top tracks per request. Only sure matches are imported; Spotify permissions may limit access.",style=MaterialTheme.typography.bodySmall)
    OutlinedTextField(client,{client=it},singleLine=true,label={Text("Spotify Client ID")},enabled=!busy&&!connected,modifier=Modifier.fillMaxWidth())
    if(connected){
        Text("Connected: ${account.orEmpty()}")
        Row{TextButton(onClick={run{service.disconnect();lists=emptyList();selected=null;status="Disconnected"}},enabled=!busy){Text("Disconnect")};TextButton(onClick={run{lists=service.playlists();selected=null;status="${lists.size} playlists available"}},enabled=!busy){Text("Load playlists")}}
        Box {TextButton(onClick={choose=true},enabled=!busy&&lists.isNotEmpty()){Text(selected?.name?:"Choose playlist (optional)")};DropdownMenu(choose,{choose=false}){
            DropdownMenuItem(text={Text("No playlist")},onClick={selected=null;choose=false})
            lists.forEach{p->DropdownMenuItem(text={Text(p.name)},onClick={selected=p;choose=false})}
        }}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(likes,{likes=it},enabled=!busy);Text("Import liked songs")}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(recent,{recent=it},enabled=!busy);Text("Import recently played list")}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(top,{top=it},enabled=!busy);Text("Import top tracks")}
        Button(onClick={run{val result=service.importSelected(selected,likes,recent,top){status=it};onImported(result);status="Imported ${result.matched} sure matches; ${result.unmatched} unresolved."}},enabled=!busy&&(selected!=null||likes||recent||top)){Text("Import selected music")}
    }else Button(onClick={run{status="Complete sign-in in your browser";service.connect(client);status="Connected"}},enabled=!busy&&SpotifyOAuth.validClientId(client)){Text("Connect in browser")}
    if(busy)Row(verticalAlignment=Alignment.CenterVertically){CircularProgressIndicator(Modifier.size(20.dp));TextButton(onClick={job?.cancel()}){Text("Cancel")}}
    if(status.isNotBlank())Text(status)
    Text("Only authorized Spotify data is imported. Uncertain matches are not added; playback uses supported Prism sources.",style=MaterialTheme.typography.bodySmall)
}
