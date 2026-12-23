package com.prism.music.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.prism.music.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/** Quality tier of a local audio file on the phone. */
enum class LocalQuality {
    ATMOS,
    LOSSLESS,
    LOSSY,
}

/**
 * The lossless add-on: lossless (FLAC, WAV, AIFF, ALAC) and Dolby Atmos (E-AC-3 JOC / AC-4) files on the phone
 * that match songs in Prism are played instead of YouTube's compressed stream.
 * YouTube Music itself has no lossless or Dolby Atmos audio, so this is where real lossless & Atmos come from.
 * Since 1.8.1 (#314) it also lists your own MP3/AAC/Ogg files when "Use your own song files" is on ([OwnFiles]).
 */
class LocalLossless(private val context: Context) {
    data class Track(
        val uri: Uri,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val mime: String,
        val size: Long,
        /** The file's name ("Song.opus"); read for your own lossy files ([OwnFiles]) and Atmos/MP4 detection. */
        val name: String = "",
        /** When the file last changed (seconds, the media store's); only for your own lossy files. */
        val modified: Long = 0,
        /** The bitrate the media store read from the file (Android 11+), in kbps; 0 = not known. */
        val tagKbps: Int = 0,
        /** Hz, from the media store (Android 14+); 0 = not known. */
        val sampleRate: Int = 0,
        /** Canonical 12-char uppercase ISRC read from embedded tags (FLAC/MP4/ID3/Ogg), if present. */
        val isrc: String = "",
        /** Canonical album Barcode / UPC / EAN (leading zeros stripped) read from embedded tags, if present. */
        val barcode: String = "",
        /** Album name from embedded tags or MediaStore. */
        val album: String = "",
        /** Track number on the album/disc (1-based; 0 = unknown), used to pair tracks sharing a Barcode. */
        val trackNumber: Int = 0,
        /** Disc number (1-based; 0 = unknown), used alongside [trackNumber] when pairing by Barcode. */
        val discNumber: Int = 0,
        /** Audio bit depth read from file headers (e.g. 16 or 24 for FLAC/WAV/AIFF/ALAC; 0 = unknown). */
        val bitDepth: Int = 0,
    ) {
        /** Dolby Atmos / Dolby Digital Plus JOC / AC-4 track. */
        val atmos: Boolean get() = OwnFiles.isAtmosMime(mime)
        /** Specifically E-AC-3 JOC (Dolby Digital Plus with Joint Object Coding). */
        val isJoc: Boolean get() = mime.contains("joc", true) || mime.contains("ec+3", true)
        /** One of your own MP3/AAC/Ogg files (1.8.1, #314), not lossless or Atmos. */
        val lossy: Boolean get() = OwnFiles.isLossyMime(mime)
        /** Quality tier of this file. */
        val quality: LocalQuality get() = when {
            atmos -> LocalQuality.ATMOS
            !lossy -> LocalQuality.LOSSLESS
            else -> LocalQuality.LOSSY
        }
        /** True for 24-bit (or higher) lossless files, matching Apple Music's Hi-Res Lossless badge (16-bit stays Lossless). */
        val isHiResLossless: Boolean
            get() = quality == LocalQuality.LOSSLESS && (bitDepth >= 24 || (bitDepth == 0 && sampleRate > 48_000))
        val format: String get() = when {
            atmos -> "Dolby Atmos"
            mime.contains("flac", true) -> "FLAC"
            mime.contains("wav", true) -> "WAV"
            mime.contains("aif", true) -> "AIFF"
            mime.contains("alac", true) -> "ALAC"
            else -> OwnFiles.formatOf(mime, name) ?: "Lossless"
        }
        val kbps: Int get() = if (durationMs > 0) (size * 8 / durationMs).toInt() else 0
        /** The audio's own bitrate when the media store knows it (a cover picture in the tags would add to [kbps]). */
        val bitrateKbps: Int get() = tagKbps.takeIf { it > 0 } ?: kbps
        /** Lossless sync's key for the file: its uri (as in 1.8.0), or for your own files its uri and when it changed. */
        val key: String get() = if (lossy) OwnFiles.key(uri.toString(), modified) else uri.toString()
    }

    /** Available local quality files matching a single song. */
    data class SongQualities(
        val atmos: Track? = null,
        val lossless: Track? = null,
        val lossy: Track? = null,
    ) {
        val hasBothAtmosAndLossless: Boolean get() = atmos != null && lossless != null
        fun trackFor(quality: LocalQuality): Track? = when (quality) {
            LocalQuality.ATMOS -> atmos
            LocalQuality.LOSSLESS -> lossless
            LocalQuality.LOSSY -> lossy
        }
    }

