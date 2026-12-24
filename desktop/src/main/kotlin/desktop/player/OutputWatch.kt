package desktop.player

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/**
 * Watches the sound output while the player runs, on a thread of its own, and has the engine open the device again
 * (on the system's current default) when:
 * - it **stalls**: a write has waited more than [stallMs] and the device's position hasn't moved (unplugged headphones,
 *   a USB or Bluetooth device gone, a driver that stopped);
 * - the computer **slept**: the wall clock jumped more than [sleepJumpMs] past one [periodMs] (devices are often reset on
 *   wake; links may have expired too, which the reader handles by itself on its next 403);
 * - the **devices changed**: the list of sound devices Java sees is different (a device plugged in or out), so a new
 *   default is picked up. Asking Java for the list has every sound driver looked through, so it's only asked for while the
 *   output is open: with none open (Prism just started, nothing played yet) there's nothing to open again.
 * The engine then carries on from the position that was being heard ([EngineListener.onOutputReopened]).
 *
 * With a device picked in Settings ([JavaSoundOutput.choice]) the third is looked at another way ([followPick]): the sound
 * leaves the picked device when it's unplugged or another is picked, and goes back to it once it's there and takes sound.
 */
class OutputWatch(
    private val engine: AudioEngine,
    private val log: (String) -> Unit,
    private val periodMs: Long = 500,
    private val stallMs: Long = 3_000,
    private val sleepJumpMs: Long = 10_000,
    private val devices: () -> String = { AudioSystem.getMixerInfo().joinToString("|") { it.name } },
    private val devicesEveryMs: Long = 2_000,
    private val wallClock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val choice: OutputChoice? = (engine.output as? JavaSoundOutput)?.choice
    private val probeFormat = AudioFormat(engine.output.rate.toFloat(), 16, 2, true, false)
    @Volatile private var running = true
    @Volatile var stalls = 0; private set
    @Volatile var sleeps = 0; private set
    @Volatile var deviceChanges = 0; private set
    /** Times the sound went to or left the picked device while this watched. */
    @Volatile var moves = 0; private set
    /** Windows' own device as it was when the output opened on it in the picked one's place (null: not looked yet). */
    private var ownDevice: String? = null

    private val thread = Thread({ run() }, "prism-output-watch").apply { isDaemon = true; start() }

    private fun run() {
        var lastWall = wallClock()
        var lastPlayed = -1L
        /** The devices as they were when last looked at with the output open; null while it isn't. */
        var lastDevices: String? = null
        var lastDeviceCheck = 0L
        var asks = -1
        while (running) {
            try { Thread.sleep(periodMs) } catch (_: InterruptedException) { if (!running) return }
            val wall = wallClock()
            val jump = wall - lastWall - periodMs
            lastWall = wall
            if (jump > sleepJumpMs) {
                sleeps++
                log("the computer was asleep (or stopped) for ${jump / 1000} s: opening the sound output again")
                engine.dropOutput()
                lastPlayed = -1
                continue
            }
            val played = engine.output.framesPlayed()
            if (engine.isPlaying && engine.inWrite && (System.nanoTime() - engine.lastWriteStartNs) / 1_000_000 > stallMs && played == lastPlayed) {
                stalls++
                log("the sound output stopped taking sound for ${stallMs / 1000} s (${engine.output.deviceName}): opening it again")
                engine.dropOutput()
                lastPlayed = -1
                continue
            }
            lastPlayed = played
            val c = choice
            if (c != null && (c.picked.value != null || engine.output.onDevice != null)) {
                lastDevices = null // the same as Windows again: its list is looked at afresh
                if (!engine.output.isOpen) ownDevice = null
                else if (c.asks != asks || wall - lastDeviceCheck >= devicesEveryMs) {
                    lastDeviceCheck = wall
                    asks = c.asks
                    runCatching { followPick(c) }.onFailure { log("the picked sound device couldn't be looked at: $it") }
                }
            } else if (!engine.output.isOpen) lastDevices = null
            else if (lastDevices == null || wall - lastDeviceCheck >= devicesEveryMs) {
                lastDeviceCheck = wall
                val now = runCatching(devices).getOrNull()
                if (lastDevices == null) lastDevices = now
                else if (now != null && now != lastDevices) {
                    deviceChanges++
                    log("the sound devices changed: opening the sound output again on the default")
                    lastDevices = now
                    if (engine.output.isOpen) engine.dropOutput()
                }
            }
        }
    }

    /** With a device picked: moves the sound if it isn't where it should be. */
    private fun followPick(c: OutputChoice) {
        val on = engine.output.onDevice
        val want = c.picked.value
        if (on != null) {
            ownDevice = null
            if (on != want) move("another sound device was picked")
            else if (c.gone(on)) move("$on isn't connected any more: playing on the default")
            return
        }
        if (c.readyAgain(probeFormat)) { ownDevice = null; move("$want is there: playing on it"); return }
        // Windows' own in its place: as without a pick, a new default is picked up (told by its name, so the picked
        // device coming and going doesn't open the default again for nothing).
        val own = c.windowsOwnName() ?: return
        if (ownDevice != null && ownDevice != own) {
            deviceChanges++
            log("the default sound device changed: opening the sound output again")
            engine.dropOutput()
        }
        ownDevice = own
    }

    private fun move(why: String) {
        moves++
        log(why)
        // (Closed meanwhile: the next open asks the choice anyway.)
        if (engine.output.isOpen) engine.dropOutput()
    }

    override fun close() { running = false; thread.interrupt() }
}
