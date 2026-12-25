package com.prism.music.playback

import android.view.KeyEvent

/**
 * I297 (1.8.9.6, #812): "Hold next or previous in the car to seek" ([com.prism.music.data.prefs.BehaviorPrefs.carHoldSeeks]).
 * Holding the steering wheel's next or previous skipped song after song; with the switch on, a hold seeks through the
 * song by the hold step instead, and a single press still skips.
 *
 * What reaches the service for a hold differs by the way the car is connected:
 * - Bluetooth or wired media keys come as key events ([key]). Android's own key repeat gives a held key a repeat count
 *   (Media3 1.11 drops those repeats without doing anything); Bluetooth AVRCP gives every press a fresh key event with
 *   repeat count 0 and no times, either as "pressed" again and again before one "released", or as quick press-release
 *   pairs. So a hold is a repeat count, or the same key pressed again while still down, or again within [WINDOW_MS].
 * - Android Auto can send several commands for one tap. [command] ignores duplicate reports at the start of
 *   the press. A sustained repeat cancels the pending skip and seeks. With actual key events a short release
 *   confirms a tap immediately.
 *
 * A fast double tap can look like a hold. Over Bluetooth the first press may already have skipped.
 */
class CarHoldSeek {
    /**
     * Whether a press is part of a [hold], [seekMs] to move in the song (null until a hold is recognized and enabled),
     * the [gapMs] since the last press of the same button, and [why], for the log.
     */
    data class Press(val hold: Boolean, val seekMs: Long?, val gapMs: Long?, val why: String, val duplicate: Boolean = false)

    /** One key source's last press: which key, when, whether it is still down, and whether this source sends releases at all. */
    private class KeySource {
        var code = 0
        var at = NEVER
        var down = false
        var sendsUps = false
    }

    private val keySources = HashMap<String, KeySource>()

    private var commandFrom: String? = null
    private var commandDirection = 0
    private var commandAt = NEVER
    private var commandEnabled = false

    fun resetCommand(from: String) {
        if (commandFrom == from) commandFrom = null
    }

    /**
     * A media key from [from] (its controller's package and uid), [down] or up, seen at [nowMs] (uptime). Up only ends a
     * press (and shows this source sends releases); any other key starts over. A down of next / previous (or fast
     * forward / rewind, skip forward / backward) is a hold when [holdSeekDelta] says so, when the same key comes again
     * while still down (only from a source that sends releases, within [STILL_DOWN_MS]: a source that sends presses
     * alone, like a notification's buttons, is never "still down"), or again within [WINDOW_MS] of its last press.
     */
    fun key(from: String, keyCode: Int, down: Boolean, repeatCount: Int, nowMs: Long, on: Boolean, stepSeconds: Int): Press? {
        val source = keySources.getOrPut(from) { KeySource() }
        val direction = direction(keyCode)
        if (direction == 0) {
            // Play / pause and the rest end whatever was going on.
            source.code = 0; source.at = NEVER; source.down = false
            return null
        }
        if (!down) {
            source.sendsUps = true
            if (keyCode == source.code) source.down = false
            return null
        }
        val same = keyCode == source.code && source.at != NEVER
        val gap = if (same) nowMs - source.at else null
        val stillDown = same && source.down && source.sendsUps && gap != null && gap in 0..STILL_DOWN_MS
        val again = same && isCarHold(source.at, nowMs)
        source.code = keyCode; source.at = nowMs; source.down = true
        val repeated = holdSeekDelta(keyCode, repeatCount, on, stepSeconds)
        val why = when {
            repeatCount > 0 -> "repeat $repeatCount"
            stillDown -> "pressed again while still down"
            again -> "pressed again within $WINDOW_MS ms"
            else -> "a single press"
        }
        val hold = repeatCount > 0 || stillDown || again
        val seek = when {
            !on || !hold -> null
            repeated != null -> repeated
            else -> direction * stepMs(stepSeconds)
        }
        return Press(hold, seek, gap, why)
    }

