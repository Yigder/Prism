package desktop.app

import desktop.data.writeWhole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.Rectangle
import java.io.File
import java.util.Properties

// The window's size, place and whether it was maximized, for the next start (#901). This computer's only: not a setting,
// not in backups or sync.

/** [bounds] are the ones it has when not maximized. */
internal data class SavedWindow(val bounds: Rectangle, val maximized: Boolean)

/** How much of the title bar must be on a screen to take hold of the window there. */
private const val TITLE_WIDTH = 200
private const val TITLE_HEIGHT = 32
private const val TITLE_SEEN = 16

private const val FARTHEST = 100_000

/** Whether enough of [bounds]' title bar is on one of the [screens] (not under its taskbar) to drag it by. */
internal fun titleBarReachable(bounds: Rectangle, screens: List<Screen>): Boolean {
    val title = Rectangle(bounds.x, bounds.y, bounds.width, TITLE_HEIGHT)
    return screens.any {
        val seen = workArea(it).intersection(title)
        seen.width >= TITLE_WIDTH && seen.height >= TITLE_SEEN
    }
}

/**
 * How the window opens: [saved], if it can still be taken hold of on the [screens] there are now, its size kept between
 * the window's least and all the screens together; else null, for the default size in the middle.
 */
internal fun openingPlacement(saved: SavedWindow?, screens: List<Screen>): SavedWindow? {
    if (saved == null || !titleBarReachable(saved.bounds, screens)) return null
    val all = screens.map { it.bounds }.reduce(Rectangle::union)
    val least = minimumWindowSize(saved.bounds, screens)
    val bounds = Rectangle(
        saved.bounds.x, saved.bounds.y,
        saved.bounds.width.coerceAtMost(all.width).coerceAtLeast(least.width),
        saved.bounds.height.coerceAtMost(all.height).coerceAtLeast(least.height),
    )
    return SavedWindow(bounds, saved.maximized)
}

/**
 * What to remember of a window at [now]; null when this moment says nothing (minimized, or Windows' own maximize not yet
 * turned into Prism's). In full screen it is where the window goes back to ([fullScreenBack]), never the screen itself.
 */
internal fun placementToSave(now: Rectangle, extendedState: Int, fullScreenBack: Rectangle?, maximizer: WindowMaximizer): SavedWindow? {
    if (extendedState and (java.awt.Frame.ICONIFIED or java.awt.Frame.MAXIMIZED_BOTH) != 0) return null
    // Where Windows parks a minimized window.
    if (now.x <= -30_000 || now.y <= -30_000) return null
    val at = fullScreenBack ?: now
    if (!maximizer.isMaximized(at)) return SavedWindow(Rectangle(at), false)
    return SavedWindow(Rectangle(maximizer.normalBounds ?: at), true)
}

/** `main-window.properties` in the data folder. [note] keeps the latest in memory; [flush] writes it, off the UI thread. */
internal class WindowPlacementStore(private val file: File) {
    private val _latest = MutableStateFlow<SavedWindow?>(null)
    val latest: StateFlow<SavedWindow?> = _latest.asStateFlow()
    private var written: SavedWindow? = null

    /** The saved window; null with no file, or one that can't be read or makes no sense. */
    fun load(): SavedWindow? = runCatching {
        if (!file.isFile || file.length() > 4_096) return null
        val p = Properties().apply { file.inputStream().use(::load) }
        fun number(key: String, range: IntRange) = p.getProperty(key)?.trim()?.toIntOrNull()?.takeIf { it in range }
        val bounds = Rectangle(
            number("x", -FARTHEST..FARTHEST) ?: return null, number("y", -FARTHEST..FARTHEST) ?: return null,
            number("width", 1..FARTHEST) ?: return null, number("height", 1..FARTHEST) ?: return null,
        )
        SavedWindow(bounds, p.getProperty("maximized") == "true")
    }.getOrNull()

    fun note(window: SavedWindow?) {
        if (window != null) _latest.value = window
    }

    @Synchronized
    fun flush() {
        val now = _latest.value ?: return
        if (now == written) return
        val b = now.bounds
        runCatching { writeWhole(file, "x=${b.x}\ny=${b.y}\nwidth=${b.width}\nheight=${b.height}\nmaximized=${now.maximized}\n") }
            .onSuccess { written = now }
            .onFailure { System.err.println("window place not saved: ${it.message}") }
    }

    companion object {
        const val FILE = "main-window.properties"
    }
}
