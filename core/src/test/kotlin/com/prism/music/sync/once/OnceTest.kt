package com.prism.music.sync.once

import com.prism.music.core.MemoryStore
import com.prism.music.sync.SyncRunner
import com.prism.music.sync.SyncTransport
import com.prism.music.sync.control.MemorySyncPairings
import com.prism.music.sync.control.PendingSyncControl
import com.prism.music.sync.control.SyncPeer
import com.prism.music.sync.control.SyncSetup
import com.prism.music.sync.control.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What a phone hands its paired computer once (I378): nothing before the yes, only what was ticked, only to a paired
 * device that can take it; a Prism from before this (1.9.0) is asked once and gets nothing. Made-up names and keys only.
 */
class OnceTest {
    private val pc = SyncPeer("pc-1", "Made-up PC")
    private val phone = SyncPeer("phone-1", "Made-up Pixel")
    private val secret = "made-up-session-key-0001"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun end() = scope.cancel()

    private class Taker(var about: OnceAbout) : OnceTaker {
        val got = CopyOnWriteArrayList<String>()
        var lastFm: OnceLastFm? = null
        override fun about() = about
        override suspend fun lastFm(from: SyncPeer, sent: OnceLastFm): OnceResult { got += "lastfm"; lastFm = sent; return OnceResult.DONE }
        override suspend fun spotify(from: SyncPeer, sent: OnceSpotify): OnceResult { got += "spotify:${sent.clientId}"; return OnceResult.DONE }
        override suspend fun settings(from: SyncPeer, sent: Map<String, String>): Int { got += "settings:${sent.keys.sorted()}"; return sent.size }
    }

