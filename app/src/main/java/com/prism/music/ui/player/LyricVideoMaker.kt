package com.prism.music.ui.player

import android.graphics.Bitmap
import android.os.Process
import com.prism.music.playback.AudioDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Turns pictures into a video file. Used by one thread from [start] to [release]. Any call but [release] may throw. */
internal interface LyricVideoEncoder {
    /** Gets ready to write [file], [width] x [height] (or the nearest size this phone can do) at [fps] pictures a second. */
    fun start(file: File, width: Int, height: Int, fps: Int)

    /** Adds [picture], shown from [timeUs]. */
    fun frame(picture: Bitmap, timeUs: Long)

    /** After the last picture: the file is whole when this returns. */
    fun finish()

    /** Lets go of everything, whatever happened before. Called exactly once. */
    fun release()
}

/**
 * Makes a lyric card's video, one at a time: a second one waits until the first has let go of the phone's encoder. A
 * video that is canceled or fails leaves nothing behind: the encoder and the pictures are freed and the half-written
 * file (which is under another name until it is whole) is deleted.
 */
internal object LyricVideoMaker {
    private val oneAtATime = Mutex()

    /** [frames] draws the card; it is called off the main thread. False when the video couldn't be made. */
    suspend fun make(plan: LyricVideoPlan, file: File, encoder: () -> LyricVideoEncoder, frames: () -> LyricCardFrames, onProgress: (Int) -> Unit): Boolean =
        oneAtATime.withLock {
            var whole = false
            try {
                // One block without a pause in it: the encoder's drawing belongs to the thread it started on.
                withContext(Dispatchers.IO) {
                    val part = File(file.path + ".part")
                    // Behind what is on screen and playing: a Canvas or a music video may be busy at the same moment.
                    val priority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
                    runCatching { Process.setThreadPriority(BEHIND) }
                    try {
                        file.parentFile?.mkdirs()
                        encode(plan, part, encoder, frames, onProgress) { ensureActive() }
                        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        whole = true
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // No encoder that fits, a refused setting, a full disk, no memory: a message, never a crash.
                        runCatching { AudioDiagnostics.log("lyrics", "video not made: $e, ${e.cause}") }
                        false
                    } finally {
                        part.delete()
                        if (priority != null) runCatching { Process.setThreadPriority(priority) }
                    }
                }
            } catch (e: CancellationException) {
                // Canceled at the very end: nobody will share it anymore.
                if (whole) file.delete()
                throw e
            }
        }

    private fun encode(plan: LyricVideoPlan, part: File, encoder: () -> LyricVideoEncoder, frames: () -> LyricCardFrames, onProgress: (Int) -> Unit, goOn: () -> Unit) {
        goOn()
        val pictures = frames()
        try {
            val video = encoder()
            try {
                var told = -1
                for (i in 0 until plan.frames) {
                    goOn()
                    val picture = pictures.draw { line -> plan.sung(line, i) }
                    if (i == 0) video.start(part, picture.width, picture.height, LyricVideoPlan.FPS)
                    video.frame(picture, plan.timeUs(i))
                    val percent = (i + 1) * 100 / plan.frames
                    if (percent != told) { told = percent; onProgress(percent) }
                }
                goOn()
                video.finish()
            } finally {
                runCatching { video.release() }
            }
        } finally {
            pictures.release()
        }
    }

    /** Less than the app's normal work, but not so little that Android keeps it to the slowest cores. */
    private const val BEHIND = Process.THREAD_PRIORITY_BACKGROUND - 1
}
