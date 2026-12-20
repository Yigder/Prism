package com.prism.music.playback.together

import com.prism.music.R
import com.prism.music.connect.LinkGate
import com.prism.music.data.model.Song
import com.prism.music.tr
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Who may come in: the session's four-digit [code], and what guessing it costs. Until it has said the right code a
 * connection only waits, [WAITING] of them at once and [PER_ADDRESS] from one address.
 *
 * After [MAX_WRONG] wrong codes an address is refused, whatever it says, for a minute, then for two, four… up to an hour.
 * After [MAX_WRONG_ALL] from anyone there is a new code and everyone new is refused for half a minute, then for one, two…
 * up to half an hour. So however many addresses a guesser has, it gets ten guesses per half hour in the long run: ninety in
 * a party of two hours, a chance of 1 in 100, and as many guesses as there are codes take over two weeks. A device that was
 * let in before is let in again with the code it had, so a stranger's guessing never costs a guest its place.
 */
class PartyDoor(
    private val now: () -> Long,
    private val newCode: () -> String = { (1000 + RANDOM.nextInt(9000)).toString() },
    private val changed: (String) -> Unit = {},
) {
    private class Tries { var wrong = 0; var refusedUntil = Long.MIN_VALUE }

    @Volatile var code: String = newCode()
        private set
    private val codes = hashSetOf(code)
    private val known = LinkedHashSet<String>()
    private val tries = LinkedHashMap<String, Tries>()
    private var wrongAll = 0
    private var refusedUntil = Long.MIN_VALUE
    private val waiting = HashMap<String, Int>()

    /** A connection from [who] (see [placeOf]) may wait here until it has said hello. */
    @Synchronized fun enter(who: String): Boolean {
        val n = waiting[who] ?: 0
        if (n >= PER_ADDRESS || waiting.values.sum() >= WAITING) return false
        waiting[who] = n + 1
        return true
    }

    /** It waits no longer: it is in, or gone. */
    @Synchronized fun leave(who: String) { val n = (waiting[who] ?: 0) - 1; if (n <= 0) waiting.remove(who) else waiting[who] = n }

    /** Whether [typed] lets [who] in, as [device] (made up by each Prism as it starts; empty when it doesn't say). */
    fun knock(who: String, typed: String, device: String): Boolean {
        val fresh = synchronized(this) {
            if (device in known && typed in codes) return true
            val t = now()
            if (t < refusedUntil) return false
            val mine = tries.getOrPut(who) { Tries() }
            while (tries.size > KEPT) tries.remove(tries.keys.first())
            if (t < mine.refusedUntil) return false
            if (typed == code) {
                if (device.isNotEmpty()) { known += device; while (known.size > KEPT) known.remove(known.first()) }
                return true
            }
            mine.wrong++
            if (mine.wrong % MAX_WRONG == 0) mine.refusedUntil = t + wait(MINUTE, mine.wrong / MAX_WRONG, 60 * MINUTE)
            wrongAll++
            if (wrongAll % MAX_WRONG_ALL != 0) return false
            refusedUntil = t + wait(MINUTE / 2, wrongAll / MAX_WRONG_ALL, 30 * MINUTE)
            newCode().also { code = it; codes += it }
        }
        changed(fresh)
        return false
    }

    /** [first], doubled each time ([time] counts from 1), [most] at most. */
    private fun wait(first: Long, time: Int, most: Long): Long = (first shl (time - 1).coerceAtMost(12)).coerceAtMost(most)

    companion object {
        const val WAITING = 6
        const val PER_ADDRESS = 3
        const val MAX_WRONG = 5
        const val MAX_WRONG_ALL = 10
        private const val KEPT = 300
        private const val MINUTE = 60_000_000_000L
        private val RANDOM = java.security.SecureRandom()

        /** [a] as guesses are counted: an IPv6 device has a whole /64 of addresses to pick from, so it's that. */
        fun placeOf(a: InetAddress?): String = when (a) {
            null -> "?"
            is Inet6Address -> a.address.take(8).joinToString(":") { "%02x".format(it) }
            else -> a.hostAddress ?: "?"
        }
    }
}

/**
 * A session from the host's side, from the first connection to the last goodbye (phone and Windows): it listens on [server],
 * lets in whoever has the code ([door]), gives them their seats in [party] and takes what they say. Each connection is
 * served on a thread of its own ([LinkGate]). Once [close]d nothing of it is left, and none of what comes in late counts.
 */
