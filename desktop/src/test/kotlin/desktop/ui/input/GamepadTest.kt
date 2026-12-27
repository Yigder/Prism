package desktop.ui.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GamepadTest {
    @Test fun rightStickKeepsSeekSeparateFromTabAndClick() {
        assertNull(rightStickAction(5000, 1000, false))
        assertNull(rightStickAction(26000, 18000, false))
        assertNull(rightStickAction(26000, 0, true))
        assertEquals(PadAction.NEXT_FOCUS, rightStickAction(11000, 21000, false))
        assertEquals(PadAction.PREVIOUS_FOCUS, rightStickAction(0, -31000, false))
        assertEquals(PadAction.SEEK_BACK, rightStickAction(-32768, 0, false))
        assertEquals(PadAction.SEEK_FORWARD, rightStickAction(30000, 0, false))
    }

    @Test fun onePlayerToggleOrSeekPerPress() {
        for (action in listOf(PadAction.PLAYER, PadAction.SEEK_BACK, PadAction.SEEK_FORWARD)) {
            val pad = PadRepeat()
            val fired = mutableListOf<PadAction>()
            pad.update(emptySet(), 0, fired::add)
            pad.update(setOf(action), 100, fired::add)
            pad.update(setOf(action), 1000, fired::add)
            pad.update(emptySet(), 1050, fired::add)
            pad.update(setOf(action), 1100, fired::add)
            assertEquals(listOf(action, action), fired)
        }
    }

    @Test fun driftDoesNothingAndDiagonalsMoveOneWay() {
        assertNull(stickDirection(-2000, 900))
        assertEquals(PadAction.UP, stickDirection(16000, -32768))
        assertEquals(PadAction.LEFT, stickDirection(-24000, 17000))
        assertEquals(PadAction.DOWN, stickDirection(0, 32000))
        assertEquals(PadAction.RIGHT, stickDirection(32000, 0))
    }

    @Test fun holdingNavigationAndVolumeRepeatsButHoldingPlayAndSkipDoesNot() {
        val pad = PadRepeat()
        val fired = mutableListOf<PadAction>()
        val held = setOf(PadAction.NEXT, PadAction.PLAY, PadAction.RIGHT, PadAction.LOUDER)
        pad.update(emptySet(), 0, fired::add)
        pad.update(held, 100, fired::add)
        pad.update(held, 400, fired::add)
        assertEquals(held.toList(), fired)
        fired.clear()
        pad.update(held, 500, fired::add)
        pad.update(held, 550, fired::add)
        pad.update(held, 600, fired::add)
        assertEquals(listOf(PadAction.RIGHT, PadAction.LOUDER, PadAction.RIGHT, PadAction.LOUDER), fired)
    }

    @Test fun noAccidentalActivationWhenSwitchingBackFromSteam() {
        val pad = PadRepeat()
        val fired = mutableListOf<PadAction>()
        pad.update(emptySet(), 0, fired::add)
        pad.reset()
        pad.update(setOf(PadAction.ACCEPT), 1000, fired::add)
        pad.update(emptySet(), 1100, fired::add)
        pad.update(setOf(PadAction.ACCEPT), 1150, fired::add)
        pad.update(setOf(PadAction.ACCEPT), 1800, fired::add)
        assertEquals(listOf(PadAction.ACCEPT), fired)
    }
}
