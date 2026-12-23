package com.prism.music

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.prism.music.playback.PlaybackService
import com.prism.music.playback.PlaybackServices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The sleep timer's "After N songs" (1.9.2): songs that play to their end count, skips don't, and the last one is stopped
 * the way "End of song" does it (which [SleepEndOfSongBlendTest] has for crossfade).
 */
@RunWith(RobolectricTestRunner::class)
class SleepAfterSongsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>() as PrismApp
    private val connection get() = context.container.player
    private val controller by lazy { Robolectric.buildService(PlaybackService::class.java).create() }
    private var made = false

    private fun service(): PlaybackService { made = true; return controller.get() }

    private fun heard(reason: Int) = service().onMediaItemTransition(MediaItem.Builder().setMediaId("next").setUri("https://example.invalid/n").build(), reason)
    private fun ends() = heard(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
    private val atEnd get() = PlaybackServices.playerForTest!!.pauseAtEndOfMediaItems

    @Before fun clear() { connection.setSleepTimer(0); service() }

    @After fun stop() {
        connection.setSleepTimer(0)
        if (made) controller.destroy()
    }

    @Test fun theSongsThatEndCountDownToEndOfSong() {
        connection.setSleepSongs(3)
        assertEquals(3, connection.sleepSongs.value)
        assertFalse(atEnd)
        ends()
        assertEquals(2, connection.sleepSongs.value)
        ends()
        assertEquals(0, connection.sleepSongs.value)
        assertTrue("on the last one, as End of song", connection.sleepEndOfSong.value)
        assertTrue(atEnd)
    }

    @Test fun skipsAndQueueEditsDoNotCount() {
        connection.setSleepSongs(2)
        heard(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        heard(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        assertEquals(2, connection.sleepSongs.value)
        assertFalse(atEnd)
    }

    @Test fun repeatOneCountsEachTimeRound() {
        connection.setSleepSongs(2)
        heard(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        assertTrue(connection.sleepEndOfSong.value)
    }

    @Test fun aQueueShorterThanTheCountEndsIt() {
        connection.setSleepSongs(10)
        ends()
        connection.onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(0, connection.sleepSongs.value)
        assertFalse(connection.sleepEndOfSong.value)
    }

    @Test fun anotherChoiceOrTurningItOffCancelsIt() {
        connection.setSleepSongs(5)
        connection.setSleepTimer(15)
        assertEquals(0, connection.sleepSongs.value)
        connection.setSleepSongs(5)
        assertEquals("the minutes are dropped", 0L, connection.sleepAt.value)
        connection.setSleepEndOfSong(true)
        assertEquals(0, connection.sleepSongs.value)
        connection.setSleepSongs(5)
        assertFalse(connection.sleepEndOfSong.value)
        assertFalse(atEnd)
        connection.setSleepTimer(0)
        ends()
        assertEquals(0, connection.sleepSongs.value)
    }
}
