package com.prism.music.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The stock renderers with "Mono sound" in them, for the small players that have no sound chain of their own. */
@OptIn(UnstableApi::class)
fun monoRenderers(context: Context) = object : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(MonoProcessor())).build()
}

/**
 * "Mono sound": both ears get half of each channel added together, which can't clip. Switched off, the sound goes through
 * bit for bit. A switch glides over 20 ms, so it never clicks. Only stereo PCM is touched.
 */
@OptIn(UnstableApi::class)
class MonoProcessor : BaseAudioProcessor() {
    private var mix = 0f
    private var step = 0f
    private var float = false

    private val goal get() = if (on) 1f else 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (inputAudioFormat.channelCount != 2 || (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        float = enc == C.ENCODING_PCM_FLOAT
        step = 1f / (inputAudioFormat.sampleRate * 0.02f)
        return inputAudioFormat
    }

    // A flush is a break in the sound anyway: nothing to glide from.
    override fun onFlush() { mix = goal }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val goal = goal
        if (goal == 0f && mix == 0f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        while (inputBuffer.hasRemaining()) {
            mix = if (goal > mix) min(goal, mix + step) else max(goal, mix - step)
            if (float) {
                val l = inputBuffer.float
                val r = inputBuffer.float
                val mono = (l + r) * 0.5f
                out.putFloat(l + (mono - l) * mix)
                out.putFloat(r + (mono - r) * mix)
            } else {
                val l = inputBuffer.short.toInt()
                val r = inputBuffer.short.toInt()
                val mono = (l + r) * 0.5f
                out.putShort((l + (mono - l) * mix).roundToInt().toShort())
                out.putShort((r + (mono - r) * mix).roundToInt().toShort())
            }
        }
        out.flip()
    }

    companion object {
        /** The setting, for every player's copy of this. */
        @Volatile var on = false
    }
}
