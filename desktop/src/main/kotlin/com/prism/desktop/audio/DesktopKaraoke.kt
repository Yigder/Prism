package com.prism.desktop.audio

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.prism.desktop.DesktopCatalog
import com.prism.music.playback.sing.Resampler
import com.prism.music.playback.sing.Spleeter
import com.prism.music.playback.sing.StemStore
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Optional original Prism Spleeter model, downloaded and checked before installation. */
internal class DesktopSingModels(private val root:File) {
    companion object {
        const val URL="https://github.com/Yigder/Prism/releases/download/models-v1/sing-spleeter-2stems-fp16.zip"
        const val SHA="58d3320c8161d28d70e28b0cb10d05ff5c15a5c806a3581fb720a52c41cfccb1"
        const val SIZE=36_366_462L
        private val names=listOf("vocals.fp16.onnx","accompaniment.fp16.onnx")
        private fun digest(file:File):String {
            val md=MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input->val bytes=ByteArray(65536);while(true){val n=input.read(bytes);if(n<0)break;md.update(bytes,0,n)} }
            return md.digest().joinToString(""){"%02x".format(it)}
        }
    }
    private val gate=Mutex()
    private val http=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(10,TimeUnit.MINUTES).build()
    suspend fun prepare(progress:(String,Float)->Unit):List<File> = gate.withLock {withContext(Dispatchers.IO){
        check(root.isDirectory||root.mkdirs()||root.isDirectory)
        val zip=File(root,"spleeter.zip")
        if(!zip.isFile||zip.length()!=SIZE||digest(zip)!=SHA){
            val part=File.createTempFile("spleeter-",".part",root)
            try {
                http.newCall(Request.Builder().url(URL).build()).execute().use{r->
                    check(r.isSuccessful){"Model download failed"}
                    r.body.byteStream().use{input->part.outputStream().buffered().use{out->
                        val buf=ByteArray(65536);var total=0L
                        while(true){currentCoroutineContext().ensureActive();val n=input.read(buf);if(n<0)break;total+=n;require(total<=SIZE);out.write(buf,0,n);progress("Downloading model",total.toFloat()/SIZE)}
                        require(total==SIZE)
                    }}
                }
                require(digest(part)==SHA){"Model checksum mismatch"}
                Files.move(part.toPath(),zip.toPath(),StandardCopyOption.REPLACE_EXISTING)
            }finally{part.delete()}
        }
        // Extract only the two pinned models, even if a zip contains other paths. Validate each against its zip CRC.
        val files=names.map{File(root,it)}
        ZipFile(zip).use { archive ->
            for(file in files){
                currentCoroutineContext().ensureActive()
                val entry=archive.entries().asSequence().filter{!it.isDirectory&&it.name.substringAfterLast('/')==file.name}.single()
                require(entry.size in 1L..64_000_000L)
                val part=File.createTempFile("onnx-",".part",root)
                try {
                    val crc=java.util.zip.CRC32();var written=0L
                    archive.getInputStream(entry).use{input->part.outputStream().buffered().use{out->
                        val buf=ByteArray(65536);while(true){currentCoroutineContext().ensureActive();val n=input.read(buf);if(n<0)break;written+=n;require(written<=entry.size);crc.update(buf,0,n);out.write(buf,0,n)}
                    }}
                    require(written==entry.size&&crc.value==entry.crc)
                    if(!file.isFile||file.length()!=written||digest(file)!=digest(part))Files.move(part.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING)
                }finally{part.delete()}
            }
        }
        files
    }}
}

/** A song's exact decoded mix and its aligned vocal PCM, prepared from the same decoder instance.
 * Using the cached mix while Sing is enabled avoids assuming that a later remote decode aligns.
 */
