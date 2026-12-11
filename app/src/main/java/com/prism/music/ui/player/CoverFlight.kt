package com.prism.music.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.prism.music.data.model.hiRes
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.lerp
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.prism.music.data.model.Song
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Cover flies into place" (1.7.8, #199, an option in Player → Look): opening the player, the mini player's cover grows
 * and moves to where the player's cover sits, instead of the whole player sliding up. The two covers say where they
 * are ([mini], [player]); while it flies ([flying]) the player's own cover waits unseen, and a copy is drawn on top
 * ([CoverFlightLayer]).
 */
object CoverFlight {
    /** The mini player's cover, in the window. */
    var mini: Rect? = null
    private var miniCorner = 8.dp
    private var playerCorner = 14.dp
    internal fun cornerAt(fraction: Float) = miniCorner + (playerCorner - miniCorner) * fraction.coerceIn(0f, 1f)
    /** The player's cover, once it's laid out (null while the player is closed). */
    var player by mutableStateOf<Rect?>(null)
    var flying by mutableStateOf(false)
        private set
    val progress = Animatable(0f)
    internal data class Credits(val id: String, val bounds: Rect, val title: TextStyle, val artist: TextStyle, val titleInk: Color, val artistInk: Color)
    private var miniCredits: Credits? = null
    private var fullCredits: Credits? = null
    internal var activeCredits by mutableStateOf<Pair<Credits, Credits>?>(null)
        private set
    private fun matchingCredits(id: String?): Pair<Credits, Credits>? {
        val a = miniCredits ?: return null; val b = fullCredits ?: return null
        return if (id != null && a.id == id && b.id == id && a.bounds.width > 0f && a.bounds.height > 0f && b.bounds.width > 0f && b.bounds.height > 0f) a to b else null
    }
    internal fun creditFlying(id: String): Boolean = flying && activeCredits?.first?.id == id
    internal fun Modifier.creditBounds(id: String, title: TextStyle, artist: TextStyle, titleInk: Color, artistInk: Color, full: Boolean, eligible: Boolean = true): Modifier =
        onGloballyPositioned {
            val value = if (eligible) Credits(id, it.boundsInRoot(), title, artist, titleInk, artistInk) else null
            if (full) fullCredits = value else miniCredits = value
        }
    internal fun clearFullCredits() { fullCredits = null }


    /** Where the mini player's cover is, kept as it moves. */
    fun Modifier.miniCover(corner: androidx.compose.ui.unit.Dp = 8.dp): Modifier = onGloballyPositioned { mini = it.boundsInRoot(); miniCorner = corner }

    /** Where the player's cover is, kept as it moves. */
    fun Modifier.playerCover(corner: androidx.compose.ui.unit.Dp = 14.dp): Modifier = onGloballyPositioned { player = it.boundsInRoot(); playerCorner = corner }

    /**
     * #562 (1.8.8.5): the song whose canvas (a loop, an animated cover or Spotify's canvas) was up in the player last,
     * while it stays up. Opening the player on it, the cover doesn't fly: the canvas is what shows there (over the whole
     * player in Full screen, where the cover is hidden), so the flown cover landed and was gone in one frame. The player
     * fades in instead, the way it does over a music video (whose player has no cover to fly to either).
     */
    var canvasSong: String? = null

    /** #562: whether opening the player on [songId] flies the cover ([canvasSong]: not when its canvas is up). */
    fun fliesFor(songId: String?): Boolean = songId == null || songId != canvasSong

    /** The player is opening on [songId]: the cover flies ([fly]) unless that song's canvas is up ([fliesFor]). */
    suspend fun open(songId: String?) { if (fliesFor(songId)) fly(songId) }

    /** The player is opening: the cover flies, if both ends are known within a moment. */
    suspend fun fly(songId: String? = null) {
        if (mini == null) return
        val to = withTimeoutOrNull(300) { snapshotFlow { player }.filterNotNull().first() } ?: return
        if (to.width <= 0f) return
        activeCredits = matchingCredits(songId)
        flying = true
        try {
            // An interrupted return is already between the same endpoints. Reverse from there.
            if (progress.value <= 0f || progress.value >= 1f) progress.snapTo(0f)
            val duration = (FLIGHT_MS * (1f - progress.value)).roundToInt().coerceAtLeast(1)
            progress.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
        } finally {
            flying = false
            activeCredits = null
        }
    }

