package com.prism.desktop.audio

import kotlin.math.pow

/** All handle operations synchronized with close; callback only reads ring/atomics. */
internal class PcmOutput(deviceId: String = "") : AutoCloseable {
    private var handle=NativeAudio.openSelected(deviceId).also { check(it!=0L){"WASAPI output unavailable"} }
    @Synchronized fun stopped() = handle != 0L && NativeAudio.stopped(handle)
    @Synchronized fun pause(value:Boolean){if(handle!=0L) NativeAudio.pause(handle,value)}
    @Synchronized fun volume(value:Double){if(handle!=0L) NativeAudio.volume(handle,value.toFloat())}
    @Synchronized fun queued()=if(handle!=0L) NativeAudio.queued(handle) else 0L
    @Synchronized fun consumed()=if(handle!=0L) NativeAudio.consumed(handle) else 0L
    @Synchronized fun underruns()=if(handle!=0L) NativeAudio.underruns(handle) else 0L
    @Synchronized fun write(data:FloatArray,offset:Int,frames:Int)=if(handle!=0L) NativeAudio.write(handle,data,offset,frames) else -1
    @Synchronized override fun close(){if(handle!=0L){NativeAudio.close(handle);handle=0}}
}
/** Sonic C (same algorithm family as Media3 Sonic, not the identical Media3 revision). */
internal class SonicProcessor(speed:Double,pitch:Int):AutoCloseable {
    private val handle=NativeAudio.sonicOpen(speed.toFloat(),2.0.pow(pitch/12.0).toFloat()).also{check(it!=0L){"Sonic initialization failed"}}
    fun queue(data:FloatArray,frames:Int){check(NativeAudio.sonicWrite(handle,data,frames)){"Sonic input failed"}}
    fun read(data:FloatArray)=NativeAudio.sonicRead(handle,data).also{check(it>=0){"Sonic output failed"}}
    fun drain(){check(NativeAudio.sonicFlush(handle)){"Sonic drain failed"}}
    override fun close(){NativeAudio.sonicClose(handle)}
}
