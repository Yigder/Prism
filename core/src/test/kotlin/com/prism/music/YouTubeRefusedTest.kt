package com.prism.music

import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.InnerTubeException
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.prefs.AccountSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Google takes some connections for automated (a VPN, shared or mobile internet, many searches) and answers with 403 and
 * its own HTML page. That answer is told in plain words, isn't sent again, and stops what searches by itself for a while.
 * A made-up page and a fake HTTP layer: no network.
 */
class YouTubeRefusedTest {
    private class Account : AccountSettings {
        override val cookie = ""
        override val authUser = 0
        override val visitorData = "SAVED_VISITOR"
        override val dataSyncId = ""
        override val contentCountry = ""
        override val isLoggedIn = false
    }

    private class Answer(val code: Int, val type: String, val text: String)

    private val page = """<html><head><title>Sorry...</title></head><body>Our systems have detected unusual traffic
        from your computer network. IP address: 203.0.113.7</body></html>"""
    private val googles = Answer(403, "text/html", page)
    private val json403 = Answer(403, "application/json", """{"error":{"message":"unusual traffic"}}""")
    private val ok = Answer(200, "application/json", """{"contents":{}}""")

    private val answers = ArrayDeque<Answer>()
    private val sent = mutableListOf<String>()
    private var pageReads = 0
    private var time = 1_000L

    private val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        val a = if (req.url.encodedPath.contains("/youtubei/v1/")) {
            sent += req.url.encodedPath.substringAfter("/youtubei/v1/")
            answers.removeFirstOrNull() ?: ok
        } else {
            pageReads++
            Answer(200, "text/html", """{"INNERTUBE_CLIENT_VERSION":"1.1","VISITOR_DATA":"X"}""")
        }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(a.code).message("fake")
            .body(a.text.toResponseBody(a.type.toMediaType())).build()
    }).build()

    private val api = InnerTube(http, { Account() }).also { it.clock = { time } }

    private suspend fun search() = api.postAnonymous("search", JsonObject(emptyMap()))

    private suspend fun refused(block: suspend () -> Unit): InnerTubeException = try {
        block()
        fail("should have been refused")
        throw AssertionError()
    } catch (e: InnerTubeException) {
        e
    }

    @Test fun googlesPageIsAskedOnceAndSaidInPlainWords() = runBlocking {
        answers += googles
        val e = refused { search() }
        assertEquals("sent once only", listOf("search"), sent)
        assertEquals("the web page isn't read again", 1, pageReads)
        assertTrue(e is YouTubeRefusedException)
        assertEquals(403, e.code)
        assertEquals(
            "YouTube is refusing requests from your internet connection right now. Try again later, or on another connection.",
            e.message,
        )
        assertNotNull(api.refusal("search"))
        assertNull("only what was refused waits", api.refusal("next"))
    }

    @Test fun a429PageIsTheSame() = runBlocking {
        answers += Answer(429, "text/html", page)
        assertTrue(refused { search() } is YouTubeRefusedException)
        assertEquals(1, sent.size)
    }

    @Test fun a403InJsonStillRetriesOnce() = runBlocking {
        answers += json403; answers += ok
        search()
        assertEquals(2, sent.size)
        assertEquals(2, pageReads)
        assertNull(api.refusal())
    }

    @Test fun aGoodAnswerClearsIt() = runBlocking {
        answers += googles
        refused { search() }
        search() // the listener's own try
        assertEquals(2, sent.size)
        assertNull(api.refusal("search"))
    }

    @Test fun theWaitEndsByItself() = runBlocking {
        answers += googles
        refused { search() }
        time += InnerTube.REFUSED_WAIT_MS - 1
        assertNotNull(api.refusal("search"))
        time += 2
        assertNull(api.refusal("search"))
    }

    @Test fun whatSearchesByItselfSendsNothingMeanwhile() = runBlocking {
        val ytm = YouTubeMusic(api)
        answers += googles
        refused { search() }
        assertEquals(emptyList<String>(), ytm.searchSuggestionsWithItems("made up").first)
        assertTrue(refused { ytm.searchByItself("made up", SearchFilter.SONGS) } is YouTubeRefusedException)
        assertEquals("nothing but the first", listOf("search"), sent)
    }

    @Test fun aSearchAllRefusedIsNotNoResults() = runBlocking {
        val ytm = YouTubeMusic(api)
        repeat(12) { answers += googles }
        assertTrue(refused { ytm.searchTop("made up") } is YouTubeRefusedException)
    }
}
