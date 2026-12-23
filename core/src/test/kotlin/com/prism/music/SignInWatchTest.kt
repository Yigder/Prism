package com.prism.music

import com.prism.music.core.CoreLog
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.SignInWatch
import com.prism.music.data.prefs.AccountSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * I430 (1.9.2): a listener found out on their own that YouTube had signed them out. Prism now knows when YouTube has ended
 * the sign-in for good, and never from one odd answer, a lost connection or another account's answer. Fake HTTP: no network.
 */
class SignInWatchTest {
    private class Account(override var cookie: String = "SAPISID=a", override var dataSyncId: String = "a") : AccountSettings {
        override val authUser = 0
        override val visitorData = "visitor"
        override val contentCountry = ""
        override val isLoggedIn get() = cookie.isNotBlank()
    }

    private val lines = mutableListOf<String>()
    private val account = Account()
    private var clock = 0L
    /** What YouTube does with the next requests. */
    private var answer: () -> Pair<Int, String> = { 200 to YES }
    private var date: String? = null
    /** What music.youtube.com's own page answers. */
    private var page = 200 to ""
    private val asked = mutableListOf<String>()
    private val visitorsSaved = mutableListOf<String>()
    private val api = InnerTube(OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        val (code, text) = if (req.url.encodedPath.contains("/youtubei/v1/")) answer() else page
        asked += req.url.encodedPath
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fake")
            .apply { date?.let { header("Date", it) } }
            .body(text.toResponseBody((if (text.startsWith("<")) "text/html; charset=utf-8" else "application/json; charset=UTF-8").toMediaType())).build()
    }).build(), { account }, saveVisitorData = { visitorsSaved += it }).also { it.signInWatch.now = { clock } }

    init {
        CoreLog.sink = object : CoreLog.Sink {
            override fun info(tag: String, message: String) {}
            override fun warn(tag: String, message: String, error: Throwable?) {}
            override fun diag(area: String, line: String) { lines += "[$area] $line" }
        }
    }

    @After fun close() { CoreLog.sink = null }

    /** [times] requests of the ordinary kinds, half a minute apart. */
    private fun ask(times: Int = 4, stepMs: Long = 30_000) = runBlocking {
        repeat(times) { n ->
            runCatching { api.post(if (n % 2 == 0) "browse" else "next", JsonObject(emptyMap())) }
            clock += stepMs
        }
    }

    private val ended get() = api.signInWatch.ended.value
    private fun endLines() = lines.count { it == "[account] sign-in ended: YouTube no longer takes it" }

    @Test fun answeredAsSignedOutAgainAndAgainTheSignInHasEnded() {
        answer = { 200 to NO }
        ask()
        assertEquals(SignInWatch.mark("SAPISID=a"), ended)
        ask()
        assertEquals("said once in the log", 1, endLines())
        assertFalse("nothing of the account in it", lines.any { "SAPISID" in it })
    }

    @Test fun refusedOutrightCountsToo() {
        answer = { 401 to "{}" }
        ask()
        assertEquals(SignInWatch.mark("SAPISID=a"), ended)
        assertEquals("Settings says so as well", false, api.seen.value?.of(account)?.signedIn)
        assertEquals(1, endLines())
    }

    @Test fun oneOddAnswerIsNoProof() {
        answer = { 200 to NO }
        ask(times = 3)
        answer = { 200 to YES }
        ask(times = 1)
        answer = { 200 to NO }
        ask(times = 3)
        assertNull("a yes in between starts it over", ended)
    }

    @Test fun aBurstOfThemAtOnceIsNoProof() {
        answer = { 200 to NO }
        ask(times = 12, stepMs = 100)
        assertNull(ended)
    }

    @Test fun oneKindOfRequestIsNoProof() = runBlocking {
        answer = { 200 to NO }
        repeat(8) { api.post("browse", JsonObject(emptyMap())); clock += 30_000 }
        assertNull(ended)
    }

    @Test fun noNetworkAndFaultsAtYouTubeSayNothing() {
        for (fault in listOf<() -> Pair<Int, String>>({ throw IOException("no network") }, { 500 to "{}" }, { 403 to "{}" }, { 429 to "{}" }, { 200 to "{}" })) {
            answer = fault
            ask(times = 8)
        }
        assertNull(ended)
        assertNull(api.seen.value)
    }

    /**
     * 22 Dec 2026: Google refused a whole connection, every request answered with 403 and its "Sorry..." page instead of
     * JSON. That's about the connection: the sign-in is as good as it was, however long it lasts.
     */
    @Test fun googlesSorryPageIsNoSignOut() {
        ask(times = 1)
        val visitors = visitorsSaved.toList()
        page = 403 to SORRY
        for (code in listOf(403, 429, 401, 200)) {
            answer = { code to SORRY }
            ask(times = 10)
            assertNull("HTTP $code", ended)
            assertEquals("HTTP $code: YouTube's last word stands", true, api.seen.value?.of(account)?.signedIn)
        }
        assertEquals(0, endLines())
        assertEquals("the visitor id is left alone", visitors, visitorsSaved)
        // Nor does it wipe out what YouTube itself said before it.
        answer = { 200 to NO }
        ask(times = 2)
        answer = { 403 to SORRY }
        ask(times = 4)
        assertNull(ended)
        answer = { 200 to NO }
        ask(times = 2)
        assertEquals("four of YouTube's own", SignInWatch.mark("SAPISID=a"), ended)
    }

    /** What such a page costs today: the request twice, and the web page read again (once in ten seconds at most). */
    @Test fun aSorryPageIsAskedForTwice() {
        ask(times = 1)
        page = 403 to SORRY
        answer = { 403 to SORRY }
        asked.clear()
        ask(times = 3)
        assertEquals(6, asked.count { "/youtubei/v1/" in it })
        assertEquals(1, asked.count { "/youtubei/v1/" !in it })
    }

    /** With the phone's clock wrong YouTube refuses the signature made from it, whatever the sign-in. */
    @Test fun aPhoneWithTheWrongTimeIsNotSignedOut() {
        date = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.now().minusSeconds(3 * 3600).atOffset(ZoneOffset.UTC))
        answer = { 401 to "{}" }
        ask(times = 8)
        answer = { 200 to NO }
        ask(times = 8)
        assertNull(ended)
        date = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.now().atOffset(ZoneOffset.UTC))
        ask()
        assertTrue("with the time right it does count", ended != null)
    }

    @Test fun aSignInYouTubeTakesAgainIsBack() {
        answer = { 200 to NO }
        ask()
        answer = { 200 to YES }
        ask(times = 1)
        assertNull(ended)
        assertEquals(true, api.seen.value?.of(account)?.signedIn)
    }

    /** What YouTube said of the last sign-in was shown of the next one, until its first answer. */
    @Test fun theLastAccountsWordIsNotTheNextOnes() {
        answer = { 200 to NO }
        ask()
        account.cookie = "SAPISID=b"; account.dataSyncId = "b"
        assertNull(api.seen.value?.of(account))
        ask(times = 1)
        assertNull("the new sign-in's count is its own", ended)
        account.cookie = ""; account.dataSyncId = ""
        assertNull("signed out", api.seen.value?.of(account))
    }

    @Test fun anAnswerThatOutlivedItsAccountSaysNothing() {
        answer = { account.cookie = "SAPISID=b"; account.dataSyncId = "b"; 200 to NO }
        ask(times = 1)
        assertNull(api.seen.value)
    }

    private companion object {
        const val NO = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":true}}}"""
        const val SORRY = "<!DOCTYPE html><html><head><title>Sorry...</title></head><body>We're sorry... but your computer or network may be sending automated queries.</body></html>"
        const val YES = """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":false}}}"""
    }
}
