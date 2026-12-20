package com.prism.music.sync.live

import com.prism.music.connect.HandoffLocal
import com.prism.music.connect.HandoffSnapshot
import com.prism.music.data.model.Song
import com.prism.music.sync.control.SyncAccountCheck
import com.prism.music.sync.control.SyncPairings
import com.prism.music.sync.link.SyncAccountException
import com.prism.music.sync.link.SyncAccountGate
import com.prism.music.sync.link.SyncConversation
import com.prism.music.sync.link.SyncException
import com.prism.music.sync.link.SyncHandler
import com.prism.music.sync.link.SyncNode
import com.prism.music.sync.link.SyncPeer
import com.prism.music.sync.link.SyncRounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** This device's player, as the live view needs it beside [HandoffLocal] (whose remote, snapshot and stepAside it uses). */
interface LiveLocal {
    /** It plays here (loading counts): what plays here always has the players. */
    val playing: StateFlow<Boolean>

    /**
     * Something [now] tells may be different, its place after a seek too. Says so at once when collected, and is collected
     * only while another device watches.
     */
    val changes: Flow<Any?>

    /** What's loaded here, playing or not; null for nothing. */
    suspend fun now(): Now?

    /** Plays the coming song whose place in [Now.coming] (as it is now) [pick] gives; false when it gives none. */
    suspend fun playComing(pick: (List<Song>) -> Int?): Boolean

    /** 0 to 100. */
    suspend fun setVolume(level: Int)

    /** As [HandoffLocal.takeOver], and null only once the music is really heard here. "": it didn't start, without words. */
    suspend fun takeOver(s: HandoffSnapshot, from: String): String?

    data class Now(
        val song: Song, val playing: Boolean, val buffering: Boolean, val positionMs: Long, val durationMs: Long,
        val speed: Float = 1f, val volume: Int? = null, val coming: List<Song> = emptyList(),
    )
}

/** The live view's times. Tests make them shorter. */
data class LiveTimes(
    /** How long a watch is held: inside the link's 30 s of silence, 45 s for an answer and 60 s for an exchange. */
    val holdMs: Long = 25_000,
    /** A watch not answered this long after [holdMs]: the other device is gone. */
    val lateMs: Long = 5_000,
    /** A button's answer. */
    val answerMs: Long = 5_000,
    /** The buttons' session stays open this long after the last one (no new handshake for each). */
    val lineMs: Long = 15_000,
    /** At least this long from one watch's answer to the next watch. */
    val gapMs: Long = 100,
    /** Still shown this long after its session broke, while it's tried again. */
    val graceMs: Long = 5_000,
    /** A song paused over there stays shown this long. */
    val pausedMs: Long = 10 * 60_000L,
    /** Prism hidden for less than this (a screen turned round) doesn't count. */
    val hideMs: Long = 1_000,
    /** Looking for a device on the home network, at most. */
    val findMs: Long = 15_000,
    /** After a failure: the next try, the one after it, ... the last for as long as it's announced there. */
    val againMs: List<Long> = listOf(1_000, 5_000, 15_000, 60_000),
    /** After a no (its switch is off, an older Prism): not asked again for this long, unless it asks here itself. */
    val quietMs: Long = 10 * 60_000L,
    /** How long a queue handed over may be taken. */
    val givenMs: Long = 60_000,
    /** Play here: how long the other side is told that it plays here now; not heard by then, it stops here instead. */
    val tellMs: Long = 12_000,
)

