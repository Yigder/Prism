package com.prism.music.connect

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException

/** 1.9.2 I269 (#793): a streamed song served as it comes ([streamedBody]), at any place and never mixed with another file. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class StreamedBodyTest {
    private var bytes = webm(100_000)
    private var knowsLength = true
    private var open = 0

    private val factory = DataSource.Factory {
        object : BaseDataSource(true) {
            private var at = 0
            private var closed = true
            override fun open(spec: DataSpec): Long {
                at = spec.position.toInt()
                closed = false
                open++
                return if (knowsLength) bytes.size - spec.position else C.LENGTH_UNSET.toLong()
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at >= bytes.size) return C.RESULT_END_OF_INPUT
                val n = minOf(len, 1_000, bytes.size - at)
                bytes.copyInto(b, off, at, at + n)
                at += n
                return n
            }
            override fun getUri(): Uri? = null
            override fun close() { if (!closed) { closed = true; open-- } }
        }
    }

    private fun webm(size: Int) = ByteArray(size) { (it * 7 % 251).toByte() }.also { byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()).copyInto(it) }

    private fun CastBody.get(from: Long, to: Long) = ByteArrayOutputStream().also { write(from, to, it) }.toByteArray()

    @Test fun itsServedByteForByteFromAnywhere() {
        val body = streamedBody(factory, "song")!!
        assertEquals("audio/webm", body.mime)
        assertEquals(100_000L, body.length)
        assertArrayEquals(bytes, body.get(0, 99_999))
        assertArrayEquals(bytes.copyOfRange(70_000, 80_000), body.get(70_000, 79_999))
        assertEquals("nothing is left open", 0, open)
    }

    /** The song came as another file since (another format, once its link was renewed): an error, not a mix of the two. */
    @Test fun anotherFileIsNeverMixedIn() {
        val body = streamedBody(factory, "song")!!
        bytes = webm(90_000)
        val out = ByteArrayOutputStream()
        assertThrows(IOException::class.java) { body.write(50_000, 60_000, out) }
        assertEquals(0, out.size())
        assertEquals(0, open)
    }

    @Test fun whatIsntOpusOrAacIsLeft() {
        bytes = "ID3 a podcast's MP3".toByteArray()
        assertNull(streamedBody(factory, "song"))
        bytes = ByteArray(4) + "ftypmp42 a video's".toByteArray()
        assertNull(streamedBody(factory, "song"))
        bytes = ByteArray(3)
        assertNull(streamedBody(factory, "song"))
        bytes = webm(5_000)
        knowsLength = false
        assertNull(streamedBody(factory, "song"))
        assertEquals("nothing is left open", 0, open)
    }

    @Test fun aacInAStreamingMp4Is() {
        bytes = ByteArray(4) + "ftypdash".toByteArray() + ByteArray(500)
        assertEquals("audio/mp4", streamedBody(factory, "song")!!.mime)
    }
}