    /** A phone and a computer, the link between them a call; [wire] is every message that went. */
    private inner class Two(about: OnceAbout = OnceAbout("app", null, spotifyApp = true, spotifyWeb = true, settings = true)) {
        val here = MemorySyncPairings().apply { pair(pc.id, "aa"); mark(pc) }
        val there = MemorySyncPairings().apply { pair(phone.id, "aa"); mark(phone) }
        val taker = Taker(about)
        val wire = CopyOnWriteArrayList<String>()
        /** The computer's answer to a message: its answerer, else as the runner answers what it can't read. */
        var answer: suspend (ByteArray) -> ByteArray = { OnceAnswerer(there, taker).answer(phone, it) ?: error("not one of these") }
        val transport = SyncTransport { _, bytes -> wire += bytes.decodeToString(); answer(bytes) }
        val sender = OnceSender(here, { transport }, timeoutMs = 2_000)
        val store = MemoryStore()
        var mine = OnceOffers.Mine(OnceLastFm("mina", secret, "app"), OnceSpotify("0123456789abcdef0123456789abcdef"))
        var settings = mapOf("eq" to "s:made-up", "offline_gb" to "f:8.0")
        val offers = OnceOffers(store, here, sender, { mine }, { settings }, scope)

        /** A 1.9.0 computer: its runner answers "bad request" to any message it can't read. */
        fun old() { answer = { """{"error":"${SyncRunner.ERR_BAD}"}""".toByteArray() } }
        fun state() = offers.state.value
    }

    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) { check(System.currentTimeMillis() < end) { "timed out: $what" }; Thread.sleep(5) }
    }

    private fun Two.asked(): OnceOffers.State.Ask {
        offers.open(pc)
        until("the question") { state() is OnceOffers.State.Ask }
        return state() as OnceOffers.State.Ask
    }

    private fun Two.told(): OnceSender.Sent {
        until("the answer") { state() is OnceOffers.State.Told }
        return (state() as OnceOffers.State.Told).sent
    }

    @Test fun nothingOfTheListenersGoesBeforeTheYes() {
        val t = Two()
        val ask = t.asked()
        assertEquals(OnceOffers.LastFmLine("mina", null), ask.lastFm)
        assertEquals(OnceOffers.SpotifyLine(ownApp = true, there = null), ask.spotify)
        assertEquals(2, ask.settings)
        assertEquals(listOf("""{"once":"can"}"""), t.wire.toList())
        // A yes to nothing sends nothing, and Not now neither.
        t.offers.send(lastFm = false, spotify = false, settings = false)
        assertEquals(ask, t.state())
        t.offers.dismiss()
        t.offers.send(lastFm = true, spotify = true, settings = true)
        Thread.sleep(50)
        assertEquals(1, t.wire.size)
        assertTrue(t.taker.got.isEmpty())
    }

    @Test fun onlyTheTickedPartsGo() {
        val t = Two()
        t.asked()
        t.offers.send(lastFm = false, spotify = false, settings = true)
        assertEquals(OnceSender.Sent(settings = 2), t.told())
        assertEquals(listOf("settings:[eq, offline_gb]"), t.taker.got.toList())
        assertTrue(t.wire.none { secret in it || "mina" in it || "0123456789abcdef" in it })
        t.asked()
        t.offers.send(lastFm = true, spotify = true, settings = false)
        assertEquals(OnceSender.Sent(OnceResult.DONE, OnceResult.DONE), t.told())
        assertEquals(listOf("lastfm", "spotify:0123456789abcdef0123456789abcdef"), t.taker.got.drop(1))
        assertEquals(secret, t.taker.lastFm!!.key)
        assertTrue(t.wire.last().let { "settings" !in it })
    }

    @Test fun aPrismFromBeforeThisIsNeverGivenAnything() = runBlocking {
        val t = Two().apply { old() }
        assertEquals(OnceSender.Can.Old, t.sender.can(pc))
        // By itself: asked once whether it can, then never again, and nothing shows.
        t.offers.paired(pc)
        t.offers.synced(pc)
        until("settled") { t.store.getString(OnceOffers.KEY + pc.id) == OnceOffers.ASKED }
        assertEquals(OnceOffers.State.Hidden, t.state())
        // Even sent to straight: it's asked first, and gets none of it.
        val sent = t.sender.send(pc, t.mine.lastFm, t.mine.spotify, t.settings)
        assertEquals(OnceSender.Sent(problem = OnceSender.Can.Old), sent)
        assertEquals(setOf("""{"once":"can"}"""), t.wire.toSet())
        // From Settings the listener is told why.
        t.offers.open(pc)
        assertEquals(OnceSender.Can.Old, t.told().problem)
    }

    @Test fun aDeviceThatIsntPairedGetsNothingAndGivesNothing() = runBlocking {
        val t = Two()
        t.here.forget(pc.id)
        assertEquals(OnceSender.Can.Unreached, t.sender.can(pc))
        assertEquals(OnceSender.Sent(problem = OnceSender.Can.Unreached), t.sender.send(pc, t.mine.lastFm, t.mine.spotify, t.settings))
        assertTrue(t.wire.isEmpty())
        // The computer's side: a device it doesn't know (or no longer does) has nothing taken and is told nothing.
        val answerer = OnceAnswerer(t.there, t.taker)
        t.there.suspend(phone.id)
        for (from in listOf(SyncPeer("stranger", "x"), phone)) {
            for (m in listOf(OnceAsk(OnceWire.CAN), OnceAsk(OnceWire.SEND, t.mine.lastFm, t.mine.spotify, t.settings))) {
                val a = OnceWire.answer(answerer.answer(from, OnceWire.encode(m))!!)!!
                assertEquals(SyncRunner.ERR_NOT_PAIRED, a.error)
                assertNull(a.about)
            }
        }
        assertTrue(t.taker.got.isEmpty())
    }

    /** The pairing goes between the question and the yes: nothing is sent. */
    @Test fun forgottenBeforeTheYesNothingGoes() {
        val t = Two()
        t.asked()
        t.here.forget(pc.id)
        t.offers.send(lastFm = true, spotify = true, settings = true)
        assertEquals(OnceSender.Can.Unreached, t.told().problem)
        assertEquals(1, t.wire.size)
    }

    @Test fun replacingSomeoneIsSaidAndSentWithTheirName() {
        val t = Two(OnceAbout("app", "noah", spotifyApp = true, spotifyUser = "", settings = true))
        val ask = t.asked()
        assertEquals("noah", ask.lastFm!!.there)
        assertFalse(ask.lastFm!!.already)
        // Spotify connected there already: nothing to send, even when asked to.
        assertTrue(ask.spotify!!.already)
        t.offers.send(lastFm = true, spotify = true, settings = false)
        assertEquals(OnceSender.Sent(lastFm = OnceResult.DONE), t.told())
        assertEquals("noah", t.taker.lastFm!!.over)
        assertEquals(listOf("lastfm"), t.taker.got.toList())
        // The same listener there: nothing to do.
        t.taker.about = OnceAbout("app", "Mina", settings = false)
        t.asked().let { assertTrue(it.lastFm!!.already); assertFalse(it.useful) }
    }

    @Test fun onlyWhatTheComputerCanTakeIsOffered() {
        // Another Last.fm app (a build of one's own): the key wouldn't work there. No own-app Spotify there either.
        val t = Two(OnceAbout("other-app", null, spotifyApp = false, spotifyWeb = true, settings = false))
        t.asked().let { assertNull(it.lastFm); assertNull(it.spotify); assertEquals(0, it.settings); assertFalse(it.useful) }
        // Signed in on Spotify's page: offered where that works.
        t.mine = OnceOffers.Mine(spotify = OnceSpotify())
        assertEquals(OnceOffers.SpotifyLine(ownApp = false, there = null), t.asked().spotify)
        // Signed in to nothing: only the settings.
        t.mine = OnceOffers.Mine()
        t.taker.about = OnceAbout("app", spotifyApp = true, spotifyWeb = true, settings = true)
        t.asked().let { assertNull(it.lastFm); assertNull(it.spotify); assertEquals(2, it.settings) }
    }

    @Test fun aNewComputerIsAskedAboutOnceWhenItWasReached() {
        val t = Two()
        val states = kotlinx.coroutines.flow.MutableStateFlow<SyncState>(SyncState.Idle)
        scope.launch { t.offers.watch(states) }
        // A computer paired before this feature isn't asked about by itself.
        t.offers.synced(pc)
        Thread.sleep(50)
        assertEquals(0, t.wire.size)
        t.offers.paired(pc)
        // Not reached: it waits for a sync that worked.
        val real = t.answer
        t.answer = { throw IOException("away (test)") }
        states.value = SyncState.Done(pc, at = 1)
        until("tried") { t.wire.size == 1 }
        Thread.sleep(50)
        assertEquals(OnceOffers.WAITING, t.store.getString(OnceOffers.KEY + pc.id))
        assertEquals(OnceOffers.State.Hidden, t.state())
        t.answer = real
        states.value = SyncState.Done(pc, at = 2)
        until("asked") { t.state() is OnceOffers.State.Ask }
        t.offers.dismiss()
        // Not now is the answer: neither the next sync nor pairing again asks again.
        t.offers.paired(pc)
        states.value = SyncState.Done(pc, at = 3)
        Thread.sleep(100)
        assertEquals(OnceOffers.State.Hidden, t.state())
        assertEquals(2, t.wire.size)
    }

    @Test fun theKeyIsInNoText() {
        val l = OnceLastFm("mina", secret, "app", "noah")
        assertFalse(secret in l.toString())
        assertFalse(secret in OnceOffers.Mine(l).toString())
        assertFalse("0123" in OnceSpotify("0123456789abcdef0123456789abcdef").toString())
        // Nor in what the store keeps beside the pairing.
        val t = Two()
        t.offers.paired(pc); t.asked()
        t.offers.send(lastFm = true, spotify = true, settings = true); t.told()
        assertEquals(OnceOffers.ASKED, t.store.getString(OnceOffers.KEY + pc.id))
        assertFalse(secret in t.state().toString())
    }

    @Test fun theRunnersOwnMessagesAreLeftToIt() = runBlocking {
        val t = Two()
        val a = OnceAnswerer(t.there, t.taker)
        for (s in listOf("", "{", """{"device":"phone-1"}""", """{"device":"x","once":"can"}""", "{\"once\":")) assertNull(s, a.answer(phone, s.toByteArray()))
        // One of these that can't be read, or asks for something newer: a plain "bad request", nothing taken.
        for (s in listOf("""{"once":7}""", """{"once":"later"}""", """{"once":"send","settings":[]}""")) {
            assertEquals(s, SyncRunner.ERR_BAD, OnceWire.answer(a.answer(phone, s.toByteArray())!!)!!.error)
        }
        assertTrue(t.taker.got.isEmpty())
    }

    @Test fun onePartFailingLeavesTheOthers() = runBlocking {
        val t = Two()
        val half = object : OnceTaker by t.taker { override suspend fun lastFm(from: SyncPeer, sent: OnceLastFm): OnceResult = throw IOException("disk full (test)") }
        t.answer = { OnceAnswerer(t.there, half).answer(phone, it)!! }
        assertEquals(OnceSender.Sent(OnceResult.NO, OnceResult.DONE, 2), t.sender.send(pc, t.mine.lastFm, t.mine.spotify, t.settings))
    }

    @Test fun theSetupTellsOfEachComputerOnceItIsMarked() {
        val pairings = MemorySyncPairings().apply { pair(pc.id, "aa") }
        val told = ArrayList<Pair<SyncPeer, String?>>()
        val control = PendingSyncControl(pairings)
        SyncSetup(pairings, { control }, once = { told += it to pairings.keyFor(it.id) }).paired(pc)
        assertEquals(listOf(pc to "aa"), told)
        // Failing there never stops the first sync.
        SyncSetup(pairings, { control }, once = { error("no") }).paired(pc)
        assertEquals(2, control.firstSyncs.size)
        assertNotNull(pairings.keyFor(pc.id))
    }
}
