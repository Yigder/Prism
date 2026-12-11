package com.prism.music.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

/** Actual desktop PCM lifecycle; no fake Android/Media3 classes. */
data class PcmFormat(val sampleRate:Int,val channelCount:Int,val encoding:Int){
    companion object { const val PCM16=2;const val FLOAT=4;val NOT_SET=PcmFormat(-1,-1,-1) }
}
data class PcmContext(val songId:String?,val positionOffsetUs:Long=TIME_UNSET){
    val periodUid:Any? get()=songId
    companion object {const val TIME_UNSET=Long.MIN_VALUE+1}
}
abstract class DesktopPcmProcessor {
    protected var inputAudioFormat=PcmFormat.NOT_SET; private set
    private var pending=PcmFormat.NOT_SET
    private var buffer=ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private val empty=ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var output=empty
    private var ended=false
    fun configure(format:PcmFormat):PcmFormat {val result=onConfigure(format);require(result!=PcmFormat.NOT_SET);pending=format;return result}
    fun flush(context:PcmContext=PcmContext(null)){inputAudioFormat=pending;output=empty;ended=false;onFlush(context)}
    abstract fun queueInput(inputBuffer:ByteBuffer)
    protected fun replaceOutputBuffer(size:Int):ByteBuffer { require(size>=0);if(buffer.capacity()<size) buffer=ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());buffer.clear();output=buffer;return buffer }
    fun takeOutput():ByteBuffer=output.also{output=empty}
    fun drain(){if(!ended){ended=true;onQueueEndOfStream()}}
    fun isEnded()=ended&&!output.hasRemaining()
    fun reset(){output=empty;buffer=empty;inputAudioFormat=PcmFormat.NOT_SET;pending=PcmFormat.NOT_SET;ended=false;onReset()}
    protected open fun onConfigure(inputAudioFormat:PcmFormat)=inputAudioFormat
    protected open fun onFlush(context:PcmContext){onFlush()}
    protected open fun onFlush(){}
    protected open fun onReset(){}
    protected open fun onQueueEndOfStream(){}
}
/** Real worker-side counters; off the realtime native callback. */
object AudioDiagnostics {
    @Volatile var enabled=false
    data class Metric(val calls:LongAdder=LongAdder(),val frames:LongAdder=LongAdder(),val nanos:LongAdder=LongAdder())
    private val metrics=ConcurrentHashMap<String,Metric>()
    fun processed(name:String,start:Long,frames:Int,rate:Int){if(rate>0){val m=metrics.computeIfAbsent(name){Metric()};m.calls.increment();m.frames.add(frames.toLong());m.nanos.add(System.nanoTime()-start)}}
    fun snapshot()=metrics.mapValues{(_,m)->Triple(m.calls.sum(),m.frames.sum(),m.nanos.sum())}
}
