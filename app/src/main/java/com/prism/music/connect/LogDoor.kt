package com.prism.music.connect

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #869: the door a phone downloads the TV's playback log through, and nothing else. It serves [file] (made before the
 * door opens; nothing of a request names a file) at one secret path, to GET (and HEAD), on the address it was given
 * only. It ends, and its port closes, at the first whole download, after [LIFE_MS], or at [close]; [onEnd] then says
 * whether the file was taken. Neither the secret nor the address is logged anywhere.
 */
class LogDoor private constructor(
    private val server: ServerSocket,
    private val file: ByteArray,
    private val fileName: String,
    private val clock: () -> Long,
    private val onEnd: (taken: Boolean) -> Unit,
) {
    /** 128 random bits. */
    private val path = "/" + ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    val url = "http://${server.inetAddress.hostAddress}:${server.localPort}$path"

    /** The connections open now, each with when it is cut ([clock]'s time). */
    private val visits = ConcurrentHashMap<Socket, Long>()
    private val sending = AtomicBoolean(false)
    @Volatile private var ended = false
    /** When the door shuts by itself. */
    private val until = clock() + LIFE_MS

    fun close() = end(taken = false)

    private fun end(taken: Boolean) {
        synchronized(this) {
            if (ended) return
            ended = true
        }
        runCatching { server.close() }
        for (s in visits.keys) runCatching { s.close() }
        onEnd(taken)
    }

    /** One thread takes connections and keeps the time: the door's own life, and each connection's. */
    private fun watch() {
        while (!ended && clock() < until) {
            for ((s, cut) in visits) if (clock() >= cut) runCatching { s.close() }
            val s = try { server.accept() } catch (_: SocketTimeoutException) { continue } catch (_: IOException) { break }
            if (!Lan.isLocal(s.inetAddress) || visits.size >= MAX_CONNECTIONS) { runCatching { s.close() }; continue }
            visits[s] = clock() + REQUEST_MS
            // (Closed while this one came in.)
            if (ended) runCatching { s.close() }
            Thread { serve(s) }.apply { isDaemon = true }.start()
        }
        close()
    }

    private fun serve(s: Socket) {
        var mine = false
        try {
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val line = head(input)?.substringBefore("\r\n")?.split(' ').orEmpty()
            val method = line.firstOrNull()
            val right = line.size == 3 && line[2].startsWith("HTTP/1.") &&
                MessageDigest.isEqual(line[1].toByteArray(Charsets.ISO_8859_1), path.toByteArray(Charsets.ISO_8859_1))
            // One download at a time, so the file is never taken twice.
            if (right && method == "GET") mine = sending.compareAndSet(false, true)
            if (!mine && !(right && method == "HEAD")) {
                out.write(NOT_FOUND)
                return
            }
            visits[s] = clock() + SEND_MS
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                    "Content-Disposition: attachment; filename=\"$fileName\"\r\nContent-Length: ${file.size}\r\n" +
                    "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1),
            )
            if (!mine) return
            out.write(file)
            out.flush()
            s.shutdownOutput()
            // Taken whole only when the phone then closes cleanly: one that broke off resets the connection.
            if (closedByThem(input) && !s.isClosed) end(taken = true)
        } catch (_: IOException) {
        } finally {
            if (mine) sending.set(false)
            visits.remove(s)
            runCatching { s.close() }
        }
    }

    /** Request line and headers, up to the blank line; null past [MAX_HEAD] bytes or if the connection ends first. */
    private fun head(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        var last4 = 0
        while (b.size() < MAX_HEAD) {
            val c = input.read()
            if (c < 0) return null
            b.write(c)
            last4 = (last4 shl 8) or c
            if (last4 == 0x0d0a0d0a) return b.toString("ISO-8859-1")
        }
        return null
    }

    /** True at the other side's end of stream; false if it goes on sending instead. */
    private fun closedByThem(input: InputStream): Boolean {
        val b = ByteArray(512)
        var left = MAX_HEAD
        while (left > 0) {
            val n = input.read(b)
            if (n < 0) return true
            left -= n
        }
        return false
    }

    companion object {
        const val LIFE_MS = 5 * 60_000L
        /** A request is in within this, and its answer taken within [SEND_MS], or the connection is cut. */
        const val REQUEST_MS = 10_000L
        const val SEND_MS = 60_000L
        const val MAX_CONNECTIONS = 4
        const val MAX_HEAD = 8 * 1024
        /** How often the time is looked at. */
        private const val TICK_MS = 200

        /** Nothing in it says whose door this is. */
        private val NOT_FOUND = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1)

        /** A home network's own address (10.x, 172.16-31.x, 192.168.x). */
        fun isHome(a: InetAddress): Boolean = a is Inet4Address && a.isSiteLocalAddress

        /**
         * Listens on [address] (a number, never a name), any free port. Null, with nothing opened, when there is no address,
         * it isn't a home network's ([allowed]) or it can't be listened on.
         */
        fun open(
            address: String?,
            file: ByteArray,
            fileName: String,
            allowed: (InetAddress) -> Boolean = ::isHome,
            clock: () -> Long = { System.nanoTime() / 1_000_000 },
            onEnd: (taken: Boolean) -> Unit = {},
        ): LogDoor? {
            val a = address?.let { runCatching { InetAddress.getByName(it) }.getOrNull() } ?: return null
            if (!allowed(a)) return null
            val server = ServerSocket()
            try {
                server.bind(InetSocketAddress(a, 0), MAX_CONNECTIONS)
                server.soTimeout = TICK_MS
            } catch (_: IOException) {
                runCatching { server.close() }
                return null
            }
            val door = LogDoor(server, file, fileName.filter { it.isLetterOrDigit() || it in "-_." }, clock, onEnd)
            Thread { door.watch() }.apply { isDaemon = true }.start()
            return door
        }
    }
}
