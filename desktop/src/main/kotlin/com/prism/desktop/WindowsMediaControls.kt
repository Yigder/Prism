package com.prism.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.prism.desktop.audio.NativeAudio
import com.sun.jna.Native
import java.awt.Window
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** All WinRT session calls execute on the Compose window thread, including apartment cleanup. */
@Composable
internal fun WindowsMediaControls(window: Window, player: DesktopPlayerConnection) {
    LaunchedEffect(window, player) {
        while (!window.isDisplayable) delay(100)
        val session = NativeAudio.mediaOpen(Native.getComponentID(window))
        if (session == 0L) return@LaunchedEffect
        try {
            var last: MediaMetadata? = null
            while (isActive) {
                val state = player.state.value
                val metadata = MediaMetadata(state.title, state.artist, state.playing, state.path != null,
                    state.index + 1 in state.queue.indices, state.path != null)
                if (metadata != last) {
                    NativeAudio.mediaUpdate(session, metadata.title, metadata.artist, metadata.playing,
                        metadata.active, metadata.next, metadata.previous)
                    last = metadata
                }
                when (NativeAudio.mediaCommand(session)) {
                    1 -> player.requestPlaying(true)
                    2 -> player.requestPlaying(false)
                    3 -> player.previous()
                    4 -> player.next()
                }
                delay(100)
            }
        } finally {
            NativeAudio.mediaClose(session)
        }
    }
}

private data class MediaMetadata(val title: String, val artist: String, val playing: Boolean,
                                val active: Boolean, val next: Boolean, val previous: Boolean)
