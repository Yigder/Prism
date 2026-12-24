package desktop.os

import com.prism.music.R
import com.prism.music.tr
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Shortcuts anywhere" (1.9.2): keys that work while another program is in front, through Windows' RegisterHotKey only.
 * Prism never hooks the keyboard and is told of no key but the combinations set here.
 */
enum class HotkeyAction(val id: Int) {
    PLAY_PAUSE(1), NEXT(2), PREVIOUS(3), LIKE(4), MINI_PLAYER(5);

    val label: String get() = tr(
        when (this) {
            PLAY_PAUSE -> R.string.play_pause
            NEXT -> R.string.widget_next
            PREVIOUS -> R.string.widget_previous
            LIKE -> R.string.like
            MINI_PLAYER -> R.string.mini_player
        },
    )
}

/** Why a pressed combination can't be a shortcut. */
enum class HotkeyRefusal { NO_MODIFIER, F_NO_MODIFIER, KEY }

/** A key with its modifiers, both as Windows numbers them (`MOD_*` and virtual key codes). */
data class KeyCombo(val modifiers: Int, val key: Int) {
    /** As settings keep it. */
    fun stored(): String = "$modifiers:$key"

    /** "Ctrl + Alt + P": the names printed on the keys. */
    fun shown(): String = buildList {
        if (modifiers and CTRL != 0) add("Ctrl")
        if (modifiers and ALT != 0) add("Alt")
        if (modifiers and SHIFT != 0) add("Shift")
        if (modifiers and WIN != 0) add("Win")
        add(keyName(key) ?: "?")
    }.joinToString(" + ")

    /** Null when it can be a shortcut. */
    fun refusal(): HotkeyRefusal? = when {
        keyName(key) == null -> HotkeyRefusal.KEY
        key in F_KEYS -> if (modifiers == 0) HotkeyRefusal.F_NO_MODIFIER else null
        // Shift alone types capitals, so it isn't enough.
        modifiers and (CTRL or ALT or WIN) == 0 -> HotkeyRefusal.NO_MODIFIER
        else -> null
    }

    companion object {
        const val ALT = 0x1
        const val CTRL = 0x2
        const val SHIFT = 0x4
        const val WIN = 0x8
        private val F_KEYS = 0x70..0x7B

        /** The kept form read back; null for nothing or anything that isn't an allowed shortcut. */
        fun parse(text: String?): KeyCombo? {
            val parts = text?.split(':') ?: return null
            if (parts.size != 2) return null
            val mods = parts[0].toIntOrNull() ?: return null
            val key = parts[1].toIntOrNull() ?: return null
            return KeyCombo(mods, key).takeIf { mods in 0..15 && it.refusal() == null }
        }

        /** Java's key code (what a key event in the window carries) as Windows' virtual key; null for a key not offered. */
        fun windowsKey(java: Int): Int? = when (java) {
            155 -> 0x2D // Insert
            127 -> 0x2E // Delete
            59 -> 0xBA // ;
            61 -> 0xBB // =
            44 -> 0xBC // ,
            45 -> 0xBD // -
            46 -> 0xBE // .
            47 -> 0xBF // /
            192 -> 0xC0 // `
            91 -> 0xDB // [
            92 -> 0xDC // \
            93 -> 0xDD // ]
            222 -> 0xDE // '
            // The rest that are offered have the same number in both.
            else -> java.takeIf { it in SAME || it in 0x30..0x39 || it in 0x41..0x5A || it in 0x60..0x6F || it in F_KEYS }
        }

        /** Space, Page up, Page down, End, Home and the four arrows. */
        private val SAME = 0x20..0x28

        private fun keyName(key: Int): String? = when (key) {
            in 0x30..0x39, in 0x41..0x5A -> key.toChar().toString()
            in F_KEYS -> "F${key - 0x6F}"
            in 0x60..0x69 -> "Num ${key - 0x60}"
            0x6A -> "Num *"
            0x6B -> "Num +"
            0x6D -> "Num -"
            0x6E -> "Num ."
            0x6F -> "Num /"
            0x20 -> "Space"
            0x21 -> "Page Up"
            0x22 -> "Page Down"
            0x23 -> "End"
            0x24 -> "Home"
            0x25 -> "←"
            0x26 -> "↑"
            0x27 -> "→"
            0x28 -> "↓"
            0x2D -> "Insert"
            0x2E -> "Delete"
            0xBA -> ";"
            0xBB -> "="
            0xBC -> ","
            0xBD -> "-"
            0xBE -> "."
            0xBF -> "/"
            0xC0 -> "`"
            0xDB -> "["
            0xDC -> "\\"
            0xDD -> "]"
            0xDE -> "'"
            else -> null
        }
    }
}

/** Why a set shortcut doesn't work: another program has the keys, or Windows said no for another reason. */
enum class HotkeyProblem { TAKEN, FAILED }

/** What Settings and the running shortcuts tell each other. */
object Hotkeys {
    /** The set shortcuts Windows didn't give Prism. */
    val problems = MutableStateFlow<Map<HotkeyAction, HotkeyProblem>>(emptyMap())
    /** A row's dialog is waiting for keys: nothing is registered meanwhile, so the press reaches the dialog. */
    val recording = MutableStateFlow(false)
}

