package com.prism.music

import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.prefs.AccountSettings
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 1.9.2: YouTube now and then answers a search for artists with nothing, and rightly a moment later. No network. */
class ArtistSearchAgainTest {
    private class Account : AccountSettings {
        override val cookie = ""
        override val authUser = 0
        override val visitorData = "SAVED_VISITOR"
        override val dataSyncId = ""
        override val contentCountry = ""
        override val isLoggedIn = false
    }

    private class Answer(val code: Int, val type: String, val text: String)

    private val empty = Answer(200, "application/json", """{"contents":{}}""")
    private val artist = Answer(200, "application/json", """{"contents":{"musicResponsiveListItemRenderer":{
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Made Up"}]}}}],
        "navigationEndpoint":{"browseEndpoint":{"browseId":"UCmadeup","browseEndpointContextSupportedConfigs":{
        "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}}}""")
    private val broken = Answer(400, "application/json", """{"error":{"message":"made up"}}""")
    private val refused = Answer(403, "text/html", "<html><head><title>Sorry...</title></head><body>unusual traffic</body></html>")

    private val answers = ArrayDeque<Answer>()
    private var searches = 0
    private val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val req = chain.request()
        val a = if (req.url.encodedPath.endsWith("/search")) {
            searches++
            answers.removeFirstOrNull() ?: empty
        } else Answer(200, "text/html", """{"INNERTUBE_CLIENT_VERSION":"1.1","VISITOR_DATA":"X"}""")
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(a.code).message("fake")
            .body(a.text.toResponseBody(a.type.toMediaType())).build()
    }).build()
    private val ytm = YouTubeMusic(InnerTube(http, { Account() }))

    @Test fun anEmptyAnswerForArtistsIsAskedOnceMore() = runBlocking {
        answers += listOf(empty, artist)
        assertEquals(listOf("Made Up"), ytm.search("made up", SearchFilter.ARTISTS).items.map { it.title })
        assertEquals(2, searches)
    }

    @Test fun onlyOnceMore() = runBlocking {
        assertTrue(ytm.search("nobody", SearchFilter.ARTISTS).items.isEmpty())
        assertEquals(2, searches)
    }

    @Test fun anAnswerIsTakenAsItIs() = runBlocking {
        answers += artist
        assertEquals(1, ytm.search("made up", SearchFilter.ARTISTS).items.size)
        assertEquals(1, searches)
    }

    /** Other kinds, a next page and what Prism Music searches by itself are asked once. */
    @Test fun theOthersAreAskedOnce() = runBlocking {
        ytm.search("made up", SearchFilter.ALBUMS)
        ytm.search("made up", SearchFilter.ARTISTS, continuation = "next")
        ytm.searchByItself("made up", SearchFilter.ARTISTS)
        assertEquals(3, searches)
    }

    /** The second time fails: the first answer stands. Refused: that is said. */
    @Test fun theSecondTimeFailsOrIsRefused() = runBlocking {
        answers += listOf(empty, broken)
        assertTrue(ytm.search("made up", SearchFilter.ARTISTS).items.isEmpty())
        answers.clear()
        answers += listOf(empty, refused)
        try {
            ytm.search("made up", SearchFilter.ARTISTS)
            fail("should have said it was refused")
        } catch (e: YouTubeRefusedException) {
            assertEquals(403, e.code)
        }
    }
}
