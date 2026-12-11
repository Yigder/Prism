import com.prism.music.playback.*
import com.prism.music.playback.sing.Fft
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

fun main() {
    val format=PcmFormat(48000,2,PcmFormat.FLOAT)
    val frames=48000
    val samples=FloatArray(frames*2){i->(.2*sin(2*PI*440*(i/2)/48000)).toFloat()}
    fun process(p:DesktopPcmProcessor, data:FloatArray):FloatArray {
        val input=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder())
        data.forEach{input.putFloat(it)};input.flip();p.queueInput(input);check(!input.hasRemaining())
        val out=p.takeOutput();check(out.remaining()==data.size*4)
        return FloatArray(data.size){out.float}
    }
    fun rms(a:FloatArray,from:Int=0)=sqrt((from until a.size).sumOf{a[it].toDouble().pow(2)}/(a.size-from))
    val n=NormalizerProcessor();n.configure(format);n.flush(PcmContext("a"));n.setGainDb(-6f,.01f,"a")
    val normalized=process(n,samples)
    check(abs(rms(normalized,48000)/rms(samples,48000)-10.0.pow(-6.0/20))<.002)
    n.songGainDb={0f};n.flush(PcmContext("b"));check(abs(rms(process(n,samples))/rms(samples)-1)<.002)
    val eq=ParametricEqProcessor();eq.configure(format);eq.flush();eq.configure(EqProfile("fixture",-6.0,emptyList()),1f)
    val corrected=process(eq,samples);check(abs(rms(corrected,48000)/rms(samples,48000)-10.0.pow(-6.0/20))<.002)
    eq.configure(null,1f);check(abs(rms(process(eq,samples),48000)/rms(samples,48000)-1)<.002)
    val original=DoubleArray(4096){sin(2*PI*17*it/4096)+.15*cos(2*PI*99*it/4096)}
    val re=original.copyOf();val im=DoubleArray(re.size);val fft=Fft(re.size);fft.transform(re,im);fft.transform(re,im,true)
    check(re.indices.maxOf{abs(re[it]-original[it])}<1e-9);check(im.maxOf{abs(it)}<1e-9)
    println("PASS: actual PCM normalization, song gain isolation, EQ gain and bypass; FFT round trip (48000 stereo frames per fixture).")
}
