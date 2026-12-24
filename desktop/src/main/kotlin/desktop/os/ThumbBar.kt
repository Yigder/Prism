package desktop.os

import com.prism.music.R
import com.prism.music.tr

/** The buttons under the taskbar button's preview, left to right. [id]: what Windows sends back on a click. */
enum class ThumbButton(val id: Int) { PREVIOUS(1), PLAY_PAUSE(2), NEXT(3) }

enum class ThumbGlyph { PREVIOUS, PLAY, PAUSE, NEXT }

/** A button's drawing: [size] × [size] pixels, ARGB (not premultiplied), top row first. */
class ThumbIcon(val size: Int, val pixels: IntArray)

/** A button as Windows shows it now. */
class ThumbState(val button: ThumbButton, val glyph: ThumbGlyph, val tip: String, val icon: ThumbIcon)

/**
 * The three buttons for a player that is [playing] or not. All three are always on, as the player bar's own are (with
 * nothing to play they do nothing there too).
 */
fun thumbButtons(playing: Boolean, icon: (ThumbGlyph) -> ThumbIcon): List<ThumbState> {
    fun of(button: ThumbButton, glyph: ThumbGlyph, tip: Int) = ThumbState(button, glyph, tr(tip), icon(glyph))
    return listOf(
        of(ThumbButton.PREVIOUS, ThumbGlyph.PREVIOUS, R.string.widget_previous),
        if (playing) of(ThumbButton.PLAY_PAUSE, ThumbGlyph.PAUSE, R.string.widget_pause)
        else of(ThumbButton.PLAY_PAUSE, ThumbGlyph.PLAY, R.string.widget_play),
        of(ThumbButton.NEXT, ThumbGlyph.NEXT, R.string.widget_next),
    )
}

/** What a window's messages mean to the thumbnail buttons. */
sealed interface ThumbEvent {
    /** Windows made the window's taskbar button (again, after Explorer restarts): it has no buttons yet. */
    data object ButtonCreated : ThumbEvent
    /** [ThumbNative.wake] arrived. */
    data object Wake : ThumbEvent
    data class Click(val button: ThumbButton) : ThumbEvent
    /** The window is being destroyed. */
    data object Gone : ThumbEvent
}

internal const val WM_COMMAND = 0x0111
internal const val WM_NCDESTROY = 0x0082
internal const val THBN_CLICKED = 0x1800

/** [created] and [wake] are the two messages registered with Windows. Null: not the buttons' business. */
fun thumbEvent(message: Int, wParam: Long, created: Int, wake: Int): ThumbEvent? = when (message) {
    created -> ThumbEvent.ButtonCreated
    wake -> ThumbEvent.Wake
    WM_NCDESTROY -> ThumbEvent.Gone
    WM_COMMAND -> if (((wParam ushr 16) and 0xFFFF).toInt() != THBN_CLICKED) null else {
        val id = (wParam and 0xFFFF).toInt()
        ThumbButton.entries.firstOrNull { it.id == id }?.let { ThumbEvent.Click(it) }
    }
    else -> null
}

/**
 * Windows, for one window: [TaskbarNative] in the app, a fake in tests. Events come on the window's own thread, and
 * [add], [update] and [release] are only ever called from inside one, so all of COM stays on that thread.
 */
interface ThumbNative {
    fun listen(on: (ThumbEvent) -> Unit)
    /** Asks for a [ThumbEvent.Wake], from any thread. */
    fun wake()
    fun add(buttons: List<ThumbState>): Boolean
    fun update(buttons: List<ThumbState>): Boolean
    /** Lets go of COM and takes the hook off the window. */
    fun release()
}

/**
 * The thumbnail buttons of one window; a new window (the tray closes and reopens it) gets a new one. [show] and [close]
 * may be called from any thread. Anything that fails leaves the window without the buttons and says so once in the log.
 */
class ThumbBar(
    private val native: ThumbNative,
    private val log: (String) -> Unit = ::logThumbs,
    private val onClick: (ThumbButton) -> Unit,
) : AutoCloseable {
    @Volatile private var wanted: List<ThumbState>? = null
    @Volatile private var closed = false
    private var added = false
    private var buttonMade = false
    private var done = false
    private var busy = false
    private val said = mutableSetOf<String>()

    init { native.listen(::on) }

    fun show(buttons: List<ThumbState>) {
        if (closed) return
        wanted = buttons
        wake()
    }

    override fun close() {
        if (closed) return
        closed = true
        wake()
    }

    private fun wake() = attempt("wake") { native.wake() }

    private fun on(event: ThumbEvent) {
        if (done) return
        when (event) {
            ThumbEvent.Gone -> release()
            ThumbEvent.Wake -> if (closed) release() else apply()
            ThumbEvent.ButtonCreated -> {
                added = false
                buttonMade = true
                // Applied from a message of our own: a COM call out of Explorer's message may be refused.
                if (!closed) wake()
            }
            is ThumbEvent.Click -> if (!closed) attempt("click") { onClick(event.button) }
        }
    }

    private fun apply() {
        val buttons = wanted ?: return
        // A COM call can let other messages in; theirs waits for the next wake.
        if (busy) return
        busy = true
        attempt("show") {
            // Adding fails where they're there already, and before Windows has made the taskbar button.
            val ok = if (added) native.update(buttons) else native.add(buttons) || native.update(buttons)
            added = added || ok
            if (!ok && buttonMade) logOnce("refused", "Windows refused them")
        }
        busy = false
    }

    private fun release() {
        done = true
        attempt("close") { native.release() }
    }

    private inline fun attempt(what: String, act: () -> Unit) {
        try {
            act()
        } catch (t: Throwable) {
            logOnce(what, "$what: $t")
        }
    }

    private fun logOnce(key: String, words: String) {
        if (said.add(key)) log(words)
    }
}

internal fun logThumbs(words: String) = System.err.println("Prism taskbar buttons: $words")