class PartyRoom(
    val party: PartyHosting,
    private val server: ServerSocket,
    private val maxGuests: Int,
    /** Which addresses may connect at all. */
    private val admits: (InetAddress) -> Boolean,
    private val now: () -> Long,
    private val host: Host,
    /** A wrong code is answered this much later. */
    private val wrongDelayMs: Long = 700,
) {
    /** The device that hosts; called from the connections' threads. */
    interface Host {
        /** Who is in, after someone came or left. */
        fun guests(names: List<String>)
        fun code(code: String)
        fun news(text: String)
        val guestsControl: Boolean
        /** [by] wants [song] in the queue, right after the current one ([next]) or at its end. */
        fun add(by: String, song: Song, next: Boolean)
        fun control(m: Msg.Control)
    }

    val door = PartyDoor(now) { host.code(it) }
    val port: Int get() = server.localPort
    private val guard = Any()
    private var over = false
    /** Connections that aren't in (yet). */
    private val outside = HashSet<Socket>()
    /** (How many may wait from one address is the [door]'s to say; guests that are in may share one, behind a router.) */
    private val gate = LinkGate(maxGuests + PartyDoor.WAITING, maxGuests + PartyDoor.WAITING) { s ->
        synchronized(guard) { if (over) return@LinkGate; outside += s }
        try { serve(s) } finally { synchronized(guard) { outside -= s } }
    }

    fun open() {
        Thread({
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                if (runCatching { admits(s.inetAddress) }.getOrDefault(false)) gate.take(s) else runCatching { s.close() }
            }
        }, "prism-party-accept").apply { isDaemon = true }.start()
    }

    private fun serve(socket: Socket) {
        val who = PartyDoor.placeOf(socket.inetAddress)
        if (!door.enter(who)) return
        val asked = try { atTheDoor(socket, who) } finally { door.leave(who) }
        val (link, hello) = asked ?: return
        val version = hello.common ?: return
        val device = hello.device.take(64)
        link.shortLines(MAX_LINE)
        val (seat, before) = synchronized(guard) {
            // Back after its connection dropped, before this side noticed: in its own place again, with no "left" and "joined".
            val before = party.before(device)
            if (over || before == null && party.seats.size >= maxGuests) return
            if (before != null) party.seats.remove(before)
            val name = before?.name ?: party.nameFor(guestName(hello.name).ifEmpty { tr(R.string.a_guest) })
            val seat = party.Seat(link, name, version, device)
            seat.send(if (version >= 2) Msg.Welcome(party.hostName, version, party.id, seat.id) else Msg.Welcome(party.hostName))
            party.seats += seat
            outside -= socket
            seat to before
        }
        before?.close()
        came(if (before == null) tr(R.string.joined, seat.name) else null)
        try {
            while (true) {
                val m = link.read() ?: break
                if (seat.take(m)) continue
                when (m) {
                    is Msg.Ping -> link.send(Msg.Pong(m.t0, now() / 1_000_000))
                    is Msg.Add -> if (seat.mayAdd()) m.song.fromPeer()?.let { add(seat, it, m.next) }
                    is Msg.Control -> if (host.guestsControl && seat.mayControl()) host.control(m)
                    is Msg.Bye -> break
                    else -> Unit
                }
            }
        } finally {
            val was = synchronized(guard) { party.seats.remove(seat) }
            seat.close()
            if (was) came(tr(R.string.left_2, seat.name))
        }
    }

    /** The hello of a connection with the right code, and the connection; null (answered, where there's an answer) without. */
    private fun atTheDoor(socket: Socket, who: String): Pair<Link, Msg.Hello>? {
        socket.tcpNoDelay = true
        val link = Link(socket, now)
        val hello = link.first(HELLO_MS) as? Msg.Hello ?: return null
        if (hello.common == null) { link.send(Msg.Denied(tr(R.string.both_phones_need_the_latest_prism))); return null }
        if (!door.knock(who, hello.code.trim(), hello.device.take(64))) {
            Thread.sleep(wrongDelayMs) // makes guessing codes slow
            link.send(Msg.Denied(tr(R.string.that_code_doesn_t_match_check)))
            return null
        }
        return link to hello
    }

    private fun came(news: String?) {
        host.guests(party.here().map { it.name })
        if (news != null) host.news(news)
        party.seatsChanged()
    }

    private fun add(seat: PartyHosting.Seat, song: Song, next: Boolean) {
        host.add(seat.name, song, next)
        host.news(tr(R.string.added_2, seat.name, song.title))
        val added = Msg.Added(song, seat.name)
        party.here().forEach { it.send(added) }
        party.changed()
    }

    /**
     * Ends the session, telling every guest [reason]: all at once, on threads of their own. With [wait] it returns once they
     * have been told, or have had a second (the app may be closing).
     */
    fun close(reason: String, wait: Boolean = false) {
        val (guests, others) = synchronized(guard) {
            if (over) return
            over = true
            val all = party.here() to outside.toList()
            party.seats.clear()
            all
        }
        others.forEach { runCatching { it.close() } }
        val telling = guests.map { g -> Thread({ g.bye(Msg.Bye(reason)) }, "prism-party-bye").apply { isDaemon = true; start() } }
        // The listening socket last: on Windows closing it closes every connection it took as well.
        val end = {
            val until = System.nanoTime() + BYE_MS * 1_000_000
            telling.forEach { it.join(((until - System.nanoTime()) / 1_000_000).coerceAtLeast(1)) }
            guests.forEach { it.close() }
            runCatching { server.close() }
        }
        if (wait) end() else Thread({ end() }, "prism-party-end").apply { isDaemon = true; start() }
    }

    private companion object {
        const val HELLO_MS = 8_000L
        const val BYE_MS = 1_000L
        /** The longest line taken from a guest (a song, far longer than any is). */
        const val MAX_LINE = 64 * 1024
    }
}
