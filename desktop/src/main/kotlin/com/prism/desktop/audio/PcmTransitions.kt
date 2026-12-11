package com.prism.desktop.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Bounded trailing stereo PCM, retaining only the frames needed for a potential end-of-song overlap. */
internal class PcmTail(private val capacity: Int) {
    init { require(capacity >= 0) }
    private val data = FloatArray(capacity * 2)
    private var head = 0
    var frames = 0
        private set
    fun append(src: FloatArray, count: Int, emit: (FloatArray, Int, Int) -> Unit) {
        require(count in 0..src.size / 2)
        if (capacity == 0) { if (count > 0) emit(src, 0, count); return }
        drain((frames + count - capacity).coerceIn(0, frames), emit)
        val direct = (count - capacity).coerceAtLeast(0)
        if (direct > 0) emit(src, 0, direct)
        val retained = count - direct
        val tail = (head + frames) % capacity
        val first = minOf(retained, capacity - tail)
        src.copyInto(data, tail * 2, direct * 2, (direct + first) * 2)
        src.copyInto(data, 0, (direct + first) * 2, count * 2)
        frames += retained
    }
    fun drain(count: Int = frames, emit: (FloatArray, Int, Int) -> Unit) {
        require(count in 0..frames)
        if (count == 0) return
        val first = minOf(count, capacity - head)
        emit(data, head, first)
        if (first < count) emit(data, 0, count - first)
        head = (head + count) % capacity; frames -= count
    }
    fun read(target: FloatArray, count: Int): Int {
        val n = minOf(count, frames, target.size / 2); var off = 0
        drain(n) { a, start, size -> a.copyInto(target, off * 2, start * 2, (start + size) * 2); off += size }
        return n
    }
}
/** Same equal-power gain law as Prism's CrossfadeCurve; not AutoMix. No allocation per frame. */
internal fun mixEqualPower(outgoing: FloatArray, incoming: FloatArray, frames: Int, offset: Long, total: Long) {
    require(frames in 0..minOf(outgoing.size, incoming.size) / 2 && offset >= 0 && total > 0 && offset + frames <= total)
    for (frame in 0 until frames) {
        val p = if (total == 1L) 1.0 else (offset + frame).toDouble() / (total - 1)
        val a = cos(p * PI / 2).toFloat(); val b = sin(p * PI / 2).toFloat()
        for (channel in 0..1) { val i = frame * 2 + channel; outgoing[i] = (outgoing[i] * a + incoming[i] * b).coerceIn(-1f, 1f) }
    }
}
/** Reuses the original Prism gain curves. The producer, not the realtime callback, mixes PCM. */
internal fun mixCrossfade(outgoing: FloatArray,incoming: FloatArray,frames:Int,offset:Long,total:Long,curve:com.prism.music.data.prefs.CrossfadeCurve) {
    if(curve==com.prism.music.data.prefs.CrossfadeCurve.EQUAL_POWER){mixEqualPower(outgoing,incoming,frames,offset,total);return}
    require(frames in 0..minOf(outgoing.size,incoming.size)/2 && offset>=0 && total>0 && offset+frames<=total)
    for(frame in 0 until frames){
        val p=if(total==1L)1f else ((offset+frame).toDouble()/(total-1)).toFloat()
        val (b,a)=curve.gains(p)
        val i=frame*2;outgoing[i]=(outgoing[i]*a+incoming[i]*b).coerceIn(-1f,1f)
        outgoing[i+1]=(outgoing[i+1]*a+incoming[i+1]*b).coerceIn(-1f,1f)
    }
}
/** Convert the consumed output-frame clock into source seconds, independent of prebuffered frames. */
internal fun sourcePosition(start: Double, frame: Long, boundary: Long, rate: Double, duration: Double, sampleRate: Int = 48000): Double {
    val seconds = start + (frame - boundary).coerceAtLeast(0L) * rate / sampleRate
    return if (duration > 0) seconds.coerceAtMost(duration) else seconds
}
