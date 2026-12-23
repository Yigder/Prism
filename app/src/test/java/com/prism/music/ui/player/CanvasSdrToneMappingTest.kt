package com.prism.music.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The canvas decoder is asked for SDR output (TextureView can't show HDR) only where it can matter. */
class CanvasSdrToneMappingTest {
    @Test fun hdrClipsAreToneMappedOnAndroid12Plus() {
        assertTrue(wantsSdrToneMapping(C.COLOR_TRANSFER_ST2084, MimeTypes.VIDEO_H265, 34))
        assertTrue(wantsSdrToneMapping(C.COLOR_TRANSFER_HLG, MimeTypes.VIDEO_H265, 31))
        assertTrue(wantsSdrToneMapping(C.COLOR_TRANSFER_ST2084, MimeTypes.VIDEO_H264, 34))
        assertTrue(wantsSdrToneMapping(Format.NO_VALUE, MimeTypes.VIDEO_DOLBY_VISION, 34))
        // HEVC whose HDR is only signalled inside the stream.
        assertTrue(wantsSdrToneMapping(Format.NO_VALUE, MimeTypes.VIDEO_H265, 34))
    }

    @Test fun plainSdrH264IsLeftAlone() {
        assertFalse(wantsSdrToneMapping(Format.NO_VALUE, MimeTypes.VIDEO_H264, 34))
        assertFalse(wantsSdrToneMapping(C.COLOR_TRANSFER_SDR, MimeTypes.VIDEO_H264, 34))
    }

    @Test fun olderAndroidIsNeverAsked() {
        assertFalse(wantsSdrToneMapping(C.COLOR_TRANSFER_ST2084, MimeTypes.VIDEO_H265, 30))
        assertFalse(wantsSdrToneMapping(C.COLOR_TRANSFER_HLG, MimeTypes.VIDEO_H265, 29))
    }
}
