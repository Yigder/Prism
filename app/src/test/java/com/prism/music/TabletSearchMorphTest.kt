package com.prism.music

import org.junit.Assert.*
import org.junit.Test

class TabletSearchMorphTest {
    @Test fun closedTrackIncludesSearchAsAnEqualCell() {
        val g = TabletSearchMorph.slots(400f, 4, 0f)
        assertEquals(100f, g.cell, .001f)
        assertEquals(300f, g.navigation, .001f)
        assertEquals(g.cell, g.search, .001f)
    }
    @Test fun lensArrivesBeforeFieldExpands() {
        assertEquals(0f, TabletSearchMorph.field(.30f), .001f)
        assertEquals(3f, TabletSearchMorph.lensIndex(0f, 3, .30f), .001f)
        assertFalse(TabletSearchMorph.readyForRoute(.30f))
        assertTrue(TabletSearchMorph.readyForRoute(.65f))
        assertFalse(TabletSearchMorph.readyForInput(.65f))
        assertTrue(TabletSearchMorph.readyForInput(.80f))
    }
    @Test fun allWidthsAndReversedFramesStayInsidePane() {
        for (width in listOf(0f, 180f, 280f, 400f, 700f, 1200f)) {
            var previous = 0f
            for (step in 0..100) {
                val p = step / 100f
                val g = TabletSearchMorph.slots(width, 4, p)
                assertEquals(width, g.navigation + g.search, .001f)
                assertTrue(g.search >= previous - .001f)
                assertTrue(g.navigation >= 0f)
                assertTrue(g.search in 0f..width)
                previous = g.search
            }
            assertEquals(width, TabletSearchMorph.slots(width, 4, 1f).search, .001f)
            for (step in 100 downTo 0) {
                val p = step / 100f
                val g = TabletSearchMorph.slots(width, 4, p)
                assertTrue(g.search <= previous + .001f)
                previous = g.search
            }
            assertEquals(width / 4, previous, .001f)
        }
    }
    @Test fun alphaAndInteractionEndpoints() {
        assertEquals(1f, TabletSearchMorph.navigationAlpha(0f), .001f)
        assertEquals(0f, TabletSearchMorph.navigationAlpha(1f), .001f)
        assertEquals(1f, TabletSearchMorph.lensVisibility(0f), .001f)
        assertEquals(0f, TabletSearchMorph.lensVisibility(1f), .001f)
        assertEquals(0f, TabletSearchMorph.fieldAlpha(0f), .001f)
        assertEquals(1f, TabletSearchMorph.fieldAlpha(1f), .001f)
        assertTrue(TabletSearchMorph.closed(0f))
        assertFalse(TabletSearchMorph.closed(.5f))
    }
}