/**
 * The live view over the sync link (plan-1.9.1.md N1), both sides of it: [LiveRemote] for this device's screens, and the
 * answers to the other devices' ([onRequest], which [SyncRounds.handler] calls). It shares sync's transport
 * ([SyncNode]: pairing, keys, account check) and nothing else: its sessions are its own, so a watch held open and a sync
 * round never wait for each other.
 *
 * **Sessions.** Towards each paired device at most two: one whose watch is held there until something changes, and one for
 * the buttons, open only around their use. With sync's own that is three, and for a moment a fourth (a watch dropped here
 * and opened again, until the other side lets the old one go): what [com.prism.music.sync.link.SyncServer] takes from one
 * address.
 *
 * **When it asks.** Only while [on] and [shown] (so never with the screen off), for devices paired for sync, on the home
 * network. A device that can't be reached is tried again a few times ([LiveTimes.againMs]), and on while it's announced
 * there (a phone whose app is asleep); then it counts as away, and nothing is sent until it shows itself
 * ([SyncNode.seen]: it calls in, or is announced anew), this device's network changes, or Prism is opened again. It answers whether [shown] or not.
 *
 * **Nothing is commanded by itself.** What's shown only follows ([settle]): two devices starting at once each show the
 * other as "also playing", and neither stops the other.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LiveLink(
    private val node: SyncNode,
    private val gate: SyncAccountGate,
    private val pairings: SyncPairings,
    private val handoff: HandoffLocal,
    private val local: LiveLocal,
    /** The `live_view` switch. */
    private val on: StateFlow<Boolean>,
    /** One of Prism's screens is showing. */
    private val shown: Flow<Boolean>,
    /** The app's own scope: what's asked goes on to its end there. */
    private val scope: CoroutineScope,
    /** The devices at the other end of its pairings are computers (this is a phone). */
    private val computers: Boolean,
    private val times: LiveTimes = LiveTimes(),
    /** This device's steady clock: what [LiveClock.position] is read by. */
    private val clock: () -> Long = LiveClock::steady,
) : LiveRemote, SyncHandler {
    private val _state = MutableStateFlow<LiveState>(LiveState.None)
    override val state: StateFlow<LiveState> = _state.asStateFlow()
    private var running: Job? = null

    /** Follows the switch, the screens and the pairings from now on. */
    @Synchronized fun start() {
        if (running != null) return
        running = scope.launch(Dispatchers.IO) {
            launch { local.playing.collect { settle() } }
            launch { node.seen.collect { id -> if (id == null) peers.values.forEach { it.kick.trySend(Unit) } else peer(id).kick.trySend(Unit) } }
            val showing = shown.debounce { if (it) 0L else times.hideMs }.stateIn(this, SharingStarted.Eagerly, false)
            combine(on, showing, pairings.peers, pairings.suspended) { wanted, seen, paired, held ->
                if (wanted && seen) paired.map { it.id }.filter { it !in held }.toSet() else emptySet()
            }.distinctUntilChanged().collectLatest { ids ->
                try {
                    coroutineScope {
                        ids.forEach { launch { follow(peer(it)) } }
                        awaitCancellation()
                    }
                } finally {
                    peers.values.forEach { it.now = null }
                    settle()
                }
            }
        }
    }

    // ------------------------------------------------------------ The other devices

    private class Peer(val id: String) {
        /** It showed itself, or may have: a wait for it ends. */
        val kick = Channel<Unit>(Channel.CONFLATED)
        /** It said no: not asked before then (this clock). */
        @Volatile var quietUntil = Long.MIN_VALUE
        @Volatile var now: LiveNow? = null
        /** When its music was first seen playing (the newest is shown, of two). */
        @Volatile var since = 0L
        /** Paused, it stays shown until then. */
        @Volatile var keepUntil = Long.MIN_VALUE
        val asks = Channel<Asked>(Channel.UNLIMITED)
        var line: Job? = null
        /** The newest of the places and of the volumes asked: an older one still waiting isn't sent. */
        val newest = ConcurrentHashMap<String, Long>()
    }

    private val peers = ConcurrentHashMap<String, Peer>()
    private fun peer(id: String): Peer = peers.getOrPut(id) { Peer(id) }

    /** Watches [p] for as long as it's wanted (cancelled when not). */
    private suspend fun follow(p: Peer) = coroutineScope {
        var fails = 0
        // It has answered since it was last away: then a break is worth more tries than a device that isn't there.
        var met = false
        var drop: Job? = null
        while (true) {
            val now = clock()
            val quiet = p.quietUntil
            if (now < quiet) { withTimeoutOrNull(quiet - now) { p.kick.receive() }; continue }
            val no = try {
                watch(p) { fails = 0; met = true; drop?.cancel() }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncAccountException) {
                e.outcome == SyncAccountCheck.Outcome.SUSPENDED
            } catch (_: NotSpoken) {
                true
            } catch (_: Exception) {
                false
            }
            if (no) {
                p.quietUntil = clock() + times.quietMs
                p.now = null
                settle()
                continue
            }
            if (p.now != null && drop?.isActive != true) drop = launch { delay(times.graceMs); p.now = null; settle() }
            val wait = times.againMs.getOrNull(fails) ?: times.againMs.last()
            val away = ++fails >= (if (met) times.againMs.size else TRIES) && listed(p.id) == null
            val came = if (away) { met = false; p.kick.receive(); true } else withTimeoutOrNull(wait) { p.kick.receive() } != null
            // Never at once again, however often it shows itself.
            if (came) { fails = 0; delay(times.againMs.first()) }
        }
    }

    /** One session's watches, until it breaks (throws) or [p] says no (returns). */
    private suspend fun watch(p: Peer, alive: () -> Unit) = session(p.id, search = true) { c ->
        val lag = LiveLag()
        var since = 0L
        while (true) {
            val asked = clock()
            val say = exchange(c, LiveWire.Ask(LiveWire.WATCH, since = since), times.holdMs + times.lateMs)
            if (say.no == LiveWire.FAILED) throw SyncException(SyncException.Reason.REMOTE, "its player didn't answer")
            if (say.no != null) return@session
            // Nothing new, long before the hold is over: not what a Prism does, and it would go round and round.
            if (say.seq == since && clock() - asked < times.holdMs / 2) throw LiveBadMessage("an answer with no news")
            alive()
            since = say.seq
            took(p, say.now, lag)
            delay(times.gapMs)
        }
    }

    private fun took(p: Peer, n: LiveWire.NowOut?, lag: LiveLag) {
        val got = clock()
        val before = p.now
        p.now = n?.let {
            val runs = n.playing && !n.buffering
            val at = LiveClock(n.positionMs, lag.here(n.at, got), if (runs) n.speed else 0f, n.durationMs)
            // The clock already running is right to the ear: kept, so that nothing is drawn again for it.
            val keep = before?.clock?.takeIf { b ->
                b.speed == at.speed && b.durationMs == at.durationMs && kotlin.math.abs(b.position(got) - at.position(got)) < SAME_PLACE_MS
            }
            LiveNow(
                LiveDevice(p.id, nameOf(p.id), computers), LiveWire.shown(n.song), n.playing, n.buffering, keep ?: at, n.durationMs,
                n.coming.map(LiveWire::shown), n.volume.takeIf { it >= 0 },
            )
        }
        if (p.now?.playing == true && before?.playing != true) p.since = got
        settle()
    }

    private fun nameOf(id: String) = pairings.peers.value.firstOrNull { it.id == id }?.name.orEmpty()

    /** What to show, from what plays here and there now. What plays here always wins. */
    private fun settle() = synchronized(_state) {
        val t = clock()
        val playing = peers.values.filter { it.now?.playing == true }
        // The one shown stays shown while it plays; else the one that started last.
        val best = playing.firstOrNull { it.id == _state.value.now?.device?.id } ?: playing.maxByOrNull { it.since }
        _state.value = when {
            // (While Play here brings it over, it's still that one's music.)
            local.playing.value && !taking.get() -> {
                peers.values.forEach { it.keepUntil = Long.MIN_VALUE }
                best?.now?.let(LiveState::Also) ?: LiveState.None
            }
            best != null -> {
                best.keepUntil = t + times.pausedMs
                best.now?.let(LiveState::Elsewhere) ?: LiveState.None
            }
            else -> peers.values.filter { it.now != null && t < it.keepUntil }.maxByOrNull { it.keepUntil }?.now?.let(LiveState::Elsewhere) ?: LiveState.None
        }
    }

    // ------------------------------------------------------------ Sessions

    private fun listed(id: String): SyncPeer? = node.peers().value.firstOrNull { it.device == id }

    /**
     * A session with [id], its account check done: where it's found now, or its last address that worked; not there, it's
     * looked for with [search] (that's what makes a phone browse).
     */
    private suspend fun session(id: String, search: Boolean, block: suspend (SyncConversation) -> Unit) {
        var opened = false
        suspend fun at(p: SyncPeer) = node.session(p) { c ->
            opened = true
            val outcome = gate.call(id, c)
            if (outcome != SyncAccountCheck.Outcome.GO) throw SyncAccountException(outcome)
            block(c)
        }
        val here = listed(id)
        (here ?: node.lastKnown(id))?.let {
            try { return at(it) } catch (e: SyncException) { if (opened || here != null || !search) throw e }
        }
        val found = if (search) withTimeoutOrNull(times.findMs) { node.peers().first { l -> l.any { it.device == id } } }?.firstOrNull { it.device == id } else null
        at(found ?: throw SyncException(SyncException.Reason.UNREACHABLE, "not found on the home network"))
    }

    private suspend fun exchange(c: SyncConversation, a: LiveWire.Ask, withinMs: Long): LiveWire.Say {
        val bytes = LiveWire.encode(a)
        val back = try {
            withTimeoutOrNull(withinMs) { c.exchange(ByteArray(bytes.size + 1).also { out -> out[0] = SyncRounds.LIVE; bytes.copyInto(out, 1) }) }
        } catch (e: SyncException) {
            // What an older Prism says to a message it doesn't know (its session and its sync go on).
            if (e.reason == SyncException.Reason.REMOTE && e.message == "failed") throw NotSpoken()
            throw e
        } ?: throw SyncException(SyncException.Reason.TIMEOUT, "no answer in time")
        if (back.isEmpty() || back[0] != SyncRounds.LIVE) throw LiveBadMessage("another kind of answer")
        return LiveWire.say(back.copyOfRange(1, back.size), queue = a.op == LiveWire.TAKE)
    }

    /** The other side is a Prism from before the live view. */
    private class NotSpoken : Exception()

    // ------------------------------------------------------------ The buttons

    /** [ticket]: for a place or a volume, which of them it is ([Peer.newest]). [until]: after that nobody waits for it. */
    private class Asked(val ask: LiveWire.Ask, val ticket: Long, val until: Long) {
        /** Null: it never answered. */
        val answer = CompletableDeferred<LiveWire.Say?>()
        var tries = 0
        /** Whoever asked has given up: it mustn't be done late. */
        @Volatile var dropped = false
    }

    private val tickets = AtomicLong()

    override suspend fun play() = press("PLAY")
    override suspend fun pause() = press("PAUSE")
    override suspend fun next() = press("NEXT")
    override suspend fun previous() = press("PREVIOUS")
    override suspend fun seekTo(ms: Long) = press(SEEK, ms.coerceIn(0, LiveWire.MOST_MS))
    override suspend fun setVolume(level: Int) = press(LiveWire.VOLUME, level.coerceIn(0, 100).toLong())
    override suspend fun playComing(index: Int, song: LiveSong) = press(LiveWire.PICK, index.toLong(), song)

    private suspend fun press(key: String, value: Long = 0, song: LiveSong? = null): LiveResult {
        val id = _state.value.now?.device?.id ?: return LiveResult.Failed(LiveWhy.NOTHING_SHOWN)
        // In line before anything else is pressed, and carried out even when whoever pressed it goes away.
        return result(post(peer(id), LiveWire.Ask(LiveWire.DO, id = newId(), key = key, value = value, song = song?.let(LiveWire::out))).answer.await())
    }

    private fun result(s: LiveWire.Say?): LiveResult = when (s?.no) {
        null -> if (s == null) LiveResult.Failed(LiveWhy.NO_ANSWER) else LiveResult.Done
        LiveWire.OFF -> LiveResult.Failed(LiveWhy.OFF)
        LiveWire.GONE -> LiveResult.Failed(LiveWhy.GONE)
        LiveWire.BUSY -> LiveResult.Failed(LiveWhy.BUSY)
        LiveWire.STAYS -> LiveResult.Failed(LiveWhy.STAYS)
        else -> LiveResult.Failed(LiveWhy.REFUSED)
    }

    /** [a] over [p]'s buttons' session; its answer, or null when none came, twice (the same [a]: done once over there). */
    private suspend fun ask(p: Peer, a: LiveWire.Ask): LiveWire.Say? {
        val asked = post(p, a)
        try { return asked.answer.await() } catch (e: CancellationException) { asked.dropped = true; throw e }
    }

    private fun post(p: Peer, a: LiveWire.Ask): Asked {
        val asked = Asked(a, tickets.incrementAndGet(), clock() + 2 * times.answerMs)
        if (!on.value) return asked.apply { answer.complete(LiveWire.Say(no = LiveWire.OFF)) }
        if (a.key in LAST_COUNTS) p.newest.merge(a.key, asked.ticket, ::maxOf)
        synchronized(p) {
            if (p.line == null) p.line = scope.launch(Dispatchers.IO) { carry(p) }
            p.asks.trySend(asked)
        }
        return asked
    }

    /** [p]'s buttons, one after another, in a session opened for the first and closed [LiveTimes.lineMs] after the last. */
    private suspend fun carry(p: Peer) {
        var held: Asked? = null
        while (true) {
            if (held == null) held = p.asks.receive()
            try {
                session(p.id, search = false) { c ->
                    while (true) {
                        // (A select: one taken as the time runs out is carried, never dropped.)
                        val a = held ?: select<Asked?> {
                            p.asks.onReceive { it }
                            onTimeout(times.lineMs) { null }
                        } ?: return@session
                        held = a
                        a.answer.complete(
                            when {
                                a.dropped || clock() > a.until -> null
                                a.ask.key in LAST_COUNTS && a.ticket != p.newest[a.ask.key] -> LiveWire.Say()
                                else -> exchange(c, a.ask, times.answerMs)
                            },
                        )
                        held = null
                    }
                }
            } catch (e: CancellationException) {
                held?.answer?.complete(null)
                throw e
            } catch (e: Exception) {
                val a = held ?: continue
                if (++a.tries < TRIES && e !is NotSpoken && e !is LiveBadMessage) continue
                a.answer.complete(if (e is NotSpoken) LiveWire.Say(no = LiveWire.UNKNOWN) else null)
                held = null
            }
        }
    }

    /** Play here is bringing music over now. */
    private val taking = AtomicBoolean()

    override suspend fun playHere(): LiveResult {
        val id = _state.value.now?.device?.id ?: return LiveResult.Failed(LiveWhy.NOTHING_SHOWN)
        // While this is on, nothing is given away from here either: two Play heres at once would stop both.
        if (!taking.compareAndSet(false, true)) return LiveResult.Failed(LiveWhy.BUSY)
        return scope.async(Dispatchers.IO) {
            try { take(peer(id)) } finally { taking.set(false); settle() }
        }.await()
    }

    private suspend fun take(p: Peer): LiveResult {
        val id = newId()
        val say = ask(p, LiveWire.Ask(LiveWire.TAKE, id = id))
        result(say).let { if (it is LiveResult.Failed) return it }
        val s = say?.snapshot?.cleaned() ?: return LiveResult.Failed(LiveWhy.STAYS)
        val words = try { local.takeOver(s.copy(playing = true), nameOf(p.id)) } catch (e: Exception) { "" }
        if (words != null) {
            // Nothing may start here later on: it goes on playing there.
            handoff.stepAside()
            return LiveResult.Failed(LiveWhy.DIDNT_START, words.ifBlank { null })
        }
        // It plays here: the other side has to hear of it, or both play on.
        val told = withTimeoutOrNull(times.tellMs) {
            var heard = ask(p, LiveWire.Ask(LiveWire.TAKEN, id = id))
            while (heard == null) { delay(times.againMs.first()); heard = ask(p, LiveWire.Ask(LiveWire.TAKEN, id = id)) }
            heard.no == null
        }
        if (told != true) {
            // It may never have heard, and then it's still playing: so not here.
            handoff.stepAside()
            return LiveResult.Failed(LiveWhy.NO_ANSWER)
        }
        p.now = p.now?.let { n -> n.copy(playing = false, clock = LiveClock(n.clock.position(clock()), clock(), 0f, n.durationMs)) }
        p.keepUntil = Long.MIN_VALUE
        return LiveResult.Done
    }

    private fun newId(): String = com.prism.music.connect.LinkKeys.hex(com.prism.music.connect.LinkKeys.nonce())

    // ------------------------------------------------------------ Answering

    /** A request from [peer], proven and with its account check passed. Throws [LiveBadMessage] for what no Prism sends. */
    override suspend fun onRequest(peer: SyncPeer, request: ByteArray): ByteArray {
        val a = LiveWire.ask(request)
        val device = peer.device
        // It starts watching, so it's there, and knows the live view: worth asking (again).
        if (a.op == LiveWire.WATCH && a.since == 0L) peer(device).let { it.quietUntil = Long.MIN_VALUE; it.kick.trySend(Unit) }
        val say = try {
            if (!on.value) LiveWire.Say(no = LiveWire.OFF) else when (a.op) {
                LiveWire.WATCH -> hold(device, a.since)
                LiveWire.DO -> once(device, a.id) { pressed(a) }
                LiveWire.TAKE -> give(device, a.id)
                LiveWire.TAKEN -> once(device, a.id) { handedOver(device, a.id) }
                else -> LiveWire.Say(no = LiveWire.UNKNOWN)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // (Said in so many words: an error without any is an older Prism's.)
            LiveWire.Say(no = LiveWire.FAILED)
        }
        // Forgotten while its watch was held here: it hears nothing more.
        return LiveWire.encode(if (pairings.keyFor(device) == null) LiveWire.Say(no = LiveWire.OFF) else say)
    }

    /** Each device's watch held now. */
    private val holds = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    /** Goes up when a button was pressed from afar (a phone's volume says nothing by itself at once). */
    private val pokes = MutableStateFlow(0)

    private suspend fun hold(device: String, since: Long): LiveWire.Say {
        val over = CompletableDeferred<Unit>()
        // A newer watch ends an older one: that one's session was dropped over there, and its place is wanted.
        holds.put(device, over)?.complete(Unit)
        try {
            if (look().seq == since) withTimeoutOrNull(times.holdMs) {
                merge(local.changes, on, pokes, flow { over.await(); emit(Unit) }).conflate()
                    .first { over.isCompleted || !on.value || look().seq != since }
            }
        } finally {
            holds.remove(device, over)
        }
        return if (on.value) look(telling = true) else LiveWire.Say(no = LiveWire.OFF)
    }

    private val looking = Mutex()
    private var seq = 0L
    private var told: LiveWire.NowOut? = null
    /** This run's own start, so that what's told is never a time of day, nor how long this device has been on. */
    private val born = clock()

    /** What plays here now, under a new number when it's news to who was told last. */
    private suspend fun look(telling: Boolean = false): LiveWire.Say = looking.withLock {
        val now = local.now()?.let { LiveWire.out(it, (clock() - born).coerceAtLeast(0)) }
        val news = seq == 0L || LiveWire.moved(told, now)
        if (news) seq++
        if (news || telling) told = now
        LiveWire.Say(seq, now)
    }

    /** What each button asked did, by device and id: asked again after a lost answer, it's answered again, not done again. */
    private val done = LinkedHashMap<String, CompletableDeferred<LiveWire.Say>>()

    private suspend fun once(device: String, id: String, act: suspend () -> LiveWire.Say): LiveWire.Say {
        val mine = CompletableDeferred<LiveWire.Say>()
        val before = synchronized(done) {
            val key = "$device $id"
            done[key] ?: run {
                done[key] = mine
                while (done.size > MOST_DONE) done.remove(done.keys.first())
                null
            }
        }
        if (before != null) return before.await()
        val say = try { act() } catch (_: Exception) { LiveWire.Say(no = LiveWire.FAILED) }
        mine.complete(say)
        return say
    }

    private suspend fun pressed(a: LiveWire.Ask): LiveWire.Say {
        if (local.now() == null) return LiveWire.Say(no = LiveWire.GONE)
        val no: String? = when (a.key) {
            LiveWire.VOLUME -> { local.setVolume(a.value.toInt()); null }
            LiveWire.PICK -> if (a.song != null && local.playComing { coming -> placeOf(a.song, a.value, coming) }) null else LiveWire.GONE
            else -> {
                val key = LiveWire.KEYS[a.key]
                if (key == null) LiveWire.UNKNOWN else if (handoff.remote(key, a.value) == null) null else LiveWire.FAILED
            }
        }
        pokes.value++
        return LiveWire.Say(no = no)
    }

    /** Where [song], shown at [at], is among the [coming] songs now: there still, or the first one like it. */
    private fun placeOf(song: LiveWire.SongOut, at: Long, coming: List<Song>): Int? {
        val now = coming.take(LiveWire.MOST_COMING).map(LiveWire::out)
        if (at in now.indices && LiveWire.same(now[at.toInt()], song)) return at.toInt()
        return now.indexOfFirst { LiveWire.same(it, song) }.takeIf { it >= 0 }
    }

    /** The queue last handed to each device, until it says it plays there. */
    private val given = ConcurrentHashMap<String, Pair<String, Long>>()

    private suspend fun give(device: String, id: String): LiveWire.Say {
        if (taking.get()) return LiveWire.Say(no = LiveWire.BUSY)
        val s = withContext(Dispatchers.IO) { handoff.snapshot() } ?: return LiveWire.Say(no = LiveWire.GONE)
        // Only what can play there goes, as with a handoff: files stay, names and all.
        val clean = s.cleaned() ?: return LiveWire.Say(no = LiveWire.STAYS)
        given[device] = id to clock()
        return LiveWire.Say(snapshot = clean.copy(left = s.leftOut(clean)))
    }

    private fun handedOver(device: String, id: String): LiveWire.Say {
        val (gave, at) = given[device] ?: return LiveWire.Say(no = LiveWire.GONE)
        if (gave != id || clock() - at > times.givenMs) return LiveWire.Say(no = LiveWire.GONE)
        given.remove(device)
        handoff.stepAside()
        return LiveWire.Say()
    }

    private companion object {
        const val SEEK = "SEEK_TO"
        /** Of these only the last one asked counts. */
        val LAST_COUNTS = setOf(SEEK, LiveWire.VOLUME)
        const val TRIES = 2
        /** Two places this near are the same one. */
        const val SAME_PLACE_MS = 250L
        const val MOST_DONE = 128
    }
}
