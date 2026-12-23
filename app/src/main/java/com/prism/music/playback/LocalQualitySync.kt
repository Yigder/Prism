package com.prism.music.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import com.prism.music.data.local.LocalLossless
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * Computes and caches the exact audio time offset (ms) between a song's local Lossless file and its local
 * Dolby Atmos (`audio/eac3-joc` / `audio/eac3` / `audio/ac4`) file, so switching between Dolby Atmos and
 * Lossless lands on the exact same beat even when the two masters have different leading silence or intro padding.
 *
 * Uses multi-band log-energy spectral contrast cross-correlation ([VideoSync.bandFeatures] + [VideoSync.align]),
 * which cancels out the large loudness difference between Dolby Atmos (-18 LUFS) and stereo FLAC (-7 to -10 LUFS).
 *
 * Sign convention: `lagMs = atmosMs - losslessMs`.
 * - Switching Lossless -> Atmos: `targetPos = currentPos + lagMs`
 * - Switching Atmos -> Lossless: `targetPos = currentPos - lagMs`
 */
class LocalQualitySync(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("local_quality_sync", Context.MODE_PRIVATE)
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = ConcurrentHashMap<String, Deferred<Long?>>()

    private val analysis = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "LocalQualitySync")
    }.asCoroutineDispatcher()

    private fun pairKey(lossless: LocalLossless.Track, atmos: LocalLossless.Track): String =
        "${lossless.uri}:${lossless.size}|${atmos.uri}:${atmos.size}"

    /** Cached offset (`atmosMs - losslessMs`) in milliseconds, or null if not yet measured. */
    fun cached(lossless: LocalLossless.Track, atmos: LocalLossless.Track): Long? {
        if (lossless.uri == atmos.uri) return 0L
        val v = prefs.getLong(pairKey(lossless, atmos), Long.MIN_VALUE)
        return v.takeIf { it != Long.MIN_VALUE }
    }

    /** Starts measuring the offset in the background if not already cached or failed. */
    fun prefetch(lossless: LocalLossless.Track, atmos: LocalLossless.Track) {
        if (lossless.uri == atmos.uri) return
        if (cached(lossless, atmos) != null) return
        val k = pairKey(lossless, atmos)
        if (k in failed || inFlight.containsKey(k)) return
        scope.launch { runCatching { lagMs(lossless, atmos) } }
    }

    /**
     * Measures (or recalls) `atmosMs - losslessMs`, or returns null if the two files can't be decoded or aligned
     * with high confidence (caller then switches directly at the current playback position).
     */
    suspend fun lagMs(lossless: LocalLossless.Track, atmos: LocalLossless.Track): Long? {
        cached(lossless, atmos)?.let { return it }
        val k = pairKey(lossless, atmos)
        if (k in failed) return null
        return inFlight.computeIfAbsent(k) {
            scope.async {
                val started = System.nanoTime()
                try {
                    val lag = measure(lossless, atmos)
                    if (lag == null) failed += k
                    else prefs.edit().putLong(k, lag).apply()
                    lag
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "local quality sync failed for ${lossless.title}", e)
                    failed += k
                    null
                } finally {
                    AudioDiagnostics.log("background", "local quality sync for \"${lossless.title}\" finished in ${(System.nanoTime() - started) / 1_000_000} ms")
                    inFlight.remove(k)
                }
            }
        }.await()
    }

    private suspend fun measure(lossless: LocalLossless.Track, atmos: LocalLossless.Track): Long? = coroutineScope {
        val losslessPcm = withContext(analysis) { decodeLocalPcm(lossless.uri, LOSSLESS_SECONDS) } ?: return@coroutineScope null
        ensureActive()
        val extraAtmosSec = ((atmos.durationMs - lossless.durationMs) / 1000L).coerceIn(0L, 60L).toInt()
        val atmosWindowSec = max(ATMOS_SECONDS, LOSSLESS_SECONDS + extraAtmosSec + 25)
        val atmosPcm = withContext(analysis) { decodeLocalPcm(atmos.uri, atmosWindowSec) } ?: return@coroutineScope null
        ensureActive()
        val lag = withContext(analysis) {
            val lBands = VideoSync.bandFeatures(losslessPcm.samples, losslessPcm.rate, losslessPcm.count)
            val aBands = VideoSync.bandFeatures(atmosPcm.samples, atmosPcm.rate, atmosPcm.count)
            val frameMs = (losslessPcm.rate / 100) * 1000.0 / losslessPcm.rate
            VideoSync.align(lBands, aBands, frameMs)
        }
        val maxAllowedLag = max(MAX_LAG_MS, abs(atmos.durationMs - lossless.durationMs) + 10_000L).coerceAtMost(90_000L)
        val kept = lag?.takeIf { abs(it) <= maxAllowedLag }
        Log.i(TAG, "align \"${lossless.title}\": raw=${lag}ms kept=${kept}ms")
        kept
    }

    private class Pcm(val samples: FloatArray, val count: Int, val rate: Int)

    /** Decodes up to [seconds] of a local audio [Uri] into mono ~11-12 kHz PCM using the device's MediaCodec. */
    private fun decodeLocalPcm(uri: Uri, seconds: Int): Pcm? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val dec = createDecoder(mime, fmt)?.also { codec = it } ?: return null
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            var factor = max(1, rate / 11_025)
            var out = FloatArray(seconds * (rate / factor) + 1)
            var count = 0
            val mono = Downmix()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (count < out.size) {
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val size = runCatching { ex.readSampleData(dec.getInputBuffer(i)!!, 0) }.getOrDefault(-1)
                        if (size < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                MixTempo.ease()
                val o = dec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    if (count == 0) {
                        factor = max(1, rate / 11_025)
                        val size = seconds * (rate / factor) + 1
                        if (out.size != size) out = FloatArray(size)
                    }
                } else if (o >= 0) {
                    val buf = dec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val frameBytes = channels * (if (isFloat) 4 else 2)
                    if (frameBytes > 0) {
                        val frames = info.size / frameBytes
                        mono.add(buf, frames, channels, isFloat, factor) { v -> if (count < out.size) out[count++] = v }
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else if (inputDone && o == MediaCodec.INFO_TRY_AGAIN_LATER && count > 0) {
                    break
                }
            }
            val sr = rate / factor
            if (count < sr * MIN_SECONDS) return null
            return Pcm(out, count, sr)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }

    /** Creates and starts a MediaCodec decoder for [mime], falling back from `audio/eac3-joc` to `audio/eac3` if needed. */
    private fun createDecoder(mime: String, format: MediaFormat): MediaCodec? {
        val candidates = buildList {
            add(mime)
            if (mime.equals("audio/eac3-joc", ignoreCase = true)) add("audio/eac3")
        }
        for (m in candidates) {
            val dec = runCatching { MediaCodec.createDecoderByType(m) }.getOrNull() ?: continue
            val ok = runCatching {
                dec.configure(format, null, null, 0)
                dec.start()
            }.isSuccess
            if (ok) return dec
            runCatching { dec.release() }
        }
        return null
    }

    companion object {
        private const val TAG = "LocalQualitySync"
        private const val LOSSLESS_SECONDS = 65
        private const val ATMOS_SECONDS = 80
        private const val MIN_SECONDS = 20
        private const val MAX_LAG_MS = 15_000L

        /** Computes the seek position when switching between Atmos and Lossless with measured [lagMs] (`atmos - lossless`). */
        fun targetPositionMs(
            currentPositionMs: Long,
            fromAtmos: Boolean,
            toAtmos: Boolean,
            lagMs: Long?,
            targetDurationMs: Long = 0L,
        ): Long {
            val delta = when {
                fromAtmos == toAtmos || lagMs == null -> 0L
                toAtmos -> lagMs
                else -> -lagMs
            }
            val raw = (currentPositionMs + delta).coerceAtLeast(0L)
            return if (targetDurationMs > 500L) raw.coerceAtMost(targetDurationMs - 250L) else raw
        }
    }
}
