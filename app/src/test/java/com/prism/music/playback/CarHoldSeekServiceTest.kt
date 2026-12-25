package com.prism.music.playback

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** Android Auto media keys and transport commands through the playback service and session player. */
@RunWith(RobolectricTestRunner::class)
class CarHoldSeekServiceTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var service: ServiceController<PlaybackService>? = null
    private val songs = (0 until 4).map { Song("hold$it", "Hold $it", durationSec = 200) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun later(ms: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(ms))

    private fun clean() {
        File(app.filesDir, "queue.json").delete()
        File(app.filesDir, "queue-place.json").delete()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    @Before fun setUp() = clean()

    @After fun tearDown() {
        service?.let { runCatching { it.destroy() } }
        service = null
        PlaybackServices.running = null
        clean()
        idle()
    }

    private fun switch(on: Boolean) {
        c.settings.setCarHoldSeeks(on)
        runBlocking { withTimeout(10_000) { c.settings.flow.first { it.behavior.carHoldSeeks == on } } }
        assertEquals(on, c.settings.current.behavior.carHoldSeeks)
    }

    /** The service with the four songs, on the second at [positionMs], paused (never got ready: nothing plays here). */
    private fun started(positionMs: Long = 30_000): PlaybackService {
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        service = controller
        idle()
        val s = controller.get()
        s.player.setMediaItems(songs.map { it.toMediaItem() }, 1, positionMs)
        idle()
        return s
    }

    private fun callback(s: PlaybackService) =
        Class.forName(PlaybackService::class.java.name + "\$LibraryCallback")
            .getDeclaredConstructor(PlaybackService::class.java).apply { isAccessible = true }
            .newInstance(s) as MediaLibraryService.MediaLibrarySession.Callback

    private val gearhead = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "com.google.android.projection.gearhead", 1, 1, 0, 0, false, Bundle.EMPTY, true,
    )

    private val bluetooth = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        "com.android.bluetooth", 2, 2, 0, 0, false, Bundle.EMPTY, true,
    )

    private fun keyIntent(code: Int, repeat: Int, action: Int = KeyEvent.ACTION_DOWN) =
        Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(0, 0, action, code, repeat))

    /** A key event as Media3 hands it to Prism's callback: true when Prism handled it (Media3 then does nothing more). */
    private fun key(s: PlaybackService, code: Int, repeat: Int, action: Int = KeyEvent.ACTION_DOWN, from: MediaSession.ControllerInfo = bluetooth): Boolean {
        val session = s.onGetSession(from)!!
        return callback(s).onMediaButtonEvent(session, from, keyIntent(code, repeat, action))
    }

    private fun carCommand(s: PlaybackService, command: Int, from: MediaSession.ControllerInfo = gearhead): Int {
        val session = s.onGetSession(from)!!
        return callback(s).onPlayerCommandRequest(session, from, command)
    }

    @Test fun switchOffAHeldKeyIsLeftAsBefore() {
        switch(on = false)
        val s = started()
        assertFalse(c.settings.current.behavior.carHoldSeeks)
        assertFalse(key(s, KeyEvent.KEYCODE_MEDIA_NEXT, repeat = 0))
        assertFalse(key(s, KeyEvent.KEYCODE_MEDIA_NEXT, repeat = 1))
        assertEquals(30_000L, s.player.currentPosition)
    }

    /**
     * Fix after review: the notification's Next and Previous. Media3 1.11 sends each tap as `KeyEvent(ACTION_DOWN, code)`
     * with no release (PlaybackPendingIntentBuilder), through the service's start and Media3's own handling, from the
     * media notification controller. With the switch on, taps a second apart and taps 300 ms apart all skip.
     */
    @Test fun notificationTapsAlwaysSkip() {
        switch(on = true)
        val s = started()
        fun tap(code: Int) {
            // As the notification's pending intent carries it: a lone press, no repeat, no release.
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(app.packageName)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code))
            service!!.withIntent(intent).startCommand(0, 1)
            idle()
        }
        tap(KeyEvent.KEYCODE_MEDIA_NEXT)
        assertEquals("a tap skips", "hold2", s.player.currentMediaItem?.mediaId)
        later(1_000)
        tap(KeyEvent.KEYCODE_MEDIA_NEXT)
        assertEquals("a second tap a second later skips too", "hold3", s.player.currentMediaItem?.mediaId)
        later(300)
        tap(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        assertEquals("hold2", s.player.currentMediaItem?.mediaId)
        later(300)
        tap(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        assertEquals("a quick double tap is two skips", "hold1", s.player.currentMediaItem?.mediaId)
        assertFalse(s.player.playWhenReady)
    }

    /** Fix after review: any other source that sends presses alone: two taps a second apart are both left to skip. */
    @Test fun pressesWithNoReleaseFromAnotherSourceSkip() {
        switch(on = true)
        val s = started()
        val remote = MediaSession.ControllerInfo.createTestOnlyControllerInfo("com.example.remote", 4, 4, 0, 0, false, Bundle.EMPTY, true)
        val session = s.onGetSession(remote)!!
        fun tap() = callback(s).onMediaButtonEvent(session, remote, keyIntent(KeyEvent.KEYCODE_MEDIA_NEXT, 0))
        assertFalse(tap())
        later(1_000)
        assertFalse("not \"still down\": this source never sent a release", tap())
        later(600)
        assertFalse(tap())
        assertEquals(30_000L, s.player.currentPosition)
    }

    private val next = KeyEvent.KEYCODE_MEDIA_NEXT
    private val previous = KeyEvent.KEYCODE_MEDIA_PREVIOUS
    private fun down(s: PlaybackService, code: Int, repeat: Int = 0, from: MediaSession.ControllerInfo = gearhead) =
        assertTrue(key(s, code, repeat, KeyEvent.ACTION_DOWN, from))

    private fun up(s: PlaybackService, code: Int, from: MediaSession.ControllerInfo = gearhead) =
        assertTrue(key(s, code, 0, KeyEvent.ACTION_UP, from))

    @Test fun tapSkipsOnceOnReleaseAndTwoQuickTapsSkipTwice() {
        switch(true)
        val s = started()
        repeat(2) { i ->
            down(s, next)
            later(80)
            idle()
            assertEquals("hold${i + 1}", s.player.currentMediaItem?.mediaId)
            up(s, next)
            idle()
            assertEquals("hold${i + 2}", s.player.currentMediaItem?.mediaId)
            assertEquals(0L, s.player.currentPosition)
            later(220)
        }
        later(1_500)
        idle()
        assertEquals("hold3", s.player.currentMediaItem?.mediaId)
        assertFalse(s.player.playWhenReady)
    }

    @Test fun aHeldNextSeeksTenSecondsForEveryRepeatAndNeverSkipsOnRelease() {
        switch(true)
        val s = started()
        down(s, next)
        later(500)
        idle()
        assertEquals(30_000L, s.player.currentPosition)
        for (i in 1..5) {
            down(s, next, i)
            idle()
            assertEquals(30_000L + i * 10_000L, s.player.currentPosition)
            later(50)
        }
        up(s, next)
        later(1_500)
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(80_000L, s.player.currentPosition)
        assertFalse(s.player.playWhenReady)
        down(s, next)
        up(s, next)
        idle()
        assertEquals("hold2", s.player.currentMediaItem?.mediaId)
    }

    @Test fun aHeldPreviousSeeksBackAndStopsAtZero() {
        switch(true)
        val s = started(15_000)
        down(s, previous)
        down(s, previous, 1)
        idle()
        assertEquals(5_000L, s.player.currentPosition)
        down(s, previous, 2)
        up(s, previous)
        idle()
        assertEquals(0L, s.player.currentPosition)
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        down(s, previous)
        up(s, previous)
        idle()
        assertEquals("hold0", s.player.currentMediaItem?.mediaId)
    }

    @Test fun timeAloneNeverMakesAPressAHoldOrTriggersASkip() {
        switch(true)
        val s = started()
        down(s, next)
        later(300)
        down(s, next)
        later(300)
        down(s, next)
        later(1_500)
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(30_000L, s.player.currentPosition)
        up(s, next)
        idle()
        assertEquals("hold2", s.player.currentMediaItem?.mediaId)
    }

    @Test fun aLateRepeatIsStillPartOfTheSameHold() {
        switch(true)
        val s = started()
        down(s, next)
        later(1_200)
        idle()
        down(s, next, 1)
        up(s, next)
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(40_000L, s.player.currentPosition)
    }

    @Test fun bluetoothAndAndroidMediaKeysDoNotSkipBeforeTheFirstRepeat() {
        switch(true)
        val s = started()
        val android = MediaSession.ControllerInfo.createTestOnlyControllerInfo("android", 3, 1000, 0, 0, false, Bundle.EMPTY, true)
        for (source in listOf(bluetooth, android)) {
            down(s, next, from = source)
            later(500)
            down(s, next, 1, source)
            up(s, next, source)
        }
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(50_000L, s.player.currentPosition)
    }

    @Test fun theOnScreenStepDoesNotChangeTheCarStep() {
        switch(true)
        c.settings.setHoldSeekSeconds(5)
        runBlocking { withTimeout(10_000) { c.settings.flow.first { it.holdSeekSeconds == 5 } } }
        val s = started()
        down(s, next)
        down(s, next, 1)
        up(s, next)
        idle()
        assertEquals(40_000L, s.player.currentPosition)
    }

    @Test fun twoTransportSkipsAreNeverConvertedToASeek() {
        switch(true)
        val s = started()
        for (gap in listOf(60L, 150L, 200L, 300L, 400L, 500L)) {
            s.player.seekTo(1, 30_000)
            idle()
            assertEquals(SessionResult.RESULT_INFO_SKIPPED, carCommand(s, Player.COMMAND_SEEK_TO_NEXT))
            later(gap)
            idle()
            assertEquals(SessionResult.RESULT_INFO_SKIPPED, carCommand(s, Player.COMMAND_SEEK_TO_NEXT))
            later(1_200)
            idle()
            assertEquals("gap $gap", "hold3", s.player.currentMediaItem?.mediaId)
            assertEquals(0L, s.player.currentPosition)
        }
    }

    @Test fun previousUsesTheFiveSecondBoundaryForCarTapsAndCommands() {
        switch(true)
        val s = started(5_001)
        down(s, previous)
        up(s, previous)
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(0L, s.player.currentPosition)
        s.player.seekTo(5_000)
        idle()
        assertEquals(SessionResult.RESULT_INFO_SKIPPED, carCommand(s, Player.COMMAND_SEEK_TO_PREVIOUS))
        idle()
        assertEquals("hold0", s.player.currentMediaItem?.mediaId)
    }

    @Test fun reachingTheEndAdvancesOnceAndTheReleaseDoesNotSkipAgain() {
        switch(true)
        val s = started(190_000)
        down(s, next)
        down(s, next, 1)
        up(s, next)
        idle()
        assertEquals("hold2", s.player.currentMediaItem?.mediaId)
        assertEquals(0L, s.player.currentPosition)
    }

    @Test fun rawCarScanKeysDoNotCauseExtraSeeks() {
        val s = started()
        assertFalse(key(s, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, 0, from = gearhead))
        switch(true)
        for (code in listOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND)) {
            down(s, code)
            up(s, code)
            idle()
            assertEquals(30_000L, s.player.currentPosition)
            assertFalse(key(s, code, 0, from = bluetooth))
        }
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
    }

    @Test fun unknownLengthDoesNotSeekBeyondTheSong() {
        switch(true)
        val s = started()
        s.player.setMediaItems(listOf(Song("unknown", "Unknown").toMediaItem()), 0, 20_000)
        idle()
        down(s, next)
        down(s, next, 1)
        up(s, next)
        assertEquals(20_000L, s.player.currentPosition)
        down(s, previous)
        down(s, previous, 1)
        up(s, previous)
        assertEquals(10_000L, s.player.currentPosition)
        assertEquals("unknown", s.player.currentMediaItem?.mediaId)
    }

    @Test fun otherTransportControlsAreLeftToMedia3() {
        switch(true)
        val s = started()
        for (command in listOf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_PLAY_PAUSE)) {
            assertEquals(SessionResult.RESULT_SUCCESS, carCommand(s, command))
            later(250)
        }
        idle()
        assertEquals(30_000L, s.player.currentPosition)
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
    }

    @Test fun disconnectDiscardsAnUnfinishedTap() {
        switch(true)
        val s = started()
        down(s, next)
        callback(s).onDisconnected(s.onGetSession(gearhead)!!, gearhead)
        up(s, next)
        later(1_200)
        idle()
        assertEquals("hold1", s.player.currentMediaItem?.mediaId)
        assertEquals(30_000L, s.player.currentPosition)
    }

    @Test fun carSkipsImmediatelyByDefaultAndOtherControllersAlwaysDo() {
        val s = started()
        assertFalse(c.settings.current.behavior.carHoldSeeks)
        assertFalse(key(s, next, 0, from = gearhead))
        assertFalse(key(s, next, 1, from = gearhead))
        assertFalse(key(s, next, 0, KeyEvent.ACTION_UP, gearhead))
        assertEquals(SessionResult.RESULT_SUCCESS, carCommand(s, Player.COMMAND_SEEK_TO_NEXT))
        later(300)
        assertEquals(SessionResult.RESULT_SUCCESS, carCommand(s, Player.COMMAND_SEEK_TO_NEXT))
        switch(true)
        val widget = MediaSession.ControllerInfo.createTestOnlyControllerInfo("com.example.widget", 3, 3, 0, 0, false, Bundle.EMPTY, true)
        assertEquals(SessionResult.RESULT_SUCCESS, carCommand(s, Player.COMMAND_SEEK_TO_NEXT, widget))
        assertFalse(key(s, next, 0, from = widget))
        assertEquals(30_000L, s.player.currentPosition)
    }
}
