package com.prism.music

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.prism.music.playback.MonoProcessor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** "Mono sound": both ears hear everything, nothing clips, off is untouched, switching doesn't click. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MonoProcessorTest {
    private val rate = 48_000

    @After fun off() { MonoProcessor.on = false }

    private fun processor(encoding: Int = C.ENCODING_PCM_16BIT) = MonoProcessor().apply {
        configure(AudioProcessor.AudioFormat(rate, 2, encoding))
        flush()
    }

    private fun MonoProcessor.run(samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it) }
        input.flip()
        queueInput(input)
        val out = output
        return ShortArray(out.remaining() / 2) { out.short }
    }

    @Test fun theLeftChannelAloneComesOutOfBothSides() {
        MonoProcessor.on = true
        assertArrayEquals(shortArrayOf(5000, 5000, -3000, -3000), processor().run(shortArrayOf(10_000, 0, -6000, 0)))
    }

    @Test fun fullScaleOnBothSidesDoesNotClipOrWrap() {
        MonoProcessor.on = true
        val full = shortArrayOf(Short.MAX_VALUE, Short.MAX_VALUE, Short.MIN_VALUE, Short.MIN_VALUE)
        assertArrayEquals(full, processor().run(full))
    }

    @Test fun switchedOffTheSoundIsUntouched() {
        val sound = ShortArray(2000) { (it * 7919 % 65536 - 32768).toShort() }
        assertArrayEquals(sound, processor().run(sound))
    }

    @Test fun switchingOnAndOffGlides() {
        val p = processor()
        val sound = ShortArray(rate / 10 * 2) { if (it % 2 == 0) 20_000 else 0 }
        for ((on, end) in listOf(true to 10_000, false to 20_000)) {
            val before = if (on) 20_000 else 10_000
            MonoProcessor.on = on
            val out = p.run(sound)
            var last = before
            for (i in out.indices step 2) {
                assertTrue("a jump at frame ${i / 2}: $last to ${out[i]}", abs(out[i] - last) <= 20)
                last = out[i].toInt()
            }
            assertEquals(end, last)
        }
    }

    @Test fun floatSoundIsMixedToo() {
        MonoProcessor.on = true
        val p = processor(C.ENCODING_PCM_FLOAT)
        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).putFloat(1f).putFloat(0f)
        input.flip()
        p.queueInput(input)
        val out = p.output
        assertEquals(0.5f, out.float, 0f)
        assertEquals(0.5f, out.float, 0f)
    }
}
