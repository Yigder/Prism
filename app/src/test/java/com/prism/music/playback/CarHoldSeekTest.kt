package com.prism.music.playback

import android.view.KeyEvent
import com.prism.music.playback.CarHoldSeek.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarHoldSeekTest {
    private val next = KeyEvent.KEYCODE_MEDIA_NEXT
    private val previous = KeyEvent.KEYCODE_MEDIA_PREVIOUS
    private val car = CarHoldSeek()

    private fun down(code: Int = next, repeat: Int = 0, from: String = "car", time: Long = 0) =
        car.key(from, code, KeyEvent.ACTION_DOWN, repeat, time)

    private fun up(code: Int = next, from: String = "car") =
        car.key(from, code, KeyEvent.ACTION_UP, 0, 0)

    @Test fun onlyAReleaseSkips() {
        assertEquals(Action.CONSUME, down())
        assertEquals(Action.CONSUME, down())
        assertEquals(Action.NEXT, up())
        assertEquals(Action.CONSUME, up())
        assertEquals(Action.CONSUME, down(previous))
        assertEquals(Action.PREVIOUS, up(previous))
    }

    @Test fun everyRepeatSeeksAndTheReleaseDoesNothing() {
        down()
        for (i in 1..5) assertEquals(Action.FORWARD, down(repeat = i))
        assertEquals(Action.CONSUME, up())
        down(previous)
        assertEquals(Action.BACK, down(previous, 1))
        assertEquals(Action.CONSUME, up(previous))
    }

    @Test fun aRepeatWithoutTheInitialDownStillSeeks() {
        assertEquals(Action.FORWARD, down(repeat = 3))
        assertEquals(Action.CONSUME, up())
    }

    @Test fun aHoldDoesNotSwallowTheNextTap() {
        down()
        down(repeat = 1)
        up()
        down()
        assertEquals(Action.NEXT, up())
    }

    @Test fun aNewPressRecoversFromAMissingRelease() {
        down(time = 1_000)
        down(repeat = 1, time = 1_000)
        down(time = 2_000)
        assertEquals(Action.NEXT, up())
    }

    @Test fun controllersDoNotSharePresses() {
        down()
        down(repeat = 1)
        down(from = "bluetooth")
        assertEquals(Action.NEXT, up(from = "bluetooth"))
        assertEquals(Action.CONSUME, up())
    }

    @Test fun disconnectDiscardsThePress() {
        down()
        car.disconnect("car")
        assertEquals(Action.CONSUME, up())
    }

    @Test fun anotherKeysReleaseDoesNotEndThePress() {
        down()
        assertEquals(Action.CONSUME, up(previous))
        assertEquals(Action.NEXT, up())
    }

    @Test fun unrelatedButtonsAreLeftToTheSession() {
        assertNull(down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertNull(down(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        assertNull(down(KeyEvent.KEYCODE_MEDIA_REWIND))
        assertNull(car.key("car", next, KeyEvent.ACTION_MULTIPLE, 0, 0))
    }
}