internal data class DesktopStemPair(val key:String,val folder:File,val frames:Long,val title:String?,val artist:String?) {
    fun open(start:Double,level:Float):DesktopStemReader=DesktopStemReader(this,start,level)
}
internal class DesktopStemReader(pair:DesktopStemPair,start:Double,level:Float):AutoCloseable {
    private val mix=RandomAccessFile(File(pair.folder,"mix.f32"),"r")
    private val stems=try{requireNotNull(StemStore(pair.folder).reader("voice"))}catch(t:Throwable){mix.close();throw t}
    private val total=pair.frames
    private var at=(start*FfmpegDecoder.RATE).roundToLong().coerceIn(0,total)
    private val blend=DesktopStemMix(FfmpegDecoder.RATE,level)
    private var bytes=ByteArray(0)
    private var voice=FloatArray(0)
    val duration=total.toDouble()/FfmpegDecoder.RATE
    init {try{require(stems.meta.complete&&stems.meta.rate==FfmpegDecoder.RATE&&stems.meta.totalFrames==total&&mix.length()==total*8);mix.seek(at*8)}catch(t:Throwable){close();throw t}}
    fun read(out:FloatArray,level:Float):Int {
        val frames=minOf(total-at,out.size.toLong()/2).toInt();if(frames<=0)return 0
        val n=frames*8;if(bytes.size<n)bytes=ByteArray(n);if(voice.size<frames*2)voice=FloatArray(frames*2)
        mix.readFully(bytes,0,n)
        ByteBuffer.wrap(bytes,0,n).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out,0,frames*2)
        check(stems.read(at,frames,voice)==frames){"Incomplete vocal cache"}
        blend.apply(out,voice,frames,level);at+=frames;return frames
    }
    override fun close(){try{stems.close()}finally{mix.close()}}
}

/** Original two-network separation plus original sinc resampler and original StemStore. No GPU assumption.
 * Entirely off the UI/audio producer threads. A completed pair is published atomically, cancellation removes partials.
 */
