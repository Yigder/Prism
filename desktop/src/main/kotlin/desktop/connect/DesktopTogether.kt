package desktop.connect

import com.prism.music.R
import com.prism.music.connect.ClosingServerSocket
import com.prism.music.connect.Lan
import com.prism.music.connect.LinkGate
import com.prism.music.data.model.Song
import com.prism.music.playback.together.ClockSync
import com.prism.music.playback.together.Link
import com.prism.music.playback.together.Msg
import com.prism.music.playback.together.PartyFollowing
import com.prism.music.playback.together.PartyGuest
import com.prism.music.playback.together.PartyHosting
import com.prism.music.playback.together.PartyNote
import com.prism.music.playback.together.PartyPlayer
import com.prism.music.playback.together.PartyStep
import com.prism.music.playback.together.PlayerReading
import com.prism.music.playback.together.cleaned
import com.prism.music.playback.together.fromPeer
import com.prism.music.tr
import desktop.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/** Where this computer is in a Listen Together session (the phone's TogetherState). */
sealed interface TogetherState {
    data object Idle : TogetherState
    /** This computer is the session: guests join with [code]; [address] is for joining by hand. */
    data class Hosting(val code: String, val address: String?, val port: Int, val guests: List<String>, val guestsControl: Boolean,
        /** Everyone here and how each keeps up, this computer first (since 1.9.1). */
        val people: List<Msg.Person> = emptyList(),
        /** Who added which song, by its id. */
        val addedBy: Map<String, String> = emptyMap(),
    ) : TogetherState
    data class Joining(val hostName: String) : TogetherState
    /**
     * In someone else's session; with [listenHere] the same music plays here, in step ([inSync] false: the listener went
     * their own way). [step] and [note] say how this computer keeps up, [people] everyone; with a host on Prism 1.9.0
     * ([older]) that isn't known.
     */
    data class Guest(
        val hostName: String, val now: Msg.State?, val listenHere: Boolean, val inSync: Boolean,
        val step: PartyStep = PartyStep.CATCHING_UP, val note: PartyNote = PartyNote.NONE,
        val people: List<Msg.Person> = emptyList(), val you: Int = 0, val older: Boolean = false,
    ) : TogetherState
}

/** A session found on the home network. */
data class NearbySession(val name: String, val host: String, val port: Int, val key: String)