    private var gestureCommitted = false
    internal suspend fun beginPredictiveReturn(songId: String?): Boolean {
        if (!canReturn() || flying) return false
        activeCredits = matchingCredits(songId)
        progress.snapTo(1f)
        returning = true
        flying = true
        return true
    }
    internal suspend fun seekPredictiveReturn(fraction: Float) { progress.snapTo(com.prism.music.ui.theme.GlassMaterialPolicy.remaining(1f, fraction)) }
    internal suspend fun cancelPredictiveReturn() {
        try { progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing)) }
        finally { flying = false; returning = false; activeCredits = null; gestureCommitted = false }
    }
    internal suspend fun finishPredictiveReturn() {
        progress.animateTo(0f, tween((FLIGHT_MS * progress.value).roundToInt().coerceAtLeast(1), easing = FastOutSlowInEasing))
        gestureCommitted = true
    }

    /** #223: flying back to the mini player, which keeps its own cover unseen until it lands. */
    var returning by mutableStateOf(false)
        private set

    /** #223: whether closing the player flies the cover back. As the way in, it's never with Reduce motion (or Performance mode). */
    fun returnsWith(flight: Boolean, back: Boolean, reduceMotion: Boolean): Boolean = flight && back && !reduceMotion

    /** Both ends are known: the player's cover is the one showing (not a banner, a record or a video), and the mini player has been laid out. */
    fun canReturn(): Boolean = player != null && mini != null

    /** The player is closing: the cover goes back from wherever it is, and the player's own place stays known until then. */
    suspend fun flyBack(songId: String? = null) {
        if (gestureCommitted) {
            gestureCommitted = false; flying = false; returning = false; activeCredits = null
            return
        }
        if (!canReturn()) return
        activeCredits = matchingCredits(songId)
        flying = true
        returning = true
        try {
            // #667 (1.8.9): if opening didn't fly (e.g. opened on a Full-screen canvas song, then skipped to a song
            // without Canvas), progress is still 0f; start from the player cover (1f) instead of finishing in 0 ms.
            if (progress.value <= 0f) progress.snapTo(1f)
            progress.animateTo(0f, tween((FLIGHT_MS * progress.value).roundToInt().coerceAtLeast(1), easing = FastOutSlowInEasing))
        } finally {
            flying = false
            returning = false
            activeCredits = null
        }
    }

    const val FLIGHT_MS = 420
}

/**
 * #562 / #667: a full-screen canvas is up in the player ([behind] > 0f), hiding the album cover so no cover should fly
 * into or out of an invisible spot. A canvas playing on the cover ([onCover]) keeps the cover's own frame, so the cover
 * flight still lands and returns there cleanly.
 */
internal fun canvasUp(hasCanvas: Boolean, onCover: Float, behind: Float): Boolean = hasCanvas && behind > 0f

/** The flying cover, over everything, while [CoverFlight.flying]. */
@Composable
fun CoverFlightLayer(thumbnail: String?) {
    if (!CoverFlight.flying) return
    val from = CoverFlight.mini ?: return
    val to = CoverFlight.player ?: return
    Box(
        Modifier
            // Placed and sized every frame (a layout step only): the cover between the two places, square as it is.
            .layout { m, c ->
                val f = CoverFlight.progress.value
                // Going back, the mini player is on its way in as well: wherever it's got to.
                @Suppress("NAME_SHADOWING") val from = if (CoverFlight.returning) CoverFlight.mini ?: from else from
                val w = (from.width + (to.width - from.width) * f).roundToInt().coerceAtLeast(1)
                val h = (from.height + (to.height - from.height) * f).roundToInt().coerceAtLeast(1)
                val p = m.measure(Constraints.fixed(w, h))
                layout(c.maxWidth, c.maxHeight) {
                    p.place((from.left + (to.left - from.left) * f).roundToInt(), (from.top + (to.top - from.top) * f).roundToInt())
                }
            }
            .graphicsLayer {
                clip = true
                shape = RoundedCornerShape(CoverFlight.cornerAt(CoverFlight.progress.value))
            },
    ) {
        // The mini player's picture (already loaded) under the large one, which may still be on its way.
        coil3.compose.AsyncImage(thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        coil3.compose.AsyncImage(hiRes(thumbnail, 1200), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Metadata uses the cover flight's clock, not an independent animation. Native labels stay measured underneath. */
@Composable
internal fun CreditFlightLayer(song: Song?) {
    val pair = CoverFlight.activeCredits ?: return
    if (song == null || !CoverFlight.creditFlying(song.id)) return
    val (from, to) = pair
    val shown = com.prism.music.data.SongVersions.shownOf(song)
    val f = CoverFlight.progress.value.coerceIn(0f, 1f)
    fun at(a: Float, b: Float) = a + (b - a) * f
    Column(Modifier.layout { m, constraints ->
        val w = at(from.bounds.width, to.bounds.width).roundToInt().coerceAtLeast(1)
        val h = at(from.bounds.height, to.bounds.height).roundToInt().coerceAtLeast(1)
        val placeable = m.measure(Constraints.fixed(w, h))
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(at(from.bounds.left, to.bounds.left).roundToInt(), at(from.bounds.top, to.bounds.top).roundToInt())
        }
    }.clearAndSetSemantics {}) {
        Text(shown.title, Modifier.fillMaxWidth(), style = lerp(from.title, to.title, f), color = if (f < .5f) from.titleInk else to.titleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(shown.artistText, Modifier.fillMaxWidth(), style = lerp(from.artist, to.artist, f), color = if (f < .5f) from.artistInk else to.artistInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
