package com.prism.music.data.local

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Lightweight, header-only metadata reader for local audio files (FLAC, MP4/M4A/Dolby Atmos,
 * MP3/ID3v2, Ogg/Opus, WAV/AIFF).
 *
 * Android's MediaStore and MediaMetadataRetriever do not expose ISRC or album Barcode/UPC/EAN tags,
 * and Samsung's MediaScanner occasionally fails to index tags on E-AC-3 JOC (.m4a/.ec3) Atmos files.
 * This reader seeks past audio payloads (`mdat`, FLAC `PICTURE`, MP4 `covr`, WAV `data`) in O(1)
 * using a seekable file descriptor so scanning a large library stays fast and uses minimal memory.
 */
object AudioTagReader {
    data class AudioTags(
        val isrc: String = "",
        val barcode: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val trackNumber: Int = 0,
        val discNumber: Int = 0,
        val bitDepth: Int = 0,
        val sampleRate: Int = 0,
    ) {
        val isEmpty: Boolean
            get() = isrc.isEmpty() && barcode.isEmpty() && title.isEmpty() &&
                artist.isEmpty() && album.isEmpty() && trackNumber == 0 && discNumber == 0 &&
                bitDepth == 0 && sampleRate == 0

        /** Compact single-line serialization for SharedPreferences caching. */
        fun encode(): String {
            fun esc(s: String) = s.replace("\t", " ").replace("\n", " ").replace("\r", " ")
            return listOf(
                esc(isrc),
                esc(barcode),
                esc(title),
                esc(artist),
                esc(album),
                trackNumber.toString(),
                discNumber.toString(),
                bitDepth.toString(),
                sampleRate.toString(),
            ).joinToString("\t")
        }

        companion object {
            val EMPTY = AudioTags()

            fun decode(raw: String): AudioTags {
                if (raw.isEmpty()) return EMPTY
                val p = raw.split('\t')
                return AudioTags(
                    isrc = p.getOrElse(0) { "" },
                    barcode = p.getOrElse(1) { "" },
                    title = p.getOrElse(2) { "" },
                    artist = p.getOrElse(3) { "" },
                    album = p.getOrElse(4) { "" },
                    trackNumber = p.getOrElse(5) { "0" }.toIntOrNull() ?: 0,
                    discNumber = p.getOrElse(6) { "0" }.toIntOrNull() ?: 0,
                    bitDepth = p.getOrElse(7) { "0" }.toIntOrNull() ?: 0,
                    sampleRate = p.getOrElse(8) { "0" }.toIntOrNull() ?: 0,
                )
            }
        }
    }

