package com.prism.music.playback

import android.view.KeyEvent

/**
 * A steering wheel can send real media keys or just transport commands. Only a key repeat
 * identifies a held button. Two skip commands, however close together, are still two skips.
 */
internal class CarHoldSeek {
    enum class Action { CONSUME, NEXT, PREVIOUS, FORWARD, BACK }

    private data class Press(val code: Int, val downTime: Long, val repeated: Boolean = false)
    private val presses = mutableMapOf<String, Press>()

    fun disconnect(source: String) {
        presses.remove(source)
    }

    /** Consume the initial down. Each repeat seeks once, and only a tap skips on release. */
    fun key(source: String, code: Int, action: Int, repeats: Int, downTime: Long): Action? {
        val next = when (code) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> true
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> false
            else -> return null
        }
        val press = presses[source]
        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeats > 0) {
                    presses[source] = Press(code, downTime, repeated = true)
                    if (next) Action.FORWARD else Action.BACK
                } else {
                    // A fresh down also recovers from a lost key up.
                    if (press?.code != code || press.downTime != downTime) presses[source] = Press(code, downTime)
                    Action.CONSUME
                }
            }
            KeyEvent.ACTION_UP -> {
                if (press?.code != code) return Action.CONSUME
                presses.remove(source)
                when {
                    press.repeated -> Action.CONSUME
                    next -> Action.NEXT
                    else -> Action.PREVIOUS
                }
            }
            else -> null
        }
    }
}
