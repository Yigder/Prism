package com.prism.music.ui.player

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Android's own encoder: H.264 in an MP4, no sound track. The pictures go to it through a Surface, each with its time. */
internal class CodecLyricVideoEncoder : LyricVideoEncoder {
    private var codec: MediaCodec? = null
    private var input: Surface? = null
    private var glass: Glass? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var lastUs = -1L
    private val info = MediaCodec.BufferInfo()

    override fun start(file: File, width: Int, height: Int, fps: Int) {
        var why: Exception? = null
        // Each encoder that says it can, first with the colors named, then without: some refuse a key they don't know.
        for (choice in encoders(width, height)) for (named in listOf(true, false)) {
            if (codec != null) break
            try {
                open(choice, fps, named)
            } catch (e: Exception) {
                why = e
                releaseCodec()
            }
        }
        if (codec == null) throw IllegalStateException("no encoder for $width x $height", why)
        muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun open(choice: Choice, fps: Int, named: Boolean) {
        val format = MediaFormat.createVideoFormat(TYPE, choice.width, choice.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, choice.bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (named) {
                // Not real time: whatever is playing comes first.
                setInteger(MediaFormat.KEY_PRIORITY, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
        }
        val opened = MediaCodec.createByCodecName(choice.name)
        codec = opened
        opened.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = opened.createInputSurface()
        input = surface
        opened.start()
        val made = Glass(choice.width, choice.height)
        glass = made
        made.open(surface)
    }

    override fun frame(picture: Bitmap, timeUs: Long) {
        drain(end = false)
        glass!!.show(picture, timeUs * 1000)
    }

    override fun finish() {
        codec!!.signalEndOfInputStream()
        drain(end = true)
        muxer!!.stop()
    }

    /** Moves what the encoder has ready into the file; at the [end], everything that is still to come. */
    private fun drain(end: Boolean) {
        val codec = codec!!
        val muxer = muxer!!
        var heard = SystemClock.elapsedRealtime()
        while (true) {
            val i = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!end) return
                check(SystemClock.elapsedRealtime() - heard < STUCK_MS) { "the encoder stopped answering" }
                continue
            }
            heard = SystemClock.elapsedRealtime()
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                check(track < 0) { "the encoder changed its format halfway" }
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (i >= 0) {
                val data = codec.getOutputBuffer(i)
                // The codec's own setup is already in the format the track was made from.
                if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    check(track >= 0) { "a picture before the format" }
                    data.position(info.offset)
                    data.limit(info.offset + info.size)
                    info.presentationTimeUs = maxOf(info.presentationTimeUs, lastUs + 1)
                    lastUs = info.presentationTimeUs
                    muxer.writeSampleData(track, data, info)
                }
                codec.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    override fun release() {
        releaseCodec()
        // Not stopped yet when it was canceled or failed: it then stops itself, which may complain about a file cut short.
        runCatching { muxer?.release() }
        muxer = null
    }

    private fun releaseCodec() {
        runCatching { glass?.release() }
        glass = null
        runCatching { input?.release() }
        input = null
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
    }

    private class Choice(val name: String, val width: Int, val height: Int, val bitRate: Int)

    /** This phone's H.264 encoders that take pictures from a Surface, the chip's own before the slower ones in software. */
    private fun encoders(width: Int, height: Int): List<Choice> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(TYPE, ignoreCase = true) } }
            .sortedBy { if (inSoftware(it)) 1 else 0 }
            .mapNotNull { codec ->
                runCatching {
                    val can = codec.getCapabilitiesForType(TYPE)
                    val video = can.videoCapabilities ?: return@runCatching null
                    val size = videoSize(width, height, video.widthAlignment, video.heightAlignment, video::isSizeSupported)
                    if (size == null || MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface !in can.colorFormats) null
                    else Choice(codec.name, size.first, size.second, video.bitrateRange.clamp(BIT_RATE))
                }.getOrNull()
            }

    private fun inSoftware(codec: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) !codec.isHardwareAccelerated
        else codec.name.startsWith("OMX.google.") || codec.name.startsWith("c2.android.")

    private companion object {
        const val TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
        const val BIT_RATE = 4_000_000
        const val STUCK_MS = 5_000L
    }
}

/**
 * The size to make a [width] x [height] video in: that one, or else the nearest smaller one of the same shape that is
 * [supported], each side a multiple of what the encoder asks for. Null when even half the size isn't.
 */
internal fun videoSize(width: Int, height: Int, alignWidth: Int, alignHeight: Int, supported: (Int, Int) -> Boolean): Pair<Int, Int>? {
    // Both sides even in any case: H.264 stores color for two pixels at a time.
    fun aligned(side: Int, by: Int): Int { val step = if (by % 2 == 0) maxOf(by, 2) else by * 2; return side / step * step }
    for (part in listOf(1f, 0.75f, 0.5f)) {
        val w = aligned((width * part).toInt(), alignWidth)
        val h = aligned((height * part).toInt(), alignHeight)
        if (w > 0 && h > 0 && supported(w, h)) return w to h
    }
    return null
}

/** The encoder's Surface, drawn on with OpenGL: the only way to give each picture its own time in the video. */
private class Glass(private val width: Int, private val height: Int) {
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var window = EGL14.EGL_NO_SURFACE
    private var sized = false

