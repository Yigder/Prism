package com.prism.music.playback.together

import com.prism.music.R
import com.prism.music.tr
import android.app.Application
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import com.prism.music.AppContainer
import com.prism.music.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume
import kotlin.math.abs

/** Where Prism is in a Listen Together session. */
sealed interface TogetherState {
    data object Idle : TogetherState

    /** This phone is the session: guests join it with [code]. [address] is for joining by hand. */
    data class Hosting(val code: String, val address: String?, val port: Int, val guests: List<String>, val guestsControl: Boolean,
        /** Everyone here and how each keeps up, this phone first (since 1.9.1). */
        val people: List<Msg.Person> = emptyList(),
        /** Who added which song, by its id (the last [KEPT_ADDS]). */
        val addedBy: Map<String, String> = emptyMap(),
    ) : TogetherState

    data class Joining(val hostName: String) : TogetherState

    /**
     * In someone else's session. [now] is what they're playing. With [listenHere] the same music
     * plays on this phone, kept in step with theirs; [inSync] goes false when the listener pauses
     * or plays something else here, until they resync. [step] and [note] say how this phone keeps up, [people] everyone;
     * with a host on Prism 1.9.0 or older ([older]) that isn't known: the music is only put right when it's well off.
     */
    data class Guest(
        val hostName: String, val now: Msg.State?, val listenHere: Boolean, val inSync: Boolean,
        val step: PartyStep = PartyStep.CATCHING_UP, val note: PartyNote = PartyNote.NONE,
        val people: List<Msg.Person> = emptyList(), val you: Int = 0, val older: Boolean = false,
    ) : TogetherState
}

/** How many songs the host remembers who added. */
private const val KEPT_ADDS = 200

/** A session found on the local network. */
data class NearbySession(val name: String, val host: String, val port: Int, val key: String)

/**
 * Listen Together: phones on the same Wi-Fi (or one's hotspot) listen to the same thing. One phone
 * hosts; it advertises the session on the local network and lets in whoever has its four-digit
 * code. Guests either play the music themselves, kept in step with the host's playhead, or just
 * add songs to the host's queue (party mode). There's no server, account or internet relay:
 * phones talk to each other directly, and only while a session is open.
 *
 * Since 1.9.1 (protocol 2) everyone in one room is kept in step by playback speed: [PartyHosting] and [PartyFollowing], shared
 * with the Windows app. With a Prism 1.9.0 or older on the other side it goes as it did there (version 1: a jump when
 * more than 650 ms off). The players are steered on the main thread; connections are read on IO threads.
 */
