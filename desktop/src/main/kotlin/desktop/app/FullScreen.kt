package desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import java.awt.Rectangle

// Full screen (#901): the window over the whole of its screen, taskbar too, and back to exactly where it was.

/**
 * The main window's full screen (F11, the player's menu, the music video's "Full screen"). [now] is the window's bounds
 * (null while there is no window), [move] puts it somewhere. It outlives the window, which the tray closes and reopens.
 * The maximized state needs no keeping of its own: a maximized window's bounds are what [WindowMaximizer] knows it by.
 */
class FullScreen internal constructor(
    private val now: () -> Rectangle?,
    private val move: (Rectangle) -> Unit,
    private val screens: () -> List<Screen> = ::screens,
) {
    var on by mutableStateOf(false)
        private set

    /** Where the window was before, while [on]: what goes back, and what is remembered for the next start. */
    internal var back: Rectangle? = null
        private set
    private var byVideo = false

    fun toggle() = if (on) leave() else enter(video = false)

    /** The music video filled the player: full screen with it, unless it is already. */
    fun enterForVideo() = enter(video = true)

    /** The video no longer fills the player: the window goes back only if the video was what made it full screen. */
    fun videoLeft() {
        if (byVideo) leave()
    }

    private fun enter(video: Boolean) {
        if (on) return
        val at = now() ?: return
        val screen = screenOf(at, screens()) ?: return
        back = Rectangle(at)
        byVideo = video
        on = true
        move(Rectangle(screen.bounds))
    }

    fun leave() {
        if (!on) return
        val at = now() ?: return
        val to = restoredBounds(back ?: at, screens(), at)
        on = false
        byVideo = false
        back = null
        move(to)
    }

    /** The whole of the screen the window is on now (Windows' own maximize, asked for while full screen, gets this back). */
    internal fun wholeScreen(): Rectangle? = now()?.let { screenOf(it, screens()) }?.bounds?.let(::Rectangle)
}

/** [back] as it was; if the screen it was on has gone, the same size centered on the screen [now] is on. */
internal fun restoredBounds(back: Rectangle, screens: List<Screen>, now: Rectangle): Rectangle {
    if (screens.any { it.bounds.intersects(back) }) return Rectangle(back)
    val work = screenOf(now, screens)?.let { workArea(it) } ?: return Rectangle(back)
    val width = minOf(back.width, work.width)
    val height = minOf(back.height, work.height)
    return Rectangle(work.x + (work.width - width) / 2, work.y + (work.height - height) / 2, width, height)
}

/** What one press of Esc does in the main window, the topmost thing first (menus and dialogs take their own). */
internal enum class EscapeStep { TOUR, AMBIENT, VIDEO, FULL_SCREEN, PLAYER, NOTHING }

internal fun escapeStep(tour: Boolean, ambient: Boolean, video: Boolean, fullScreen: Boolean, player: Boolean): EscapeStep = when {
    tour -> EscapeStep.TOUR
    ambient -> EscapeStep.AMBIENT
    video -> EscapeStep.VIDEO
    fullScreen -> EscapeStep.FULL_SCREEN
    player -> EscapeStep.PLAYER
    else -> EscapeStep.NOTHING
}

/** The window's [FullScreen]; null where there is no window to fill (tests of single pages). */
val LocalFullScreen = staticCompositionLocalOf<FullScreen?> { null }
