package desktop.player

import com.prism.music.data.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine

/**
 * The sound device picked in Settings → Player → Output device, on a made-up computer: its devices, their lines and what
 * Windows and Java say about them are stand-ins, so no real device is asked for or played to.
 */
class OutputChoiceTest {
    /** The made-up computer's devices. */
    class Computer(vararg names: String) : JavaDevices {
        val windows = CopyOnWriteArrayList(names.toList())
        @Volatile var own = names.first()
        /** Extra names Java has that aren't devices. */
        val extra = listOf("Primary Sound Driver")
        /** Devices another app keeps for itself: they're listed, and don't open. */
        val refusing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** Devices that open and take no sound. */
        val dead: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** Every line opened, in order: the device, with "own:" before it when it was asked for as Windows' own. */
        val opened = CopyOnWriteArrayList<String>()
        val windowsAsked = AtomicInteger()
        val javaAsked = AtomicInteger()

        fun windowsNames(): List<String> { windowsAsked.incrementAndGet(); return windows.toList() }
        override fun names(): List<String> { javaAsked.incrementAndGet(); return extra + windows }
        override fun line(name: String, format: AudioFormat) = FakeLine(name, name).line
        fun ownLine(): SourceDataLine = own.let { FakeLine(it, "own:$it").line }

