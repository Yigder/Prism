package com.prism.desktop.audio

import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_FLT
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.io.File
import java.net.URI
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** JavaCV is the demux/decoder/resampler wrapper over JavaCPP FFmpeg. Only audio frames are requested. */
internal class FfmpegDecoder(source: String, private val startSeconds: Double = 0.0, sampleRate: Int = RATE) : AutoCloseable {
    companion object { const val RATE=48_000; const val CHANNELS=2; const val MAX_FRAMES=65_536 }
    private val path=if(source.startsWith("file:")) File(URI(source)).absolutePath else source
    private val grabber=FFmpegFrameGrabber(path)
    private var skipUntil=(startSeconds*1_000_000).toLong()
    val duration: Double
    val title: String? get()=grabber.metadata["title"] ?: grabber.audioMetadata["title"]
    val artist: String? get()=grabber.metadata["artist"] ?: grabber.audioMetadata["artist"]
    val lyrics: String? get() = (grabber.metadata.entries+grabber.audioMetadata.entries)
        .firstOrNull{it.key.lowercase() in setOf("lyrics","lyric","unsyncedlyrics","syncedlyrics","uslt") && it.value.isNotBlank()}?.value
    private val rate=sampleRate
    init {
        try {
            grabber.audioChannels=CHANNELS; grabber.sampleRate=rate
            grabber.sampleMode=FrameGrabber.SampleMode.FLOAT; grabber.sampleFormat=AV_SAMPLE_FMT_FLT
            grabber.setOption("rw_timeout","10000000")
            grabber.start()
            check(grabber.hasAudio()) { "No audio stream" }
            duration=(grabber.lengthInTime/1_000_000.0).coerceAtLeast(0.0)
            if(skipUntil>0) grabber.setAudioTimestamp(skipUntil)
        } catch(t:Throwable) { runCatching{grabber.close()}; throw t }
    }
    /** Copies into caller-owned reusable memory. Return frames, or 0 on end-of-stream. */
    fun read(target: FloatArray): Int {
        while(true) {
            val frame=grabber.grabSamples() ?: return 0
            val samples=frame.samples ?: continue
            check(samples.size==1 && samples[0] is FloatBuffer && frame.audioChannels==CHANNELS && frame.sampleRate==rate) {"Unexpected decoded PCM format"}
            val input=(samples[0] as FloatBuffer).duplicate()
            val count=input.remaining()/CHANNELS
            if(count==0)continue
            val skip=if(skipUntil>0) (((skipUntil-frame.timestamp)*rate/1_000_000.0).roundToInt()).coerceIn(0,count) else 0
            if(skip==count)continue
            skipUntil=0
            input.position(input.position()+skip*CHANNELS)
            val n=count-skip;check(n*CHANNELS<=target.size) {"Oversized decoder frame"}
            input.get(target,0,n*CHANNELS);return n
        }
    }
    override fun close(){grabber.close()}
}
