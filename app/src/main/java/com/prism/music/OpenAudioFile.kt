package com.prism.music

import android.content.Context
import android.content.Intent
import com.prism.music.data.local.OpenedAudio
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * An audio file opened with Prism from a file manager (1.8.5; on a TV since 1.9.2): it plays on its own, from the file.
 * The opener's read grant comes with the intent; nothing is copied. Prism's own files and providers are never opened this
 * way (another app could name them). True when [intent] was one: the player then opens.
 */
internal fun openAudioFile(context: Context, c: AppContainer, intent: Intent?): Boolean {
    val file = intent?.data ?: return false
    if (!OpenedAudio.accepts(intent.action, file, intent.type ?: runCatching { context.contentResolver.getType(file) }.getOrNull())) return false
    if (OpenedAudio.prismsOwn(context, file)) return false
    c.scope.launch(Dispatchers.IO) {
        val song = OpenedAudio.read(context.applicationContext, file)
        withContext(Dispatchers.Main) { c.player.playQueue(listOf(song), 0, QueueSource(QueueKind.SINGLE, song.title)) }
    }
    return true
}
