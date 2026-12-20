package com.prism.music.sync.once

import com.prism.music.core.KeyValueStore
import com.prism.music.sync.control.SyncPairings
import com.prism.music.sync.control.SyncPeer
import com.prism.music.sync.control.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The phone's question about a computer it paired with (I378): "Connect this computer to Last.fm and Spotify too?", and
 * "Copy the rest of my settings once". It comes up by itself once per computer, after the first sync that reached it, and
 * from Settings → Sync whenever the listener asks ([open]). Nothing is ticked and nothing goes before [send].
 */
class OnceOffers(
    /** Beside the pairings (the "connect_handoff" prefs): which computers were asked about. */
    private val store: KeyValueStore,
    private val pairings: SyncPairings,
    private val sender: OnceSender,
    private val mine: () -> Mine,
    /** The settings that may go ([com.prism.music.sync.OnceSettings]), as they are now. */
    private val settings: suspend () -> Map<String, String>,
    private val scope: CoroutineScope,
) {
    /** What this phone is signed in to now. */
    class Mine(val lastFm: OnceLastFm? = null, val spotify: OnceSpotify? = null)

    /** [there]: who is connected on the computer now, or null. */
    data class LastFmLine(val user: String, val there: String?) {
        val already: Boolean get() = there.equals(user, ignoreCase = true)
    }

    data class SpotifyLine(val ownApp: Boolean, val there: String?) {
        val already: Boolean get() = there != null
    }

    sealed interface State {
        data object Hidden : State
        data class Looking(val peer: SyncPeer) : State
        /** The question. [settings]: how many would go (0: not offered). */
        data class Ask(val peer: SyncPeer, val lastFm: LastFmLine?, val spotify: SpotifyLine?, val settings: Int) : State {
            /** Whether there is anything a yes would do. */
            val useful: Boolean get() = (lastFm != null && !lastFm.already) || (spotify != null && !spotify.already) || settings > 0
        }
        data class Sending(val peer: SyncPeer) : State
        data class Told(val peer: SyncPeer, val sent: OnceSender.Sent) : State
    }

    private val _state = MutableStateFlow<State>(State.Hidden)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    /** A computer was just paired for sync: it's asked about once it has been reached, unless it was before. */
    fun paired(peer: SyncPeer) {
        if (store.getString(KEY + peer.id) == null) store.putString(KEY + peer.id, WAITING)
    }

    /** Follows sync's [state]: a sync that worked is when a computer still to be asked about is there. */
    suspend fun watch(state: StateFlow<SyncState>) {
        state.collect { s -> if (s is SyncState.Done) s.peer?.let(::synced) }
    }

    /** A sync with [peer] worked. Asks about it when that is still to come and no other question is up. */
    @Synchronized fun synced(peer: SyncPeer) {
        if (store.getString(KEY + peer.id) != WAITING || _state.value != State.Hidden || job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            when (val c = sender.can(peer)) {
                is OnceSender.Can.Yes -> {
                    val ask = ask(peer, c.about)
                    store.putString(KEY + peer.id, ASKED)
                    if (ask.useful) _state.compareAndSet(State.Hidden, ask)
                }
                // An older Prism can't take any of it: not asked. Settings → Sync still can, once it's updated.
                OnceSender.Can.Old -> store.putString(KEY + peer.id, ASKED)
                OnceSender.Can.Unreached -> Unit
            }
        }
    }

    /** Settings → Sync's row for [peer]. */
    @Synchronized fun open(peer: SyncPeer) {
        job?.cancel()
        val looking = State.Looking(peer)
        _state.value = looking
        job = scope.launch(Dispatchers.IO) {
            val next = when (val c = sender.can(peer, now = true)) {
                is OnceSender.Can.Yes -> { store.putString(KEY + peer.id, ASKED); ask(peer, c.about) }
                else -> State.Told(peer, OnceSender.Sent(problem = c))
            }
            _state.compareAndSet(looking, next)
        }
    }

    private suspend fun ask(peer: SyncPeer, about: OnceAbout): State.Ask {
        val m = mine()
        return State.Ask(
            peer,
            // Only a key the computer's Prism can use (the same Last.fm app).
            m.lastFm?.takeIf { it.app == about.lastFmApp }?.let { LastFmLine(it.user, about.lastFmUser) },
            m.spotify?.let { SpotifyLine(it.clientId != null, about.spotifyUser) }
                ?.takeIf { it.already || if (it.ownApp) about.spotifyApp else about.spotifyWeb },
            if (about.settings) settings().size else 0,
        )
    }

    /** The listener's yes, to the parts they ticked. */
    @Synchronized fun send(lastFm: Boolean, spotify: Boolean, settings: Boolean) {
        val ask = _state.value as? State.Ask ?: return
        if (!lastFm && !spotify && !settings) return
        val sending = State.Sending(ask.peer)
        _state.value = sending
        job = scope.launch(Dispatchers.IO) {
            val m = mine()
            val sent = sender.send(
                ask.peer,
                m.lastFm?.takeIf { lastFm && it.user == ask.lastFm?.user && !ask.lastFm.already }?.replacing(ask.lastFm?.there),
                m.spotify?.takeIf { spotify && ask.spotify?.already == false },
                if (settings && ask.settings > 0) this@OnceOffers.settings() else null,
            )
            _state.compareAndSet(sending, State.Told(ask.peer, sent))
        }
    }

    /** Not now, or the answer read. A send under way goes on (the listener said yes to it). */
    @Synchronized fun dismiss() {
        if (_state.value !is State.Sending) job?.cancel()
        _state.value = State.Hidden
    }

    companion object {
        /** `oo:<id>`: [WAITING] from the pairing until it was asked about, then [ASKED]. Goes when the device is forgotten. */
        const val KEY = "oo:"
        const val WAITING = "wait"
        const val ASKED = "asked"
    }
}
