package desktop.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.util.Properties
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine

/** The playback devices as Java lists them, by name, and a line on one of them (tests give stand-ins). */
interface JavaDevices {
    /** Every device sound can be played to, in Java's order (its "Primary Sound Driver" too; no microphones, no port mixers). */
    fun names(): List<String>
    /** A line, not opened yet, on the first device called [name]. */
    fun line(name: String, format: AudioFormat): SourceDataLine
}

/** Java's own (javax.sound). */
object SystemJavaDevices : JavaDevices {
    private val asked = DataLine.Info(SourceDataLine::class.java, AudioFormat(48000f, 16, 2, true, false))

    // A headset's microphone can have its playback side's very name, so what a device does is asked, not read from its name.
    private fun plays(m: Mixer.Info) = runCatching { AudioSystem.getMixer(m).isLineSupported(asked) }.getOrDefault(false)

    override fun names(): List<String> = AudioSystem.getMixerInfo().filter(::plays).map { it.name }

    override fun line(name: String, format: AudioFormat): SourceDataLine {
        val m = AudioSystem.getMixerInfo().firstOrNull { it.name == name && plays(it) } ?: throw LineUnavailableException("no device $name")
        return AudioSystem.getSourceDataLine(format, m)
    }
}

/**
 * Java's name for a device Windows names. They are mostly the same text, but Java may cut a long one off (Windows' older
 * sound calls stop at 31 characters, Java's own at 200 bytes), and it adds devices that aren't one ("Primary Sound Driver",
 * in Windows' language).
 */
object DeviceNames {
    /** The shortest name that can be a cut-off one: a shorter one that only begins alike is another device. */
    const val CUT_AT_LEAST = 30

    fun clean(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC).trim().replace(Regex("\\s+"), " ")

    /**
     * The one of [java]'s names that is the device Windows calls [wanted], of the [windows] ones; null when there is none, or
     * when a cut-off name could be two of them (better Windows' own device than the wrong one).
     */
    fun javaFor(wanted: String, java: List<String>, windows: List<String>): String? {
        val want = clean(wanted)
        java.firstOrNull { clean(it) == want }?.let { return it }
        val all = (windows.map(::clean) + want).distinct()
        return java.firstOrNull { j ->
            val cut = clean(j.trimEnd('\uFFFD'))
            cut.length >= CUT_AT_LEAST && all.filter { it.startsWith(cut) } == listOf(want)
        }
    }
}

/**
 * The sound device picked in Settings → Player → Output device: "Same as Windows" ([picked] null, as Prism Music comes) or one
 * of this computer's, by the name Windows gives it. Kept in a file of its own beside the window's place, so it's this
 * computer's only: never in the settings, a backup or sync.
 *
 * A device picked but not there (unplugged), or there but refusing sound, is passed over for Windows' own and stays picked:
 * [JavaSoundOutput] asks [toOpen] each time it opens, [OutputWatch] looks when to move back ([readyAgain]). Devices of one name
 * count as one, since Java says nothing to tell them apart: the first it lists is played to. All calls are safe from any
 * thread; those that look at the devices take some milliseconds.
 */
