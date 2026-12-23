package com.prism.music.ui.tv

import android.widget.Toast
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.prism.music.AppContainer
import com.prism.music.R
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueEntry
import com.prism.music.tr
import com.prism.music.ui.theme.PrismIcons
import kotlinx.coroutines.delay

/*
 * A held OK (or the Menu key) on a song opens its actions in the player's action panel: in lists, search, Home's cards
 * and the queue. The panel is drawn by the nearest [TvSongMenuHost] (the TV's shell, or a side panel such as the queue).
 */

/** What a held OK on an item does; [back] puts focus back on that item, true once it has it. */
typealias TvHold = (back: () -> Boolean) -> Unit

/** The song menu of one screen or side panel. [hint]: told that a song has focus (the once-only "Hold OK" note). */
class TvSongMenu(internal val hint: (() -> Unit)? = null) {
    internal class Open(val title: String, val actions: (close: () -> Unit) -> List<TvAction>, var back: () -> Boolean)

    internal var open by mutableStateOf<Open?>(null)
        private set

    /** Where focus goes once the panel is gone. */
    internal var returning by mutableStateOf<(() -> Boolean)?>(null)

    fun show(title: String, back: () -> Boolean, actions: (close: () -> Unit) -> List<TvAction>) {
        open = Open(title, actions, back)
    }

    /** An action that takes the item away says where focus goes instead (before closing). */
    fun returnTo(back: () -> Boolean) { open?.back = back }

    internal fun close() {
        val o = open ?: return
        open = null
        returning = o.back
    }
}

val LocalTvSongMenu = staticCompositionLocalOf<TvSongMenu?> { null }

/** "Hold OK on a song for more", once ever: said as the first song takes focus; it leaves by itself. */
fun tvHoldHint(c: AppContainer): () -> Unit {
    var told = false
    return {
        if (!told && !c.settings.current.tv.holdHintSeen) {
            told = true
            c.settings.setTvHoldHintSeen()
            Toast.makeText(c.app, tr(R.string.tv_hold_hint), Toast.LENGTH_LONG).show()
        }
    }
}

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * One item's OK and Menu keys. A held OK opens once (the key's first repeat) and its release does nothing; a normal OK
 * goes on to the item. tv-material's own long press isn't used: it swallows the next OK if the release went elsewhere.
 */
private class TvHoldKeys {
    private var armed = false
    private var swallow = false

    fun take(e: KeyEvent, open: () -> Unit): Boolean {
        val repeat = e.nativeKeyEvent.repeatCount
        if (e.key == Key.Menu) {
            if (e.type == KeyEventType.KeyDown && repeat == 0) open()
            return true
        }
        if (e.key !in OK_KEYS) return false
        return when {
            e.type == KeyEventType.KeyUp -> swallow.also { armed = false; swallow = false }
            repeat == 0 -> { armed = true; swallow = false; false }
            else -> { if (armed) { armed = false; swallow = true; open() }; true }
        }
    }
}

/** Makes an item open [hold] on a held OK or the Menu key; with null (not a song), nothing changes. */
@Composable
fun Modifier.tvHold(hold: TvHold?): Modifier {
    val menu = LocalTvSongMenu.current
    if (hold == null || menu == null) return this
    val requester = remember { FocusRequester() }
    val keys = remember { TvHoldKeys() }
    val now by rememberUpdatedState(hold)
    return this.focusRequester(requester)
        .onFocusChanged { if (it.isFocused) menu.hint?.invoke() }
        .onPreviewKeyEvent { e -> keys.take(e) { now { runCatching { requester.requestFocus() }.getOrDefault(false) } } }
}

/**
 * The panel a held OK opened takes only presses that start on it: the release of the OK still held (and its repeats)
 * would otherwise click its first row.
 */
@Composable
private fun Modifier.tvFreshPress(): Modifier {
    val pressed = remember { BooleanArray(1) }
    return this.onPreviewKeyEvent { e ->
        when {
            e.key !in OK_KEYS -> false
            e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { pressed[0] = true; false }
            else -> !pressed[0]
        }
    }
}

