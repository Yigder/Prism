package com.prism.music

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.local.AudioTagReader
import com.prism.music.data.local.LocalLossless
import com.prism.music.data.local.LocalQuality
import com.prism.music.data.local.OwnFiles
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.LocalQualitySync
import com.prism.music.playback.NerdStats
import com.prism.music.playback.fileFormatName
import com.prism.music.playback.qualityTag
import com.prism.music.playback.toMediaItem
import com.prism.music.ui.player.codecName
import com.prism.music.ui.player.losslessBadgeText
import com.prism.music.ui.player.qualityText
import com.prism.music.ui.player.singleQualityFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class LocalAtmosLosslessToggleTest {

    private fun atmos(
        id: Int,
        title: String,
        artist: String,
        sec: Int,
        mime: String = "audio/eac3-joc",
        kbps: Int = 768,
        isrc: String = "",
        barcode: String = "",
        trackNumber: Int = 0,
        discNumber: Int = 0,
    ) = LocalLossless.Track(
        Uri.parse("content://media/external/audio/media/$id"), title, artist, sec * 1000L, mime, kbps * 125L * sec,
        name = "$title.m4a", tagKbps = kbps, sampleRate = 48_000,
        isrc = isrc, barcode = barcode, trackNumber = trackNumber, discNumber = discNumber,
    )

    private fun flac(
        id: Int,
        title: String,
        artist: String,
        sec: Int,
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        isrc: String = "",
        barcode: String = "",
        trackNumber: Int = 0,
        discNumber: Int = 0,
    ) = LocalLossless.Track(
        Uri.parse("content://media/external/audio/media/$id"), title, artist, sec * 1000L, "audio/flac", 32_000_000L,
        name = "$title.flac", sampleRate = sampleRate,
        isrc = isrc, barcode = barcode, trackNumber = trackNumber, discNumber = discNumber, bitDepth = bitDepth,
    )

    private fun aac(
        id: Int,
        title: String,
        artist: String,
        sec: Int,
        kbps: Int = 256,
        isrc: String = "",
        barcode: String = "",
        trackNumber: Int = 0,
    ) = LocalLossless.Track(
        Uri.parse("content://media/external/audio/media/$id"), title, artist, sec * 1000L, "audio/mp4",
        if (kbps > 0) kbps * 125L * sec else 0L,
        name = "$title.m4a", modified = 1_700_000_000L + id, tagKbps = kbps, sampleRate = 44_100,
        isrc = isrc, barcode = barcode, trackNumber = trackNumber,
    )

    private fun song(title: String, artist: String, sec: Int, id: String = "yt_${title.hashCode()}") =
        Song(id = id, title = title, artists = listOf(ArtistRef(artist, null)), durationSec = sec)

    private fun store(vararg tracks: LocalLossless.Track) =
        LocalLossless(ApplicationProvider.getApplicationContext()).apply { use(tracks.toList()) }

    @Test fun detectsAtmosLosslessAndAacDistinctly() {
        assertTrue(OwnFiles.isAtmosMime("audio/eac3-joc"))
        assertTrue(OwnFiles.isAtmosMime("audio/eac3"))
        assertTrue(OwnFiles.isAtmosMime("audio/ac4"))
        assertFalse(OwnFiles.isAtmosMime("audio/flac"))
        assertFalse(OwnFiles.isAtmosMime("audio/mp4"))
        assertFalse(OwnFiles.isLossyMime("audio/eac3-joc"))
        assertTrue(OwnFiles.isLossyMime("audio/mp4"))

        val tAtmos = atmos(1, "Blinding Lights", "The Weeknd", 200)
        val tFlac16 = flac(2, "Blinding Lights", "The Weeknd", 200, sampleRate = 44_100, bitDepth = 16)
        val tFlac24 = flac(4, "Blinding Lights", "The Weeknd", 200, sampleRate = 48_000, bitDepth = 24)
        val tAac = aac(3, "Blinding Lights", "The Weeknd", 200)

        assertEquals(LocalQuality.ATMOS, tAtmos.quality)
        assertEquals(LocalQuality.LOSSLESS, tFlac16.quality)
        assertEquals(LocalQuality.LOSSY, tAac.quality)
        assertFalse(tFlac16.isHiResLossless)
        assertTrue(tFlac24.isHiResLossless)
        assertEquals("Lossless", losslessBadgeText(tFlac16.isHiResLossless))
        assertEquals("Hi-Res Lossless", losslessBadgeText(tFlac24.isHiResLossless))
        assertEquals("Dolby Atmos", tAtmos.format)
        assertEquals("FLAC", tFlac16.format)
        assertEquals("AAC", tAac.format)
    }

    @Test fun distinguishes16BitLosslessAnd24BitHiResLosslessFromHeaders() {
        val flac16 = buildFlacWithVorbisComments(
            sampleRate = 44_100,
            bitDepth = 16,
            comments = arrayOf("TITLE=Sanam Re", "ARTIST=Mithoon"),
        )
        val tags16 = AudioTagReader.read(flac16)
        assertEquals(16, tags16.bitDepth)
        assertEquals(44_100, tags16.sampleRate)

        val flac24At48k = buildFlacWithVorbisComments(
            sampleRate = 48_000,
            bitDepth = 24,
            comments = arrayOf("TITLE=Sanam Re", "ARTIST=Mithoon"),
        )
        val tags24At48k = AudioTagReader.read(flac24At48k)
        assertEquals(24, tags24At48k.bitDepth)
        assertEquals(48_000, tags24At48k.sampleRate)

        val flac24At96k = buildFlacWithVorbisComments(
            sampleRate = 96_000,
            bitDepth = 24,
            comments = arrayOf("TITLE=Sanam Re", "ARTIST=Mithoon"),
        )
        val tags24At96k = AudioTagReader.read(flac24At96k)
        assertEquals(24, tags24At96k.bitDepth)
        assertEquals(96_000, tags24At96k.sampleRate)

        val wav24 = buildWav(sampleRate = 96_000, bitDepth = 24)
        val wavTags = AudioTagReader.read(wav24)
        assertEquals(24, wavTags.bitDepth)
        assertEquals(96_000, wavTags.sampleRate)

        // When both 16-bit and 24-bit FLAC exist for a song, variants() prefers the 24-bit Hi-Res master.
        val s = song("Sanam Re", "Mithoon", 309)
        val t16 = flac(60, "Sanam Re", "Mithoon", 309, sampleRate = 44_100, bitDepth = 16)
        val t24 = flac(61, "Sanam Re", "Mithoon", 309, sampleRate = 48_000, bitDepth = 24)
        val v = store(t16, t24).variants(s)
        assertSame(t24, v.lossless)
        assertTrue(v.lossless!!.isHiResLossless)
    }

    @Test fun toggleOnlyShowsWhenBothAtmosAndLosslessExist() {
        val s = song("Blinding Lights", "The Weeknd", 200)
        val tAtmos = atmos(10, "Blinding Lights (Dolby Atmos)", "The Weeknd", 248) // 48s longer than FLAC!
        val tFlac = flac(11, "Blinding Lights", "The Weeknd", 200)
        val tAac = aac(12, "Blinding Lights", "The Weeknd", 200)

        // All three present -> both Atmos and Lossless found even when Atmos is way longer.
        val allThree = store(tAtmos, tFlac, tAac).variants(s)
        assertTrue(allThree.hasBothAtmosAndLossless)
        assertSame(tAtmos, allThree.atmos)
        assertSame(tFlac, allThree.lossless)
        assertSame(tAac, allThree.lossy)

        // Only Lossless + AAC -> toggle must NOT show; singleQuality is LOSSLESS.
        val onlyLossless = store(tFlac, tAac).variants(s)
        assertFalse(onlyLossless.hasBothAtmosAndLossless)
        assertNull(onlyLossless.atmos)
        assertSame(tFlac, onlyLossless.lossless)
        assertEquals(LocalQuality.LOSSLESS, singleQualityFor(onlyLossless, LocalQuality.LOSSLESS, videoMode = false))

        // Only Atmos + AAC -> toggle must NOT show; singleQuality is ATMOS.
        val onlyAtmos = store(tAtmos, tAac).variants(s)
        assertFalse(onlyAtmos.hasBothAtmosAndLossless)
        assertSame(tAtmos, onlyAtmos.atmos)
        assertNull(onlyAtmos.lossless)
        assertEquals(LocalQuality.ATMOS, singleQualityFor(onlyAtmos, LocalQuality.ATMOS, videoMode = false))

        // Both present -> singleQuality must be null (pager with 2 dots is shown instead of single badge).
        assertNull(singleQualityFor(allThree, LocalQuality.ATMOS, videoMode = false))

        // Only AAC -> toggle must NOT show and singleQuality is null.
        val onlyAac = store(tAac).variants(s)
        assertFalse(onlyAac.hasBothAtmosAndLossless)
        assertNull(singleQualityFor(onlyAac, LocalQuality.LOSSY, videoMode = false))
    }

    @Test fun ignoresDurationDifferencesBetweenAtmosAndLossless() {
        val s = song("After Hours", "The Weeknd", 361)
        val tAtmos = atmos(20, "After Hours - Dolby Atmos", "The Weeknd", 425) // +64 seconds longer!
        val tFlac = flac(21, "After Hours", "The Weeknd", 361)
        val files = store(tAtmos, tFlac)

        val v = files.variants(s)
        assertTrue(v.hasBothAtmosAndLossless)
        assertSame(tAtmos, files.match(s, preferred = LocalQuality.ATMOS))
        assertSame(tFlac, files.match(s, preferred = LocalQuality.LOSSLESS))
    }

    @Test fun matchesMismatchedTitlesViaIsrcDirectlyAndTransitively() {
        val s = song("Save Your Tears", "The Weeknd", 215)
        val tFlac = flac(30, "Save Your Tears", "The Weeknd", 215, isrc = "USUG12000658")
        // Atmos file has messy/different title, different artist credit, and +35s duration — paired via ISRC!
        val tAtmos = atmos(31, "04_Spatial_Master_Final", "Weeknd (Atmos)", 250, isrc = "US-UG1-20-00658")
        val files = store(tFlac, tAtmos)

        // Transitive match from YouTube Music song -> FLAC (title/artist) -> Atmos (same ISRC).
        val fromYtm = files.variants(s)
        assertTrue(fromYtm.hasBothAtmosAndLossless)
        assertSame(tFlac, fromYtm.lossless)
        assertSame(tAtmos, fromYtm.atmos)

        // Direct match starting from the local messy Atmos file -> finds FLAC via ISRC.
        val localSong = song("04_Spatial_Master_Final", "Weeknd (Atmos)", 250, id = Song.LOCAL_PREFIX + "31")
        val fromLocal = files.variants(localSong, selfTrack = tAtmos)
        assertTrue(fromLocal.hasBothAtmosAndLossless)
        assertSame(tFlac, fromLocal.lossless)
        assertSame(tAtmos, fromLocal.atmos)
    }

    @Test fun matchesAlbumTracksViaBarcodeWithoutFalseMatchingOtherTracks() {
        val s = song("In Your Eyes", "The Weeknd", 237)
        val tFlac = flac(40, "In Your Eyes", "The Weeknd", 237, barcode = "602508420979", trackNumber = 10, discNumber = 1)
        // EAN-13 with leading zero + different title + longer duration, same track 10 -> MUST match!
        val tAtmosTrack10 = atmos(41, "Track 10 Spatial Mix", "<unknown>", 275, barcode = "0602508420979", trackNumber = 10, discNumber = 1)
        // Track 11 on the exact same album barcode -> MUST NOT match Track 10!
        val tAtmosTrack11 = atmos(42, "Track 11 Spatial Mix", "<unknown>", 240, barcode = "00602508420979", trackNumber = 11, discNumber = 1)
        val files = store(tFlac, tAtmosTrack10, tAtmosTrack11)

        val v = files.variants(s)
        assertTrue(v.hasBothAtmosAndLossless)
        assertSame(tFlac, v.lossless)
        assertSame(tAtmosTrack10, v.atmos)
    }

    @Test fun alwaysPreferLocalMatchesAacEvenWithZeroBitrateAndDifferentDuration() {
        val s = song("Blinding Lights", "The Weeknd", 200)
        val localAac = aac(50, "Blinding Lights", "The Weeknd", 230, kbps = 0)
        val files = store(localAac)

        // Strict mode skips unknown-bitrate lossy; always-prefer-local (strictLossy = false) chooses local AAC.
        assertNull(files.match(s, lossless = true, lossy = true, strictLossy = true))
        assertSame(localAac, files.match(s, lossless = true, lossy = true, strictLossy = false))
    }

    @Test fun audioTagReaderParsesFlacMp4AndId3Tags() {
        // 1. Normalization
        assertEquals("USSM12345678", AudioTagReader.normalizeIsrc("SonyMusic:isrc:US-SM1-23-45678"))
        assertEquals("602508420979", AudioTagReader.normalizeBarcode("00602508420979"))
        assertEquals("602508420979", AudioTagReader.normalizeBarcode("0602508420979"))
        assertEquals("602508420979", AudioTagReader.normalizeBarcode("602508420979"))

        // 2. Synthetic FLAC with STREAMINFO + skipped PICTURE block + VORBIS_COMMENT block
        val flacBytes = buildFlacWithVorbisComments(
            sampleRate = 96_000,
            bitDepth = 24,
            comments = arrayOf(
                "ISRC=USUG12000658",
                "BARCODE=0602508420979",
                "TITLE=Blinding Lights",
                "ARTIST=The Weeknd",
                "ALBUM=After Hours",
                "TRACKNUMBER=09/14",
                "DISCNUMBER=1/1",
            ),
        )
        val flacTags = AudioTagReader.read(flacBytes)
        assertEquals("USUG12000658", flacTags.isrc)
        assertEquals("602508420979", flacTags.barcode)
        assertEquals("Blinding Lights", flacTags.title)
        assertEquals("The Weeknd", flacTags.artist)
        assertEquals("After Hours", flacTags.album)
        assertEquals(9, flacTags.trackNumber)
        assertEquals(1, flacTags.discNumber)
        assertEquals(24, flacTags.bitDepth)
        assertEquals(96_000, flacTags.sampleRate)

        // 3. Synthetic MP4/M4A with `mdat` BEFORE `moov`, freeform BARCODE, Apple `xid ` ISRC, and `trkn`
        val mp4Bytes = buildMp4WithMoovAtEnd(
            title = "Blinding Lights",
            artist = "The Weeknd",
            xid = "RepublicRecords:isrc:USUG12000658",
            barcode = "00602508420979",
            track = 9,
            disc = 1,
        )
        val mp4Tags = AudioTagReader.read(mp4Bytes)
        assertEquals("USUG12000658", mp4Tags.isrc)
        assertEquals("602508420979", mp4Tags.barcode)
        assertEquals("Blinding Lights", mp4Tags.title)
        assertEquals("The Weeknd", mp4Tags.artist)
        assertEquals(9, mp4Tags.trackNumber)
        assertEquals(1, mp4Tags.discNumber)

        // 4. Synthetic ID3v2.3 with TSRC + TXXX BARCODE
        val id3Bytes = buildId3v23(
            title = "Starboy",
            artist = "The Weeknd",
            isrc = "USUG11600976",
            barcode = "0602557275926",
            track = "1/18",
        )
        val id3Tags = AudioTagReader.read(id3Bytes)
        assertEquals("USUG11600976", id3Tags.isrc)
        assertEquals("602557275926", id3Tags.barcode)
        assertEquals("Starboy", id3Tags.title)
        assertEquals("The Weeknd", id3Tags.artist)
        assertEquals(1, id3Tags.trackNumber)
    }

    @Test fun timeMatchingAppliesLagAndClampsSafely() {
        // Atmos master has +1200ms leading silence compared to FLAC (lag = +1200).
        assertEquals(31_200L, LocalQualitySync.targetPositionMs(30_000L, fromAtmos = false, toAtmos = true, lagMs = 1_200L, targetDurationMs = 200_000L))
        assertEquals(28_800L, LocalQualitySync.targetPositionMs(30_000L, fromAtmos = true, toAtmos = false, lagMs = 1_200L, targetDurationMs = 200_000L))
        // Clamps to 0 at start and avoids seeking past track end.
        assertEquals(0L, LocalQualitySync.targetPositionMs(500L, fromAtmos = true, toAtmos = false, lagMs = 1_200L, targetDurationMs = 200_000L))
        assertEquals(199_750L, LocalQualitySync.targetPositionMs(199_500L, fromAtmos = false, toAtmos = true, lagMs = 1_500L, targetDurationMs = 200_000L))
        // Unknown lag preserves exact position.
        assertEquals(42_000L, LocalQualitySync.targetPositionMs(42_000L, fromAtmos = false, toAtmos = true, lagMs = null, targetDurationMs = 200_000L))
    }

    @Test fun mediaItemQualityTagChangesUriForExoPlayerSwap() {
        val s = song("Blinding Lights", "The Weeknd", 200, id = "abc123")
        val atmosItem = s.toMediaItem(quality = "atmos")
        val losslessItem = s.toMediaItem(quality = "lossless")
        assertEquals("atmos", atmosItem.qualityTag)
        assertEquals("lossless", losslessItem.qualityTag)
        assertNotEquals(atmosItem.localConfiguration?.uri, losslessItem.localConfiguration?.uri)
    }

    @Test fun dolbyAtmosLabelsFormatCleanly() {
        assertEquals("Dolby Atmos", codecName("audio/eac3-joc"))
        assertEquals("Dolby Atmos", codecName("ec-3"))
        assertEquals("Dolby Atmos", fileFormatName("audio/eac3-joc"))
        assertEquals(
            "Dolby Atmos · 768 kbps · 48 kHz",
            qualityText(NerdStats(source = "Dolby Atmos · Dolby Atmos on this phone", codec = "audio/eac3-joc", streamBitrateKbps = 768, sampleRate = 48_000)),
        )
    }

    @Test fun lossyBadgesAlwaysShowCodecThenBitrateAndCachedItagMetadata() {
        val empty = LocalLossless.SongQualities()
        // YouTube stream -> radio icon (isLocal = false), Codec first, Bitrate second
        val ytStream = com.prism.music.ui.player.lossyBadgeFor(
            stats = NerdStats(source = "Streaming", codec = "opus", streamBitrateKbps = 256),
            qualities = empty,
            active = null,
            videoMode = false,
        )
        assertNotNull(ytStream)
        assertFalse(ytStream!!.isLocal)
        assertEquals("Opus", ytStream.codec)
        assertEquals("256 kbps", ytStream.bitrateText)
        assertEquals("Opus · 256 kbps", ytStream.displayText)

        // Cached YT copy (itag 774) recovers Codec, container, sample rate & channels even if codec was blank
        val ytCached = com.prism.music.ui.player.lossyBadgeFor(
            stats = NerdStats(source = "Cached", itag = 774, codec = "", streamBitrateKbps = 263),
            qualities = empty,
            active = null,
            videoMode = false,
        )
        assertNotNull(ytCached)
        assertFalse(ytCached!!.isLocal)
        assertEquals("Opus · 263 kbps", ytCached.displayText)
        assertEquals("audio/webm", com.prism.music.data.stream.CachedFormat.containerOf(774))
        assertEquals(48_000, com.prism.music.data.stream.CachedFormat.sampleRateOf(774))
        assertEquals(2, com.prism.music.data.stream.CachedFormat.channelsOf(774))

        // Local MP3 -> waveform icon (isLocal = true), ALWAYS Codec first then Bitrate ("MP3 · 320 kbps")
        val localMp3 = com.prism.music.ui.player.lossyBadgeFor(
            stats = NerdStats(source = "Your file · MP3 · 320 kbps", codec = "audio/mpeg", streamBitrateKbps = 320),
            qualities = empty,
            active = LocalQuality.LOSSY,
            videoMode = false,
        )
        assertNotNull(localMp3)
        assertTrue(localMp3!!.isLocal)
        assertEquals("MP3", localMp3.codec)
        assertEquals("320 kbps", localMp3.bitrateText)
        assertEquals("MP3 · 320 kbps", localMp3.displayText)

        // Local AAC -> waveform icon (isLocal = true), Codec first then Bitrate
        val localAac = com.prism.music.ui.player.lossyBadgeFor(
            stats = NerdStats(source = "On this phone · AAC", codec = "mp4a.40.2", streamBitrateKbps = 256),
            qualities = empty,
            active = LocalQuality.LOSSY,
            videoMode = false,
        )
        assertNotNull(localAac)
        assertTrue(localAac!!.isLocal)
        assertEquals("AAC · 256 kbps", localAac.displayText)

        // Hidden when showStreamQuality is false or Atmos/Lossless is present
        assertNull(
            com.prism.music.ui.player.lossyBadgeFor(
                stats = NerdStats(source = "Streaming", codec = "opus", streamBitrateKbps = 256),
                qualities = empty,
                active = null,
                videoMode = false,
                showStreamQuality = false,
            ),
        )
    }

    // ------------------------------------------------------------------ Synthetic container builders

    private fun buildFlacWithVorbisComments(
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        channels: Int = 2,
        comments: Array<String>,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
        // Block 0: STREAMINFO (type 0, 34 bytes) with exact sample rate, channels, and bits per sample
        val streamInfo = ByteArray(34)
        val bpsMinus1 = (bitDepth - 1) and 0x1F
        val chMinus1 = (channels - 1) and 0x07
        streamInfo[10] = ((sampleRate ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sampleRate ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sampleRate and 0x0F) shl 4) or (chMinus1 shl 1) or ((bpsMinus1 ushr 4) and 0x01)).toByte()
        streamInfo[13] = ((bpsMinus1 and 0x0F) shl 4).toByte()
        out.write(byteArrayOf(0x00, 0x00, 0x00, 34))
        out.write(streamInfo)
        // Block 1: PICTURE (type 6, 64 bytes — skipped without reading)
        out.write(byteArrayOf(0x06, 0x00, 0x00, 64))
        out.write(ByteArray(64))
        // Block 2: VORBIS_COMMENT (type 4, isLast = true -> 0x84)
        val vc = ByteArrayOutputStream()
        fun writeU32le(dst: ByteArrayOutputStream, v: Int) {
            dst.write(v and 0xFF); dst.write((v shr 8) and 0xFF); dst.write((v shr 16) and 0xFF); dst.write((v shr 24) and 0xFF)
        }
        val vendor = "reference libFLAC".toByteArray(StandardCharsets.UTF_8)
        writeU32le(vc, vendor.size)
        vc.write(vendor)
        writeU32le(vc, comments.size)
        for (c in comments) {
            val b = c.toByteArray(StandardCharsets.UTF_8)
            writeU32le(vc, b.size)
            vc.write(b)
        }
        val vcBytes = vc.toByteArray()
        out.write(byteArrayOf(0x84.toByte(), ((vcBytes.size shr 16) and 0xFF).toByte(), ((vcBytes.size shr 8) and 0xFF).toByte(), (vcBytes.size and 0xFF).toByte()))
        out.write(vcBytes)
        return out.toByteArray()
    }

    private fun buildWav(sampleRate: Int, bitDepth: Int, channels: Int = 2): ByteArray {
        val fmt = ByteArray(16)
        fmt[0] = 1; fmt[1] = 0 // PCM
        fmt[2] = channels.toByte()
        fmt[4] = (sampleRate and 0xFF).toByte()
        fmt[5] = ((sampleRate ushr 8) and 0xFF).toByte()
        fmt[6] = ((sampleRate ushr 16) and 0xFF).toByte()
        fmt[7] = ((sampleRate ushr 24) and 0xFF).toByte()
        fmt[14] = (bitDepth and 0xFF).toByte()
        fmt[15] = ((bitDepth ushr 8) and 0xFF).toByte()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(StandardCharsets.ISO_8859_1))
        val riffSize = 4 + 8 + 16
        out.write(byteArrayOf((riffSize and 0xFF).toByte(), ((riffSize ushr 8) and 0xFF).toByte(), 0, 0))
        out.write("WAVE".toByteArray(StandardCharsets.ISO_8859_1))
        out.write("fmt ".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(byteArrayOf(16, 0, 0, 0))
        out.write(fmt)
        return out.toByteArray()
    }

    private fun buildMp4WithMoovAtEnd(
        title: String,
        artist: String,
        xid: String,
        barcode: String,
        track: Int,
        disc: Int,
    ): ByteArray {
        fun u32be(v: Int): ByteArray = byteArrayOf(
            ((v shr 24) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )
        fun box(type: String, body: ByteArray): ByteArray {
            val b = ByteArrayOutputStream()
            b.write(u32be(8 + body.size))
            b.write(type.toByteArray(StandardCharsets.ISO_8859_1))
            b.write(body)
            return b.toByteArray()
        }
        fun dataBox(typeFlag: Int, payload: ByteArray): ByteArray {
            val b = ByteArrayOutputStream()
            b.write(u32be(typeFlag))
            b.write(u32be(0))
            b.write(payload)
            return box("data", b.toByteArray())
        }
        fun textAtom(type: String, value: String): ByteArray =
            box(type, dataBox(1, value.toByteArray(StandardCharsets.UTF_8)))
        fun pairAtom(type: String, n: Int): ByteArray =
            box(type, dataBox(0, byteArrayOf(0, 0, ((n shr 8) and 0xFF).toByte(), (n and 0xFF).toByte(), 0, 14, 0, 0)))
        fun freeform(name: String, value: String): ByteArray {
            val b = ByteArrayOutputStream()
            b.write(box("mean", ByteArray(4) + "com.apple.iTunes".toByteArray(StandardCharsets.UTF_8)))
            b.write(box("name", ByteArray(4) + name.toByteArray(StandardCharsets.UTF_8)))
            b.write(dataBox(1, value.toByteArray(StandardCharsets.UTF_8)))
            return box("----", b.toByteArray())
        }

        val ilstBody = ByteArrayOutputStream().apply {
            write(textAtom("\u00A9nam", title))
            write(textAtom("\u00A9ART", artist))
            write(textAtom("xid ", xid))
            write(freeform("BARCODE", barcode))
            write(pairAtom("trkn", track))
            write(pairAtom("disk", disc))
        }.toByteArray()
        val metaBody = ByteArray(4) + box("ilst", ilstBody) // FullBox 4 zero bytes + ilst
        val moov = box("moov", box("udta", box("meta", metaBody)))

        return ByteArrayOutputStream().apply {
            write(box("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + ByteArray(8)))
            // Put a 64 KB `mdat` audio chunk BEFORE `moov` to verify O(1) seeking!
            write(box("mdat", ByteArray(65_536)))
            write(moov)
        }.toByteArray()
    }

    private fun buildId3v23(
        title: String,
        artist: String,
        isrc: String,
        barcode: String,
        track: String,
    ): ByteArray {
        fun u32be(v: Int) = byteArrayOf(((v shr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte())
        fun frame(id: String, body: ByteArray): ByteArray {
            val b = ByteArrayOutputStream()
            b.write(id.toByteArray(StandardCharsets.ISO_8859_1))
            b.write(u32be(body.size))
            b.write(byteArrayOf(0, 0))
            b.write(body)
            return b.toByteArray()
        }
        fun textFrame(id: String, v: String): ByteArray =
            frame(id, byteArrayOf(3) + v.toByteArray(StandardCharsets.UTF_8))
        fun txxxFrame(desc: String, v: String): ByteArray =
            frame("TXXX", byteArrayOf(3) + desc.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0) + v.toByteArray(StandardCharsets.UTF_8))

        val frames = ByteArrayOutputStream().apply {
            write(textFrame("TIT2", title))
            write(textFrame("TPE1", artist))
            write(textFrame("TSRC", isrc))
            write(txxxFrame("BARCODE", barcode))
            write(textFrame("TRCK", track))
        }.toByteArray()
        val s = frames.size
        val syncSize = byteArrayOf(((s shr 21) and 0x7F).toByte(), ((s shr 14) and 0x7F).toByte(), ((s shr 7) and 0x7F).toByte(), (s and 0x7F).toByte())
        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
            write(byteArrayOf(3, 0, 0))
            write(syncSize)
            write(frames)
            write(ByteArray(32))
        }.toByteArray()
    }
}
