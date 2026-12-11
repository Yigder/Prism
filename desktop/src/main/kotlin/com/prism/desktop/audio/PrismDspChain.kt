package com.prism.desktop.audio

import com.prism.music.playback.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class DspSettings(val gainDb:Float=0f,val spatial:Float=0f,val eq:EqProfile?=null)
/** Original float PCM algorithms; one chain per track, before Sonic. Settings update on the producer. */
internal class PrismDspChain(songId:String,position:Double,settings:DspSettings) {
    private val eq=ParametricEqProcessor();private val spatial=SpatialAudioProcessor();private val normalizer=NormalizerProcessor()
    private val processors=listOf(eq,spatial,normalizer)
    private val input=ByteBuffer.allocateDirect(FfmpegDecoder.MAX_FRAMES*8).order(ByteOrder.nativeOrder())
    private var applied=settings
    init {set(settings);val format=PcmFormat(48000,2,PcmFormat.FLOAT);processors.forEach{it.configure(format);it.flush(PcmContext(songId,(position*1e6).toLong()))}}
    private fun set(s:DspSettings){eq.configure(s.eq,1f);spatial.configure(s.spatial>0,s.spatial);normalizer.setGainDb(s.gainDb)}
    fun process(samples:FloatArray,frames:Int,settings:DspSettings){
        if(settings!=applied){set(settings);applied=settings}
        input.clear();input.asFloatBuffer().put(samples,0,frames*2);input.limit(frames*8)
        var out=input
        for(p in processors){p.queueInput(out);out=p.takeOutput()}
        check(out.remaining()==frames*8){"DSP frame count changed"};out.asFloatBuffer().get(samples,0,frames*2)
    }
}