    private val mimes = listOf("audio/flac", "audio/x-flac", "audio/wav", "audio/x-wav", "audio/wave", "audio/aiff", "audio/x-aiff")
    /** MP4 audio: ALAC, Dolby Atmos (E-AC-3 JOC / AC-4), or AAC inside, which only the file itself says ([probeAudioMime]). */
    private val mp4Mimes = OwnFiles.MP4_MIMES
    private val atmosMimes = OwnFiles.ATMOS_MIMES
    private val mp4CodecChecks by lazy { context.getSharedPreferences("lossless_mp4_codec_v2", Context.MODE_PRIVATE) }
    private val audioTagCache by lazy { context.getSharedPreferences("lossless_audio_tags_v2", Context.MODE_PRIVATE) }
    private val qualityPrefs by lazy { context.getSharedPreferences("local_quality_prefs", Context.MODE_PRIVATE) }

    private val _preferredQuality = MutableStateFlow(
        runCatching {
            when (qualityPrefs.getString(PREF_QUALITY, null)) {
                LocalQuality.ATMOS.name -> LocalQuality.ATMOS
                else -> LocalQuality.LOSSLESS
            }
        }.getOrDefault(LocalQuality.LOSSLESS),
    )
    /** Preferred quality when a song has both Dolby Atmos and Lossless local files. */
    val preferredQuality: StateFlow<LocalQuality> = _preferredQuality

    /** Per-song quality overrides for the current session (e.g. toggling on a local or YTM track). */
    val songQualityOverrides = ConcurrentHashMap<String, LocalQuality>()

    fun setPreferredQuality(quality: LocalQuality) {
        if (quality != LocalQuality.ATMOS && quality != LocalQuality.LOSSLESS) return
        _preferredQuality.value = quality
        runCatching { qualityPrefs.edit().putString(PREF_QUALITY, quality.name).apply() }
    }

    /**
     * Inspects the real audio codec inside an .m4a/.mp4/.ec3 file using Android's MediaExtractor, cached once per file
     * (by MediaStore id + size). Distinguishes Dolby Atmos (`audio/eac3-joc`, `audio/eac3`, `audio/ac4`),
     * Apple Lossless (`audio/alac`), FLAC (`audio/flac`), and AAC (`audio/mp4a-latm`).
     */
    fun probeAudioMime(uri: Uri, key: String): String {
        mp4CodecChecks.getString(key, null)?.let { return it }
        val detected = runCatching {
            val x = android.media.MediaExtractor()
            try {
                x.setDataSource(context, uri, null)
                val trackMimes = (0 until x.trackCount).mapNotNull { i ->
                    x.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.lowercase()
                }.filter { it.startsWith("audio/") }
                // Prefer Atmos (E-AC-3 JOC > AC-4 > E-AC-3), then Lossless (ALAC / FLAC), then first audio track (AAC).
                trackMimes.firstOrNull { it.contains("eac3-joc") || it.contains("ec+3") }
                    ?: trackMimes.firstOrNull { it.contains("ac4") || it.contains("ac-4") }
                    ?: trackMimes.firstOrNull { it.contains("eac3") || it.contains("ec-3") }
                    ?: trackMimes.firstOrNull { it.contains("alac") }
                    ?: trackMimes.firstOrNull { it.contains("flac") }
                    ?: trackMimes.firstOrNull()
                    ?: ""
            } finally { x.release() }
        }.getOrDefault("")
        mp4CodecChecks.edit().putString(key, detected).apply()
        return detected
    }

    /**
     * Reads embedded ISRC, Barcode/UPC/EAN, and fallback title/artist/album/track tags via [AudioTagReader],
     * cached once per file by MediaStore id + size.
     */
    fun probeAudioTags(
        uri: Uri,
        key: String,
        pendingEdits: MutableMap<String, String>? = null,
    ): AudioTagReader.AudioTags {
        audioTagCache.getString(key, null)?.let { return AudioTagReader.AudioTags.decode(it) }
        val tags = AudioTagReader.read(context, uri)
        val encoded = tags.encode()
        if (pendingEdits != null) pendingEdits[key] = encoded
        else runCatching { audioTagCache.edit().putString(key, encoded).apply() }
        return tags
    }

    private fun resolveTitle(mediaTitle: String, displayName: String, embeddedTitle: String): String {
        if (embeddedTitle.isBlank()) return mediaTitle
        val t = mediaTitle.trim()
        if (t.isBlank()) return embeddedTitle
        val baseName = displayName.substringBeforeLast('.').trim()
        val lower = t.lowercase()
        val looksLikeFilename = (baseName.isNotEmpty() && t.equals(baseName, ignoreCase = true)) ||
            lower.endsWith(".m4a") || lower.endsWith(".mp4") || lower.endsWith(".flac") ||
            lower.endsWith(".ec3") || lower.endsWith(".eac3") || lower.endsWith(".aac")
        return if (looksLikeFilename) embeddedTitle else mediaTitle
    }

    private fun resolveArtist(mediaArtist: String, embeddedArtist: String): String {
        if (embeddedArtist.isBlank()) return mediaArtist
        val a = mediaArtist.trim().lowercase()
        val unknown = a.isEmpty() || a == "<unknown>" || a == "unknown" || a == "unknown artist"
        return if (unknown) embeddedArtist else mediaArtist
    }