/**
 * Draws [menu]'s panel when a song's is open, and gives focus back to its item as the panel goes. [modifier]: the
 * panel's, for a host that needs it wider (over the queue, so none of the queue shows beside it).
 */
@Composable
fun BoxScope.TvSongMenuHost(menu: TvSongMenu, modifier: Modifier = Modifier) {
    val memory = LocalTvFocusMemory.current
    val screen = LocalTvScreen.current
    LaunchedEffect(menu.returning) {
        val back = menu.returning ?: return@LaunchedEffect
        // The item may take a few frames to be there again (a row moved up after Remove).
        var tries = 0
        while (tries++ < 10 && !runCatching { back() }.getOrDefault(false)) delay(50)
        menu.returning = null
    }
    val o = menu.open ?: return
    // Each opening starts on the panel's first action.
    remember(o) { memory.lastFocused.remove("$screen/$PANEL_SONG"); true }
    val close = { menu.close() }
    TvPanel(PANEL_SONG, close) { TvActionPanel(o.title, o.actions(close), modifier.tvFreshPress()) }
}

private const val PANEL_SONG = "song"

private fun said(c: AppContainer, res: Int) = Toast.makeText(c.app, tr(res), Toast.LENGTH_SHORT).show()

/** A listed song's actions, by the phone's own queue and like functions; then its album and artists, as the player's ⋯. */
internal fun tvSongActions(c: AppContainer, nav: TvNav, s: Song, close: () -> Unit): List<TvAction> = buildList {
    add(TvAction(tr(R.string.play_next), PrismIcons.PlaylistPlay) { close(); c.player.playNext(s); said(c, R.string.playing_next) })
    add(TvAction(tr(R.string.add_to_queue), PrismIcons.QueueMusic) { close(); c.player.addToQueue(s); said(c, R.string.added_to_queue) })
    addLike(c, s, close)
    addAll(songActions(c, nav, s, singReady = false, close))
}

private fun MutableList<TvAction>.addLike(c: AppContainer, s: Song, close: () -> Unit) {
    val liked = c.library.isLiked(s.id)
    add(TvAction(tr(if (liked) R.string.unlike else R.string.like), if (liked) PrismIcons.HeartFilled else PrismIcons.Heart) { close(); c.library.toggleLike(s) })
}

/**
 * A queue entry's actions: Play next and Remove act on that entry, not another copy of its song. The playing song is
 * never moved or removed here, as in the phone's queue (it gets Like and its pages). [removing]: told before a Remove.
 */
internal fun tvQueueActions(c: AppContainer, nav: TvNav, e: QueueEntry, close: () -> Unit, removing: () -> Unit): List<TvAction> = buildList {
    if (e.index == c.player.currentIndex.value) {
        addLike(c, e.song, close)
        addAll(songActions(c, nav, e.song, singReady = false, close))
        return@buildList
    }
    // Where the entry is now (the queue may have moved on under the panel); null: gone, or playing.
    fun at(): Int? = c.player.queue.value.firstOrNull { it.uid == e.uid }?.index?.takeIf { it != c.player.currentIndex.value }
    add(TvAction(tr(R.string.play_next), PrismIcons.PlaylistPlay) { close(); at()?.let { c.player.moveNext(listOf(it)) } })
    add(TvAction(tr(R.string.remove_from_the_queue), PrismIcons.Close) { val i = at(); if (i != null) removing(); close(); i?.let { c.player.removeAt(it) } })
}

/** A held OK on [song] in a list or on a card; null without a song (or a menu to show it in). */
internal fun TvSongMenu?.holdFor(c: AppContainer, nav: TvNav, song: Song?): TvHold? {
    val menu = this ?: return null
    val s = song ?: return null
    return { back -> menu.show(s.title, back) { close -> tvSongActions(c, nav, s, close) } }
}
