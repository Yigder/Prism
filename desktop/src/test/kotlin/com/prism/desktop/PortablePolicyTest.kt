package com.prism.desktop

import com.prism.music.data.prefs.PrismPortablePolicy
import com.prism.music.playback.SongAdjustment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortablePolicyTest {
    @Test fun nativeAppearanceOnly() {
        assertTrue(PrismPortablePolicy.accepts("glass_blur","f:0.0",true))
        assertFalse(PrismPortablePolicy.accepts("glass_blur","f:0.0",false))
        assertFalse(PrismPortablePolicy.accepts("cookie","s:secret",true))
        assertFalse(PrismPortablePolicy.accepts("nav_style","s:RAIL",true))
        assertFalse(PrismPortablePolicy.accepts("glass_blur","f:NaN",true))
        assertFalse(PrismPortablePolicy.songKey("local:C:/private.mp3"))
        assertTrue(PrismPortablePolicy.songKey("ytm:abcdefghijk"))
        assertEquals("1.25:-3",SongAdjustment.decode("1.25:-3").encoded())
    }
    @Test fun syncedLyrics() {
        val l=DesktopLyrics(DesktopLyrics.parse("[00:05.0][00:15.500]One\n[00:20.12]Two\n[00:65.00]Invalid"),null)
        assertEquals(listOf(5000L,15500L,20120L),l.lines.map { it.ms })
        assertEquals(-1,l.indexAt(0));assertEquals(0,l.indexAt(5000));assertEquals(1,l.indexAt(20000));assertEquals(2,l.indexAt(21000))
    }
}
