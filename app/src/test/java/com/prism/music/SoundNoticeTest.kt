package com.prism.music

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.prism.music.ui.player.FollowVolume
import com.prism.music.ui.player.PlayerVolume
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 1.9.2 (player1-C4): the volume bar listens for Android's notice instead of asking twice a second. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SoundNoticeTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val am = context.getSystemService(AudioManager::class.java)
    private val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    private fun show(): PlayerVolume {
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        val volume = PlayerVolume(context)
        compose.setContent { FollowVolume(volume) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        return volume
    }

    /** Lets the reading (off the main thread) come back, moving the clock [frames] frames at most. */
    private fun frames(frames: Int) = repeat(frames) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(30)
        compose.mainClock.advanceTimeByFrame()
    }

    @Test fun aNoticeFromAndroidIsReadAtOnce() {
        val volume = show()
        frames(3)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        context.sendBroadcast(Intent("android.media.VOLUME_CHANGED_ACTION"))
        // Well inside the half second the old timer took.
        frames(8)
        assertEquals(1f, volume.level)
    }

    @Test fun aChangeWithoutANoticeIsStillPickedUp() {
        val volume = show()
        frames(3)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        compose.mainClock.advanceTimeBy(6_000)
        frames(8)
        assertEquals(1f, volume.level)
    }
}
