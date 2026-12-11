package com.prism.music

import org.junit.Assert.*
import org.junit.Test

class PrismScrollAdaptiveTest {
    @Test fun slowFastAndInterruptedReversal() {
        val d = PrismScrollDirection(28f)
        repeat(13) { assertNull(d.consume(0f, -2f, true, true, false)) }
        assertEquals(true, d.consume(0f, -2f, true, true, false))
        assertNull(d.consume(0f, -100f, true, true, true))
        assertEquals(false, d.consume(0f, 30f, true, true, true))
        assertEquals(true, d.consume(0f, -80f, true, true, false))
    }
    @Test fun ignoreHorizontalSideEffectsAndSuspendedChrome() {
        val d = PrismScrollDirection(28f)
        assertNull(d.consume(100f, -30f, true, true, false))
        assertNull(d.consume(0f, -100f, false, true, false))
        assertNull(d.consume(0f, -100f, true, false, false))
        assertNull(d.consume(0f, 0f, true, true, false))
        assertNull(d.consume(0f, -20f, true, true, false))
        d.reset()
        assertNull(d.consume(0f, -10f, true, true, false))
        assertEquals(true, d.consume(0f, -18f, true, true, false))
    }
    @Test fun originalPreferenceAndLegacyFallback() {
        assertTrue(compactOnScrollPreference(null, null))
        assertFalse(compactOnScrollPreference(null, false))
        assertTrue(compactOnScrollPreference(true, false))
        assertFalse(compactOnScrollPreference(false, true))
    }
    @Test fun compactAndExpandedSearchHaveSameDestinationAndRestore() {
        for (width in listOf(280f, 360f, 412f, 840f)) {
            val expanded = PrismChromeGeometry.bounds(width, 0f, 0f, 1f)
            val compact = PrismChromeGeometry.bounds(width, 1f, 0f, 1f)
            val lifted = PrismChromeGeometry.bounds(width, 1f, .5f, 1f)
            assertEquals(compact.navWidth, lifted.navWidth, 0f)
            assertEquals(expanded.miniWidth, lifted.miniWidth, 0f)
            val direct = PrismChromeGeometry.bounds(width, 1f, .25f, 0f)
            assertTrue(direct.navWidth < compact.navWidth)
            assertTrue(direct.searchWidth > 0f)
            assertEquals(PrismChromeGeometry.bounds(width, 0f, 1f, 1f), PrismChromeGeometry.bounds(width, 1f, 1f, 1f))
            assertEquals(compact, PrismChromeGeometry.bounds(width, 1f, 0f, 1f))
            assertEquals(64f, compact.height, 0f)
        }
    }
}
