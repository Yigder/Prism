package com.prism.music.connect

import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** connecta-B16: "Open Prism on <TV>" goes once the TV is likely no longer at that address. */
@RunWith(RobolectricTestRunner::class)
class TvAtAddressTest {
    private val h get() = ApplicationProvider.getApplicationContext<PrismApp>().container.handoff
    private val day = 24L * 60 * 60 * 1000

    @Test fun aTvNotSeenForWeeksIsForgotten() {
        h.noteTvAt(listOf("192.0.2.10"), "Made-up TV", now = day)
        assertEquals("Made-up TV", h.prismTvAt("192.0.2.10", now = 50 * day))
        assertNull(h.prismTvAt("192.0.2.10", now = 58 * day))
    }

    @Test fun anotherPrismAtItsAddressClearsIt() {
        h.noteTvAt(listOf("192.0.2.11"), "Made-up TV", now = day)
        h.noteTvAt(listOf("192.0.2.11"), null, now = 2 * day)
        assertNull(h.prismTvAt("192.0.2.11", now = 2 * day))
    }

    @Test fun oneSavedWithoutADayStartsItsWeeksWhenFirstRead() {
        ApplicationProvider.getApplicationContext<PrismApp>().getSharedPreferences("connect_handoff", android.content.Context.MODE_PRIVATE)
            .edit().putString("tvhost:192.0.2.12", "Old TV").commit()
        assertEquals("Old TV", h.prismTvAt("192.0.2.12", now = 100 * day))
        assertNull(h.prismTvAt("192.0.2.12", now = 200 * day))
    }
}
