package com.prism.music

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A phone clock that's wrong (1.9.2): NewPipe's links say when they run out in YouTube's time, so that time is read
 * against YouTube's own (the answer's `Date`), never the phone's. A phone 2 days ahead is a server 2 days behind it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WrongPhoneClockTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** How often the song was looked up for two plays in a row, its links lasting [linksLast] seconds. */
    private fun lookups(serverAheadMs: Long, linksLast: Long): Int {
        val yt = StreamFakeYouTube(context, account = false, status = mutableMapOf("VISIONOS" to StreamFakeYouTube.UNPLAYABLE))
        try {
            yt.newPipe = true
            yt.serverAheadMs = serverAheadMs
            yt.newPipeLinksLast = linksLast
            repeat(2) { yt.streams.resolve("clockSong01") }
            return yt.newPipeLinks.size
        } finally {
            yt.close()
        }
    }

    @Test fun aClockTwoDaysAheadKeepsAFreshLink() = assertEquals(1, lookups(-TWO_DAYS, SIX_HOURS))

    @Test fun aClockTwoDaysBackKeepsAFreshLink() = assertEquals(1, lookups(TWO_DAYS, SIX_HOURS))

    @Test fun aClockTwoDaysAheadDropsAnOldLink() = assertEquals(2, lookups(-TWO_DAYS, 60))

    @Test fun aClockTwoDaysBackDropsAnOldLink() = assertEquals(2, lookups(TWO_DAYS, 60))

    private companion object {
        const val TWO_DAYS = 2 * 24 * 3600_000L
        const val SIX_HOURS = 6 * 3600L
    }
}