class OutputChoice(
    private val file: File?,
    /** The playback devices connected now, as Windows names them; null when it can't be read. */
    private val windows: () -> List<String>?,
    /** The device Windows plays to. */
    private val windowsOwn: () -> String?,
    private val java: JavaDevices = SystemJavaDevices,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val retryMs: Long = 10_000,
    private val probeMs: Long = 1_000,
) {
    private val _picked = MutableStateFlow(load())
    val picked: StateFlow<String?> = _picked

    /** Moves on with every pick, so the watch acts on it at once. */
    @Volatile var asks = 0; private set

    /** The player's output: where its sound goes now is asked of it ([inUse]). */
    @Volatile var playing: AudioOutput? = null

    /** The picked device when it's connected but took no sound: passed over until [readyAgain] hears it play, or it's picked again. */
    @Volatile private var aside: String? = null
    @Volatile private var triedAt: Long? = null
    /** How often it was set aside since it was picked or plugged in: each time it's left alone for twice as long. */
    private var misses = 0

    /** Picks [name] (null: the same as Windows). Picking the same one again gives a device set aside another try. */
    @Synchronized fun pick(name: String?) {
        aside = null; triedAt = null; misses = 0
        if (name != _picked.value) { _picked.value = name; save(name) }
        asks++
    }

    /** A device to open: as Windows names it, and as Java does. */
    class Found(val name: String, val javaName: String)

    private fun find(name: String): Found? {
        val now = runCatching(windows).getOrNull()
        if (now != null && now.none { DeviceNames.clean(it) == DeviceNames.clean(name) }) return null
        return DeviceNames.javaFor(name, runCatching { java.names() }.getOrDefault(emptyList()), now.orEmpty())?.let { Found(name, it) }
    }

    /** The picked device if the next line should be opened on it; null: Windows' own. */
    fun toOpen(): Found? = _picked.value?.takeIf { it != aside }?.let(::find)

    fun line(d: Found, format: AudioFormat): SourceDataLine = java.line(d.javaName, format)

    /** [name] took no sound: Windows' own is used until [readyAgain]. */
    @Synchronized fun setAside(name: String) {
        if (name == _picked.value) { aside = name; triedAt = clockMs(); misses++ }
    }

    /** [name] isn't connected any more: Windows says so, or, when Windows can't be asked, Java. */
    fun gone(name: String): Boolean = (runCatching(windows).getOrNull() ?: runCatching { java.names() }.getOrNull() ?: return false)
        .none { DeviceNames.clean(it) == DeviceNames.clean(name) }

    /**
     * Whether the sound can go back from Windows' own to the picked device: it's connected, and a line opened beside the one
     * playing takes silence and plays it. So a device that isn't ready yet, or that another app keeps for itself, never
     * interrupts the song; it's tried again every [retryMs] (longer when it keeps failing) while it's connected.
     */
    fun readyAgain(format: AudioFormat): Boolean {
        val name = _picked.value ?: return false
        val d = find(name)
        if (d == null) { synchronized(this) { if (name == _picked.value) { aside = null; triedAt = null; misses = 0 } }; return false }
        val now = clockMs()
        synchronized(this) {
            val wait = retryMs shl (misses - 1).coerceIn(0, 6)
            if (triedAt.let { it != null && now - it < wait }) return false
            triedAt = now
        }
        val ok = runCatching { playsSilence(java.line(d.javaName, format), format) }.getOrDefault(false)
        if (ok) synchronized(this) { if (name == _picked.value) aside = null }
        return ok
    }

    private fun playsSilence(l: SourceDataLine, format: AudioFormat): Boolean = try {
        val bytes = ByteArray(format.frameRate.toInt() / 10 * format.frameSize)
        l.open(format, bytes.size * 2)
        // Before the start: a stopped line takes what fits and never waits.
        l.write(bytes, 0, bytes.size)
        l.start()
        val until = System.nanoTime() + probeMs * 1_000_000
        while (l.longFramePosition <= 0 && System.nanoTime() < until) Thread.sleep(10)
        l.longFramePosition > 0
    } finally {
        runCatching { l.stop() }
        runCatching { l.close() }
    }

    /** The device Windows plays to now. */
    fun windowsOwnName(): String? = runCatching(windowsOwn).getOrNull()

    /** The name of the device the sound goes to: the one the player's line is on, or would be opened on. */
    fun inUse(): String? {
        if (_picked.value == null && playing?.onDevice == null) return windowsOwnName()
        val out = playing
        return (if (out != null && out.isOpen) out.onDevice else toOpen()?.name) ?: windowsOwnName()
    }

    /** What the settings row says: the devices to pick from, whether the picked one is connected, and the one playing. */
    data class Look(val devices: List<String>, val connected: Boolean, val inUse: String?, val windowsOwn: String?)

    fun look(): Look {
        val now = runCatching(windows).getOrNull().orEmpty()
        val names = if (now.isEmpty()) emptyList() else runCatching { java.names() }.getOrDefault(emptyList())
        return Look(
            now.distinctBy(DeviceNames::clean).filter { DeviceNames.javaFor(it, names, now) != null },
            _picked.value?.let { !gone(it) } ?: true, inUse(), windowsOwnName(),
        )
    }

    private fun load(): String? = runCatching {
        file?.takeIf { it.isFile }?.let { f -> Properties().apply { f.reader().use(::load) }.getProperty(KEY) }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun save(name: String?) {
        val f = file?.absoluteFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val part = File(f.path + ".part")
            part.writer().use { w -> Properties().apply { if (name != null) setProperty(KEY, name) }.store(w, null) }
            Files.move(part.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.onFailure { System.err.println("sound output: couldn't keep the pick: $it") }
    }

    companion object {
        /** The file's name in Prism's data folder. */
        const val FILE = "sound-output.properties"
        private const val KEY = "device"

        /** This computer's, kept in [dataDir]; null where Windows' devices can't be asked (Linux): the system's own is played to. */
        fun here(dataDir: File): OutputChoice? =
            if (desktop.app.Os.isLinux) null
            else OutputChoice(File(dataDir, FILE), desktop.os.OutputDeviceName::all, desktop.os.OutputDeviceName::read)
    }
}
