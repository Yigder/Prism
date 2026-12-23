package com.prism.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import com.prism.music.data.prefs.NORMALIZE_TARGETS
import com.prism.music.playback.EqFilter
import com.prism.music.playback.EqProfile
import com.prism.music.playback.MixTempo
import com.prism.music.playback.NormalizerProcessor
import com.prism.music.playback.ParametricEqProcessor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * I461 (GitHub #904, 1.9.2): "Same loudness for every song" distorts at every level but Broadcast. Made-up songs at each
 * level the setting offers, measured before ([Before], the limiter as it was up to 1.9.1) and now: how far the sound is
 * bent, how deep and how fast the limiter moves, the loudness reached, the peaks. The table is printed.
 */
class NormalizerCleanTest {
    private val rate = 48_000

    /** The gain and limiter up to 1.9.1, to measure against; with no gain on the song it's still what plays. */
    private class Before(private val rate: Int, private val gain: Float, private val vol: Float = 1f) {
        private var env = 0f
        private val release = 1f - exp(-1f / (0.15f * rate))
        fun next(raw: Float): Float {
            val x = raw * gain * vol
            val a = abs(x)
            env = if (a > env) a else env + (a - env) * release
            val y = if (env > 0.89f) x * (0.89f / env) else x
            return y.coerceIn(-0.99f, 0.99f)
        }
        companion object {
            fun gainFor(target: Float, lufs: Float, peakDb: Float): Float {
                val want = target - lufs
                return if (want <= 0f) want.coerceAtLeast(-24f) else minOf(want, -1f - peakDb + 6f, 20f).coerceAtLeast(0f)
            }
        }
    }

    private fun amp(db: Float) = 10f.pow(db / 20f)
    private fun db(x: Double) = 20 * log10(x + 1e-12)
    private fun peak(x: FloatArray) = x.maxOf { abs(it) }
    private fun lufs(x: FloatArray) = MixTempo.integratedLoudness(x, rate)!! + 3f

    private fun buffer(x: FloatArray, float: Boolean, from: Int = 0, to: Int = x.size, right: Float = 1f): ByteBuffer {
        val b = ByteBuffer.allocateDirect((to - from) * if (float) 8 else 4).order(ByteOrder.nativeOrder())
        for (i in from until to) for (v in listOf(x[i], x[i] * right)) if (float) b.putFloat(v) else b.putShort((v * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        b.flip()
        return b
    }

    private fun processor(float: Boolean, gainDb: Float) = NormalizerProcessor().apply {
        setGainDb(gainDb)
        configure(AudioProcessor.AudioFormat(rate, 2, if (float) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    /** [x] in both channels (the right one times [right]) through the normalizer, [chunk] frames at a time. Both channels, interleaved. */
    private fun both(x: FloatArray, gainDb: Float, float: Boolean = true, chunk: Int = 1024, right: Float = 1f): FloatArray {
        val p = processor(float, gainDb)
        val out = FloatArray(x.size * 2)
        var n = 0
        for (from in x.indices step chunk) {
            p.queueInput(buffer(x, float, from, minOf(x.size, from + chunk), right))
            val o = p.output
            while (o.hasRemaining()) out[n++] = if (float) o.float else o.short / 32767f
        }
        assertEquals("every sample out at once: no delay", out.size, n)
        return out
    }

    private fun now(x: FloatArray, gainDb: Float, float: Boolean = true, chunk: Int = 1024) =
        both(x, gainDb, float, chunk).let { o -> FloatArray(x.size) { o[2 * it] } }

    private fun before(x: FloatArray, gainDb: Float): FloatArray {
        val b = Before(rate, amp(gainDb))
        return FloatArray(x.size) { i -> b.next(x[i]).also { b.next(x[i]) } }
    }

    // --- The songs ---

    private fun signal(seconds: Double, f: (Double, java.util.Random) -> Double): FloatArray {
        val r = java.util.Random(7)
        return FloatArray((seconds * rate).toInt()) { f(it / rate.toDouble(), r).toFloat() }
    }

    private fun scaled(x: FloatArray, peakDb: Float): FloatArray { val k = amp(peakDb) / peak(x); return FloatArray(x.size) { x[it] * k } }

    private fun kick(t: Double, every: Double): Double { val u = t % every; return exp(-u * 14) * sin(2 * PI * (50 * u + 6 * (1 - exp(-u * 40)))) }
    private fun chord(t: Double) = listOf(110.0, 220.0, 277.2, 329.6, 440.0, 880.0, 1318.5).withIndex().sumOf { (k, f) -> sin(2 * PI * f * t + k) / (1 + k * 0.5) }

    /** A loud, dense master, its peaks at full scale. */
    private val dense = scaled(signal(8.0) { t, r -> tanh(0.55 * (0.35 * chord(t) + 1.2 * kick(t, 0.5) + 0.12 * r.nextGaussian())) }, 0f)

    /** A quiet, dynamic recording: struck notes that ring out, now and then a hard one near full scale. */
    private val dynamic = scaled(signal(12.0) { t, r ->
        val u = t % 0.75; val n = (t / 0.75).toInt()
        val f = listOf(98.0, 146.8, 196.0, 246.9)[n % 4]
        (if (n % 4 == 0) 1.0 else 0.35) * exp(-u * 5) * (sin(2 * PI * f * t) + 0.5 * sin(2 * PI * 2 * f * t) + 0.3 * sin(2 * PI * 5 * f * t) + 0.25 * exp(-u * 60) * r.nextGaussian())
    }, -0.5f)

    /** A soft song that ends in a loud passage of 3 s, one held tone at [hz], its peaks at -1 dBFS. */
    private fun held(hz: Double, soft: Int = 1) = signal(soft + 3.0) { t, _ -> if (t < soft) 0.1 * sin(2 * PI * 440 * t) else amp(-1f) * sin(2 * PI * hz * t) }

    /** A soft bass tone (45 Hz) with short hits on top. */
    private val bass = scaled(signal(8.0) { t, r -> 0.25 * sin(2 * PI * 45 * t) + (t % 0.5).let { u -> if (t % 0.5 < 0.02) exp(-u * 150) * (0.8 * sin(2 * PI * 1200 * u) + 0.2 * r.nextGaussian()) else 0.0 } }, -0.5f)

    /** Silence, then the whole band at once. */
    private val jump = scaled(signal(6.0) { t, r -> if (t < 2) 0.0 else 0.5 * chord(t) + kick(t, 0.5) + 0.1 * r.nextGaussian() }, -0.5f)

    // --- What is measured ---

    /** Harmonics of a [hz] tone in the last 2 s of [y], in percent of the tone. */
    private fun thd(y: FloatArray, hz: Double): Double {
        val from = y.size - 2 * rate
        fun part(k: Int): Double {
            var c = 0.0; var s = 0.0
            for (i in 0 until 2 * rate) { val p = 2 * PI * hz * k * i / rate; c += y[from + i] * cos(p); s += y[from + i] * sin(p) }
            return hypot(c, s)
        }
        return 100 * sqrt((2..12).sumOf { part(it).pow(2) }) / part(1)
    }

    /** What of [y] isn't [x] at some volume, looked at 10 ms at a time: how far the sound is bent, in dB under the sound. */
    private fun bent(x: FloatArray, y: FloatArray): Double {
        val w = rate / 100; var e = 0.0; var all = 0.0
        for (b in 0 until x.size / w) {
            var xx = 1e-20; var xy = 0.0; var yy = 0.0
            for (i in b * w until (b + 1) * w) { xx += x[i].toDouble() * x[i]; xy += x[i].toDouble() * y[i]; yy += y[i].toDouble() * y[i] }
            e += maxOf(0.0, yy - xy * xy / xx); all += yy
        }
        return 10 * log10(e / all + 1e-12)
    }

    /** The limiter's own gain (dB) every 5 ms, where there's sound enough to tell it. */
    private fun moves(x: FloatArray, y: FloatArray, gainDb: Float): List<Double> {
        val g = amp(gainDb)
        val w = rate / 200
        return (0 until x.size / w).mapNotNull { b ->
            var i = b * w
            for (k in i until (b + 1) * w) if (abs(x[k]) > abs(x[i])) i = k
            if (abs(x[i]) < 0.01f) null else db(abs(y[i] / (x[i] * g)).toDouble())
        }
    }

    /** The peak between the samples too (4 times oversampled). */
    private fun truePeak(y: FloatArray): Double {
        var most = peak(y).toDouble()
        val taps = (1..3).map { p -> DoubleArray(32) { val d = it - 15 - p / 4.0; sin(PI * d) / (PI * d) * (0.5 + 0.5 * cos(PI * d / 16.5)) } }
        for (i in 16 until y.size - 17) if (abs(y[i]) > 0.6 * most) for (t in taps) {
            var s = 0.0
            for (k in 0 until 32) s += y[i - 15 + k] * t[k]
            most = maxOf(most, abs(s))
        }
        return db(most)
    }

    private class Reading(val gain: Float, val lufs: Float, val bent: Double, val deepest: Double, val perSecond: Double, val peak: Double, val truePeak: Double) {
        override fun toString() = "gain %+5.1f  out %6.1f LUFS  bent %6.1f dB  limiter %4.1f dB, %5.1f dB/s  peak %5.1f  true %5.1f".format(gain, lufs, bent, deepest, perSecond, peak, truePeak)
    }

    private fun read(x: FloatArray, y: FloatArray, gainDb: Float): Reading {
        val m = moves(x, y, gainDb)
        return Reading(gainDb, lufs(y), bent(x, y), -(m.minOrNull() ?: 0.0), m.zipWithNext { a, b -> abs(b - a) }.sum() / (x.size / rate.toDouble()), db(peak(y).toDouble()), truePeak(y))
    }

    @Test fun everySongAtEveryLevel() {
        val songs = mapOf("dense master" to dense, "quiet dynamic" to dynamic, "held 440 Hz tone" to held(440.0, 42), "45 Hz + hits" to bass, "silence, then loud" to jump)
        val worse = mutableListOf<String>()
        for ((name, x) in songs) {
            val own = lufs(x); val top = db(peak(x).toDouble()).toFloat()
            println("[I461] $name: %.1f LUFS, peak %.1f dBFS".format(own, top))
            for ((target, _) in NORMALIZE_TARGETS) {
                val was = Before.gainFor(target.toFloat(), own, top).let { read(x, before(x, it), it) }
                val isNow = NormalizerProcessor.gainFor(target.toFloat(), own, top).let { read(x, now(x, it), it) }
                println("[I461]   %4d before  %s".format(target, was))
                println("[I461]   %4d now     %s".format(target, isNow))
                if (isNow.peak > -0.99) worse += "$name at $target: over the ceiling (${isNow.peak})"
                if (isNow.deepest > 3.1) worse += "$name at $target: the limiter takes ${isNow.deepest} dB"
                if (isNow.bent > minOf(-29.0, was.bent + 1.2)) worse += "$name at $target: bent ${isNow.bent} dB, was ${was.bent}"
                if (isNow.lufs > target + 1f) worse += "$name at $target: too loud (${isNow.lufs})"
            }
        }
        assertTrue(worse.joinToString("\n"), worse.isEmpty())
    }

    /** A low tone the limiter has to hold down comes out as the same tone, not bent (it was 2 % at 40 Hz). */
    @Test fun aHeldToneStaysClean() {
        val worst = listOf(40.0, 50.0, 100.0, 440.0, 1000.0).map { hz ->
            val x = held(hz)
            val by = (1..3).map { over -> thd(now(x, over.toFloat()), hz) to thd(before(x, over.toFloat()), hz) }
            println("[I461] $hz Hz, 1/2/3 dB into the limiter: distortion before ${by.map { "%.3f %%".format(it.second) }}, now ${by.map { "%.3f %%".format(it.first) }}")
            by.maxOf { it.first }
        }
        assertTrue("at most 0.05 % ($worst)", worst.all { it < 0.05 })
    }

    /** Between the hits of the bass song the limiter doesn't flutter: it lets go evenly, and soon enough that no dip is left after a hit. */
    @Test fun itLetsGoEvenly() {
        val x = signal(3.0) { t, _ -> (if (t < 0.5) 1.0 else 0.3) * sin(2 * PI * 45 * t) }
        val m = moves(x, now(x, 2f), 2f)
        val after = m.drop(102)
        assertTrue("only ever up after the loud part", after.zipWithNext().all { (a, b) -> b >= a - 0.02 })
        assertEquals("all the way back 0.35 s later", 0.0, m[170], 0.05)
    }

    // --- The feature off, and what else it touches ---

    @After fun full() { NormalizerProcessor.appVolume = 1f; NormalizerProcessor.fadeVolume = 1f }

    /** No gain on the song (the setting off, or nothing to change): bit for bit what came out up to 1.9.1. */
    @Test fun offIsBitForBitAsBefore() {
        val x = dense.copyOf(rate * 3)
        for (float in listOf(true, false)) {
            fun bytes(b: ByteBuffer) = ByteArray(b.remaining()).also { b.get(it) }
            assertArrayEquals("untouched (float $float)", bytes(buffer(x, float)), processor(float, 0f).run { queueInput(buffer(x, float)); bytes(output) })
            // Prism's own volume just under full, where the old limiter works on full-scale peaks.
            for ((volume, fade) in listOf(0.95f to 1f, 0.5f to 1f, 1f to 0.93f)) {
                NormalizerProcessor.appVolume = volume; NormalizerProcessor.fadeVolume = fade
                val p = processor(float, 0f)
                val got = p.run { queueInput(buffer(x, float)); bytes(output) }
                val glide = 1f - exp(-1f / (0.03f * rate)); var vol = 1f; var env = 0f
                val release = 1f - exp(-1f / (0.15f * rate)); val to = volume * fade
                val inp = buffer(x, float); val want = ByteBuffer.allocate(got.size).order(ByteOrder.nativeOrder())
                var s = 0
                while (inp.hasRemaining()) {
                    if (s++ % 2 == 0) vol += (to - vol) * glide
                    val v = (if (float) inp.float else inp.short / 32768f) * 1f * vol
                    val a = abs(v); env = if (a > env) a else env + (a - env) * release
                    val y = (if (env > 0.89f) v * (0.89f / env) else v).coerceIn(-0.99f, 0.99f)
                    if (float) want.putFloat(y) else want.putShort((y * 32767f).roundToInt().toShort())
                }
                NormalizerProcessor.appVolume = 1f; NormalizerProcessor.fadeVolume = 1f
                assertArrayEquals("Prism's volume $volume, sleep fade $fade (float $float)", want.array(), got)
            }
        }
    }

    /** A song only turned down, its peaks under the ceiling: turned down and nothing else. */
    @Test fun aSongOnlyTurnedDownIsOnlyTurnedDown() {
        val y = now(dense, -6f)
        val g = amp(-6f)
        assertEquals(0f, dense.indices.maxOf { abs(y[it] - dense[it] * g) }, 2e-6f)
    }

    /** 16-bit sound is lifted past full scale inside and limited there, never cut off on the way: a rounding from the float path. */
    @Test fun sixteenBitIsNotCutOffOnTheWay() {
        val x = FloatArray(dynamic.size) { (dynamic[it] * 32767f).roundToInt() / 32768f }
        val f = now(x, 3f); val s = now(dynamic, 3f, float = false)
        assertTrue(x.indices.maxOf { abs(f[it] - s[it]) } <= 1.01f / 32767f)
    }

    /** The size of the pieces it's handed doesn't change the sound, and both sides move together (the image stays put). */
    @Test fun piecesAndSidesDontMatter() {
        assertArrayEquals(now(jump, 3f, chunk = 4096), now(jump, 3f, chunk = 333), 0f)
        val o = both(jump, 3f, right = 0.4f)
        assertEquals("right stays 0.4 of left", 0f, jump.indices.maxOf { abs(o[2 * it + 1] - 0.4f * o[2 * it]) }, 1e-6f)
    }

    /** No step bigger than the music's own when a song starts, changes or is sought to in full swing: the first sample is already held. */
    @Test fun noCrackleAtAJump() {
        val p = processor(true, 3f)
        val x = dense.copyOfRange(rate, 2 * rate)
        p.queueInput(buffer(x, true)); p.output
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        p.queueInput(buffer(x, true))
        val o = p.output; val y = FloatArray(x.size) { o.float.also { o.float } }
        val own = (1 until x.size).maxOf { abs(x[it] - x[it - 1]) } * amp(3f)
        assertTrue((1 until y.size).maxOf { abs(y[it] - y[it - 1]) } <= own)
        assertTrue(peak(y) <= 0.8901f)
    }

    /** With the headphone equalizer before it (peaks the song's figure doesn't know) and the speed changer after it. */
    @Test fun withTheEqualizerAndSpeed() {
        val eq = EqProfile("Test", 0.0, listOf(EqFilter(EqFilter.Type.LOW_SHELF, 105.0, 6.0, 0.7)))
        for (preamp in listOf(0.0, -6.0)) for (float in listOf(true, false)) {
            val e = ParametricEqProcessor().apply { configure(eq.copy(preampDb = preamp), 1f); configure(AudioProcessor.AudioFormat(rate, 2, if (float) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT)); flush(AudioProcessor.StreamMetadata.DEFAULT) }
            e.queueInput(buffer(bass, float))
            val o = e.output; val x = FloatArray(bass.size) { (if (float) o.float.also { o.float } else o.short.also { o.short } / 32767f) }
            val y = now(x, 3f); val was = before(x, 6f)
            println("[I461] equalizer +6 dB bass, preamp $preamp, float $float: into the normalizer at %.1f dBFS; bent before %.1f, now %.1f dB".format(db(peak(x).toDouble()), bent(x, was), bent(x, y)))
            assertTrue(peak(y) <= 0.8901f)
        }
        val sonic = SonicAudioProcessor().apply { setSpeed(1.25f); setPitch(1f); configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT)); flush(AudioProcessor.StreamMetadata.DEFAULT) }
        sonic.queueInput(buffer(now(dynamic, 3f), false)); sonic.queueEndOfStream()
        val o = sonic.output.asShortBuffer(); var most = 0; while (o.hasRemaining()) most = maxOf(most, abs(o.get().toInt()))
        println("[I461] at 1.25x speed the peak is %.2f dBFS".format(db(most / 32767.0)))
        assertTrue("still under full scale at another speed", most < 32767)
    }

    /** Nothing made while it plays (no garbage), and what it costs next to the limiter it replaces. */
    @Test fun whatItCosts() {
        val p = processor(false, 3f)
        val x = buffer(dense, false, 0, 4800)
        val out = ByteBuffer.allocateDirect(4800 * 4).order(ByteOrder.nativeOrder())
        fun nowRun(n: Int) = repeat(n) { x.position(0); p.queueInput(x); p.output }
        val old = Before(rate, amp(3f))
        fun oldRun(n: Int) = repeat(n) { x.position(0); out.clear(); while (x.hasRemaining()) out.putShort((old.next(x.short / 32768f) * 32767f).roundToInt().toShort()) }
        nowRun(400); oldRun(400)
        val threads = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val made = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        fun soFar() = made.invoke(threads, Thread.currentThread().id) as Long
        soFar()
        val a = soFar(); nowRun(600); val bytes = soFar() - a
        fun best(run: (Int) -> Unit) = (1..5).minOf { val t = System.nanoTime(); run(100); System.nanoTime() - t } / 1e6 / 10 // ms for a second of sound
        println("[I461] a second of sound: before %.3f ms, now %.3f ms; %d bytes made over a minute".format(best(::oldRun), best(::nowRun), bytes))
        assertTrue("made $bytes bytes in 600 buffers", bytes < 600 * 16)
    }
}