internal class DesktopKaraoke(private val root:File,private val catalog:DesktopCatalog) {
    private val gate=Mutex()
    private val models=DesktopSingModels(File(root,"models"))
    private fun identifier(key:String):String {
        val local=File(key)
        val identity=if(DesktopCatalog.isOnline(key))key else "$key|${local.length()}|${local.lastModified()}"
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString(""){"%02x".format(it)}
    }
    private fun cached(key:String,folder:File):DesktopStemPair?=runCatching {
        val meta=StemStore(folder).meta("voice")?:return@runCatching null
        val mix=File(folder,"mix.f32");val voice=StemStore(folder).pcm("voice")
        if(!meta.complete||meta.method!="FULL"||meta.rate!=FfmpegDecoder.RATE||meta.from!=0L||meta.totalFrames<=0||mix.length()!=meta.totalFrames*8||voice.length()!=meta.totalFrames*4)return@runCatching null
        val tags=Properties().apply{File(folder,"track.properties").inputStream().use{load(it)}}
        folder.setLastModified(System.currentTimeMillis());DesktopStemPair(key,folder,meta.totalFrames,tags.getProperty("title"),tags.getProperty("artist"))
    }.getOrNull()
    suspend fun prepare(key:String,progress:(String,Float)->Unit):DesktopStemPair=gate.withLock {withContext(Dispatchers.IO){
        val dir=File(root,"pairs");check(dir.isDirectory||dir.mkdirs()||dir.isDirectory)
        val destination=File(dir,identifier(key))
        cached(key,destination)?.let{return@withContext it}
        val files=models.prepare(progress)
        progress("Starting neural separation (CPU)",0f)
        val source=if(DesktopCatalog.isOnline(key))catalog.resolve(key)else File(key).also{require(it.isFile)}.absolutePath
        val part=Files.createTempDirectory(dir.toPath(),"partial-").toFile()
        var frames=0L;var vocalFrames=0L
        try {
            val env=OrtEnvironment.getEnvironment()
            // Disable telemetry when supported by this ONNX Java runtime; never log a source URL.
            runCatching{env.javaClass.methods.firstOrNull{it.name=="setTelemetry"&&it.parameterCount==1}?.invoke(env,false)}
            fun options()=OrtSession.SessionOptions().apply{setIntraOpNumThreads(minOf(4,Runtime.getRuntime().availableProcessors()).coerceAtLeast(1));setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)}
            val store=StemStore(part)
            FfmpegDecoder(source).use { decoder ->
                val estimated=(decoder.duration*FfmpegDecoder.RATE).roundToLong().coerceAtLeast(0)
                // Explicit safety bound; do not consume unlimited disk for a live/unknown stream.
                val maxFrames=FfmpegDecoder.RATE*60L*45
                require(estimated<=maxFrames){"Track exceeds the 45-minute neural cache limit"}
                require(part.usableSpace>maxOf(64L*1024*1024,estimated*12+16L*1024*1024)){"Not enough disk space for stems"}
                Properties().apply{decoder.title?.let{setProperty("title",it)};decoder.artist?.let{setProperty("artist",it)}}.also{tags->File(part,"track.properties").outputStream().use{tags.store(it,null)}}
                options().use{vopt->env.createSession(files[0].absolutePath,vopt).use{vocals->
                    options().use{aopt->env.createSession(files[1].absolutePath,aopt).use{backing->
                        val separator=Spleeter(env,vocals,backing)
                        val toModel=Resampler(2,FfmpegDecoder.RATE,Spleeter.RATE)
                        val fromModel=Resampler(2,Spleeter.RATE,FfmpegDecoder.RATE)
                        val pcm=FloatArray(FfmpegDecoder.MAX_FRAMES*2)
                        val rawBytes=ByteBuffer.allocate(pcm.size*4).order(ByteOrder.LITTLE_ENDIAN)
                        File(part,"mix.f32").outputStream().buffered().use{mixOut->store.pcm("voice").outputStream().buffered().use{vocalOut->
                            fun writeVoice(v:FloatArray){
                                require(v.size%2==0)
                                val data=ByteBuffer.allocate(v.size*2).order(ByteOrder.LITTLE_ENDIAN)
                                v.forEach{sample->require(sample.isFinite());data.putShort((sample.coerceIn(-1f,32767f/32768f)*32768).roundToInt().toShort())}
                                vocalOut.write(data.array());vocalFrames+=v.size/2
                            }
                            while(true){
                                currentCoroutineContext().ensureActive();val n=decoder.read(pcm);if(n==0)break
                                frames+=n;require(frames<=maxFrames);require(part.usableSpace>32L*1024*1024)
                                rawBytes.clear();rawBytes.asFloatBuffer().put(pcm,0,n*2);mixOut.write(rawBytes.array(),0,n*8)
                                writeVoice(fromModel.push(separator.feed(toModel.push(pcm.copyOf(n*2)))))
                                progress("Separating vocals",if(estimated>0)(frames.toFloat()/estimated).coerceIn(0f,.99f)else 0f)
                            }
                            writeVoice(fromModel.push(separator.feed(toModel.finish())))
                            writeVoice(fromModel.push(separator.finish()));writeVoice(fromModel.finish())
                        }}
                    }}
                }}
            }
            currentCoroutineContext().ensureActive()
            require(frames>0&&kotlin.math.abs(frames-vocalFrames)<=4L){"Stem alignment length mismatch"}
            // Rational resampling can differ by a frame at the end. Do not shift the timeline.
            RandomAccessFile(store.pcm("voice"),"rw").use{it.setLength(frames*4)}
            store.writeMeta("voice",StemStore.Meta(FfmpegDecoder.RATE,frames,complete=true,method="FULL"))
            if(destination.exists())check(destination.deleteRecursively())
            try{Files.move(part.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE)}catch(_:java.nio.file.AtomicMoveNotSupportedException){Files.move(part.toPath(),destination.toPath())}
            progress("Neural stems ready",1f)
            requireNotNull(cached(key,destination))
        }finally{if(part.exists())part.deleteRecursively()}
    }}
}
