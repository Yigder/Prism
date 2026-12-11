package com.prism.desktop.audio

/** One independent decoder/DSP/tempo stream. Ownership transfers from the preloader to the output producer. */
internal class TrackPcm(val key: String, val start: Double, val rate: Double, val pitch: Int,
                        source: String?, settings: DspSettings, val stems: DesktopStemPair? = null, private val vocalLevel: () -> Float = {1f}) : AutoCloseable {
    private val stemReader=stems?.open(start,vocalLevel())
    private val decoder=if(stemReader==null)FfmpegDecoder(requireNotNull(source),start)else null
    val duration=stemReader?.duration ?: requireNotNull(decoder).duration
    val title=stems?.title ?: decoder?.title
    val artist=stems?.artist ?: decoder?.artist
    private val raw = FloatArray(FfmpegDecoder.MAX_FRAMES * 2)
    private val changed = FloatArray(4096 * 2)
    private val chain: PrismDspChain
    private val effect: SonicProcessor?
    init {
        try {
            chain = PrismDspChain(key, start, settings)
            effect = if (rate == 1.0 && pitch == 0) null else SonicProcessor(rate, pitch)
        } catch (t: Throwable) { decoder?.close();stemReader?.close();throw t }
    }
    private var inputEnded = false
    private var pending = raw
    private var from = 0
    private var until = 0
    private var prefix = FloatArray(0)
    private var prefixRead = 0
    private var prefixEnd = 0
    val primedFrames get() = prefixEnd - prefixRead
    /** Decode a bounded prefix away from the realtime output producer. */
    fun prime(frames: Int, settings: DspSettings, active: () -> Boolean) {
        prefix = FloatArray(frames.coerceIn(0, 10 * FfmpegDecoder.RATE + 8192) * 2)
        while (active() && prefixEnd < prefix.size / 2) {
            val n = readDecoded(prefix, prefixEnd, minOf(4096, prefix.size / 2 - prefixEnd), settings)
            if (n == 0) break
            prefixEnd += n
        }
    }
    fun read(target: FloatArray, frames: Int, settings: DspSettings): Int {
        require(frames in 0..target.size / 2)
        val fromPrefix = minOf(frames, primedFrames)
        if (fromPrefix > 0) {
            prefix.copyInto(target, 0, prefixRead * 2, (prefixRead + fromPrefix) * 2)
            prefixRead += fromPrefix
            if (prefixRead == prefixEnd) { prefix = FloatArray(0); prefixRead = 0; prefixEnd = 0 }
        }
        return fromPrefix + readDecoded(target, fromPrefix, frames - fromPrefix, settings)
    }
    private fun readDecoded(target: FloatArray, offset: Int, count: Int, settings: DspSettings): Int {
        var copied = 0
        while (copied < count) {
            if (from == until && !refill(settings)) break
            val n = minOf(count - copied, until - from)
            pending.copyInto(target, (offset + copied) * 2, from * 2, (from + n) * 2)
            from += n; copied += n
        }
        return copied
    }
    private fun refill(settings: DspSettings): Boolean {
        from = 0; until = 0
        while (true) {
            if (effect != null) {
                val n = effect.read(changed)
                if (n > 0) { pending = changed; until = n; return true }
            }
            if (inputEnded) return false
            val n = stemReader?.read(raw,vocalLevel()) ?: requireNotNull(decoder).read(raw)
            if (n == 0) { inputEnded = true; effect?.drain(); continue }
            chain.process(raw, n, settings)
            if (effect == null) { pending = raw; until = n; return true }
            effect.queue(raw, n)
        }
    }
    override fun close() { try { effect?.close() } finally { try { decoder?.close() } finally { stemReader?.close() } } }
}