    /**
     * Ignore a burst from one button without moving the time of the first command. A wheel sending frequent
     * repeats can then reach [MIN_REPEAT_MS] and seek, but a brief tap only produces one skip.
     */
    fun command(from: String, forward: Boolean, nowMs: Long, on: Boolean, stepSeconds: Int, explicitHold: Boolean = false): Press {
        val direction = if (forward) 1 else -1
        val same = from == commandFrom && direction == commandDirection && commandEnabled == on && commandAt != NEVER
        val gap = if (same) nowMs - commandAt else null
        if (on && !explicitHold && gap != null && gap in 0 until MIN_REPEAT_MS) {
            return Press(false, null, gap, "duplicate report", duplicate = true)
        }
        val hold = explicitHold || (same && isCarHold(commandAt, nowMs))
        commandFrom = from; commandDirection = direction; commandAt = nowMs; commandEnabled = on
        val why = when {
            explicitHold -> "held key"
            hold -> "again within $WINDOW_MS ms"
            else -> "a single press"
        }
        return Press(hold, if (on && hold) direction * stepMs(stepSeconds) else null, gap, why)
    }

    companion object {
        /** Minimum time between distinct Android Auto repeats when no long-press flag is available. */
        const val MIN_REPEAT_MS = 200L
        /** Maximum gap between successive commands during a hold. */
        const val WINDOW_MS = 400L
        /**
         * A key pressed again with no release in between is still held, unless its last press was this long ago (a lost
         * release; Bluetooth repeats a held key's "pressed" well within this).
         */
        const val STILL_DOWN_MS = 1_000L
        /** The step when Prism's own hold step is Off (0): the step's default. */
        const val DEFAULT_STEP_SECONDS = 10
        private const val NEVER = Long.MIN_VALUE

        /** A press at [nowMs] is part of a hold when the last one was at [lastAtMs], at most [WINDOW_MS] before. */
        fun isCarHold(lastAtMs: Long, nowMs: Long): Boolean = lastAtMs != NEVER && nowMs >= lastAtMs && nowMs - lastAtMs <= WINDOW_MS

        /** 1 for the keys that go forward, -1 for those that go back, 0 for the rest. */
        fun direction(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> 1
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> -1
            else -> 0
        }

        /** The hold step in ms: Prism's own ([com.prism.music.data.prefs.AppSettings.holdSeekSeconds]), or the default when that is Off. */
        fun stepMs(stepSeconds: Int): Long = (if (stepSeconds > 0) stepSeconds else DEFAULT_STEP_SECONDS) * 1000L

        /** How far a key event with Android's [repeatCount] seeks: null for a first press, any other key, or the switch off. */
        fun holdSeekDelta(keyCode: Int, repeatCount: Int, on: Boolean, stepSeconds: Int): Long? {
            val direction = direction(keyCode)
            if (!on || repeatCount <= 0 || direction == 0) return null
            return direction * stepMs(stepSeconds)
        }

        /**
         * Where a seek of [deltaMs] from [positionMs] lands: never before the start, never past a second before the end
         * (so a hold can't run the song out), and a forward hold never moves back. With the length unknown ([durationMs]
         * 0 or less: neither the player nor the song knows it yet), a forward hold stays where it is.
         */
        fun target(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
            if (durationMs <= 0 && deltaMs > 0) return positionMs.coerceAtLeast(0)
            val end = if (durationMs > 0) (durationMs - 1_000).coerceAtLeast(0) else Long.MAX_VALUE
            val to = (positionMs + deltaMs).coerceIn(0, end)
            return if (deltaMs > 0 && to < positionMs) positionMs else to
        }

        /** The song's length for a hold: the player's when it knows it, else the song's own ([fallbackMs]), else 0 (unknown). */
        fun lengthMs(playerMs: Long, fallbackMs: Long): Long = when {
            playerMs > 0 -> playerMs
            fallbackMs > 0 -> fallbackMs
            else -> 0L
        }
    }
}