    /** Reads embedded tags from a content or file [uri]. Never throws. */
    fun read(context: Context, uri: Uri): AudioTags = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { fis ->
                val ch = fis.channel
                if (ch.size() > 0L) {
                    return@runCatching parse(ChannelSource(ch))
                }
            }
        }
        // Fallback for non-seekable streams: read up to 512 KB of leading header.
        context.contentResolver.openInputStream(uri)?.use { ins ->
            val buf = readUpTo(ins, MAX_STREAM_FALLBACK_BYTES)
            if (buf.isNotEmpty()) parse(ByteArraySource(buf)) else AudioTags.EMPTY
        } ?: AudioTags.EMPTY
    }.getOrDefault(AudioTags.EMPTY)

    /** Reads embedded tags directly from a [File]. */
    fun read(file: File): AudioTags = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            parse(ChannelSource(raf.channel))
        }
    }.getOrDefault(AudioTags.EMPTY)

    /** Reads embedded tags from an in-memory byte array (used by unit tests and stream fallback). */
    fun read(bytes: ByteArray): AudioTags = runCatching {
        parse(ByteArraySource(bytes))
    }.getOrDefault(AudioTags.EMPTY)

    // ------------------------------------------------------------------ Tag normalization

    private val ISRC_PATTERN = Regex(
        "(?:^|[^A-Za-z0-9])([A-Za-z]{2})[- ]?([A-Za-z0-9]{3})[- ]?(\\d{2})[- ]?(\\d{5})(?:$|[^A-Za-z0-9])",
    )
    private val ISRC_STRICT = Regex("^[A-Z]{2}[A-Z0-9]{3}\\d{7}$")

    /**
     * Normalizes an ISRC string (e.g. `"US-S1Z-99-00001"` or Apple's `"SonyMusic:isrc:USSM12345678"`)
     * to canonical 12-character uppercase form (`"USS1Z9900001"`), or `""` if not a valid ISRC.
     */
    fun normalizeIsrc(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        ISRC_PATTERN.find(trimmed)?.let { m ->
            val candidate = (m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + m.groupValues[4]).uppercase()
            if (ISRC_STRICT.matches(candidate)) return candidate
        }
        val compact = trimmed.filter { it.isLetterOrDigit() }.uppercase()
        return if (compact.length == 12 && ISRC_STRICT.matches(compact)) compact else ""
    }

    private val BARCODE_TOKEN = Regex("[\\d][\\d\\- ]{6,20}\\d")

    /**
     * Normalizes an album Barcode / UPC / EAN / GTIN string so UPC-12 (`602508420979`),
     * EAN-13 (`0602508420979`), and GTIN-14 (`00602508420979`) all match identically.
     */
    fun normalizeBarcode(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val candidate = BARCODE_TOKEN.findAll(trimmed)
            .map { it.value.filter(Char::isDigit) }
            .firstOrNull { it.length in 8..18 }
            ?: trimmed.filter(Char::isDigit).takeIf { it.length in 8..18 }
            ?: return ""
        val stripped = candidate.trimStart('0')
        return if (stripped.length >= 7) stripped else ""
    }

    private fun parseIndex(raw: String): Int =
        raw.trim().takeWhile(Char::isDigit).toIntOrNull()?.coerceIn(0, 999) ?: 0

    // ------------------------------------------------------------------ Seekable source

    private interface SeekableSource {
        val size: Long
        fun readAt(pos: Long, buf: ByteArray, offset: Int = 0, len: Int = buf.size - offset): Int
    }

    private class ChannelSource(private val ch: FileChannel) : SeekableSource {
        override val size: Long = ch.size()
        override fun readAt(pos: Long, buf: ByteArray, offset: Int, len: Int): Int {
            if (pos < 0L || pos >= size || len <= 0) return 0
            val toRead = minOf(len.toLong(), size - pos).toInt()
            val bb = ByteBuffer.wrap(buf, offset, toRead)
            var total = 0
            var curPos = pos
            while (total < toRead) {
                val n = ch.read(bb, curPos)
                if (n <= 0) break
                total += n
                curPos += n
            }
            return total
        }
    }

    private class ByteArraySource(private val data: ByteArray) : SeekableSource {
        override val size: Long = data.size.toLong()
        override fun readAt(pos: Long, buf: ByteArray, offset: Int, len: Int): Int {
            if (pos < 0L || pos >= size || len <= 0) return 0
            val toRead = minOf(len.toLong(), size - pos).toInt()
            System.arraycopy(data, pos.toInt(), buf, offset, toRead)
            return toRead
        }
    }

    private class Builder {
        var isrc: String = ""
        var barcode: String = ""
        var title: String = ""
        var artist: String = ""
        var albumArtist: String = ""
        var album: String = ""
        var trackNumber: Int = 0
        var discNumber: Int = 0
        var bitDepth: Int = 0
        var sampleRate: Int = 0

        fun addIsrc(v: String) {
            if (isrc.isEmpty()) normalizeIsrc(v).takeIf { it.isNotEmpty() }?.let { isrc = it }
        }

        fun addBarcode(v: String) {
            if (barcode.isEmpty()) normalizeBarcode(v).takeIf { it.isNotEmpty() }?.let { barcode = it }
        }

        fun addTitle(v: String) {
            val s = v.trim()
            if (title.isEmpty() && s.isNotEmpty()) title = s
        }

        fun addArtist(v: String) {
            val s = v.trim()
            if (artist.isEmpty() && s.isNotEmpty()) artist = s
        }

        fun addAlbumArtist(v: String) {
            val s = v.trim()
            if (albumArtist.isEmpty() && s.isNotEmpty()) albumArtist = s
        }

        fun addAlbum(v: String) {
            val s = v.trim()
            if (album.isEmpty() && s.isNotEmpty()) album = s
        }

        fun addTrack(n: Int) {
            if (trackNumber == 0 && n in 1..999) trackNumber = n
        }

        fun addDisc(n: Int) {
            if (discNumber == 0 && n in 1..99) discNumber = n
        }

        fun addBitDepth(n: Int) {
            if (bitDepth == 0 && n in 8..64) bitDepth = n
        }

        fun addSampleRate(n: Int) {
            if (sampleRate == 0 && n in 8_000..768_000) sampleRate = n
        }

        fun build(): AudioTags = AudioTags(
            isrc = isrc,
            barcode = barcode,
            title = title,
            artist = artist.ifEmpty { albumArtist },
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            bitDepth = bitDepth,
            sampleRate = sampleRate,
        )
    }

    // ------------------------------------------------------------------ Dispatch

    private fun parse(src: SeekableSource): AudioTags {
        if (src.size < 12L) return AudioTags.EMPTY
        val head = ByteArray(16)
        val n = src.readAt(0L, head)
        if (n < 12) return AudioTags.EMPTY
        val out = Builder()

        var offset = 0L
        // ID3v2 header at start of file (MP3, raw AAC/EC3 with ID3, or FLAC with prepended ID3v2).
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            offset = parseId3v2(src, 0L, out)
            if (offset in 10L until src.size - 4L) {
                val after = ByteArray(4)
                if (src.readAt(offset, after) == 4 &&
                    after[0] == 'f'.code.toByte() && after[1] == 'L'.code.toByte() &&
                    after[2] == 'a'.code.toByte() && after[3] == 'C'.code.toByte()
                ) {
                    parseFlac(src, offset, out)
                }
            }
            return out.build()
        }

        // FLAC stream
        if (head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
            head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()
        ) {
            parseFlac(src, 0L, out)
            return out.build()
        }

        // MP4 / M4A / QuickTime ISO BMFF container (ALAC, Dolby Atmos E-AC-3 JOC / AC-4, AAC)
        val boxType = ascii(head, 4, 4)
        if (boxType == "ftyp" || boxType == "moov" || boxType == "free" || boxType == "wide" || boxType == "mdat") {
            parseMp4(src, out)
            return out.build()
        }

        // Ogg Vorbis / Opus
        if (ascii(head, 0, 4) == "OggS") {
            parseOgg(src, out)
            return out.build()
        }

        // RIFF WAVE (optional embedded id3 chunk)
        if (ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WAVE") {
            parseRiffWave(src, out)
            return out.build()
        }

        // AIFF / AIFC (optional embedded ID3 chunk)
        if (ascii(head, 0, 4) == "FORM" && (ascii(head, 8, 4) == "AIFF" || ascii(head, 8, 4) == "AIFC")) {
            parseAiff(src, out)
            return out.build()
        }

        return out.build()
    }

    // ------------------------------------------------------------------ FLAC / Vorbis Comments

    private fun parseFlac(src: SeekableSource, start: Long, out: Builder) {
        var pos = start + 4L
        val hdr = ByteArray(4)
        var blocks = 0
        while (pos + 4L <= src.size && blocks++ < 64) {
            if (src.readAt(pos, hdr) < 4) break
            pos += 4L
            val b0 = hdr[0].toInt() and 0xFF
            val isLast = (b0 and 0x80) != 0
            val type = b0 and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            if (len < 0 || pos + len > src.size) break
            // Block 0: STREAMINFO holds exact sample rate (20 bits) and bits-per-sample (5 bits, stored as bps - 1).
            if (type == 0 && len >= 18) {
                val info = ByteArray(18)
                if (src.readAt(pos, info) == 18) {
                    val sr = ((info[10].toInt() and 0xFF) shl 12) or
                        ((info[11].toInt() and 0xFF) shl 4) or
                        ((info[12].toInt() and 0xF0) ushr 4)
                    val bps = (((info[12].toInt() and 0x01) shl 4) or
                        ((info[13].toInt() and 0xF0) ushr 4)) + 1
                    out.addSampleRate(sr)
                    out.addBitDepth(bps)
                }
            } else if (type == 4 && len in 8..MAX_METADATA_BLOCK_BYTES) {
                val payload = ByteArray(len)
                if (src.readAt(pos, payload) == len) {
                    parseVorbisCommentPayload(payload, 0, len, out)
                }
                return
            }
            pos += len
            if (isLast) break
        }
    }

    private fun parseVorbisCommentPayload(data: ByteArray, start: Int, end: Int, out: Builder) {
        var p = start
        if (p + 4 > end) return
        val vendorLen = u32le(data, p)
        p += 4
        if (vendorLen < 0 || vendorLen > end - p) return
        p += vendorLen
        if (p + 4 > end) return
        val count = u32le(data, p)
        p += 4
        if (count <= 0) return
        val limit = minOf(count, 512)
        for (i in 0 until limit) {
            if (p + 4 > end) break
            val cLen = u32le(data, p)
            p += 4
            if (cLen < 0 || cLen > end - p) break
            if (cLen in 3..4096) {
                val entry = String(data, p, cLen, StandardCharsets.UTF_8)
                val eq = entry.indexOf('=')
                if (eq > 0 && eq < entry.length - 1) {
                    applyTagField(entry.substring(0, eq), entry.substring(eq + 1), out)
                }
            }
            p += cLen
        }
    }

    private fun applyTagField(rawKey: String, rawValue: String, out: Builder) {
        val key = rawKey.trim().uppercase()
        val value = rawValue.trim()
        if (value.isEmpty()) return
        when (key) {
            "ISRC", "TSRC" -> out.addIsrc(value)
            "BARCODE", "UPC", "EAN", "EAN/UPN", "UPC/EAN", "GTIN", "EAN13", "EAN-13", "UPC-A" -> out.addBarcode(value)
            "TITLE" -> out.addTitle(value)
            "ARTIST" -> out.addArtist(value)
            "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST" -> out.addAlbumArtist(value)
            "ALBUM" -> out.addAlbum(value)
            "TRACKNUMBER", "TRACK" -> out.addTrack(parseIndex(value))
            "DISCNUMBER", "DISC" -> out.addDisc(parseIndex(value))
            else -> {
                if (key.endsWith(":ISRC") || key.endsWith("_ISRC")) out.addIsrc(value)
                else if (key.endsWith(":BARCODE") || key.endsWith(":UPC") || key.endsWith(":EAN")) out.addBarcode(value)
            }
        }
    }

    // ------------------------------------------------------------------ MP4 / M4A (ISO BMFF)

    private fun parseMp4(src: SeekableSource, out: Builder) {
        var pos = 0L
        var boxes = 0
        while (pos + 8L <= src.size && boxes++ < 128) {
            val box = readMp4Box(src, pos, src.size) ?: break
            if (box.type == "moov") {
                parseMp4Moov(src, box.bodyStart, box.end, out)
                return
            }
            pos = box.end
        }
    }

    private fun parseMp4Moov(src: SeekableSource, start: Long, end: Long, out: Builder) {
        var pos = start
        var boxes = 0
        while (pos + 8L <= end && boxes++ < 128) {
            val box = readMp4Box(src, pos, end) ?: break
            when (box.type) {
                "udta" -> parseMp4Udta(src, box.bodyStart, box.end, out)
                "meta" -> parseMp4Meta(src, box.bodyStart, box.end, out)
                "trak" -> parseMp4TrakForAlac(src, box.bodyStart, box.end, out)
            }
            pos = box.end
        }
    }

    /** Walks `trak -> mdia -> minf -> stbl -> stsd -> alac` to extract exact bit depth & sample rate for ALAC. */
    private fun parseMp4TrakForAlac(src: SeekableSource, start: Long, end: Long, out: Builder) {
        fun findChild(s: Long, e: Long, target: String): Mp4Box? {
            var p = s
            var n = 0
            while (p + 8L <= e && n++ < 32) {
                val b = readMp4Box(src, p, e) ?: break
                if (b.type == target) return b
                p = b.end
            }
            return null
        }
        val mdia = findChild(start, end, "mdia") ?: return
        val minf = findChild(mdia.bodyStart, mdia.end, "minf") ?: return
        val stbl = findChild(minf.bodyStart, minf.end, "stbl") ?: return
        val stsd = findChild(stbl.bodyStart, stbl.end, "stsd") ?: return
        val entryStart = stsd.bodyStart + 8L // FullBox (4) + entry_count (4)
        if (entryStart + 8L > stsd.end) return
        val sampleEntry = readMp4Box(src, entryStart, stsd.end) ?: return
        if (sampleEntry.type != "alac") return
        // AudioSampleEntry header is 28 bytes, followed by the inner `alac` magic cookie box.
        val innerStart = sampleEntry.bodyStart + 28L
        if (innerStart + 8L > sampleEntry.end) return
        val alacBox = findChild(innerStart, sampleEntry.end, "alac") ?: return
        // 4 bytes version/flags + 24 bytes ALACSpecificConfig (byte 5 = bitDepth, bytes 20..23 = sampleRate)
        if (alacBox.end - alacBox.bodyStart < 28L) return
        val cfg = ByteArray(28)
        if (src.readAt(alacBox.bodyStart, cfg) == 28) {
            val bps = cfg[4 + 5].toInt() and 0xFF
            val sr = u32be(cfg, 4 + 20)
            out.addBitDepth(bps)
            out.addSampleRate(sr)
        }
    }

    private fun parseMp4Udta(src: SeekableSource, start: Long, end: Long, out: Builder) {
        var pos = start
        var boxes = 0
        while (pos + 8L <= end && boxes++ < 64) {
            val box = readMp4Box(src, pos, end) ?: break
            if (box.type == "meta") {
                parseMp4Meta(src, box.bodyStart, box.end, out)
            }
            pos = box.end
        }
    }

    private fun parseMp4Meta(src: SeekableSource, start: Long, end: Long, out: Builder) {
        if (end - start < 12L) return
        // Standard ISO BMFF `meta` is a FullBox (4-byte version/flags before children),
        // while some legacy QuickTime writers omit the 4-byte header. Detect both cleanly.
        val probe = ByteArray(12)
        if (src.readAt(start, probe) < 12) return
        val at4 = ascii(probe, 4, 4)
        val at8 = ascii(probe, 8, 4)
        val childrenStart = when {
            at8 == "hdlr" || at8 == "ilst" || at8 == "keys" || at8 == "mhdr" -> start + 4L
            at4 == "hdlr" || at4 == "ilst" || at4 == "keys" || at4 == "mhdr" -> start
            else -> start + 4L
        }
        var pos = childrenStart
        var boxes = 0
        while (pos + 8L <= end && boxes++ < 64) {
            val box = readMp4Box(src, pos, end) ?: break
            if (box.type == "ilst") {
                parseMp4Ilst(src, box.bodyStart, box.end, out)
                return
            }
            pos = box.end
        }
    }

    private fun parseMp4Ilst(src: SeekableSource, start: Long, end: Long, out: Builder) {
        var pos = start
        var atoms = 0
        while (pos + 8L <= end && atoms++ < 256) {
            val atom = readMp4Box(src, pos, end) ?: break
            val bodyLen = atom.end - atom.bodyStart
            // Skip embedded cover art (`covr`) and oversized atoms without allocating memory.
            if (atom.type != "covr" && bodyLen in 8L..65_536L) {
                when (atom.type) {
                    "----" -> parseMp4Freeform(src, atom.bodyStart, atom.end, out)
                    "xid " -> readMp4DataText(src, atom.bodyStart, atom.end)?.let { out.addIsrc(it) }
                    "\u00A9nam" -> readMp4DataText(src, atom.bodyStart, atom.end)?.let { out.addTitle(it) }
                    "\u00A9ART" -> readMp4DataText(src, atom.bodyStart, atom.end)?.let { out.addArtist(it) }
                    "aART" -> readMp4DataText(src, atom.bodyStart, atom.end)?.let { out.addAlbumArtist(it) }
                    "\u00A9alb" -> readMp4DataText(src, atom.bodyStart, atom.end)?.let { out.addAlbum(it) }
                    "trkn" -> readMp4DataPairFirst(src, atom.bodyStart, atom.end)?.let { out.addTrack(it) }
                    "disk" -> readMp4DataPairFirst(src, atom.bodyStart, atom.end)?.let { out.addDisc(it) }
                }
            }
            pos = atom.end
        }
    }

    private fun parseMp4Freeform(src: SeekableSource, start: Long, end: Long, out: Builder) {
        var name = ""
        var value = ""
        var pos = start
        var subCount = 0
        while (pos + 8L <= end && subCount++ < 16) {
            val sub = readMp4Box(src, pos, end) ?: break
            val len = (sub.end - sub.bodyStart).toInt()
            if (len in 4..4096) {
                when (sub.type) {
                    "name" -> {
                        // FullBox: 4 bytes version/flags + UTF-8 field name
                        val buf = ByteArray(len)
                        if (src.readAt(sub.bodyStart, buf) == len && len > 4) {
                            name = String(buf, 4, len - 4, StandardCharsets.UTF_8).trim()
                        }
                    }
                    "data" -> {
                        // 4 bytes type/flags + 4 bytes locale + payload
                        val buf = ByteArray(len)
                        if (src.readAt(sub.bodyStart, buf) == len && len > 8) {
                            val v = String(buf, 8, len - 8, StandardCharsets.UTF_8).trim()
                            if (value.isEmpty() && v.isNotEmpty()) value = v
                        }
                    }
                }
            }
            pos = sub.end
        }
        if (name.isNotEmpty() && value.isNotEmpty()) {
            applyTagField(name, value, out)
        }
    }

    private fun readMp4DataText(src: SeekableSource, start: Long, end: Long): String? {
        var pos = start
        var subCount = 0
        while (pos + 8L <= end && subCount++ < 8) {
            val sub = readMp4Box(src, pos, end) ?: break
            if (sub.type == "data") {
                val len = (sub.end - sub.bodyStart).toInt()
                if (len in 9..4096) {
                    val buf = ByteArray(len)
                    if (src.readAt(sub.bodyStart, buf) == len) {
                        val typeFlag = u32be(buf, 0) and 0xFFFFFF
                        // 1 = UTF-8, 2 = UTF-16BE, 0 = implicit text
                        val charset = if (typeFlag == 2) StandardCharsets.UTF_16BE else StandardCharsets.UTF_8
                        return String(buf, 8, len - 8, charset).trim().takeIf { it.isNotEmpty() }
                    }
                }
            }
            pos = sub.end
        }
        return null
    }

    private fun readMp4DataPairFirst(src: SeekableSource, start: Long, end: Long): Int? {
        var pos = start
        var subCount = 0
        while (pos + 8L <= end && subCount++ < 8) {
            val sub = readMp4Box(src, pos, end) ?: break
            if (sub.type == "data") {
                val len = (sub.end - sub.bodyStart).toInt()
                if (len >= 12 && len <= 64) {
                    val buf = ByteArray(len)
                    if (src.readAt(sub.bodyStart, buf) == len) {
                        // Data header (8 bytes) + 2 zero bytes + 2-byte big-endian track/disc number
                        val n = ((buf[10].toInt() and 0xFF) shl 8) or (buf[11].toInt() and 0xFF)
                        if (n in 1..999) return n
                    }
                }
            }
            pos = sub.end
        }
        return null
    }

    private data class Mp4Box(val type: String, val bodyStart: Long, val end: Long)

    private fun readMp4Box(src: SeekableSource, pos: Long, limit: Long): Mp4Box? {
        if (pos + 8L > limit) return null
        val hdr = ByteArray(16)
        val n = src.readAt(pos, hdr, 0, minOf(16L, limit - pos).toInt())
        if (n < 8) return null
        val size32 = u32beLong(hdr, 0)
        // Preserve raw ISO-8859-1 bytes so 0xA9 ('©') maps to '\u00A9'.
        val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)
        val headerSize: Long
        val boxSize: Long
        when (size32) {
            1L -> {
                if (n < 16) return null
                headerSize = 16L
                boxSize = u64be(hdr, 8)
            }
            0L -> {
                headerSize = 8L
                boxSize = limit - pos
            }
            else -> {
                headerSize = 8L
                boxSize = size32
            }
        }
        if (boxSize < headerSize || pos + boxSize > limit) return null
        return Mp4Box(type, pos + headerSize, pos + boxSize)
    }

    // ------------------------------------------------------------------ ID3v2 (v2.3 & v2.4)

    /** Parses an ID3v2 tag starting at [start] and returns the byte offset immediately after the tag. */
    private fun parseId3v2(src: SeekableSource, start: Long, out: Builder): Long {
        val hdr = ByteArray(10)
        if (src.readAt(start, hdr) < 10) return start
        if (hdr[0] != 'I'.code.toByte() || hdr[1] != 'D'.code.toByte() || hdr[2] != '3'.code.toByte()) return start
        val major = hdr[3].toInt() and 0xFF
        val flags = hdr[5].toInt() and 0xFF
        val tagSize = synchsafe32(hdr, 6)
        if (tagSize <= 0) return start + 10L
        val hasFooter = major == 4 && (flags and 0x10) != 0
        val tagEnd = minOf(src.size, start + 10L + tagSize.toLong())
        val afterTag = minOf(src.size, tagEnd + if (hasFooter) 10L else 0L)
        if (major != 3 && major != 4) return afterTag

        var pos = start + 10L
        // Skip optional extended header
        if ((flags and 0x40) != 0 && pos + 4L <= tagEnd) {
            val ext = ByteArray(4)
            if (src.readAt(pos, ext) == 4) {
                val extSize = if (major == 4) synchsafe32(ext, 0) else u32be(ext, 0) + 4
                if (extSize in 4..(tagEnd - pos).toInt()) pos += extSize
            }
        }

        val fh = ByteArray(10)
        var frames = 0
        while (pos + 10L <= tagEnd && frames++ < 256) {
            if (src.readAt(pos, fh) < 10) break
            // Padding bytes
            if (fh[0] == 0.toByte()) break
            val id = ascii(fh, 0, 4)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break
            val frameSize = if (major == 4) synchsafe32(fh, 4) else u32be(fh, 4)
            if (frameSize <= 0 || pos + 10L + frameSize > tagEnd) break
            val bodyStart = pos + 10L
            val frameFlags = fh[9].toInt() and 0xFF
            val hasDataLengthIndicator = major == 4 && (frameFlags and 0x01) != 0
            val payloadStart = bodyStart + if (hasDataLengthIndicator) 4L else 0L
            val payloadLen = (frameSize - if (hasDataLengthIndicator) 4 else 0).coerceAtLeast(0)

            val wanted = id == "TSRC" || id == "TXXX" || id == "TIT2" || id == "TPE1" ||
                id == "TPE2" || id == "TALB" || id == "TRCK" || id == "TPOS"
            if (wanted && payloadLen in 2..4096) {
                val body = ByteArray(payloadLen)
                if (src.readAt(payloadStart, body) == payloadLen) {
                    val encoding = body[0].toInt() and 0xFF
                    if (id == "TXXX") {
                        val (desc, value) = decodeId3Pair(encoding, body, 1, payloadLen)
                        if (desc.isNotEmpty() && value.isNotEmpty()) applyTagField(desc, value, out)
                    } else {
                        val text = decodeId3Text(encoding, body, 1, payloadLen)
                        when (id) {
                            "TSRC" -> out.addIsrc(text)
                            "TIT2" -> out.addTitle(text)
                            "TPE1" -> out.addArtist(text)
                            "TPE2" -> out.addAlbumArtist(text)
                            "TALB" -> out.addAlbum(text)
                            "TRCK" -> out.addTrack(parseIndex(text))
                            "TPOS" -> out.addDisc(parseIndex(text))
                        }
                    }
                }
            }
            pos = bodyStart + frameSize
        }
        return afterTag
    }

    private fun decodeId3Text(encoding: Int, data: ByteArray, start: Int, end: Int): String {
        if (start >= end) return ""
        return when (encoding) {
            0 -> String(data, start, end - start, StandardCharsets.ISO_8859_1)
            1 -> decodeUtf16WithBom(data, start, end)
            2 -> String(data, start, end - start, StandardCharsets.UTF_16BE)
            3 -> String(data, start, end - start, StandardCharsets.UTF_8)
            else -> String(data, start, end - start, StandardCharsets.UTF_8)
        }.trimEnd('\u0000').trim()
    }

    private fun decodeId3Pair(encoding: Int, data: ByteArray, start: Int, end: Int): Pair<String, String> {
        if (start >= end) return "" to ""
        return if (encoding == 1 || encoding == 2) {
            var sep = -1
            var i = start
            while (i + 1 < end) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    sep = i
                    break
                }
                i += 2
            }
            if (sep < 0) return "" to ""
            val desc = decodeId3Text(encoding, data, start, sep)
            val value = decodeId3Text(encoding, data, sep + 2, end)
            desc to value
        } else {
            var sep = -1
            for (i in start until end) {
                if (data[i] == 0.toByte()) {
                    sep = i
                    break
                }
            }
            if (sep < 0) return "" to ""
            val cs: Charset = if (encoding == 3) StandardCharsets.UTF_8 else StandardCharsets.ISO_8859_1
            val desc = String(data, start, sep - start, cs).trim()
            val value = String(data, sep + 1, end - (sep + 1), cs).trimEnd('\u0000').trim()
            desc to value
        }
    }

    private fun decodeUtf16WithBom(data: ByteArray, start: Int, end: Int): String {
        val len = end - start
        if (len < 2) return ""
        val b0 = data[start].toInt() and 0xFF
        val b1 = data[start + 1].toInt() and 0xFF
        return when {
            b0 == 0xFF && b1 == 0xFE -> String(data, start + 2, len - 2, StandardCharsets.UTF_16LE)
            b0 == 0xFE && b1 == 0xFF -> String(data, start + 2, len - 2, StandardCharsets.UTF_16BE)
            else -> String(data, start, len, StandardCharsets.UTF_16)
        }
    }

    // ------------------------------------------------------------------ Ogg (Opus / Vorbis)

    private fun parseOgg(src: SeekableSource, out: Builder) {
        // Inspect the first few Ogg pages for an `OpusTags` or `\x03vorbis` comment header.
        var pos = 0L
        val hdr = ByteArray(27)
        var pages = 0
        while (pos + 27L <= src.size && pages++ < 6) {
            if (src.readAt(pos, hdr) < 27) break
            if (ascii(hdr, 0, 4) != "OggS") break
            val segCount = hdr[26].toInt() and 0xFF
            val segTable = ByteArray(segCount)
            if (src.readAt(pos + 27L, segTable) < segCount) break
            var bodyLen = 0
            for (b in segTable) bodyLen += b.toInt() and 0xFF
            val bodyStart = pos + 27L + segCount
            if (bodyStart + bodyLen > src.size) break
            if (pages > 1 && bodyLen in 16..MAX_METADATA_BLOCK_BYTES) {
                val payload = ByteArray(bodyLen)
                if (src.readAt(bodyStart, payload) == bodyLen) {
                    if (bodyLen > 8 && ascii(payload, 0, 8) == "OpusTags") {
                        parseVorbisCommentPayload(payload, 8, bodyLen, out)
                        return
                    }
                    if (bodyLen > 7 && payload[0] == 3.toByte() && ascii(payload, 1, 6) == "vorbis") {
                        parseVorbisCommentPayload(payload, 7, bodyLen, out)
                        return
                    }
                }
            }
            pos = bodyStart + bodyLen
        }
    }

    // ------------------------------------------------------------------ RIFF WAVE & AIFF

    private fun parseRiffWave(src: SeekableSource, out: Builder) {
        var pos = 12L
        val hdr = ByteArray(8)
        var chunks = 0
        while (pos + 8L <= src.size && chunks++ < 64) {
            if (src.readAt(pos, hdr) < 8) break
            val id = ascii(hdr, 0, 4)
            val len = u32leLong(hdr, 4)
            val bodyStart = pos + 8L
            if (bodyStart + len > src.size) break
            if (id == "fmt " && len >= 16L) {
                val fmt = ByteArray(16)
                if (src.readAt(bodyStart, fmt) == 16) {
                    val sr = u32le(fmt, 4)
                    val bps = (fmt[14].toInt() and 0xFF) or ((fmt[15].toInt() and 0xFF) shl 8)
                    out.addSampleRate(sr)
                    out.addBitDepth(bps)
                }
            } else if (id.equals("id3 ", ignoreCase = true) && len >= 10L) {
                parseId3v2(src, bodyStart, out)
            }
            pos = bodyStart + len + (len and 1L)
        }
    }

    private fun parseAiff(src: SeekableSource, out: Builder) {
        var pos = 12L
        val hdr = ByteArray(8)
        var chunks = 0
        while (pos + 8L <= src.size && chunks++ < 64) {
            if (src.readAt(pos, hdr) < 8) break
            val id = ascii(hdr, 0, 4)
            val len = u32beLong(hdr, 4)
            val bodyStart = pos + 8L
            if (bodyStart + len > src.size) break
            if (id == "COMM" && len >= 8L) {
                val comm = ByteArray(8)
                if (src.readAt(bodyStart, comm) == 8) {
                    val bps = ((comm[6].toInt() and 0xFF) shl 8) or (comm[7].toInt() and 0xFF)
                    out.addBitDepth(bps)
                }
            } else if (id.equals("ID3 ", ignoreCase = true) && len >= 10L) {
                parseId3v2(src, bodyStart, out)
            }
            pos = bodyStart + len + (len and 1L)
        }
    }

    // ------------------------------------------------------------------ Binary helpers

    private fun ascii(b: ByteArray, offset: Int, len: Int): String =
        String(b, offset, len, StandardCharsets.ISO_8859_1)

    private fun u32be(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun u32beLong(b: ByteArray, offset: Int): Long = u32be(b, offset).toLong() and 0xFFFFFFFFL

    private fun u64be(b: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[offset + i].toLong() and 0xFFL)
        return v
    }

    private fun u32le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun u32leLong(b: ByteArray, offset: Int): Long = u32le(b, offset).toLong() and 0xFFFFFFFFL

    private fun synchsafe32(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0x7F) shl 21) or
            ((b[offset + 1].toInt() and 0x7F) shl 14) or
            ((b[offset + 2].toInt() and 0x7F) shl 7) or
            (b[offset + 3].toInt() and 0x7F)

    private fun readUpTo(ins: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val n = ins.read(buf, 0, minOf(buf.size, remaining))
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private const val MAX_METADATA_BLOCK_BYTES = 512 * 1024
    private const val MAX_STREAM_FALLBACK_BYTES = 512 * 1024
}