    /** Builds a [Track] for a file from [LocalMusic], probing MP4/M4A codecs and cached embedded tags. */
    fun trackForLocal(local: LocalMusic.Track): Track {
        val rawMime = local.mime.lowercase()
        val idNum = local.song.id.removePrefix(Song.LOCAL_PREFIX)
        val key = "$idNum:${local.size}"
        val resolvedMime = when {
            rawMime in mp4Mimes || rawMime.isBlank() -> {
                val probed = probeAudioMime(local.uri, key)
                probed.ifBlank { local.mime }
            }
            OwnFiles.isAtmosMime(rawMime) -> {
                val probed = probeAudioMime(local.uri, key)
                if (OwnFiles.isAtmosMime(probed)) probed else local.mime
            }
            else -> local.mime
        }
        val tags = probeAudioTags(local.uri, key)
        return Track(
            uri = local.uri,
            title = resolveTitle(local.song.title, "", tags.title),
            artist = resolveArtist(local.song.artistText, tags.artist),
            durationMs = local.song.durationSec * 1000L,
            mime = resolvedMime,
            size = local.size,
            sampleRate = tags.sampleRate,
            isrc = tags.isrc,
            barcode = tags.barcode,
            album = tags.album.ifBlank { local.song.album?.title.orEmpty() },
            trackNumber = tags.trackNumber.takeIf { it > 0 } ?: local.trackNumber,
            discNumber = tags.discNumber,
            bitDepth = tags.bitDepth,
        )
    }

    @Volatile private var byTitle: Map<String, List<Track>> = emptyMap()
    @Volatile private var byIsrc: Map<String, List<Track>> = emptyMap()
    @Volatile private var byBarcode: Map<String, List<Track>> = emptyMap()
    /** Every lossless, Atmos, and own file found in the last scan. */
    @Volatile var tracks: List<Track> = emptyList()
        private set
    /** Files lossless sync has tied to a song, by video id: these always match, whatever their tags say. */
    @Volatile var linked: Map<String, Uri> = emptyMap()
    /** All synced files tied to a song (when a song has both Atmos and Lossless files linked by sync). */
    @Volatile var linkedAll: Map<String, List<Uri>> = emptyMap()
        private set
    /** Songs Prism has matched to a file, by video id (for stats). */
    val matched = ConcurrentHashMap<String, Track>()
    /** Files this phone couldn't decode (ALAC/Atmos without a decoder, #135): another copy or stream plays instead, this run. */
    val unplayable: MutableSet<Uri> = ConcurrentHashMap.newKeySet()
    /**
     * Songs whose file was set aside so ([setAside]), by video id -> the file's format ("ALAC"): Stats for nerds says on
     * the song that its stream plays because this phone can't decode the file (1.8.4.1; Reddit took the quiet stream for
     * ALAC not being supported at all). This run only, as [unplayable].
     */
    val streamInstead = ConcurrentHashMap<String, String>()
    /** How many lossless (and Atmos) files were found in the last scan (-1 = not scanned). */
    val found = MutableStateFlow(-1)
    /** How many Dolby Atmos files were found in the last scan (-1 = not scanned). */
    val atmosFound = MutableStateFlow(-1)
    /** How many of your own lossy files the last scan found; -1 = not looked for. */
    val ownFound = MutableStateFlow(-1)
    /** Incremented whenever the local track index or sync links change, so player UI refreshes available qualities. */
    val scanGeneration = MutableStateFlow(0)

    fun setLinkedAll(all: Map<String, List<Uri>>) {
        linkedAll = all
        scanGeneration.value = scanGeneration.value + 1
    }

    fun hasPermission(): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Lists the files on the phone: lossless ones when [lossless], Dolby Atmos ones when [atmos],
     * and MP3/AAC/Ogg files when [lossy]. When [includeAllLossy] is true, every local lossy file
     * (including AAC files with unknown MediaStore bitrate) is kept so local files can always be
     * preferred over streaming. Embedded ISRC, Barcode/UPC/EAN, and fallback tags are read once per
     * file and cached.
     */
    suspend fun scan(
        lossless: Boolean = true,
        lossy: Boolean = true,
        atmos: Boolean = lossless,
        includeAllLossy: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        if (!hasPermission()) { found.value = -1; atmosFound.value = -1; ownFound.value = -1; return@withContext }
        val tracks = mutableListOf<Track>()
        val seenUris = HashSet<Uri>()
        val pendingTagEdits = HashMap<String, String>()
        var tagReads = 0

        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.SIZE,
        )
        // Extended columns: display name, modified time, album, track, bitrate (Android 11+), sample rate (Android 14+).
        val extProjection = projection + listOfNotNull(
            MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK,
            if (Build.VERSION.SDK_INT >= 30) "bitrate" else null,
            if (Build.VERSION.SDK_INT >= 34) "samplerate" else null,
        )
        fun readBitrateKbps(c: android.database.Cursor): Int =
            if (Build.VERSION.SDK_INT >= 30) c.getColumnIndex("bitrate").takeIf { it >= 0 }?.let { (c.getLong(it) / 1000).toInt() } ?: 0 else 0
        fun readSampleRate(c: android.database.Cursor): Int =
            if (Build.VERSION.SDK_INT >= 34) c.getColumnIndex("samplerate").takeIf { it >= 0 }?.let { c.getInt(it) } ?: 0 else 0

