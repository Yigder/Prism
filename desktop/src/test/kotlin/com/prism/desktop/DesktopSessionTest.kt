package com.prism.desktop
import kotlin.test.*
class DesktopSessionTest {
    @Test fun stableIdsAndPositionRoundTrip() {
        val s=DesktopSession(listOf("ytm:abcdefghijk", "C:\\Music\\track.mp3"),1,12.5)
        assertEquals(s,DesktopSession.decode(s.encoded()))
    }
    @Test fun rejectsSignedUrlsAndInvalidIndices() {
        assertFalse(DesktopSession(listOf("https://example.test/signed"),0,1.0).valid())
        assertFalse(DesktopSession(listOf("ytm:abcdefghijk"),1,1.0).valid())
        assertFalse(DesktopSession(listOf("ytm:abcdefghijk"),0,Double.NaN).valid())
    }
}