    fun open(surface: Surface) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            display = EGL14.EGL_NO_DISPLAY
            fail("eglInitialize")
        }
        val configs = arrayOfNulls<EGLConfig>(1)
        val found = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) || found[0] == 0) fail("eglChooseConfig")
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) fail("eglCreateContext")
        window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (window == EGL14.EGL_NO_SURFACE) fail("eglCreateWindowSurface")
        if (!EGL14.eglMakeCurrent(display, window, window, context)) fail("eglMakeCurrent")
        prepare()
    }

    /** One picture over the whole Surface: a program that copies it, its four corners, and the texture it is put in. */
    private fun prepare() {
        val program = GLES20.glCreateProgram()
        for ((kind, code) in listOf(GLES20.GL_VERTEX_SHADER to CORNERS, GLES20.GL_FRAGMENT_SHADER to COPY)) {
            val shader = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
        }
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == GLES20.GL_TRUE) { "the drawing program: ${GLES20.glGetProgramInfoLog(program)}" }
        GLES20.glUseProgram(program)
        // x, y on the Surface (up is +1), then x, y in the picture (its first row is its top).
        val corners = floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)
        val data = ByteBuffer.allocateDirect(corners.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(corners)
        val buffer = IntArray(1)
        GLES20.glGenBuffers(1, buffer, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer[0])
        data.position(0)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, corners.size * 4, data, GLES20.GL_STATIC_DRAW)
        for ((name, at) in listOf("place" to 0, "spot" to 8)) {
            val slot = GLES20.glGetAttribLocation(program, name)
            GLES20.glEnableVertexAttribArray(slot)
            GLES20.glVertexAttribPointer(slot, 2, GLES20.GL_FLOAT, false, 16, at)
        }
        val texture = IntArray(1)
        GLES20.glGenTextures(1, texture, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
        // The picture's sides aren't powers of two: OpenGL ES 2 wants these four then.
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glViewport(0, 0, width, height)
    }

    fun show(picture: Bitmap, timeNs: Long) {
        if (sized) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, picture) else GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0)
        sized = true
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        val error = GLES20.glGetError()
        check(error == GLES20.GL_NO_ERROR) { "drawing a picture: $error" }
        EGLExt.eglPresentationTimeANDROID(display, window, timeNs)
        if (!EGL14.eglSwapBuffers(display, window)) fail("eglSwapBuffers")
    }

    /** The context's texture, buffer and program go with it. */
    fun release() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun fail(what: String): Nothing = throw IllegalStateException("$what: ${EGL14.eglGetError()}")

    private companion object {
        const val CORNERS = "attribute vec2 place; attribute vec2 spot; varying vec2 at; void main() { at = spot; gl_Position = vec4(place, 0.0, 1.0); }"
        // Full precision where there is any: with half of it a picture this tall lands between its own pixels.
        const val COPY = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\nvarying vec2 at; uniform sampler2D picture; void main() { gl_FragColor = vec4(texture2D(picture, at).rgb, 1.0); }"
    }
}