        fun buildTrack(
            id: Long,
            uri: Uri,
            mediaTitle: String,
            mediaArtist: String,
            durationMs: Long,
            mime: String,
            size: Long,
            name: String,
            modified: Long,
            mediaAlbum: String,
            mediaTrackRaw: Int,
            tagKbps: Int,
            sampleRate: Int,
        ): Track {
            val key = "$id:$size"
            val tags = if (audioTagCache.contains(key) || tagReads++ < MAX_TAG_PROBES) {
                probeAudioTags(uri, key, pendingTagEdits)
            } else {
                AudioTagReader.AudioTags.EMPTY
            }
            val cleanAlbum = mediaAlbum.trim().takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
            val mediaTrack = if (mediaTrackRaw > 0) mediaTrackRaw % 1000 else 0
            val mediaDisc = if (mediaTrackRaw >= 1000) mediaTrackRaw / 1000 else 0
            return Track(
                uri = uri,
                title = resolveTitle(mediaTitle, name, tags.title),
                artist = resolveArtist(mediaArtist, tags.artist),
                durationMs = durationMs,
                mime = mime,
                size = size,
                name = name,
                modified = modified,
                tagKbps = tagKbps,
                sampleRate = sampleRate.takeIf { it > 0 } ?: tags.sampleRate,
                isrc = tags.isrc,
                barcode = tags.barcode,
                album = tags.album.ifBlank { cleanAlbum },
                trackNumber = tags.trackNumber.takeIf { it > 0 } ?: mediaTrack,
                discNumber = tags.discNumber.takeIf { it > 0 } ?: mediaDisc,
                bitDepth = tags.bitDepth,
            )
        }