class Together(private val app: Application, private val c: AppContainer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<TogetherState>(TogetherState.Idle)
    val state: StateFlow<TogetherState> = _state.asStateFlow()
    private val _nearby = MutableStateFlow<List<NearbySession>>(emptyList())
    val nearby: StateFlow<List<NearbySession>> = _nearby.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** One-off news for a toast ("Sam joined", "Alex added Espresso"). */
    val events = _events.asSharedFlow()

    private val nsd: NsdManager? by lazy { app.getSystemService(NsdManager::class.java) }

    /** How this phone introduces itself: the account's first name, or the phone's model. */
    val myName: String get() = c.displayName(first = true).ifBlank { Build.MODEL ?: tr(R.string.app_name) }

    // ------------------------------------------------------------ This phone's player in a session

    private val nowNs: () -> Long = SystemClock::elapsedRealtimeNanos

    /** "Bluetooth delay" of the output the music goes to now, in ms. */
    private fun outputDelay(): Int = c.headphoneEq.output.value?.let { c.settings.current.behavior.partyDelays[it.key] } ?: 0

    private val player = object : PartyPlayer {
        override fun read(): PlayerReading {
            val pc = c.player
            val p = pc.player ?: return PlayerReading(null, 0.0, wantsPlay = false, moving = false)
            val id = p.currentMediaItem?.mediaId
            val next = p.nextMediaItemIndex.takeIf { it in 0 until p.mediaItemCount }?.let { p.getMediaItemAt(it).mediaId }
            return PlayerReading(
                songId = id,
                positionMs = (p.currentPosition - outputDelay()).toDouble(),
                wantsPlay = p.playWhenReady,
                moving = p.isPlaying,
                durationMs = p.duration.takeIf { it > 0 } ?: 0,
                nextId = next,
                ended = p.playbackState == Player.STATE_ENDED,
                refused = id != null && c.queue.refusedHere == id && p.playbackState == Player.STATE_IDLE,
            )
        }
        // A new speed goes in where the sound is made and is heard once what's buffered has played (measured on emulators).
        override val lagMs get() = 400L
        override val canNudge get() = c.player.speedPlays
        override val rough get() = c.castingNow
        override val live get() = c.player.currentSong.value?.isLive == true
        override fun speed(x: Double) { if (c.player.partySpeed != null) c.player.partySpeed = x.toFloat() }
        override fun load(songs: List<Song>, positionMs: Double, play: Boolean) {
            c.queue.refusedHere = null
            c.player.follow(songs, (positionMs + outputDelay()).toLong().coerceAtLeast(0), tr(R.string.listening_with, hostName), play)
        }
        override fun go(positionMs: Double) {
            c.player.seekTo((positionMs + outputDelay()).toLong().coerceAtLeast(0))
            if (!c.player.playWhenReady || c.player.player?.playbackState == Player.STATE_IDLE) c.player.setPlaying(true)
        }
        override fun hold(positionMs: Double?) {
            c.player.setPlaying(false)
            positionMs?.let { c.player.seekTo((it + outputDelay()).toLong().coerceAtLeast(0)) }
        }
        override fun upcoming(songs: List<Song>) = c.player.replaceUpcoming(songs)
    }

    init {
        // In a session the music plays at 1× (moved by 1% at most), with no blends and no silence skipped; what the
        // listener picked is only not used, and back as soon as it ends ([PlaybackService.partySpeed]).
        scope.launch(Dispatchers.Main) {
            _state.map { s -> s is TogetherState.Hosting || s is TogetherState.Guest && s.listenHere && s.inSync }
                .distinctUntilChanged().collect { on -> c.player.partySpeed = if (on) 1f else null }
        }
    }

    /** While a session lasts: another output, or its delay moved, and where this phone is has to be worked out afresh. */
    private suspend fun watchOutput(changed: () -> Unit) {
        combine(c.headphoneEq.output, c.settings.flow) { o, s -> o?.key to (o?.let { s.behavior.partyDelays[it.key] } ?: 0) }
            .distinctUntilChanged().drop(1).collect { changed() }
    }

    // ------------------------------------------------------------ Hosting

    /** Tests listen on this computer only. */
    @androidx.annotation.VisibleForTesting
    internal var openServer: (Int) -> ServerSocket = { port -> ServerSocket(port) }

    /** Tests of the page: a session as it would look. */
    @androidx.annotation.VisibleForTesting
    internal fun showForTest(state: TogetherState) { _state.value = state }

    @Volatile private var server: ServerSocket? = null
    @Volatile private var hosting: PartyHosting? = null
    /** Who added which song, oldest first (main thread). */
    private val addedBy = LinkedHashMap<String, String>()
    private var registration: NsdManager.RegistrationListener? = null
    private val hostJobs = CopyOnWriteArrayList<Job>()
    @Volatile private var code = ""
    @Volatile private var guestsControl = false
    @Volatile private var starting = false

    fun host() {
        if (_state.value !is TogetherState.Idle || starting) return
        starting = true
        stopDiscovery()
        scope.launch {
            code = (1000..9999).random().toString()
            val ss = runCatching { openServer(PORT) }.getOrNull() ?: runCatching { openServer(0) }.getOrNull()
            starting = false
            if (ss == null) { _events.tryEmit(tr(R.string.couldn_t_start_a_session_on)); return@launch }
            server = ss
            val h = PartyHosting(scope, Dispatchers.Main, nowNs, player, ::snapshot, { myName }) { list ->
                _state.update { (it as? TogetherState.Hosting)?.copy(people = list) ?: it }
            }
            hosting = h
            withContext(Dispatchers.Main) { addedBy.clear() }
            _state.value = TogetherState.Hosting(code, localAddress(), ss.localPort, emptyList(), guestsControl)
            register(ss.localPort)
            hostJobs += scope.launch { acceptLoop(ss, h) }
            hostJobs += scope.launch { watchPlayer(h) }
            hostJobs += scope.launch { watchOutput { h.outputChanged() } }
            hostJobs += scope.launch { h.run() }
        }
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

    private fun acceptLoop(ss: ServerSocket, h: PartyHosting) {
        while (!ss.isClosed) {
            val socket = runCatching { ss.accept() }.getOrNull() ?: break
            if (h.seats.size >= MAX_GUESTS) { runCatching { socket.close() }; continue }
            scope.launch { serveGuest(socket, h) }
        }
    }

    private suspend fun serveGuest(socket: Socket, h: PartyHosting) {
        socket.tcpNoDelay = true
        val link = Link(socket, nowNs)
        // First thing, within a few seconds: hello, with the right code.
        socket.soTimeout = 8_000
        val hello = runCatching { link.read() }.getOrNull() as? Msg.Hello
        socket.soTimeout = 0
        val version = hello?.common
        when {
            hello == null -> { link.close(); return }
            version == null -> { link.send(Msg.Denied(tr(R.string.both_phones_need_the_latest_prism))); link.close(); return }
            hello.code.trim() != code -> {
                delay(700) // makes guessing codes slow
                link.send(Msg.Denied(tr(R.string.that_code_doesn_t_match_check)))
                link.close()
                return
            }
        }
        val g = h.Seat(link, hello.name.trim().take(32).ifBlank { tr(R.string.a_guest) }, version, hello.device.take(64))
        // Back after its connection dropped, before this side noticed: in its own place again, with no "left" and "joined".
        val before = h.before(g.device)
        if (before != null) { h.seats.remove(before); before.close() }
        link.send(if (version >= 2) Msg.Welcome(myName, version, h.id, g.id) else Msg.Welcome(myName))
        h.seats += g
        // (The session ended while this one was coming in.)
        if (hosting !== h) { h.seats.remove(g); g.close(); return }
        updateHosting()
        if (before == null) _events.tryEmit(tr(R.string.joined, g.name))
        h.seatsChanged()
        try {
            while (true) {
                val m = link.read() ?: break
                if (g.take(m)) continue
                when (m) {
                    is Msg.Ping -> link.send(Msg.Pong(m.t0, SystemClock.elapsedRealtime()))
                    is Msg.Add -> if (g.mayAdd()) onGuestAdd(h, g, m)
                    is Msg.Control -> if (guestsControl && g.mayControl()) onGuestControl(m)
                    is Msg.Bye -> break
                    else -> Unit
                }
            }
        } finally {
            val was = h.seats.remove(g)
            g.close()
            if (was && hosting === h) {
                updateHosting()
                _events.tryEmit(tr(R.string.left_2, g.name))
                h.seatsChanged()
            }
        }
    }

    private suspend fun onGuestAdd(h: PartyHosting, g: PartyHosting.Seat, m: Msg.Add) {
        val song = m.song.fromPeer() ?: return
        withContext(Dispatchers.Main) {
            addedBy.remove(song.id)
            addedBy[song.id] = g.name
            while (addedBy.size > KEPT_ADDS) addedBy.remove(addedBy.keys.first())
            _state.update { (it as? TogetherState.Hosting)?.copy(addedBy = addedBy.toMap()) ?: it }
            if (m.next) c.player.playNext(song) else c.player.addToQueue(song)
        }
        _events.tryEmit(tr(R.string.added_2, g.name, song.title))
        val added = Msg.Added(song, g.name)
        h.seats.forEach { it.send(added) }
        h.changed()
    }

    private suspend fun onGuestControl(m: Msg.Control) = withContext(Dispatchers.Main) {
        val pc = c.player
        when (m.action) {
            "play" -> pc.setPlaying(true)
            "pause" -> pc.setPlaying(false)
            "next" -> pc.next()
            "previous" -> pc.previous()
            "seek" -> pc.seekTo(m.positionMs.coerceAtLeast(0))
        }
    }

    /** Has [h] look at the player as soon as something happens there (it looks by itself only now and then). */
    private suspend fun watchPlayer(h: PartyHosting) = coroutineScope {
        val pc = c.player
        launch { merge(pc.currentSong.map { 0 }, pc.isPlaying.map { 1 }, pc.jumps.map { 2 }, pc.buffering.map { 3 }).collect { h.touch() } }
        launch { merge(pc.currentSong.map { 0 }, pc.queue.map { 1 }, pc.upNext.map { 2 }).collect { h.changed() } }
    }

    /** What's playing here and what comes next (main thread). */
    private fun snapshot(): Msg.State {
        val pc = c.player
        val queue = pc.queue.value
        val current = queue.getOrNull(pc.currentIndex.value)?.song ?: pc.currentSong.value
        val upcoming = pc.upNext.value.mapNotNull { queue.getOrNull(it)?.song }.take(24)
        val songs = listOfNotNull(current) + upcoming
        return Msg.State(
            songs = songs,
            positionMs = pc.position,
            playing = pc.playWhenReady,
            buffering = pc.buffering.value,
            sentAt = SystemClock.elapsedRealtime(),
            title = c.queue.source.value.title,
            guests = hosting?.seats?.map { it.name }.orEmpty(),
            canControl = guestsControl,
            addedBy = songs.mapNotNull { s -> addedBy[s.id]?.let { s.id to it } }.toMap(),
        )
    }

    private fun register(port: Int) {
        val manager = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "$NAME_PREFIX$myName"
            serviceType = SERVICE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { Log.w(TAG, "advertising failed: $error") }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        registration = listener
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { registration = null }
    }

    private fun stopHosting(reason: String) {
        val bye = Msg.Bye(reason)
        val h = hosting
        hosting = null
        val leaving = h?.seats?.toList().orEmpty()
        h?.seats?.clear()
        leaving.forEach { scope.launch { it.bye(bye) } }
        registration?.let { l -> runCatching { nsd?.unregisterService(l) } }
        registration = null
        runCatching { server?.close() }
        server = null
        hostJobs.forEach { it.cancel() }
        hostJobs.clear()
    }

    // ------------------------------------------------------------ Finding sessions

    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolveLock = Mutex()

    /** Starts looking for sessions on this network ([nearby] fills in); stop with [stopDiscovery]. */
    fun startDiscovery() {
        val manager = nsd ?: return
        if (discovery != null) return
        _nearby.value = emptyList()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceType.contains(SERVICE_LABEL) && !(_state.value is TogetherState.Hosting && info.serviceName.endsWith(myName))) resolve(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) { _nearby.value = _nearby.value.filterNot { it.key == info.serviceName } }
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { discovery = null }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }
        discovery = listener
        runCatching { manager.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { discovery = null }
    }

    fun stopDiscovery() {
        discovery?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        discovery = null
    }

    /** Android resolves one service at a time, so they queue up here. */
    private fun resolve(info: NsdServiceInfo) {
        val manager = nsd ?: return
        scope.launch {
            resolveLock.withLock {
                val resolved = withTimeoutOrNull(6_000) {
                    suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                        runCatching {
                            @Suppress("DEPRECATION")
                            manager.resolveService(info, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(i: NsdServiceInfo, error: Int) { if (cont.isActive) cont.resume(null) }
                                override fun onServiceResolved(i: NsdServiceInfo) { if (cont.isActive) cont.resume(i) }
                            })
                        }.onFailure { if (cont.isActive) cont.resume(null) }
                    }
                } ?: return@withLock
                val host = addressOf(resolved) ?: return@withLock
                val found = NearbySession(resolved.serviceName.removePrefix(NAME_PREFIX), host, resolved.port, resolved.serviceName)
                _nearby.value = _nearby.value.filterNot { it.key == found.key } + found
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun addressOf(i: NsdServiceInfo): String? {
        val all = if (Build.VERSION.SDK_INT >= 34) i.hostAddresses else listOfNotNull(i.host)
        return (all.firstOrNull { it is Inet4Address } ?: all.firstOrNull())?.hostAddress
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
    /** How long this phone takes to start, seek and load, learned in every session since Prism started. */
    private val leads = PartyGuest.Leads()
    /** Made up anew each time Prism starts: a host takes this phone back into its own place by it. */
    private val device = java.util.UUID.randomUUID().toString()
    /** Where to reconnect after a dropped connection: host, port, code. */
    private var target: Triple<String, Int, String>? = null

    /** Joins the session at [host]:[port] with its [code]. Returns why not, or null once in. */
    suspend fun join(host: String, port: Int, code: String, label: String): String? = withContext(Dispatchers.IO) {
        if (_state.value !is TogetherState.Idle) return@withContext tr(R.string.leave_this_session_first)
        _state.value = TogetherState.Joining(label)
        val (link, reply) = connect(host, port, code)
        when (reply) {
            is Msg.Welcome -> {
                stopDiscovery()
                target = Triple(host, port, code)
                startGuest(link!!, reply)
                null
            }
            is Msg.Denied -> { _state.value = TogetherState.Idle; reply.reason }
            null -> { _state.value = TogetherState.Idle; tr(R.string.couldn_t_reach_make_sure_both, label) }
            else -> { _state.value = TogetherState.Idle; tr(R.string.didn_t_answer, label) }
        }
    }

    private fun connect(host: String, port: Int, code: String): Pair<Link?, Msg?> {
        val socket = runCatching { Socket().apply { connect(InetSocketAddress(host, port), 5_000); tcpNoDelay = true } }.getOrNull()
            ?: return null to null
        val link = Link(socket, nowNs)
        // (As version 1, which every host lets in; [Msg.Hello.speaks] says the rest.)
        link.send(Msg.Hello(myName, code.trim(), speaks = Msg.VERSION, device = device))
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
        c.queue.followingHost = listenHere && inSync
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
                    l.send(Msg.Ping(SystemClock.elapsedRealtime()))
                    delay(if (clock.samples < 5) 300 else 5_000)
                }
            }
        } else {
            _state.value = TogetherState.Guest(name, lastState, listenHere, inSync, old?.step ?: PartyStep.CATCHING_UP, old?.note ?: PartyNote.LOADING, old?.people.orEmpty(), welcome.you)
            val f = if (same) was else {
                stopFollowing()
                PartyFollowing(
                    welcome.party, Dispatchers.Main, nowNs, player, leads,
                    said = { s, n -> _state.update { (it as? TogetherState.Guest)?.copy(step = s, note = n) ?: it } },
                    away = {
                        inSync = false
                        c.queue.followingHost = false
                        _state.update { (it as? TogetherState.Guest)?.copy(inSync = false) ?: it }
                    },
                ).also { f ->
                    following = f
                    followJobs = listOf(
                        scope.launch(Dispatchers.Main) { f.listen(listenHere); f.run() },
                        scope.launch { watchOutput { scope.launch(Dispatchers.Main) { f.outputChanged() } } },
                    )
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
                is Msg.Pong -> clock.onPong(m, SystemClock.elapsedRealtime())
                is Msg.Pong2 -> following?.onPong(m, link.arrivedNs)
                is Msg.State -> {
                    val s = m.cleaned()
                    lastState = s
                    val f = following
                    withContext(Dispatchers.Main) {
                        if (f == null) onHostState(s) else {
                            _state.update { (it as? TogetherState.Guest)?.copy(now = s) ?: it }
                            f.onState(s.songs)
                        }
                    }
                }
                is Msg.Schedule -> following?.let { f ->
                    withContext(Dispatchers.Main) {
                        f.onSchedule(m)
                        // (What the host's play button shows.)
                        _state.update { (it as? TogetherState.Guest)?.let { g -> g.copy(now = g.now?.copy(playing = m.playing || m.loading)) } ?: it }
                    }
                }
                is Msg.People -> { val list = m.cleaned(); _state.update { (it as? TogetherState.Guest)?.copy(people = list) ?: it } }
                is Msg.Added -> if (m.by != myName) _events.tryEmit(tr(R.string.added_2, m.by.take(32), m.song.title.take(120)))
                is Msg.Bye -> { endGuest(tr(R.string.ended_the_session, hostName)); return }
                else -> Unit
            }
        }
        if (leaving || hostLink !== link) return
        link.close()
        following?.dropped(link)
        // Dropped (Wi-Fi blip, the host's screen went off…): try to get back in. The music plays on meanwhile.
        val t = target
        repeat(RETRIES) { attempt ->
            delay(1_500L * (attempt + 1))
            if (leaving || t == null) return
            val (again, reply) = connect(t.first, t.second, t.third)
            if (again != null && reply is Msg.Welcome) {
                if (leaving || hostLink !== link) { again.close(); return }
                guestJobs.forEach { it.cancel() }
                guestJobs.clear()
                startGuest(again, reply)
                return
            }
            // The host is there and says no: another session by now.
            if (reply is Msg.Denied) { endGuest(tr(R.string.lost_the_connection_to, hostName)); return }
        }
        endGuest(tr(R.string.lost_the_connection_to, hostName))
    }

    private fun endGuest(message: String) {
        hostLink?.close()
        hostLink = null
        guestJobs.forEach { it.cancel() }
        guestJobs.clear()
        stopFollowing()
        c.queue.followingHost = false
        target = null
        lastState = null
        _state.value = TogetherState.Idle
        _events.tryEmit(message)
    }

    /** Guest: play along on this phone, or only add songs to the host's queue. */
    fun setListenHere(on: Boolean) {
        listenHere = on
        if (on) resync() else {
            c.queue.followingHost = false
            _state.update { (it as? TogetherState.Guest)?.copy(listenHere = false) ?: it }
            following?.let { f -> scope.launch(Dispatchers.Main) { f.listen(false) } }
        }
    }

    /** Guest: back in step with the host. */
    fun resync() {
        if (_state.value !is TogetherState.Guest) return
        inSync = true
        appliedSong = null
        c.queue.followingHost = listenHere
        c.queue.refusedHere = null
        _state.update { (it as? TogetherState.Guest)?.copy(listenHere = listenHere, inSync = true) ?: it }
        val f = following
        if (f != null) scope.launch(Dispatchers.Main) { f.listen(listenHere) }
        else lastState?.let { s -> scope.launch(Dispatchers.Main) { apply(s) } }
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
                stopHosting(tr(R.string.ended_the_session, myName))
                _state.value = TogetherState.Idle
            }
            is TogetherState.Guest, is TogetherState.Joining -> {
                leaving = true
                val l = hostLink
                scope.launch { l?.send(Msg.Bye()); l?.close() }
                hostLink = null
                guestJobs.forEach { it.cancel() }
                guestJobs.clear()
                stopFollowing()
                c.queue.followingHost = false
                target = null
                lastState = null
                _state.value = TogetherState.Idle
            }
            TogetherState.Idle -> Unit
        }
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
        if (appliedSong != null && SystemClock.elapsedRealtime() - appliedAt > 2_000 && deviated()) {
            inSync = false
            c.queue.followingHost = false
            _state.value = g.copy(now = s, inSync = false)
            return
        }
        apply(s)
    }

    private fun deviated(): Boolean {
        val p = c.player.player ?: return false
        val cur = c.player.currentSong.value?.id
        val songOk = cur == appliedSong || cur in appliedNext
        val playOk = p.playWhenReady == appliedPlaying || p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE
        return !(songOk && playOk)
    }

    private fun apply(s: Msg.State) {
        val pc = c.player
        val target = s.songs.firstOrNull() ?: return
        val now = SystemClock.elapsedRealtime()
        val pos = clock.hostPosition(s, now)
        val p = pc.player
        if (p == null || pc.currentSong.value?.id != target.id) {
            pc.follow(s.songs, pos, tr(R.string.listening_with, hostName), s.playing)
            lastSeekAt = now
            appliedAt = now
        } else {
            pc.replaceUpcoming(s.songs.drop(1))
            if (p.playWhenReady != s.playing) { pc.setPlaying(s.playing); appliedAt = now }
            val drift = p.currentPosition - pos
            val tolerance = if (s.playing) 650 else 1_500
            if (p.playbackState == Player.STATE_READY && now - lastSeekAt > 2_500 && abs(drift) > tolerance) {
                // A little ahead, since the seek itself takes a moment to come back.
                pc.seekTo(pos + if (s.playing) 180 else 0)
                lastSeekAt = now
                appliedAt = now
            }
        }
        appliedSong = target.id
        appliedNext = s.songs.drop(1).take(2).map { it.id }
        appliedPlaying = s.playing
    }

    // ------------------------------------------------------------ Network

    /** This phone's address on the local network (Wi-Fi or its own hotspot), for joining by hand. */
    private fun localAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { i -> listOf("wlan", "swlan", "ap", "eth").indexOfFirst { i.name.startsWith(it) }.let { if (it < 0) 9 else it } }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    companion object {
        private const val TAG = "PrismTogether"
        const val PORT = 47312
        /** More would be a crowd, not a room (each is a connection this phone keeps up). */
        const val MAX_GUESTS = 32
        /** Getting back in after a dropped connection: about half a minute, each wait longer than the last. */
        private const val RETRIES = 6
        private const val SERVICE_LABEL = "_prismlisten"
        private const val SERVICE = "$SERVICE_LABEL._tcp"
        private const val NAME_PREFIX = "Prism · "
    }
}
