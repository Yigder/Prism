package com.prism.music

import com.prism.music.playback.DeviceTimes
import com.prism.music.playback.ResumeAnswer
import com.prism.music.playback.ResumeDevice
import com.prism.music.playback.ResumeFacts
import com.prism.music.playback.ResumeMemory
import com.prism.music.playback.ResumeRules
import com.prism.music.playback.ResumeStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Play when a device connects" (1.9.2): when a picked device's connecting starts the music, and when it doesn't. */
class ResumeRulesTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val car = "AA:BB:CC:DD:9A:BC"

    private fun ask(change: (ResumeFacts) -> ResumeFacts = { it }) = ResumeRules.decide(change(ResumeFacts(picked = true, now = now)))

    /** A trip: connected two hours before now, music, a stop [why] [pausedAgo] before now, and the device off [offAgo] before now. */
    private fun after(why: ResumeStop, pausedAgo: Long, offAgo: Long, connectedAgo: Long = 120 * minute): ResumeAnswer {
        var m = ResumeMemory().connected(car, now - connectedAgo).played()
        val steps = listOf<Pair<Long, (ResumeMemory) -> ResumeMemory>>(
            pausedAgo to { it.stopped(why, now - pausedAgo) }, offAgo to { it.dropped(car, now - offAgo) },
        ).sortedByDescending { it.first }
        steps.forEach { m = it.second(m) }
        return ask { it.copy(memory = m, times = m.devices.getValue(car)) }
    }

    @Test fun aPickedDeviceStartsTheMusic() = assertEquals(ResumeAnswer.START, ask())

    @Test fun nothingElseIsTalkedOver() {
        assertEquals(ResumeAnswer.NOT_PICKED, ask { it.copy(picked = false) })
        assertEquals(ResumeAnswer.IN_CALL, ask { it.copy(inCall = true) })
        assertEquals(ResumeAnswer.ALARM, ask { it.copy(alarm = true) })
        assertEquals(ResumeAnswer.OTHER_SOUND, ask { it.copy(otherSound = true) })
        assertEquals(ResumeAnswer.ELSEWHERE, ask { it.copy(elsewhere = true) })
        assertEquals(ResumeAnswer.NOTHING_TO_PLAY, ask { it.copy(hasMusic = false) })
    }

    /** A car that pressed Play itself: Prism's own music is heard then, and must not count as another app's either. */
    @Test fun aCarThatPressedPlayItselfDoesNotStartItTwice() {
        assertEquals(ResumeAnswer.PLAYING, ask { it.copy(playing = true) })
        assertEquals(ResumeAnswer.PLAYING, ask { it.copy(playing = true, otherSound = true) })
    }

    @Test fun aFlakyConnectionIsNotANewOne() {
        assertEquals(ResumeAnswer.FLAKY, after(ResumeStop.OTHER, pausedAgo = 10_000, offAgo = 10_000))
        assertEquals(ResumeAnswer.FLAKY, after(ResumeStop.OTHER, 29_999, 29_999))
        assertEquals(ResumeAnswer.START, after(ResumeStop.OTHER, 30_000, 30_000))
    }

    @Test fun thePauseJustBeforeTheDropHoldsForAnHour() {
        // Paused, then the headphones off; back on after ten minutes: it stays paused.
        assertEquals(ResumeAnswer.PAUSED_BY_LISTENER, after(ResumeStop.LISTENER, pausedAgo = 11 * minute, offAgo = 10 * minute))
        // The next trip.
        assertEquals(ResumeAnswer.START, after(ResumeStop.LISTENER, 61 * minute, 60 * minute))
        // The drop itself stopped the music: it plays on.
        assertEquals(ResumeAnswer.START, after(ResumeStop.OTHER, 10 * minute, 10 * minute))
        // Paused at home, while the car was off: the car plays on.
        assertEquals(ResumeAnswer.START, after(ResumeStop.LISTENER, pausedAgo = 2 * minute, offAgo = 40 * minute))
        // Never seen going off (Prism was updated, or the device is new to the list).
        assertEquals(ResumeAnswer.START, ask { it.copy(memory = ResumeMemory(ResumeStop.LISTENER, now - minute)) })
    }

    @Test fun aCarThatPausesAsItSwitchesOffIsNotTheListener() {
        val off = 10 * minute
        assertEquals(ResumeAnswer.START, after(ResumeStop.LISTENER, pausedAgo = off, offAgo = off))
        assertEquals(ResumeAnswer.START, after(ResumeStop.LISTENER, pausedAgo = off + 4_000, offAgo = off))
        assertEquals(ResumeAnswer.PAUSED_BY_LISTENER, after(ResumeStop.LISTENER, pausedAgo = off + 5_000, offAgo = off))
    }

    @Test fun theSleepTimerIsNotUndone() {
        assertEquals(ResumeAnswer.SLEEP_TIMER, after(ResumeStop.SLEEP, 9 * 60 * minute, 8 * 60 * minute, connectedAgo = 10 * 60 * minute))
        // The timer's pause also reaches the player as a pause: the sleep timer stays the reason, until something plays.
        val m = ResumeMemory().stopped(ResumeStop.SLEEP, 5).stopped(ResumeStop.LISTENER, 6).stopped(ResumeStop.OTHER, 7)
        assertEquals(ResumeMemory(ResumeStop.SLEEP, 5), m)
        assertEquals(ResumeMemory(), m.played())
    }

    @Test fun aClockSetBackHoldsNothingBack() {
        val m = ResumeMemory().connected(car, now + minute).stopped(ResumeStop.LISTENER, now + 2 * minute).dropped(car, now + 3 * minute)
        assertEquals(ResumeAnswer.START, ask { it.copy(memory = m, times = m.devices.getValue(car)) })
    }

    @Test fun eachDeviceHasItsOwnTimes() {
        val m = ResumeMemory().connected(car.lowercase(), 1).dropped(car, 2).connected("11:22:33:44:55:66", 3)
        assertEquals(mapOf(car to DeviceTimes(1, 2), "11:22:33:44:55:66" to DeviceTimes(3, 0)), m.devices)
    }

    @Test fun theListIsStoredAndReadBack() {
        val list = listOf(ResumeDevice(car, "My | car"), ResumeDevice("11:22:33:44:55:66", "Buds"))
        assertEquals(list, ResumeRules.devices(ResumeRules.stored(list)))
        assertEquals("", ResumeRules.stored(emptyList()))
        assertEquals(emptyList<ResumeDevice>(), ResumeRules.devices(""))
        assertEquals(emptyList<ResumeDevice>(), ResumeRules.devices("not an address|x\n\n"))
        // A name with a line break can't make a second device, and a nameless one shows its address.
        assertEquals(1, ResumeRules.devices(ResumeRules.stored(listOf(ResumeDevice(car, "a\n11:22:33:44:55:66|b")))).size)
        assertEquals(car, ResumeRules.devices(car.lowercase()).single().name)
    }

    @Test fun theOutputIsTheDevicesOwn() {
        val d = ResumeDevice(car, "My Car")
        assertTrue(ResumeRules.isOutputOf(d, car.lowercase(), "anything"))
        assertFalse(ResumeRules.isOutputOf(d, "11:22:33:44:55:66", "My Car"))
        assertTrue("Android hides the front", ResumeRules.isOutputOf(d, "XX:XX:XX:XX:9A:BC", ""))
        assertFalse(ResumeRules.isOutputOf(d, "XX:XX:XX:XX:55:66", "My Car"))
        assertTrue("no address: by name", ResumeRules.isOutputOf(d, "", "My Car"))
        assertFalse(ResumeRules.isOutputOf(d, "", "Buds"))
    }
}