sealed interface HotkeyEvent {
    data class Pressed(val id: Int) : HotkeyEvent
    /** [HotkeyNative.wake] arrived. */
    data object Wake : HotkeyEvent
    data object Quit : HotkeyEvent
}

/**
 * Windows, for one thread: [WindowsHotkeyNative] in the app, a fake in tests. All but [wake] are called on the
 * shortcuts' own thread, after [prepare].
 */
interface HotkeyNative {
    /** Makes the thread's message queue, so [wake] can reach it. */
    fun prepare()
    /** 0, or Windows' error code. */
    fun register(id: Int, modifiers: Int, key: Int): Int
    fun unregister(id: Int)
    /** Waits for the next event. */
    fun take(): HotkeyEvent
    /** From any thread. */
    fun wake()
}

private const val ERROR_HOTKEY_ALREADY_REGISTERED = 1409

/**
 * The registered shortcuts, on a thread of their own with its own message loop: no window is needed, so they work with
 * the window closed to the tray. The thread exists only while there is at least one shortcut to hold. [onPressed] is
 * called on that thread. A failure leaves Prism without the shortcuts and says so in the log.
 */
class HotkeyService(
    private val newNative: () -> HotkeyNative,
    private val report: (Map<HotkeyAction, HotkeyProblem>) -> Unit = { Hotkeys.problems.value = it },
    private val log: (String) -> Unit = { System.err.println("Prism shortcuts: $it") },
    private val onPressed: (HotkeyAction) -> Unit,
) : AutoCloseable {
    private class Wanted(val bindings: Map<HotkeyAction, KeyCombo>, val paused: Boolean)

    private inner class Run(val native: HotkeyNative, val before: Thread?) {
        @Volatile var stop = false
        @Volatile var ready = false
        val thread = Thread({ loop(this) }, "prism-hotkeys-${number.incrementAndGet()}").apply { isDaemon = true }
    }

    private val number = AtomicInteger()
    @Volatile private var wanted = Wanted(emptyMap(), false)
    private var run: Run? = null
    private var last: Thread? = null
    private var closed = false

    /** The thread now holding shortcuts (null: none). */
    internal val thread: Thread?
        @Synchronized get() = run?.thread

    /** [bindings] empty: everything is let go and the thread ends. [paused]: let go for the moment, the thread stays. */
    @Synchronized
    fun apply(bindings: Map<HotkeyAction, KeyCombo>, paused: Boolean = false) {
        if (closed) return
        wanted = Wanted(bindings, paused)
        if (bindings.isEmpty()) {
            stop()
            report(emptyMap())
            return
        }
        val now = run?.takeIf { it.thread.isAlive }
        if (now != null) {
            if (now.ready) wake(now)
            return
        }
        try {
            run = Run(newNative(), last).also { it.thread.start(); last = it.thread }
        } catch (t: Throwable) {
            log("start: $t")
        }
    }

    /** At quit: everything is unregistered before this returns (a second at most). */
    override fun close() {
        val ending = synchronized(this) {
            closed = true
            stop()
            last
        }
        ending?.join(1_000)
    }

    private fun stop() {
        val r = run ?: return
        run = null
        r.stop = true
        if (r.ready) wake(r)
    }

    private fun wake(r: Run) {
        try {
            r.native.wake()
        } catch (t: Throwable) {
            log("wake: $t")
        }
    }

    private fun loop(r: Run) {
        val held = mutableMapOf<Int, HotkeyAction>()
        fun letGo() {
            held.keys.toList().forEach { runCatching { r.native.unregister(it) }.onFailure { t -> log("unregister: $t") } }
            held.clear()
        }
        try {
            // The thread before this one may still hold the same keys.
            r.before?.join(2_000)
            r.native.prepare()
            r.ready = true
            var applied: Wanted? = null
            while (!r.stop) {
                val w = wanted
                if (w !== applied) {
                    applied = w
                    letGo()
                    if (!w.paused) {
                        val problems = mutableMapOf<HotkeyAction, HotkeyProblem>()
                        w.bindings.forEach { (action, combo) ->
                            val error = r.native.register(action.id, combo.modifiers, combo.key)
                            if (error == 0) held[action.id] = action
                            else {
                                problems[action] = if (error == ERROR_HOTKEY_ALREADY_REGISTERED) HotkeyProblem.TAKEN else HotkeyProblem.FAILED
                                log("${combo.shown()} for $action: Windows error $error")
                            }
                        }
                        synchronized(this) { if (run === r) report(problems) }
                    }
                }
                when (val event = r.native.take()) {
                    is HotkeyEvent.Pressed -> held[event.id]?.let { action ->
                        runCatching { onPressed(action) }.onFailure { log("$action: $it") }
                    }
                    HotkeyEvent.Wake -> Unit
                    HotkeyEvent.Quit -> break
                }
            }
        } catch (t: Throwable) {
            log(t.toString())
        } finally {
            letGo()
        }
    }
}