/**
 * Listen Together on the computer (B41), over the phone's own protocol ([Msg], [Link], [ClockSync] and, since 1.9.1,
 * [PartyHosting] and [PartyFollowing] are the phone's shared files): a computer hosts a session phones and other computers
 * join with its four-digit code, or joins a phone's. Everyone is kept in step by playback speed (protocol 2); with a
 * Prism 1.9.0 or older on the other side it goes as it did there (version 1).
 *
 * Kept tighter than the phone: the session listens on the home network card only, takes guests from the home
 * network only, at most [MAX_GUESTS], through a gate of [MAX_LINKS] connections ([MAX_LINKS_PER_ADDRESS] from one
 * address). After [MAX_WRONG] wrong codes in a minute from one address it stops checking that address's codes for the
 * rest of the minute, and after [MAX_WRONG_ALL] from anyone the session gets a new code (shown on this computer).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopTogether(
    private val player: PlayerController,
    /** How this computer introduces itself (the account's first name, or the computer's name). */
    private val myName: () -> String,
    private val sourceTitle: () -> String = { "" },
    private val home: () -> NetworkCard.Home? = { NetworkCard.home() },
    private val finder: () -> ServiceFinder? = { null },
    /** Connections from this computer itself: only tests take them. */
    private val allowLoopback: Boolean = false,
    private val port: Int = PORT,
    private val openServer: (InetAddress, Int) -> ServerSocket = { at, p -> ClosingServerSocket(p, 50, at) },
    private val wrongDelayMs: Long = 700,
    private val retryMs: Long = 1_500,
    /** The sound device Windows plays to now, by its key and name, as last read (never waits); null: unknown. */
    val output: () -> Pair<String, String>? = { null },
    /** "Bluetooth delay" of each sound device, by its key (`party_delays`), in ms. */
    private val delays: () -> Map<String, Int> = { emptyMap() },
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Following the host happens here, one step at a time. */
    private val steer = Dispatchers.IO.limitedParallelism(1)
    private val _state = MutableStateFlow<TogetherState>(TogetherState.Idle)
    val state: StateFlow<TogetherState> = _state.asStateFlow()
    private val _nearby = MutableStateFlow<List<NearbySession>>(emptyList())
    val nearby: StateFlow<List<NearbySession>> = _nearby.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** One-off news ("Sam joined", "Alex added Espresso"). */
    val events = _events.asSharedFlow()

    private val nowNs: () -> Long = System::nanoTime
    private fun now(): Long = nowNs() / 1_000_000

    // ------------------------------------------------------------ This computer's player in a session

    /** The player as the party steers it; everything here runs on [steer]. */
    private val playerHere = object : PartyPlayer {
        /** Asked to go somewhere and not heard there yet: the place asked for (its sound takes a moment to come). */
        private var awaited: Long? = null
        private var delayNow: Int? = null

        private fun delay(): Int = output()?.first?.let { delays()[it] } ?: 0

        override fun read(): PlayerReading {
            val s = player.state.value
            val pos = player.positionNow()
            val d = delay()
            if (delayNow != d) {
                // Another sound device, or its delay was moved.
                val was = delayNow
                delayNow = d
                if (was != null) { hosting?.outputChanged(); following?.let { f -> scope.launch(steer) { f.outputChanged() } } }
            }
            awaited?.let { if (s.playing && !s.buffering && pos - it > 5 || pos < it - 1_000) awaited = null }
            return PlayerReading(
                songId = s.current?.id,
                positionMs = (pos - d).toDouble(),
                wantsPlay = s.playing,
                moving = s.playing && !s.buffering && !s.skipping && awaited == null,
                durationMs = s.durationMs.coerceAtLeast(0),
                nextId = s.coming.firstOrNull()?.let { s.queue.getOrNull(it)?.id },
                ended = false,
                refused = s.skipping,
            )
        }
        override val lagMs get() = player.speedLagMs
        override val canNudge get() = true
        override val rough get() = player.silentClock
        override val live get() = player.state.value.current?.isLive == true
        override fun speed(x: Double) = player.partySpeed(x)
        override fun load(songs: List<Song>, positionMs: Double, play: Boolean) {
            val at = (positionMs + delay()).toLong().coerceAtLeast(0)
            if (player.state.value.shuffle) player.setShuffle(false)
            player.playQueue(songs, 0, at)
            if (!play) player.pause()
            awaited = at
        }
        override fun go(positionMs: Double) {
            val at = (positionMs + delay()).toLong().coerceAtLeast(0)
            player.seekTo(at)
            if (!player.state.value.playing) player.play()
            awaited = at
        }
        override fun hold(positionMs: Double?) {
            player.pause()
            positionMs?.let { player.seekTo((it + delay()).toLong().coerceAtLeast(0)) }
            awaited = null
        }
        override fun upcoming(songs: List<Song>) = putUpcoming(songs)
    }

    init {
        // In a session the music plays at 1×, moved by 1% at most, with no blends and no silence skipped; the listener's
        // settings are only not used, and back as soon as it ends ([PlayerController.setParty]).
        scope.launch {
            _state.map { s -> when (s) {
                is TogetherState.Hosting -> Along.LEADING
                is TogetherState.Guest -> if (s.listenHere && s.inSync) Along.FOLLOWING else Along.NO
                else -> Along.NO
            } }.distinctUntilChanged().collect { a -> player.setParty(a != Along.NO, following = a == Along.FOLLOWING) }
        }
    }
    private enum class Along { NO, LEADING, FOLLOWING }

    // ------------------------------------------------------------ Hosting

    @Volatile private var server: ServerSocket? = null
    @Volatile private var hosting: PartyHosting? = null
    /** Who added which song, oldest first (under its own lock). */
    private val addedBy = LinkedHashMap<String, String>()
    private val hostJobs = CopyOnWriteArrayList<Job>()
    private var ad: Closeable? = null
    private var adFinder: ServiceFinder? = null
    @Volatile private var code = ""
    @Volatile private var guestsControl = false
    @Volatile private var admitted: List<Pair<InetAddress, Int>> = emptyList()
    /** Wrong codes and admitting guests: all under this one lock. */
    private val guard = Any()
    private val wrongFrom = HashMap<String, ArrayDeque<Long>>()
    private val wrongAll = ArrayDeque<Long>()
    private val gate = LinkGate(MAX_LINKS, MAX_LINKS_PER_ADDRESS) { s -> serveGuest(s) }

    /** Starts a session; false (with a message in [events]) when it can't listen on the home network. */
    @Synchronized fun host(): Boolean {
        if (_state.value !is TogetherState.Idle) return false
        val h = home()
        val ss = h?.let { runCatching { openServer(it.address, port) }.getOrNull() ?: runCatching { openServer(it.address, 0) }.getOrNull() }
        if (h == null || ss == null) { _events.tryEmit(tr(R.string.couldn_t_start_a_session_on)); return false }
        code = newCode()
        server = ss
        admitted = h.networks
        synchronized(guard) { wrongFrom.clear(); wrongAll.clear() }
        synchronized(addedBy) { addedBy.clear() }
        val party = PartyHosting(scope, steer, nowNs, playerHere, ::snapshot, myName) { list ->
            _state.update { (it as? TogetherState.Hosting)?.copy(people = list) ?: it }
        }
        hosting = party
        _state.value = TogetherState.Hosting(code, h.host, ss.localPort, emptyList(), guestsControl)
        adFinder = runCatching { finder() }.getOrNull()
        ad = runCatching { adFinder?.advertise(SERVICE, NAME_PREFIX + myName().take(40), ss.localPort, emptyMap()) }.getOrNull()
        Thread({ acceptLoop(ss) }, "prism-together-accept").apply { isDaemon = true }.start()
        hostJobs += scope.launch { watchPlayer(party) }
        hostJobs += scope.launch { party.run() }
        return true
    }

    fun setGuestsControl(on: Boolean) {
        guestsControl = on
        updateHosting()
        hosting?.changed()
    }

    private fun updateHosting() {
        val names = hosting?.seats?.map { it.name } ?: return
        _state.update { (it as? TogetherState.Hosting)?.copy(guests = names, guestsControl = guestsControl) ?: it }
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val socket = runCatching { ss.accept() }.getOrNull() ?: break
            if (!DesktopHandoff.admits(socket.inetAddress, admitted, allowLoopback) || (hosting?.seats?.size ?: 0) >= MAX_GUESTS) {
                runCatching { socket.close() }
                continue
            }
            // A thread each, at most MAX_LINKS (MAX_LINKS_PER_ADDRESS from one address); more are closed at once.
            gate.take(socket)
        }
    }

    private fun newCode(): String = (1000 + RANDOM.nextInt(9000)).toString()

    /**
     * Whether [typed] is the session's code for [from], counting a wrong one, all under one lock: [from] is refused
     * outright after [MAX_WRONG] wrong codes in a minute, and after [MAX_WRONG_ALL] from anyone the code changes.
     */
    private fun codeOk(from: String, typed: String): Boolean = synchronized(guard) {
        val t = now()
        wrongFrom.values.forEach { q -> while (q.isNotEmpty() && t - q.first() > 60_000) q.removeFirst() }
        wrongFrom.values.removeAll { it.isEmpty() }
        while (wrongAll.isNotEmpty() && t - wrongAll.first() > 60_000) wrongAll.removeFirst()
        val mine = wrongFrom.getOrPut(from) { ArrayDeque() }
        if (mine.size < MAX_WRONG && typed == code) return@synchronized true
        mine.addLast(t)
        wrongAll.addLast(t)
        if (wrongAll.size >= MAX_WRONG_ALL) {
            // Someone is going through the codes: this one is done with; the listener reads out the new one.
            code = newCode()
            wrongAll.clear()
            wrongFrom.clear()
            _state.update { (it as? TogetherState.Hosting)?.copy(code = code) ?: it }
        }
        false
    }

    private fun serveGuest(socket: Socket) {
        socket.tcpNoDelay = true
        val link = Link(socket, nowNs)
        val from = socket.inetAddress
        socket.soTimeout = 8_000
        val hello = runCatching { link.read() }.getOrNull() as? Msg.Hello
        socket.soTimeout = 0
        val version = hello?.common
        val h = hosting
        when {
            hello == null || h == null -> { link.close(); return }
            version == null -> { link.send(Msg.Denied(tr(R.string.both_phones_need_the_latest_prism))); link.close(); return }
            !codeOk(from.hostAddress ?: "?", hello.code.trim()) -> {
                Thread.sleep(wrongDelayMs) // makes guessing codes slow
                link.send(Msg.Denied(tr(R.string.that_code_doesn_t_match_check)))
                link.close()
                return
            }
        }
        val g = h.Seat(link, hello.name.trim().take(32).ifBlank { tr(R.string.a_guest) }, version, hello.device.take(64))
        // Back after its connection dropped, before this side noticed: in its own place again, with no "left" and "joined".
        val before = synchronized(guard) { h.before(g.device)?.also { h.seats.remove(it) } }
        before?.close()
        link.send(if (version >= 2) Msg.Welcome(myName(), version, h.id, g.id) else Msg.Welcome(myName()))
        val admitted = synchronized(guard) { (hosting === h && h.seats.size < MAX_GUESTS).also { if (it) h.seats += g } }
        if (!admitted) { g.close(); return }
        updateHosting()
        if (before == null) _events.tryEmit(tr(R.string.joined, g.name))
        h.seatsChanged()
        try {
            while (true) {
                val m = link.read() ?: break
                if (g.take(m)) continue
                when (m) {
                    is Msg.Ping -> link.send(Msg.Pong(m.t0, now()))
                    is Msg.Add -> if (g.mayAdd()) onGuestAdd(h, g, m)
                    is Msg.Control -> if (guestsControl && g.mayControl()) onGuestControl(m)
                    is Msg.Bye -> break
                    else -> Unit
                }
            }
        } finally {
            val was = synchronized(guard) { h.seats.remove(g) }
            g.close()
            if (was && hosting === h) {
                updateHosting()
                _events.tryEmit(tr(R.string.left_2, g.name))
                h.seatsChanged()
            }
        }
    }

    private fun onGuestAdd(h: PartyHosting, g: PartyHosting.Seat, m: Msg.Add) {
        val song = m.song.fromPeer() ?: return
        val all = synchronized(addedBy) {
            addedBy.remove(song.id)
            addedBy[song.id] = g.name
            while (addedBy.size > KEPT_ADDS) addedBy.remove(addedBy.keys.first())
            addedBy.toMap()
        }
        _state.update { (it as? TogetherState.Hosting)?.copy(addedBy = all) ?: it }
        if (m.next) player.playNext(listOf(song)) else player.addToQueue(listOf(song))
        _events.tryEmit(tr(R.string.added_2, g.name, song.title))
        val added = Msg.Added(song, g.name)
        h.seats.forEach { it.send(added) }
        h.changed()
    }

    private fun onGuestControl(m: Msg.Control) {
        when (m.action) {
            "play" -> player.play()
            "pause" -> player.pause()
            "next" -> player.next()
            "previous" -> player.previous()
            "seek" -> player.seekTo(m.positionMs.coerceAtLeast(0))
        }
    }

    /** Has [h] look at the player as soon as something happens there (it looks by itself only now and then). */
    private suspend fun watchPlayer(h: PartyHosting) {
        var queueWas: Any? = null
        player.state.map { s -> listOf(s.current?.id, s.playing, s.buffering, s.playKey) to listOf(s.index, s.order, s.queue.map { it.id }) }
            .distinctUntilChanged().collect { (_, queue) -> if (queue != queueWas) { queueWas = queue; h.changed() } else h.touch() }
    }

    /** What's playing here, as guests see it: the song, then what plays next (Shuffle's order when it's on). */
    internal fun snapshot(): Msg.State {
        val s = player.state.value
        val current = s.current
        val upcoming = if (current == null) emptyList() else s.coming.take(24).map { s.queue[it] }
        val songs = listOfNotNull(current) + upcoming
        val by = synchronized(addedBy) { songs.mapNotNull { song -> addedBy[song.id]?.let { song.id to it } }.toMap() }
        return Msg.State(
            songs = songs,
            positionMs = player.positionNow(),
            playing = s.playing,
            buffering = s.buffering,
            sentAt = now(),
            title = sourceTitle(),
            guests = hosting?.seats?.map { it.name }.orEmpty(),
            canControl = guestsControl,
            addedBy = by,
        )
    }

    @Synchronized private fun stopHosting(reason: String) {
        val bye = Msg.Bye(reason)
        val h = hosting
        val leaving = synchronized(guard) { hosting = null; h?.seats?.toList().orEmpty().also { h?.seats?.clear() } }
        // Said and closed now, not later: the app may be closing.
        leaving.forEach { runCatching { it.bye(bye) } }
        runCatching { ad?.close() }
        ad = null
        runCatching { adFinder?.close() }
        adFinder = null
        runCatching { server?.close() }
        server = null
        hostJobs.forEach { it.cancel() }
        hostJobs.clear()
    }

    // ------------------------------------------------------------ Finding sessions

    /** Looks for sessions on the home network ([nearby] fills in) until the result is closed. */
    fun look(): Closeable {
        val f = runCatching { finder() }.getOrNull() ?: return Closeable {}
        _nearby.value = emptyList()
        val browse = runCatching {
            f.browse(SERVICE, { s ->
                val ownHost = (_state.value as? TogetherState.Hosting)?.address
                val host = s.hosts.firstOrNull()?.hostAddress ?: return@browse
                if (host == ownHost) return@browse
                val found = NearbySession(s.name.removePrefix(NAME_PREFIX).take(40), host, s.port, s.name)
                _nearby.value = _nearby.value.filterNot { it.key == found.key } + found
            }, { name -> _nearby.value = _nearby.value.filterNot { it.key == name } })
        }.getOrNull()
        return Closeable { runCatching { browse?.close() }; runCatching { f.close() } }
    }

    // ------------------------------------------------------------ Joining

    @Volatile private var hostLink: Link? = null
    private val guestJobs = CopyOnWriteArrayList<Job>()
    private var clock = ClockSync()
    @Volatile private var leaving = false
    @Volatile private var listenHere = true
    @Volatile private var inSync = true
    @Volatile private var lastState: Msg.State? = null
    @Volatile private var hostName = ""
    /** With a host that speaks version 2: the party clock and the schedule. It stays through a dropped connection. */
    @Volatile private var following: PartyFollowing? = null
    private var followJobs: List<Job> = emptyList()
    /** How long this computer takes to start, seek and load, learned in every session since Prism started. */
    private val leads = PartyGuest.Leads()
    /** Made up anew each time Prism starts: a host takes this computer back into its own place by it. */
    private val device = java.util.UUID.randomUUID().toString()
    /** Where to reconnect after a dropped connection: host, port, code. */
    @Volatile private var target: Triple<String, Int, String>? = null

    /** Joins the session at [host]:[port] with its [code]. Returns why not, or null once in. */
    suspend fun join(host: String, port: Int, code: String, label: String): String? = withContext(Dispatchers.IO) {
        if (_state.value !is TogetherState.Idle) return@withContext tr(R.string.leave_this_session_first)
        if (port !in 1..65535) return@withContext tr(R.string.couldn_t_reach_make_sure_both, label)
        _state.value = TogetherState.Joining(label)
        val (link, reply) = connect(host, port, code)
        when (reply) {
            is Msg.Welcome -> {
                target = Triple(host, port, code)
                startGuest(link!!, reply)
                null
            }
            is Msg.Denied -> { _state.value = TogetherState.Idle; reply.reason.take(200) }
            null -> { _state.value = TogetherState.Idle; tr(R.string.couldn_t_reach_make_sure_both, label) }
            else -> { _state.value = TogetherState.Idle; tr(R.string.didn_t_answer, label) }
        }
    }

    private fun connect(host: String, port: Int, code: String): Pair<Link?, Msg?> {
        // Only a device on the local network (a typed address could name anywhere).
        val at = runCatching { InetAddress.getByName(host) }.getOrNull()
        if (at == null || !Lan.isLocal(at)) return null to null
        val socket = runCatching { Socket().apply { connect(InetSocketAddress(at, port), 5_000); tcpNoDelay = true } }.getOrNull()
            ?: return null to null
        val link = Link(socket, nowNs)
        // (As version 1, which every host lets in; [Msg.Hello.speaks] says the rest.)
        link.send(Msg.Hello(myName(), code.trim(), speaks = Msg.VERSION, device = device))
        socket.soTimeout = 8_000
        val reply = runCatching { link.read() }.getOrNull()
        socket.soTimeout = 0
        if (reply !is Msg.Welcome) link.close()
        return (if (reply is Msg.Welcome) link else null) to reply
    }

    private fun startGuest(link: Link, welcome: Msg.Welcome) {
        hostLink = link
        hostName = welcome.hostName.take(32)
        leaving = false
        val was = following
        val same = was != null && was.party == welcome.party && welcome.version >= 2
        // (Back in the same session, the listener who had gone their own way still has.)
        if (!same) inSync = true
        val name = hostName
        val old = _state.value as? TogetherState.Guest
        if (welcome.version < 2 || welcome.party.isEmpty()) {
            stopFollowing()
            clock = ClockSync()
            appliedSong = null
            _state.value = TogetherState.Guest(name, lastState, listenHere, inSync, PartyStep.IN_STEP, PartyNote.ROUGH, older = true)
            guestJobs += scope.launch {
                while (isActive) {
                    val l = hostLink ?: break
                    l.send(Msg.Ping(now()))
                    delay(if (clock.samples < 5) 300 else 5_000)
                }
            }
        } else {
            _state.value = TogetherState.Guest(name, lastState, listenHere, inSync, old?.step ?: PartyStep.CATCHING_UP, old?.note ?: PartyNote.LOADING, old?.people.orEmpty(), welcome.you)
            val f = if (same) was else {
                stopFollowing()
                PartyFollowing(
                    welcome.party, steer, nowNs, playerHere, leads,
                    said = { s, n -> _state.update { (it as? TogetherState.Guest)?.copy(step = s, note = n) ?: it } },
                    away = { inSync = false; _state.update { (it as? TogetherState.Guest)?.copy(inSync = false) ?: it } },
                ).also { f ->
                    following = f
                    followJobs = listOf(scope.launch(steer) { f.listen(listenHere); f.run() })
                }
            }
            f.connected(link)
            guestJobs += scope.launch { f.ask(link) }
            guestJobs += scope.launch { f.tell(link) }
        }
        guestJobs += scope.launch { readHost(link) }
    }

    private fun stopFollowing() {
        followJobs.forEach { it.cancel() }
        followJobs = emptyList()
        following = null
    }

    private suspend fun readHost(link: Link) {
        while (true) {
            when (val m = link.read() ?: break) {
                is Msg.Pong -> clock.onPong(m, now())
                is Msg.Pong2 -> following?.onPong(m, link.arrivedNs)
                is Msg.State -> {
                    val s = m.cleaned()
                    lastState = s
                    val f = following
                    withContext(steer) {
                        if (f == null) onHostState(s) else {
                            _state.update { (it as? TogetherState.Guest)?.copy(now = s) ?: it }
                            f.onState(s.songs)
                        }
                    }
                }
                is Msg.Schedule -> following?.let { f ->
                    withContext(steer) {
                        f.onSchedule(m)
                        // (What the host's play button shows.)
                        _state.update { (it as? TogetherState.Guest)?.let { g -> g.copy(now = g.now?.copy(playing = m.playing || m.loading)) } ?: it }
                    }
                }
                is Msg.People -> { val list = m.cleaned(); _state.update { (it as? TogetherState.Guest)?.copy(people = list) ?: it } }
                is Msg.Added -> if (m.by != myName()) _events.tryEmit(tr(R.string.added_2, m.by.take(32), m.song.title.take(120)))
                is Msg.Bye -> { endGuest(link, tr(R.string.ended_the_session, hostName)); return }
                else -> Unit
            }
        }
        if (leaving || hostLink !== link) return
        link.close()
        following?.dropped(link)
        // Dropped (Wi-Fi blip, the host's screen went off…): try to get back in. The music plays on meanwhile.
        val t = target
        repeat(RETRIES) { attempt ->
            delay(retryMs * (attempt + 1))
            if (leaving || t == null || hostLink !== link) return
            val (again, reply) = connect(t.first, t.second, t.third)
            if (again != null && reply is Msg.Welcome) {
                if (leaving || hostLink !== link) { again.close(); return }
                guestJobs.forEach { if (it !== kotlinx.coroutines.currentCoroutineContext()[Job]) it.cancel() }
                guestJobs.clear()
                startGuest(again, reply)
                return
            }
            // The host is there and says no: another session by now.
            if (reply is Msg.Denied) { endGuest(link, tr(R.string.lost_the_connection_to, hostName)); return }
        }
        endGuest(link, tr(R.string.lost_the_connection_to, hostName))
    }

    @Synchronized private fun endGuest(link: Link, message: String) {
        if (hostLink !== link) return
        link.close()
        hostLink = null
        guestJobs.forEach { it.cancel() }
        guestJobs.clear()
        stopFollowing()
        target = null
        lastState = null
        _state.value = TogetherState.Idle
        _events.tryEmit(message)
    }

    /** Guest: play along on this computer, or only add songs to the host's queue. */
    fun setListenHere(on: Boolean) {
        listenHere = on
        if (on) { resync(); return }
        _state.update { (it as? TogetherState.Guest)?.copy(listenHere = false) ?: it }
        following?.let { f -> scope.launch(steer) { f.listen(false) } }
    }

    /** Guest: back in step with the host. */
    fun resync() {
        if (_state.value !is TogetherState.Guest) return
        inSync = true
        appliedSong = null
        _state.update { (it as? TogetherState.Guest)?.copy(listenHere = listenHere, inSync = true) ?: it }
        val f = following
        if (f != null) scope.launch(steer) { f.listen(listenHere) }
        else lastState?.let { s -> scope.launch(steer) { apply(s) } }
    }

    /** Guest: put [song] in the host's queue. */
    fun suggest(song: Song, next: Boolean) {
        val l = hostLink ?: return
        scope.launch { l.send(Msg.Add(song, next)) }
    }

    /** Guest, when the host allows it: play, pause, next, previous or seek on the host. */
    fun control(action: String, positionMs: Long = 0) {
        val l = hostLink ?: return
        scope.launch { l.send(Msg.Control(action, positionMs)) }
    }

    /** Ends hosting, or leaves the session. */
    fun leave() {
        when (_state.value) {
            is TogetherState.Hosting -> {
                stopHosting(tr(R.string.ended_the_session, myName()))
                _state.value = TogetherState.Idle
            }
            is TogetherState.Guest, is TogetherState.Joining -> {
                leaving = true
                val l = hostLink
                runCatching { l?.send(Msg.Bye()) }
                l?.close()
                hostLink = null
                guestJobs.forEach { it.cancel() }
                guestJobs.clear()
                stopFollowing()
                target = null
                lastState = null
                _state.value = TogetherState.Idle
            }
            TogetherState.Idle -> Unit
        }
    }

    override fun close() {
        leave()
        player.setParty(false)
        scope.cancel()
    }

    /** What plays after the current song here, as the host has it. The host's order counts: Shuffle is off here. */
    private fun putUpcoming(wanted: List<Song>) {
        if (player.state.value.shuffle) player.setShuffle(false)
        val st = player.state.value
        val upcoming = st.queue.drop(st.index + 1).map { it.id }
        if (upcoming == wanted.map { it.id }) return
        for (i in st.queue.lastIndex downTo st.index + 1) player.removeAt(i)
        if (wanted.isNotEmpty()) player.addToQueue(wanted)
    }

    // ------------------------------------------------------------ Following a host on Prism 1.9.0 or older (version 1)

    private var appliedSong: String? = null
    private var appliedNext: List<String> = emptyList()
    private var appliedPlaying = false
    private var appliedAt = 0L
    private var lastSeekAt = 0L

    private fun onHostState(s: Msg.State) {
        val g = _state.value as? TogetherState.Guest ?: return
        _state.value = g.copy(now = s)
        if (!listenHere || !inSync) return
        // The listener paused, skipped or played something else here: stop steering until they resync.
        if (appliedSong != null && now() - appliedAt > 2_000 && deviated()) {
            inSync = false
            _state.value = g.copy(now = s, inSync = false)
            return
        }
        apply(s)
    }

    private fun deviated(): Boolean {
        val st = player.state.value
        val cur = st.current?.id
        val songOk = cur == appliedSong || cur in appliedNext
        val playOk = st.playing == appliedPlaying || cur == null
        return !(songOk && playOk)
    }

    private fun apply(s: Msg.State) {
        val first = s.songs.firstOrNull() ?: return
        val t = now()
        val pos = clock.hostPosition(s, t)
        val st = player.state.value
        if (st.current?.id != first.id) {
            if (st.shuffle) player.setShuffle(false)
            player.playQueue(s.songs, 0, pos)
            if (!s.playing) player.pause()
            lastSeekAt = t
            appliedAt = t
        } else {
            putUpcoming(s.songs.drop(1))
            if (st.playing != s.playing) { if (s.playing) player.play() else player.pause(); appliedAt = t }
            val drift = player.positionNow() - pos
            val tolerance = if (s.playing) 650 else 1_500
            if (!st.buffering && t - lastSeekAt > 2_500 && abs(drift) > tolerance) {
                // A little ahead, since the seek itself takes a moment to come back.
                player.seekTo(pos + if (s.playing) 180 else 0)
                lastSeekAt = t
                appliedAt = t
            }
        }
        appliedSong = first.id
        appliedNext = s.songs.drop(1).take(2).map { it.id }
        appliedPlaying = s.playing
    }

    companion object {
        /** The phone's port and service, so phones and computers find and join each other. */
        const val PORT = 47312
        const val SERVICE = "_prismlisten._tcp"
        const val NAME_PREFIX = "Prism · "
        const val MAX_GUESTS = 16
        /** Getting back in after a dropped connection: about half a minute, each wait longer than the last. */
        private const val RETRIES = 6
        /** How many songs the host remembers who added. */
        private const val KEPT_ADDS = 200
        const val MAX_WRONG = 5
        const val MAX_WRONG_ALL = 10
        const val MAX_LINKS = MAX_GUESTS + 4
        const val MAX_LINKS_PER_ADDRESS = 3
        private val RANDOM = SecureRandom()
    }
}
