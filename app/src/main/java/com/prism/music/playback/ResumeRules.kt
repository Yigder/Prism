package com.prism.music.playback

import kotlinx.serialization.Serializable

/** A Bluetooth device the listener picked: music plays on when it connects. */
data class ResumeDevice(val address: String, val name: String)

/** Why the music last stopped. */
enum class ResumeStop { LISTENER, SLEEP, OTHER }

/** When a picked device last connected and last went off (wall clock; 0: not seen yet). */
@Serializable data class DeviceTimes(val connectedAt: Long = 0, val droppedAt: Long = 0)

/** What is kept between connections, so a start after Prism was closed still knows why the music stopped. */
@Serializable data class ResumeMemory(
    val stop: ResumeStop = ResumeStop.OTHER,
    val stoppedAt: Long = 0,
    val devices: Map<String, DeviceTimes> = emptyMap(),
) {
    /** The music plays: whatever stopped it before is over. */
    fun played(): ResumeMemory = if (stop == ResumeStop.OTHER) this else copy(stop = ResumeStop.OTHER, stoppedAt = 0)

    /**
     * The music stopped. The sleep timer's stop also reaches the player as an ordinary pause, before or after the timer
     * says so itself: SLEEP stays until something plays.
     */
    fun stopped(why: ResumeStop, now: Long): ResumeMemory = if (stop == ResumeStop.SLEEP) this else copy(stop = why, stoppedAt = now)

    fun connected(address: String, now: Long): ResumeMemory = times(address) { it.copy(connectedAt = now) }
    fun dropped(address: String, now: Long): ResumeMemory = times(address) { it.copy(droppedAt = now) }

    private fun times(address: String, change: (DeviceTimes) -> DeviceTimes): ResumeMemory {
        val key = address.uppercase()
        return copy(devices = devices + (key to change(devices[key] ?: DeviceTimes())))
    }
}

/** What a phone looks like at the moment a device has connected. */
data class ResumeFacts(
    /** The connected device is one the listener picked. */
    val picked: Boolean,
    /** A call, a ringing phone or an internet call. */
    val inCall: Boolean = false,
    val alarm: Boolean = false,
    /** Another app's music, video or game is heard. */
    val otherSound: Boolean = false,
    /** Prism plays, or is asked to and still loading. */
    val playing: Boolean = false,
    /** The music is on a speaker or TV, or this phone follows someone else's session. */
    val elsewhere: Boolean = false,
    /** There is a queue to play. */
    val hasMusic: Boolean = true,
    /** Why the music stopped, and this device's times from before this connection. */
    val memory: ResumeMemory = ResumeMemory(),
    val times: DeviceTimes = DeviceTimes(),
    val now: Long,
)

/** The answer, with a word for the log. */
enum class ResumeAnswer {
    START, NOT_PICKED, IN_CALL, ALARM, OTHER_SOUND, PLAYING, ELSEWHERE, NOTHING_TO_PLAY, SLEEP_TIMER, FLAKY, PAUSED_BY_LISTENER,
}

/** "Play when a device connects" (1.9.2): the decision, apart from Android so it can be tested on its own. */
object ResumeRules {
    /** A device back this soon after it went off had a bad connection; it was not switched on to listen. */
    const val FLAKY_MS = 30_000L

    /**
     * How long the listener's own pause holds. Paused, then the device went off (a stop for fuel, headphones off to talk):
     * music starting by itself on the way back would undo what the listener just did. An hour later it is a new trip,
     * and the device was picked for that. A pause made while the device was *not* connected (at home, before walking to
     * the car) never holds: playing on in the car is what the setting is for.
     */
    const val PAUSE_HOLDS_MS = 60 * 60_000L

    /**
     * Many cars and headphones send "pause" themselves as they switch off, a moment before the connection ends. Prism
     * can't tell that from the listener's own, so a pause this close to the drop is taken as the device's.
     */
    const val DEVICE_PAUSE_MS = 5_000L

    fun decide(f: ResumeFacts): ResumeAnswer {
        val away = f.now - f.times.droppedAt
        // A clock set back gives a negative time: nothing is held back for that.
        val seenDrop = f.times.droppedAt > 0 && away >= 0
        return when {
            !f.picked -> ResumeAnswer.NOT_PICKED
            f.playing -> ResumeAnswer.PLAYING
            f.elsewhere -> ResumeAnswer.ELSEWHERE
            f.inCall -> ResumeAnswer.IN_CALL
            f.alarm -> ResumeAnswer.ALARM
            f.otherSound -> ResumeAnswer.OTHER_SOUND
            !f.hasMusic -> ResumeAnswer.NOTHING_TO_PLAY
            f.memory.stop == ResumeStop.SLEEP -> ResumeAnswer.SLEEP_TIMER
            seenDrop && away < FLAKY_MS -> ResumeAnswer.FLAKY
            f.memory.stop == ResumeStop.LISTENER && seenDrop && away < PAUSE_HOLDS_MS &&
                f.memory.stoppedAt in f.times.connectedAt..(f.times.droppedAt - DEVICE_PAUSE_MS) -> ResumeAnswer.PAUSED_BY_LISTENER
            else -> ResumeAnswer.START
        }
    }

    /** The stored setting: one device a line, "address|name". Nothing stored is off. */
    fun devices(stored: String): List<ResumeDevice> = stored.lines().mapNotNull { line ->
        val address = line.substringBefore('|').trim().uppercase()
        if (!ADDRESS.matches(address)) null else ResumeDevice(address, line.substringAfter('|', "").trim().ifEmpty { address })
    }.distinctBy { it.address }

    fun stored(devices: List<ResumeDevice>): String =
        devices.joinToString("\n") { "${it.address.uppercase()}|${it.name.replace(Regex("\\s+"), " ").trim()}" }

    /** Whether the sound output [address] / [name] is [device]'s. Android may hide the front of an address ("XX:XX:XX:XX:9A:BC"). */
    fun isOutputOf(device: ResumeDevice, address: String, name: String): Boolean {
        val a = address.uppercase()
        return when {
            ADDRESS.matches(a) -> a == device.address
            a.startsWith("XX") -> a.takeLast(5) == device.address.takeLast(5)
            else -> name.trim() == device.name
        }
    }

    private val ADDRESS = Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")
}