        if (lossless) {
            val selection = "${MediaStore.Audio.Media.MIME_TYPE} IN (${mimes.joinToString { "?" }}) OR " +
                "LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.flac'"
            runCatching {
                context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, extProjection, selection, mimes.toTypedArray(), null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val title = c.getString(1) ?: continue
                        if (!seenUris.add(uri)) continue
                        val name = c.getString(6) ?: ""
                        val rawMime = c.getString(4)?.takeIf { it.isNotBlank() } ?: if (name.endsWith(".flac", true)) "audio/flac" else ""
                        tracks += buildTrack(
                            id = id, uri = uri, mediaTitle = title, mediaArtist = c.getString(2) ?: "",
                            durationMs = c.getLong(3), mime = rawMime, size = c.getLong(5),
                            name = name, modified = c.getLong(7), mediaAlbum = c.getString(8) ?: "",
                            mediaTrackRaw = c.getInt(9), tagKbps = readBitrateKbps(c), sampleRate = readSampleRate(c),
                        )
                    }
                }
            }
        }
        // Direct Dolby Atmos files (.ec3 / .eac3 / audio/eac3-joc / audio/eac3 / audio/ac4).
        if (atmos) {
            val selection = "${MediaStore.Audio.Media.MIME_TYPE} IN (${atmosMimes.joinToString { "?" }}) OR " +
                "LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.ec3' OR LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.eac3'"
            runCatching {
                context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, extProjection, selection, atmosMimes.toTypedArray(), null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val title = c.getString(1) ?: continue
                        if (!seenUris.add(uri)) continue
                        val rawMime = c.getString(4) ?: "audio/eac3-joc"
                        val size = c.getLong(5)
                        val probed = probeAudioMime(uri, "$id:$size")
                        val finalMime = if (OwnFiles.isAtmosMime(probed)) probed else if (OwnFiles.isAtmosMime(rawMime)) rawMime else "audio/eac3-joc"
                        tracks += buildTrack(
                            id = id, uri = uri, mediaTitle = title, mediaArtist = c.getString(2) ?: "",
                            durationMs = c.getLong(3), mime = finalMime, size = size,
                            name = c.getString(6) ?: "", modified = c.getLong(7), mediaAlbum = c.getString(8) ?: "",
                            mediaTrackRaw = c.getInt(9), tagKbps = readBitrateKbps(c), sampleRate = readSampleRate(c),
                        )
                    }
                }
            }.onFailure { android.util.Log.w("PrismLossless", "the Atmos pass failed", it) }
        }
        if (lossy) runCatching {
            val selection = "${MediaStore.Audio.Media.MIME_TYPE} IN (${OwnFiles.LOSSY_MIMES.joinToString { "?" }}) OR " +
                "LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.aac'"
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, extProjection, selection, OwnFiles.LOSSY_MIMES.toTypedArray(), null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    if (uri in seenUris) continue
                    val title = c.getString(1) ?: continue
                    val name = c.getString(6) ?: ""
                    val mime = c.getString(4)?.takeIf { it.isNotBlank() } ?: if (name.endsWith(".aac", true)) "audio/aac" else continue
                    val t = buildTrack(
                        id = id, uri = uri, mediaTitle = title, mediaArtist = c.getString(2) ?: "",
                        durationMs = c.getLong(3), mime = mime, size = c.getLong(5),
                        name = name, modified = c.getLong(7), mediaAlbum = c.getString(8) ?: "",
                        mediaTrackRaw = c.getInt(9), tagKbps = readBitrateKbps(c), sampleRate = readSampleRate(c),
                    )
                    if ((includeAllLossy || PlaySourceRule.beatsStream(t)) && seenUris.add(uri)) tracks += t
                }
            }
        }.onFailure { android.util.Log.w("PrismLossless", "the MP3/AAC/Ogg pass failed", it) }
        // MP4/M4A pass: .m4a / .mp4 audio can hold Dolby Atmos (E-AC-3 JOC / AC-4), ALAC, FLAC, or AAC.
        // Each file is probed once via MediaExtractor and cached. Likely Atmos/ALAC files are probed first.
        if (lossless || atmos || lossy) runCatching {
            data class Mp4Row(
                val id: Long, val uri: Uri, val title: String, val artist: String, val durationMs: Long,
                val mime: String, val size: Long, val name: String, val modified: Long,
                val album: String, val trackRaw: Int, val tagKbps: Int, val sampleRate: Int,
            ) {
                val key: String get() = "$id:$size"
                val priority: Int get() {
                    val n = name.lowercase()
                    val t = title.lowercase()
                    val approxKbps = if (tagKbps > 0) tagKbps else if (durationMs > 0) (size * 8 / durationMs).toInt() else 0
                    return when {
                        n.contains("atmos") || n.contains("dolby") || n.contains("eac3") || n.contains("ec3") || t.contains("atmos") -> 0
                        n.contains("alac") || n.contains("lossless") || approxKbps >= 384 -> 1
                        else -> 2
                    }
                }
            }
            val rows = ArrayList<Mp4Row>()
            val mp4 = "${MediaStore.Audio.Media.MIME_TYPE} IN (${mp4Mimes.joinToString { "?" }}) OR " +
                "LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.m4a' OR LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) LIKE '%.mp4'"
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, extProjection, mp4, mp4Mimes.toTypedArray(), null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    if (uri in seenUris) continue
                    val title = c.getString(1) ?: continue
                    rows += Mp4Row(
                        id, uri, title, c.getString(2) ?: "", c.getLong(3), c.getString(4) ?: "audio/mp4", c.getLong(5),
                        c.getString(6) ?: "", c.getLong(7), c.getString(8) ?: "", c.getInt(9),
                        readBitrateKbps(c), readSampleRate(c),
                    )
                }
            }
            // Cached rows take zero I/O; uncached rows are prioritized so Atmos & ALAC are detected immediately.
            rows.sortWith(compareBy({ !mp4CodecChecks.contains(it.key) }, { it.priority }))
            var reads = 0
            for (r in rows) {
                if (!mp4CodecChecks.contains(r.key) && reads++ >= MAX_MP4_PROBES) continue
                val probed = probeAudioMime(r.uri, r.key)
                when {
                    OwnFiles.isAtmosMime(probed) -> if (atmos && seenUris.add(r.uri)) {
                        tracks += buildTrack(
                            id = r.id, uri = r.uri, mediaTitle = r.title, mediaArtist = r.artist,
                            durationMs = r.durationMs, mime = probed, size = r.size,
                            name = r.name, modified = r.modified, mediaAlbum = r.album,
                            mediaTrackRaw = r.trackRaw, tagKbps = r.tagKbps, sampleRate = r.sampleRate,
                        )
                    }
                    OwnFiles.isLosslessMime(probed) -> if (lossless && seenUris.add(r.uri)) {
                        tracks += buildTrack(
                            id = r.id, uri = r.uri, mediaTitle = r.title, mediaArtist = r.artist,
                            durationMs = r.durationMs, mime = probed, size = r.size,
                            name = r.name, modified = r.modified, mediaAlbum = r.album,
                            mediaTrackRaw = r.trackRaw, tagKbps = r.tagKbps, sampleRate = r.sampleRate,
                        )
                    }
                    lossy -> {
                        val t = buildTrack(
                            id = r.id, uri = r.uri, mediaTitle = r.title, mediaArtist = r.artist,
                            durationMs = r.durationMs, mime = r.mime, size = r.size,
                            name = r.name, modified = r.modified, mediaAlbum = r.album,
                            mediaTrackRaw = r.trackRaw, tagKbps = r.tagKbps, sampleRate = r.sampleRate,
                        )
                        if ((includeAllLossy || PlaySourceRule.beatsStream(t)) && seenUris.add(r.uri)) tracks += t
                    }
                }
            }
        }.onFailure { android.util.Log.w("PrismLossless", "the .m4a pass failed", it) }

        if (pendingTagEdits.isNotEmpty()) {
            runCatching {
                audioTagCache.edit().apply {
                    for ((k, v) in pendingTagEdits) putString(k, v)
                }.apply()
            }
        }
        use(tracks)
        found.value = tracks.count { !it.lossy }
        atmosFound.value = tracks.count { it.atmos }
        ownFound.value = if (lossy) tracks.count { it.lossy } else -1
    }

    /** The files a scan found, lossless & Atmos first, lossy after. */
    internal fun use(found: List<Track>) {
        val ordered = found.sortedBy { if (it.lossy) 1 else 0 }
        // Index by normalized title (and cleaned title), canonical ISRC, and canonical Barcode.
        val grouped = HashMap<String, MutableList<Track>>()
        val isrcGrouped = HashMap<String, MutableList<Track>>()
        val barcodeGrouped = HashMap<String, MutableList<Track>>()
        for (t in ordered) {
            val primaryKey = norm(if (t.lossy) OwnFiles.clean(t.title, t.artist).title else t.title)
            if (primaryKey.isNotBlank()) grouped.getOrPut(primaryKey) { ArrayList() }.add(t)
            val cleanedKey = norm(OwnFiles.clean(t.title, t.artist).title)
            if (cleanedKey.isNotBlank() && cleanedKey != primaryKey) {
                grouped.getOrPut(cleanedKey) { ArrayList() }.add(t)
            }
            val isrcKey = AudioTagReader.normalizeIsrc(t.isrc)
            if (isrcKey.isNotBlank()) isrcGrouped.getOrPut(isrcKey) { ArrayList() }.add(t)
            val barcodeKey = AudioTagReader.normalizeBarcode(t.barcode)
            if (barcodeKey.isNotBlank()) barcodeGrouped.getOrPut(barcodeKey) { ArrayList() }.add(t)
        }
        byTitle = grouped
        byIsrc = isrcGrouped
        byBarcode = barcodeGrouped
        tracks = ordered
        matched.clear()
        scanGeneration.value = scanGeneration.value + 1
    }

    /**
     * Finds all available local quality versions (Dolby Atmos, Lossless, Lossy) matching [song].
     *
     * Does NOT reject matches based on duration difference (Dolby Atmos masters are often much longer
     * than stereo Lossless or streaming versions). Expands candidate matches transitively by embedded
     * ISRC and album Barcode/UPC/EAN (+ track number or title) so differently-titled sibling masters
     * of the same recording always pair together.
     */
    fun variants(
        song: Song,
        selfTrack: Track? = null,
        lossless: Boolean = true,
        atmos: Boolean = true,
        lossy: Boolean = true,
        strictLossy: Boolean = true,
    ): SongQualities {
        if (song.isVideo || song.isLive || song.isEpisode) return SongQualities()
        fun allowed(t: Track) = t.uri !in unplayable && when (t.quality) {
            LocalQuality.ATMOS -> atmos
            LocalQuality.LOSSLESS -> lossless
            LocalQuality.LOSSY -> lossy && (!strictLossy || PlaySourceRule.beatsStream(t))
        }

        val tiedUris = buildList {
            linkedAll[song.id]?.let(::addAll)
            linked[song.id]?.let(::add)
        }.distinct()
        val tiedAllTracks = if (tiedUris.isEmpty()) emptyList() else tiedUris.mapNotNull { uri ->
            tracks.firstOrNull { it.uri == uri && it.uri !in unplayable }
        }
        val tiedTracks = tiedAllTracks.filter(::allowed)

        val titleKeys = buildList {
            norm(song.title).takeIf { it.isNotBlank() }?.let(::add)
            norm(OwnFiles.clean(song.title, song.primaryArtist).title).takeIf { it.isNotBlank() }?.let(::add)
        }.distinct()
        val titleCandidates = if (byTitle.isEmpty()) emptyList() else titleKeys.flatMap { byTitle[it].orEmpty() }
            .distinctBy { it.uri }
            .filter { it.uri !in unplayable }

        val artist = norm(song.primaryArtist)
        val songArtistNames = song.artists.flatMap { OwnFiles.artistNames(it.name) }.toSet()
        val songAlbum = norm(song.album?.title.orEmpty())

        fun matchesArtistOrAlbum(t: Track, allowBlankArtist: Boolean): Boolean {
            val cleaned = OwnFiles.clean(t.title, t.artist)
            val a = norm(cleaned.artist).ifBlank { norm(t.artist) }
            val fileArtists = OwnFiles.artistNames(cleaned.artist).toSet()
            val artistOk = (allowBlankArtist && (artist.isBlank() || a.isBlank())) ||
                (artist.isNotBlank() && a.isNotBlank() && (a.contains(artist) || artist.contains(a))) ||
                (songArtistNames.isNotEmpty() && fileArtists.any { it in songArtistNames })
            if (artistOk) return true
            val trackAlbum = norm(t.album)
            return songAlbum.isNotBlank() && trackAlbum.isNotBlank() &&
                (trackAlbum == songAlbum || trackAlbum.contains(songAlbum) || songAlbum.contains(trackAlbum))
        }

        fun matchesMetadata(t: Track): Boolean {
            if (t.lossy) {
                if (strictLossy) return OwnFiles.sameSong(t.title, t.artist, t.durationMs, song)
                // Always-prefer-local mode: match by cleaned title + artist (or album), ignoring duration differences.
                return matchesArtistOrAlbum(t, allowBlankArtist = artist.isBlank())
            }
            // Atmos & Lossless: match by title + artist (or album), NEVER rejecting on duration.
            return matchesArtistOrAlbum(t, allowBlankArtist = true)
        }

        val metadataSeedMatches = titleCandidates.filter(::matchesMetadata)

        // Transitive ISRC & Barcode expansion: any matched local copy (including selfTrack or a matched AAC/FLAC/Atmos)
        // pulls in all sibling local versions that share its ISRC or its album Barcode + track/title.
        val expanded = LinkedHashMap<Uri, Track>()
        val queue = ArrayDeque<Track>()
        fun seed(t: Track) {
            if (t.uri !in unplayable && expanded.putIfAbsent(t.uri, t) == null) {
                queue.addLast(t)
            }
        }
        selfTrack?.let(::seed)
        tiedAllTracks.forEach(::seed)
        metadataSeedMatches.forEach(::seed)

        fun cleanNormTitle(t: Track): String = norm(OwnFiles.clean(t.title, t.artist).title).ifBlank { norm(t.title) }

        fun sameBarcodeTrack(ref: Track, cand: Track): Boolean {
            if (ref.trackNumber > 0 && cand.trackNumber > 0) {
                val discOk = ref.discNumber <= 0 || cand.discNumber <= 0 || ref.discNumber == cand.discNumber
                return ref.trackNumber == cand.trackNumber && discOk
            }
            val rt = cleanNormTitle(ref)
            val ct = cleanNormTitle(cand)
            if (rt.isNotBlank() && ct.isNotBlank()) {
                if (rt == ct) return true
                if (minOf(rt.length, ct.length) >= 3 && (rt.contains(ct) || ct.contains(rt))) return true
            }
            return false
        }

        val visitedIsrcs = HashSet<String>()
        val visitedBarcodes = HashSet<String>()
        while (queue.isNotEmpty()) {
            val ref = queue.removeFirst()
            val refIsrc = AudioTagReader.normalizeIsrc(ref.isrc)
            if (refIsrc.isNotEmpty() && visitedIsrcs.add(refIsrc)) {
                byIsrc[refIsrc].orEmpty().forEach { cand ->
                    if (cand.uri !in unplayable && expanded.putIfAbsent(cand.uri, cand) == null) {
                        queue.addLast(cand)
                    }
                }
            }
            val refBarcode = AudioTagReader.normalizeBarcode(ref.barcode)
            if (refBarcode.isNotEmpty() && visitedBarcodes.add("$refBarcode:${ref.discNumber}:${ref.trackNumber}:${cleanNormTitle(ref)}")) {
                byBarcode[refBarcode].orEmpty().forEach { cand ->
                    if (cand.uri !in unplayable && sameBarcodeTrack(ref, cand) && expanded.putIfAbsent(cand.uri, cand) == null) {
                        queue.addLast(cand)
                    }
                }
            }
        }

        val allowedMatches = expanded.values.filter(::allowed)
        val seedIsrcs = buildSet {
            selfTrack?.let { AudioTagReader.normalizeIsrc(it.isrc).takeIf(String::isNotEmpty)?.let(::add) }
            tiedTracks.forEach { AudioTagReader.normalizeIsrc(it.isrc).takeIf(String::isNotEmpty)?.let(::add) }
        }
        fun isrcBoost(t: Track): Int =
            if (seedIsrcs.isNotEmpty() && AudioTagReader.normalizeIsrc(t.isrc) in seedIsrcs) 0 else 1

        val allAtmos = buildList {
            if (selfTrack != null && selfTrack.atmos && allowed(selfTrack)) add(selfTrack)
            tiedTracks.filter { it.atmos }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
            allowedMatches.filter { it.atmos }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
        }
        val allLossless = buildList {
            if (selfTrack != null && selfTrack.quality == LocalQuality.LOSSLESS && allowed(selfTrack)) add(selfTrack)
            tiedTracks.filter { it.quality == LocalQuality.LOSSLESS }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
            allowedMatches.filter { it.quality == LocalQuality.LOSSLESS }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
        }
        val allLossy = buildList {
            if (selfTrack != null && selfTrack.lossy && allowed(selfTrack)) add(selfTrack)
            tiedTracks.filter { it.lossy }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
            allowedMatches.filter { it.lossy }.forEach { if (none { e -> e.uri == it.uri }) add(it) }
        }

        val bestAtmos = allAtmos.firstOrNull { selfTrack != null && it.uri == selfTrack.uri }
            ?: allAtmos.minWithOrNull(compareBy<Track>({ isrcBoost(it) }, { !it.isJoc }, { -it.bitrateKbps }))
        val bestLossless = allLossless.firstOrNull { selfTrack != null && it.uri == selfTrack.uri }
            ?: allLossless.minWithOrNull(compareBy<Track>({ isrcBoost(it) }, { -it.bitDepth }, { -it.sampleRate }, { -it.bitrateKbps }))
        val bestLossy = allLossy.firstOrNull { selfTrack != null && it.uri == selfTrack.uri }
            ?: allLossy.minWithOrNull(compareBy<Track>({ isrcBoost(it) }, { -it.bitrateKbps }))

        return SongQualities(atmos = bestAtmos, lossless = bestLossless, lossy = bestLossy)
    }

    /**
     * The file a song plays from, if there is one ([PlaySourceRule]: Atmos/Lossless, then your own lossy file, then the stream):
     * respects [preferred] (or the listener's per-song / saved preference) when both Atmos and Lossless files exist.
     * [lossless] / [lossy]: which kinds are allowed; [strictLossy] = false matches any local lossy file regardless of bitrate/duration.
     */
    fun match(
        song: Song,
        lossless: Boolean = true,
        lossy: Boolean = true,
        note: Boolean = true,
        preferred: LocalQuality? = null,
        atmos: Boolean = lossless,
        strictLossy: Boolean = true,
    ): Track? {
        if (byTitle.isEmpty() && byIsrc.isEmpty() && byBarcode.isEmpty() && linked.isEmpty() && linkedAll.isEmpty()) return null
        if (song.isVideo) return null
        val v = variants(song, lossless = lossless, atmos = atmos, lossy = lossy, strictLossy = strictLossy)
        val want = preferred ?: songQualityOverrides[song.id] ?: _preferredQuality.value
        val hit = when (want) {
            LocalQuality.ATMOS -> v.atmos ?: v.lossless ?: v.lossy
            LocalQuality.LOSSLESS -> v.lossless ?: v.atmos ?: v.lossy
            LocalQuality.LOSSY -> v.lossy ?: v.lossless ?: v.atmos
        } ?: return null
        // [note]: a play, kept for the stats; a song row only asking (#385) isn't one.
        if (note) matched[song.id] = hit
        return hit
    }

    /**
     * The file [songId] played from won't decode on this phone (ALAC/Atmos without a decoder, #135): it's set aside for
     * this run, so another version or the song's stream plays, and the song is noted in [streamInstead]. False when
     * there's nothing to set aside (no file matched, or it already was): the error is then the song's own.
     */
    fun setAside(songId: String): Boolean {
        val track = matched[songId] ?: return false
        if (!unplayable.add(track.uri)) return false
        streamInstead[songId] = track.format
        // The stream plays now: the file's size no longer stands for what's playing (Stats for nerds' bitrate).
        matched.remove(songId)
        scanGeneration.value = scanGeneration.value + 1
        return true
    }

    companion object {
        /** .m4a/.mp4 files opened per scan to detect Dolby Atmos (E-AC-3 JOC / AC-4) vs ALAC vs AAC. */
        private const val MAX_MP4_PROBES = 10_000
        /** Files whose headers are parsed per scan for ISRC / Barcode / fallback tags (cached after first scan). */
        private const val MAX_TAG_PROBES = 10_000
        private const val PREF_QUALITY = "preferred_quality"
        val permission: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

        /** "Mr. Brightside (Remastered 2020) [Dolby Atmos]" -> "mr brightside" */
        fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(BRACKETS, "")
            .replace(VERSION_TAIL, "")
            .replace(FEATURING, "")
            .replace(NOT_WORD, "")
            .replace(SPACES, " ")
            .trim()

        // Compiled once: song rows ask the matcher too (#385), not only playback.
        private val BRACKETS = Regex("\\(.*?\\)|\\[.*?]")
        private val VERSION_TAIL = Regex("\\s-\\s.*(remaster|version|edit|mix|live|atmos|dolby|spatial|lossless|hi-res|hires|stereo|explicit|clean|single|album).*")
        private val FEATURING = Regex("\\b(feat|ft|featuring)\\b.*")
        private val NOT_WORD = Regex("[^\\p{L}\\p{N} ]")
        private val SPACES = Regex("\\s+")
    }
}
