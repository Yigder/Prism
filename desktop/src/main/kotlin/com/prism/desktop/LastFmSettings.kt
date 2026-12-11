package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.prism.music.data.lastfm.LastFm
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

/** Keep listening time across pause/resume and ignore jumps in the decoder's seek position. */
@Composable
internal fun LastFmPlayback(service: LastFm, player: DesktopPlayerConnection, catalog: DesktopCatalog) {
    val user by service.user.collectAsState()
    val options by service.options.collectAsState()
    LaunchedEffect(service, user, options.scrobble) {
        if (user == null || !options.scrobble) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            service.flush()
            var song: Song? = null
            var previousKey: String? = null
            var previousIndex = -1
            var lastTick = System.nanoTime()
            var audible = false
            player.state.collect { s ->
                val now = System.nanoTime()
                if (audible) song?.let { service.heard(it, (now - lastTick) / 1_000_000) }
                lastTick = now
                if (s.path != previousKey || s.index != previousIndex) {
                    previousKey = s.path
                    previousIndex = s.index
                    song = null
                }
                if (s.playing && song == null) {
                    song = s.path?.let { key ->
                        catalog.song(key) ?: if (s.artist.isBlank() || s.title.isBlank()) null else
                            Song(key, s.title, listOf(ArtistRef(s.artist)), durationSec = s.duration.toInt())
                    }
                    song?.let(service::started)
                }
                audible = s.playing
            }
        }
    }
}

@Composable
internal fun LastFmSettings(service: LastFm) {
    Text("Last.fm", style = MaterialTheme.typography.titleMedium)
    if (!service.available) {
        Text("To enable Last.fm, configure LASTFM_API_KEY and LASTFM_SECRET before starting Prism Glass.")
        return
    }
    val user by service.user.collectAsState()
    val options by service.options.collectAsState()
    val waiting by service.waiting.collectAsState()
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    if (user == null) {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val pending = token
                    if (pending == null) {
                        val (value, url) = service.desktopAuthorization()
                        withContext(Dispatchers.IO) { Desktop.getDesktop().browse(URI(url)) }
                        token = value
                        message = "Authorize Prism Glass in your browser, then finish connecting."
                    } else if (service.finishSignIn(pending)) {
                        token = null
                        message = ""
                    } else message = "Authorization is still pending or expired."
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { message = "Could not connect to Last.fm. Try again." }
                finally { busy = false }
            }
        }) { Text(if (token == null) "Connect Last.fm" else "Finish connecting") }
        if (token != null) TextButton(onClick = { token = null; message = "" }, enabled = !busy) { Text("Cancel") }
    } else {
        Text("Connected as $user · $waiting scrobbles waiting")
        fun save(next: LastFm.Options) { service.setOptions(next) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scrobble plays", Modifier.weight(1f))
            Switch(options.scrobble, { save(options.copy(scrobble = it)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Use first artist only", Modifier.weight(1f))
            Switch(options.firstArtistOnly, { save(options.copy(firstArtistOnly = it)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Love favorites on Last.fm", Modifier.weight(1f))
            Switch(options.loveOnLike, { save(options.copy(loveOnLike = it)) })
        }
        TextButton(onClick = { service.signOut(); message = "" }) { Text("Disconnect Last.fm") }
    }
    if (message.isNotEmpty()) Text(message)
}
