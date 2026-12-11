package com.prism.desktop

import com.prism.desktop.audio.FfmpegDecoder
import com.prism.desktop.audio.SonicProcessor
import com.prism.desktop.audio.NativeAudio
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.test.*

/** Runs on Windows CI with the packaged JNI resources. The decoder tests real PCM, not syntax. */
class NativePcmTest {
    private fun windows() = System.getProperty("os.name").startsWith("Windows", true)
    @Test fun decodeAndSeekWave() {
        if (!windows()) return
        val f=File.createTempFile("prism-pcm-fixture", ".wav")
        try {
            val frames=48000; val bytes=frames*4
            val wav=ByteBuffer.allocate(44+bytes).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray()).putInt(36+bytes).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(48000).putInt(192000).putShort(4).putShort(16).put("data".toByteArray()).putInt(bytes)
            repeat(frames){ val x=(sin(2*PI*440*it/48000)*10000).roundToInt().toShort();wav.putShort(x).putShort((-x.toInt()).toShort()) }
            f.writeBytes(wav.array()); val samples=FloatArray(FfmpegDecoder.MAX_FRAMES*2)
            FfmpegDecoder(f.absolutePath).use { dec ->
                var total=0; var energy=0.0
                while(true){val n=dec.read(samples);if(n==0)break;total+=n;repeat(n){i->assertEquals(samples[i*2],-samples[i*2+1],.0001f);energy+=samples[i*2]*samples[i*2]}}
                assertEquals(frames,total); assertTrue(energy>100)
            }
            FfmpegDecoder(f.absolutePath,.5).use { dec -> var total=0;while(true){val n=dec.read(samples);if(n==0)break;total+=n};assertTrue(abs(total-24000)<=2048,"seek decoded $total frames") }
        } finally { f.delete() }
    }
    @Test fun sonicPitchAndSpeedHaveIndependentDurationAndFrequency() {
        if(!windows())return
        val input=FloatArray(48000*4){i->(.4*sin(2*PI*440*(i/2)/48000)).toFloat()}
        fun measure(speed:Double,pitch:Int):Pair<Int,Double> {
            val buffer=FloatArray(8192); val output=ArrayList<Float>()
            SonicProcessor(speed,pitch).use{p->
                p.queue(input,input.size/2);p.drain()
                while(true){val n=p.read(buffer);if(n==0)break;repeat(n){output.add(buffer[it*2])}}
            }
            val from=output.size/4;val to=output.size*3/4;var crossings=0
            for(i in from+1 until to)if(output[i-1]<0&&output[i]>=0)crossings++
            return output.size to crossings*48000.0/(to-from-1)
        }
        val faster=measure(1.5,0)
        assertTrue(abs(faster.first-64000)<5000, "1.5x duration: ${faster.first} frames")
        assertTrue(abs(faster.second-440)<25, "1.5x frequency: ${faster.second} Hz")
        val raised=measure(1.0,12)
        assertTrue(abs(raised.first-96000)<5000, "Octave-up duration: ${raised.first} frames")
        assertTrue(abs(raised.second-880)<50, "Octave-up frequency: ${raised.second} Hz")
    }
    @Test fun sonicPreservesStereoChannelIsolationAcrossChunks() {
        if (!windows()) return
        val input = FloatArray(96000 * 2) { i ->
            if (i % 2 == 0) (.4 * sin(2 * PI * 440 * (i / 2) / 48000)).toFloat() else 0f
        }
        val output = ArrayList<Float>()
        val buffer = FloatArray(8192)
        var rightPeak = 0f
        SonicProcessor(1.0, 12).use { processor ->
            fun readAvailable() {
                while (true) {
                    val frames = processor.read(buffer)
                    if (frames == 0) break
                    repeat(frames) { i ->
                        output.add(buffer[i * 2])
                        rightPeak = maxOf(rightPeak, abs(buffer[i * 2 + 1]))
                    }
                }
            }
            var offset = 0
            while (offset < input.size) {
                val end = minOf(offset + 3072, input.size)
                val chunk = input.copyOfRange(offset, end)
                processor.queue(chunk, chunk.size / 2)
                readAvailable()
                offset = end
            }
            processor.drain()
            readAvailable()
        }
        assertTrue(abs(output.size - 96000) < 5000, "Stereo duration: ${output.size} frames")
        val from = output.size / 4
        val to = output.size * 3 / 4
        val crossings = (from + 1 until to).count { output[it - 1] < 0 && output[it] >= 0 }
        val frequency = crossings * 48000.0 / (to - from - 1)
        assertTrue(abs(frequency - 880) < 50, "Stereo octave-up frequency: $frequency Hz")
        assertTrue(rightPeak < .002f, "Silent right channel peak: $rightPeak")
    }
    @Test fun dpapiRoundTrip() {
        if(!windows())return
        val original="prism-test-not-a-secret".encodeToByteArray();val cipher=NativeAudio.dpapi(original,true)
        assertFalse(cipher.contentEquals(original));assertContentEquals(original,NativeAudio.dpapi(cipher,false))
    }
}
