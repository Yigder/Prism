package com.prism.music

import com.prism.music.connect.LogDoor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** #869: the door the phone downloads the TV's playback log through, over real sockets (on loopback), with a made clock. */
class TvLogDoorTest {
    private val time = AtomicLong(1_000)
    private val ends = LinkedBlockingQueue<Boolean>()
    private val doors = ArrayList<LogDoor>()
    private val sockets = ArrayList<Socket>()

    @After fun close() {
        sockets.forEach { runCatching { it.close() } }
        doors.forEach { it.close() }
    }

    private fun open(file: ByteArray = "made-up log".toByteArray()): LogDoor =
        LogDoor.open("127.0.0.1", file, "prism-log.txt", allowed = { true }, clock = { time.get() }, onEnd = { ends.add(it) })!!
            .also { doors += it }

    private fun connect(door: LogDoor): Socket = URI(door.url).let { u ->
        Socket().also {
            sockets += it
            it.connect(InetSocketAddress(u.host, u.port), 3_000)
            it.soTimeout = 5_000
        }
    }

    private fun path(door: LogDoor) = URI(door.url).path

    private fun send(s: Socket, text: String) = s.getOutputStream().run { write(text.toByteArray()); flush() }

    /** Everything answered, to the end of the connection (a reset counts as its end). */
    private fun answer(s: Socket): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val b = ByteArray(64 * 1024)
        try {
            while (true) {
                val n = s.getInputStream().read(b)
                if (n < 0) break
                out.write(b, 0, n)
            }
        } catch (_: java.net.SocketException) {
        }
        return out.toByteArray()
    }

    private fun ask(door: LogDoor, request: String): ByteArray {
        val s = connect(door)
        send(s, request)
        return answer(s).also { s.close() }
    }

    private fun get(door: LogDoor, path: String = path(door), method: String = "GET") =
        ask(door, "$method $path HTTP/1.1\r\nHost: x\r\n\r\n").toString(Charsets.ISO_8859_1)

    private val bare404 = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"

    /** The port is closed: nothing can connect any more. */
    private fun assertPortClosed(door: LogDoor) {
        val u = URI(door.url)
        repeat(20) {
            val open = runCatching { Socket().use { s -> s.connect(InetSocketAddress(u.host, u.port), 500) } }.isSuccess
            if (!open) return
            Thread.sleep(100)
        }
        throw AssertionError("the port still takes connections")
    }

    private fun ended(): Boolean? = ends.poll(10, TimeUnit.SECONDS)

    @Test fun theRightPathGivesTheFileOnce() {
        val file = ByteArray(5_000) { (it % 251).toByte() }
        val door = open(file)
        val text = get(door)
        val head = text.substringBefore("\r\n\r\n")
        assertTrue(head, head.startsWith("HTTP/1.1 200 OK\r\n"))
        for (line in listOf("Content-Disposition: attachment; filename=\"prism-log.txt\"", "Cache-Control: no-store", "X-Content-Type-Options: nosniff", "Content-Length: 5000")) {
            assertTrue("$line in $head", line in head.split("\r\n"))
        }
        assertArrayEquals(file, text.substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        assertEquals("taken", true, ended())
        assertPortClosed(door)
    }

    @Test fun anythingElseIsABare404AndLeavesTheLinkAlive() {
        val door = open()
        for (p in listOf("/", "/favicon.ico", path(door) + "x", path(door).dropLast(1), path(door) + "?a=1", path(door).uppercase(), "/../" + path(door))) {
            assertEquals(p, bare404, get(door, p))
        }
        for (m in listOf("POST", "PUT", "DELETE", "OPTIONS", "get")) assertEquals(m, bare404, get(door, method = m))
        assertEquals(bare404, ask(door, "GET ${path(door)}\r\n\r\n").toString(Charsets.ISO_8859_1))
        val head = get(door, method = "HEAD")
        assertTrue(head, head.startsWith("HTTP/1.1 200 OK") && head.endsWith("\r\n\r\n"))
        assertNull("HEAD used nothing up", ends.poll(300, TimeUnit.MILLISECONDS))
        assertTrue(get(door).endsWith("made-up log"))
        assertEquals(true, ended())
    }

    @Test fun aHeaderTooLongGetsNoFile() {
        val door = open()
        val s = connect(door)
        runCatching { send(s, "GET ${path(door)} HTTP/1.1\r\nX: ${"a".repeat(20_000)}\r\n\r\n") }
        assertFalse("made-up log" in answer(s).toString(Charsets.ISO_8859_1))
        assertTrue("the link still works", get(door).endsWith("made-up log"))
    }

    @Test fun slowClientsAreFewCutAndDoNotHoldTheOthersUp() {
        val door = open()
        val slow = (1 until LogDoor.MAX_CONNECTIONS).map { connect(door).also { s -> send(s, "GET /") } }
        Thread.sleep(500)
        assertEquals("another is answered meanwhile", bare404, get(door, "/nothing"))
        time.addAndGet(LogDoor.REQUEST_MS + 1)
        for (s in slow) assertEquals("cut", 0, answer(s).size)
        // All places taken: the next one is closed unanswered.
        val full = (1..LogDoor.MAX_CONNECTIONS).map { connect(door).also { s -> send(s, "G") } }
        Thread.sleep(500)
        assertEquals("", runCatching { get(door) }.getOrDefault(""))
        full.forEach { it.close() }
        Thread.sleep(500)
        assertTrue(get(door).endsWith("made-up log"))
    }

    @Test fun aDownloadThatBrokeOffMayBeTriedAgain() {
        val file = ByteArray(16 * 1024 * 1024) { (it % 127).toByte() }
        val door = open(file)
        val half = connect(door)
        send(half, "GET ${path(door)} HTTP/1.1\r\n\r\n")
        val some = ByteArray(1_000)
        assertTrue(half.getInputStream().read(some) > 0)
        assertEquals("one at a time", bare404, get(door))
        half.close()
        var whole = ""
        repeat(50) {
            if (!whole.startsWith("HTTP/1.1 200")) { Thread.sleep(100); whole = get(door) }
        }
        assertTrue(whole.startsWith("HTTP/1.1 200"))
        assertEquals(file.size, whole.substringAfter("\r\n\r\n").length)
        assertEquals("only the whole one counts", true, ended())
        assertNull(ends.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun afterFiveMinutesItIsClosedEvenWithAStuckDownload() {
        val door = open(ByteArray(16 * 1024 * 1024))
        val stuck = connect(door)
        send(stuck, "GET ${path(door)} HTTP/1.1\r\n\r\n")
        Thread.sleep(300)
        time.addAndGet(LogDoor.LIFE_MS - 1_000)
        assertNull("not yet", ends.poll(600, TimeUnit.MILLISECONDS))
        time.addAndGet(1_000)
        assertEquals("ran out, not taken", false, ended())
        assertPortClosed(door)
        assertTrue("the stuck one is cut", answer(stuck).size < 16 * 1024 * 1024)
    }

    @Test fun closeEndsItAtOnce() {
        val door = open()
        door.close()
        door.close()
        assertEquals(false, ended())
        assertNull("told once", ends.poll(300, TimeUnit.MILLISECONDS))
        assertPortClosed(door)
        try {
            get(door)
            throw AssertionError("still answering")
        } catch (_: IOException) {
        }
    }

    @Test fun onlyAHomeNetworkAddressIsOpened() {
        val file = "x".toByteArray()
        for (a in listOf(null, "127.0.0.1", "0.0.0.0", "8.8.8.8", "169.254.1.2", "fe80::1", "no such address")) {
            assertNull("$a", LogDoor.open(a, file, "f.txt"))
        }
        for (a in listOf("192.168.1.20", "10.0.0.5", "172.20.1.1")) assertTrue(a, LogDoor.isHome(InetAddress.getByName(a)))
        assertFalse(LogDoor.isHome(InetAddress.getByName("172.32.0.1")))
    }

    @Test fun eachDoorHasItsOwnSecretOf128Bits() {
        val a = open()
        val b = open()
        assertNotNull(Regex("/[0-9a-f]{32}").matchEntire(path(a)))
        assertNotEquals(path(a), path(b))
        assertEquals("it listens on the address given", "127.0.0.1", URI(a.url).host)
    }
}