        /** Like the JDK's: stopped, it takes what fits; started, a write waits until everything is in; twice real time. */
        inner class FakeLine(private val device: String, private val said: String) {
            private var open = false
            private var started = false
            private var capacity = 0L
            private var written = 0L
            private var played = 0L
            private var at = 0L
            private var flushes = 0
            private fun works() = device in windows && device !in dead
            @Synchronized private fun played(): Long {
                val now = System.nanoTime()
                if (started && open && works()) played = minOf(written, played + (now - at) * 96 / 1_000_000)
                at = now
                return played
            }
            private fun write(n: Int): Int {
                val want = n / 4L
                var done = 0L
                val gen = synchronized(this) { flushes }
                while (true) {
                    synchronized(this) {
                        if (!open || flushes != gen) return (done * 4).toInt()
                        val fits = minOf(want - done, capacity - (written - played())).coerceAtLeast(0)
                        written += fits; done += fits
                        if (done >= want || !started) return (done * 4).toInt()
                    }
                    Thread.sleep(1)
                }
            }
            val line: SourceDataLine = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SourceDataLine::class.java)) { _, m, args ->
                when (m.name) {
                    "open" -> {
                        if (device in refusing || device !in windows) throw LineUnavailableException("made-up: $device is in use")
                        synchronized(this) { capacity = (args!![1] as Int) / 4L; open = true; at = System.nanoTime() }
                        opened += said; null
                    }
                    "start" -> { synchronized(this) { played(); started = true }; null }
                    "stop" -> { synchronized(this) { played(); started = false }; null }
                    "close" -> { synchronized(this) { open = false }; null }
                    "isOpen" -> synchronized(this) { open }
                    "flush" -> { synchronized(this) { written = played(); flushes++ }; null }
                    "write" -> write(args!![2] as Int)
                    "getLongFramePosition" -> played()
                    "getBufferSize" -> (capacity * 4).toInt()
                    "available" -> synchronized(this) { ((capacity - (written - played())) * 4).toInt() }
                    "hashCode" -> System.identityHashCode(this)
                    "equals" -> false
                    "toString" -> said
                    else -> null
                }
            } as SourceDataLine
        }
    }

    @get:Rule val tmp = TemporaryFolder()
    private val format = AudioFormat(48000f, 16, 2, true, false)
    private val closing = ArrayList<AutoCloseable>()
    private val logs = CopyOnWriteArrayList<String>()
    private val javaList = AtomicInteger()

    @After fun close() { closing.reversed().forEach { it.close() } }

    private fun file() = File(tmp.root, OutputChoice.FILE)
    private fun choice(c: Computer, file: File? = null, retryMs: Long = 300) =
        OutputChoice(file, c::windowsNames, { c.own }, c, retryMs = retryMs, probeMs = 200)

    private fun await(what: String, timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > until) throw AssertionError("timed out waiting for: $what; log $logs")
            Thread.sleep(10)
        }
    }

    /** The app's player on [c]'s devices, a minute-long song playing on it, with the watch in quick steps. */
    private inner class Playing(val c: Computer, val choice: OutputChoice, devices: () -> String = { javaList.incrementAndGet(); "same" }) {
        val out = JavaSoundOutput(choice = choice, lineFactory = { c.ownLine() }).also { choice.playing = it }
        val player = DesktopPlayer(
            PlayerTest.FileOpener(mapOf("a" to TestMedia.sine("choice_a", 48000, 0.0, 60.0, "opus"))), out, initialVolume = 0f, tickMs = 50, watch = false,
        ).also { closing += it }
        val watch = OutputWatch(player.engine, { logs += it }, periodMs = 20, stallMs = 300, devices = devices, devicesEveryMs = 60).also { closing += it }

        fun start() {
            player.playQueue(listOf(Song("a", "Song a", durationSec = 60)))
            heardFrom(500)
        }
        fun heardFrom(ms: Long) = await("the song at $ms ms") { player.positionNow() >= ms }

        /** Runs [change], waits for [there], and checks the song played on from its place. */
        fun keepsItsPlace(what: String, change: () -> Unit, there: () -> Boolean) {
            val before = player.positionNow()
            change()
            await(what, cond = there)
            val then = player.positionNow()
            assertTrue("$what: from $before ms the song was at $then ms", then >= before - 100)
            assertTrue("$what: it jumped from $before to $then ms", then < before + 6_000)
            heardFrom(then + 300)
            assertTrue(player.state.value.playing)
            assertNull(player.state.value.error)
        }
    }

    // ---- Names

    @Test fun aDeviceIsFoundByItsWholeName() {
        val win = listOf("Speakers (Realtek(R) Audio)", "Headset (Made-up Buds)", "Headset (Made-up Buds 2)")
        val java = listOf("Primary Sound Driver", "Headset (Made-up Buds 2)", "Headset (Made-up Buds)", "Speakers  (Realtek(R) Audio) ")
        assertEquals("Headset (Made-up Buds)", DeviceNames.javaFor(win[1], java, win))
        assertEquals("spaces don't count", java[3], DeviceNames.javaFor(win[0], java, win))
        assertNull(DeviceNames.javaFor("Speakers", java, win))
        // The same text in another Unicode form.
        assertEquals("Ko\u0308pfe", DeviceNames.javaFor("K\u00f6pfe", listOf("Ko\u0308pfe"), listOf("K\u00f6pfe")))
    }

    @Test fun aNameJavaCutOffIsStillFound() {
        val long = "Headset Earphone (Made-up HS80 RGB Wireless Gaming Receiver)"
        val cut = long.take(31)
        assertEquals(cut, DeviceNames.javaFor(long, listOf("Primary Sound Driver", cut), listOf("Speakers", long)))
        assertEquals("cut through a letter", "$cut\uFFFD", DeviceNames.javaFor(long, listOf("$cut\uFFFD"), listOf(long)))
        // Two devices it could be: neither, rather than the wrong one.
        val twin = long.replace("Receiver", "Dongle")
        assertNull(DeviceNames.javaFor(long, listOf(cut), listOf(long, twin)))
        assertNull(DeviceNames.javaFor(twin, listOf(cut), listOf(long, twin)))
        // The whole name wins over another's beginning, and a short beginning is another device.
        assertEquals(long, DeviceNames.javaFor(long, listOf(cut, long), listOf(long, cut)))
        assertNull(DeviceNames.javaFor("Headset (Made-up Buds)", listOf("Headset"), listOf("Headset (Made-up Buds)")))
    }

    @Test fun onlyRealDevicesAreOfferedAndOnesOfOneNameOnce() {
        val c = Computer("Speakers", "Monitor (Made-up HDMI)", "Monitor (Made-up HDMI)", "Headset")
        val ch = choice(c)
        assertEquals(listOf("Speakers", "Monitor (Made-up HDMI)", "Headset"), ch.look().devices)
        ch.pick("Monitor (Made-up HDMI)")
        val out = JavaSoundOutput(choice = ch, lineFactory = { c.ownLine() }).apply { open() }
        assertEquals("Monitor (Made-up HDMI)", out.onDevice)
        c.windows.removeAt(1)
        assertFalse("the other one of that name is still there", ch.gone("Monitor (Made-up HDMI)"))
        out.close()
    }

    @Test fun whenWindowsCantBeAskedNothingIsOfferedAndThePickStillPlays() {
        val c = Computer("Speakers", "Headset")
        val ch = OutputChoice(null, { null }, { null }, c).apply { pick("Headset") }
        assertEquals(emptyList<String>(), ch.look().devices)
        assertTrue(ch.look().connected)
        assertEquals("Headset", ch.toOpen()?.javaName)
        c.windows.remove("Headset")
        assertTrue(ch.gone("Headset"))
        assertNull(ch.toOpen())
    }

    // ---- Kept, on this computer only

    @Test fun thePickSurvivesARestart() {
        val c = Computer("Speakers", "Kopfh\u00f6rer = \u8033\u6a5f (Made-up: #1)")
        choice(c, file()).pick(c.windows[1])
        assertEquals(c.windows[1], choice(c, file()).picked.value)
        choice(c, file()).pick(null)
        assertNull(choice(c, file()).picked.value)
        file().writeText("not a \\u00 properties file")
        assertNull("a damaged file is no pick", choice(c, file()).picked.value)
    }

    @Test fun itIsInNoBackup() {
        assertNull(desktop.data.backup.DesktopParts.OWN[OutputChoice.FILE])
        choice(Computer("Speakers", "Headset"), file()).pick("Headset")
        assertEquals(listOf(OutputChoice.FILE), tmp.root.list()!!.toList())
        assertEquals(0, desktop.data.backup.DesktopBackup.prefsFiles(tmp.root).size)
    }

    // ---- Same as Windows

    /** With nothing picked the output and its watch do what they did before there was a choice. */
    @Test fun sameAsWindowsIsWhatItWas() {
        val c = Computer("Speakers", "Headset")
        val list = java.util.concurrent.atomic.AtomicReference("Speakers|Headset")
        val p = Playing(c, choice(c)) { javaList.incrementAndGet(); list.get() }.apply { start() }
        assertEquals("default", p.out.deviceName)
        assertNull(p.out.onDevice)
        await("the list looked at") { javaList.get() >= 5 }
        assertEquals(listOf("own:Speakers"), c.opened)
        c.own = "Headset"
        p.keepsItsPlace("the new default", { list.set("Headset") }) { c.opened.size == 2 }
        assertEquals(1, p.watch.deviceChanges)
        assertEquals("own:Headset", c.opened.last())
        // A stall: opened again on Windows' own.
        c.dead += "Headset"
        await("the stall") { p.watch.stalls >= 1 }
        c.dead.clear()
        await("sound again") { c.opened.size >= 3 }
        assertTrue(c.opened.all { it.startsWith("own:") })
        assertEquals("Windows' devices weren't asked for", 0, c.windowsAsked.get())
        assertEquals(0, c.javaAsked.get())
        assertEquals(0, p.watch.moves)
    }

    // ---- A device picked

    @Test fun thePickIsUsedFromTheNextLine() {
        val c = Computer("Speakers", "Headset")
        val ch = choice(c).apply { pick("Headset") }
        assertEquals("before anything plays", "Headset", ch.inUse())
        val p = Playing(c, ch).apply { start() }
        assertEquals(listOf("Headset"), c.opened)
        assertEquals("Headset", p.out.onDevice)
        Thread.sleep(400)
        assertEquals("and it stays there", 1, c.opened.size)
    }

    @Test fun pickingWhilePlayingMovesTheSoundAndKeepsThePlace() {
        val c = Computer("Speakers", "Headset", "Monitor")
        val ch = choice(c)
        val p = Playing(c, ch).apply { start() }
        p.keepsItsPlace("the headset", { ch.pick("Headset") }) { p.out.isOpen && p.out.onDevice == "Headset" }
        assertEquals("Headset", ch.inUse())
        p.keepsItsPlace("the monitor", { ch.pick("Monitor") }) { p.out.isOpen && p.out.onDevice == "Monitor" }
        p.keepsItsPlace("Windows' own", { ch.pick(null) }) { p.out.isOpen && p.out.onDevice == null }
        assertEquals("Speakers", ch.inUse())
        assertEquals("own:Speakers", c.opened.last())
        assertEquals(3, p.player.engine.reopens)
    }

    @Test fun aPickWhilePausedIsHeardOnPlay() {
        val c = Computer("Speakers", "Headset")
        val ch = choice(c)
        val p = Playing(c, ch).apply { start() }
        p.player.pause()
        await("paused") { !p.player.engine.isPlaying }
        val at = p.player.positionNow()
        ch.pick("Headset")
        await("the line let go") { !p.out.isOpen }
        p.player.play()
        await("the headset") { p.out.isOpen && p.out.onDevice == "Headset" }
        p.heardFrom(at + 300)
    }

    @Test fun unpluggedItGoesOnWithWindowsOwnAndComesBack() {
        val c = Computer("Speakers", "Headset")
        val ch = choice(c, file()).apply { pick("Headset") }
        val p = Playing(c, ch).apply { start() }
        p.keepsItsPlace("Windows' own", { c.windows.remove("Headset") }) { p.out.isOpen && p.out.onDevice == null }
        assertEquals(listOf("Headset", "own:Speakers"), c.opened)
        assertEquals("Headset", ch.picked.value)
        assertEquals("the pick is kept", "Headset", choice(c, file()).picked.value)
        val look = ch.look()
        assertFalse(look.connected)
        assertEquals("Speakers", look.inUse)
        // No stall loop, no storm of tries.
        Thread.sleep(1_000)
        assertEquals(2, c.opened.size)
        assertEquals(1, p.player.engine.reopens)
        p.keepsItsPlace("the headset again", { c.windows += "Headset" }) { p.out.isOpen && p.out.onDevice == "Headset" }
        assertTrue(ch.look().connected)
        assertEquals("Headset", ch.inUse())
        assertEquals(2, p.player.engine.reopens)
    }

    @Test fun whileItIsAwayANewDefaultIsPickedUp() {
        val c = Computer("Speakers", "Monitor")
        val ch = choice(c).apply { pick("Headset") }
        val p = Playing(c, ch).apply { start() }
        assertEquals(listOf("own:Speakers"), c.opened)
        Thread.sleep(300)
        p.keepsItsPlace("the monitor", { c.own = "Monitor" }) { c.opened.lastOrNull() == "own:Monitor" }
        assertEquals(2, c.opened.size)
    }

    /** Another app keeps the device for itself: the song plays on Windows' own, uninterrupted, until the device is free. */
    @Test fun aDeviceThatRefusesIsTriedAgainBesideTheSong() {
        val c = Computer("Speakers", "Headset")
        c.refusing += "Headset"
        val ch = choice(c).apply { pick("Headset") }
        val p = Playing(c, ch).apply { start() }
        Thread.sleep(1_000)
        assertEquals("nothing interrupted the song", listOf("own:Speakers"), c.opened)
        assertEquals(0, p.player.engine.reopens)
        assertTrue("it is connected, though", ch.look().connected)
        p.keepsItsPlace("the headset", { c.refusing.clear() }) { p.out.isOpen && p.out.onDevice == "Headset" }
    }

    /** It's listed and opens, but plays nothing: after one more try Windows' own takes over, and it isn't gone back to until it plays. */
    @Test fun aDeviceThatStallsIsLeftAfterOneMoreTry() {
        val c = Computer("Speakers", "Headset")
        val ch = choice(c, retryMs = 200).apply { pick("Headset") }
        val p = Playing(c, ch).apply { start() }
        p.heardFrom(1_800)
        p.keepsItsPlace("Windows' own", { c.dead += "Headset" }) { p.out.isOpen && p.out.onDevice == null }
        assertEquals(2, p.watch.stalls)
        val reopens = p.player.engine.reopens
        Thread.sleep(1_500)
        assertEquals("no stall after that", 2, p.watch.stalls)
        assertEquals("the song isn't interrupted by the tries", reopens, p.player.engine.reopens)
        p.keepsItsPlace("the headset again", { c.dead.clear() }) { p.out.isOpen && p.out.onDevice == "Headset" }
    }

    @Test fun aDeviceKeptFailingIsLeftAloneLongerUntilPickedAgain() {
        val c = Computer("Speakers", "Headset").apply { dead += "Headset" }
        var now = 0L
        val ch = OutputChoice(null, c::windowsNames, { c.own }, c, clockMs = { now }, retryMs = 100, probeMs = 20)
        ch.pick("Headset")
        repeat(3) { ch.setAside("Headset") }
        assertNull(ch.toOpen())
        val before = c.opened.size
        now = 399; assertFalse(ch.readyAgain(format)); assertEquals(before, c.opened.size)
        now = 400; assertFalse(ch.readyAgain(format)); assertEquals("tried", before + 1, c.opened.size)
        ch.pick("Headset")
        assertNotNull("picked again, it gets another go", ch.toOpen())
        c.dead.clear()
        assertTrue(ch.readyAgain(format))
    }
}
