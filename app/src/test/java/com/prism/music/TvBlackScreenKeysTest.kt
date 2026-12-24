package com.prism.music

import android.os.Looper
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.prism.music.playback.PlaybackServices
import com.prism.music.ui.tv.Idle
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 1.9.2 TV5: the remote over the black screen. Any key only wakes it; volume and media keys act without waking it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class TvBlackScreenKeysTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()

    @Before fun setUp() = runBlocking {
        shadowOf(app as android.app.Application).declareComponentUnbindable(android.content.ComponentName(app, PlaybackServices.target(app)))
        app.container.settings.editNow { it.clear() }
    }

    @After fun tearDown() {
        Idle.touched()
        runBlocking { app.container.settings.editNow { it.clear() } }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun send(a: TvActivity, code: Int, action: Int) = a.dispatchKeyEvent(KeyEvent(action, code))

    @Test fun volumeAndMediaKeysLeaveItBlackAndAnyOtherOnlyWakesIt() {
        ActivityScenario.launch(TvActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                Idle.blackOut()
                for (code in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)) {
                    assertFalse("the TV gets it", send(a, code, KeyEvent.ACTION_DOWN))
                    send(a, code, KeyEvent.ACTION_UP)
                }
                for (code in listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
                    assertTrue(send(a, code, KeyEvent.ACTION_DOWN))
                    send(a, code, KeyEvent.ACTION_UP)
                }
                assertEquals(true, Idle.blackScreen)
                assertTrue("the waking key goes no further", send(a, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN))
                assertEquals(false, Idle.blackScreen)
                assertTrue("nor does its release", send(a, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP))
            }
        }
    }
}
