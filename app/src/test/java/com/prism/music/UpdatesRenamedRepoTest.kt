package com.prism.music

import android.app.Application
import com.prism.music.data.UpdateChecker
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The repo becomes Yigder/Prism-Music after 1.9.2: the update check works before and after, and trusts no other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatesRenamedRepoTest {
    private val asked = mutableListOf<String>()

    private fun answering(vararg to: Pair<String, String?>) = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        asked += url
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("Found").body("".toResponseBody())
            .apply { to.toMap()[url]?.let { header("Location", it) } }.build()
    }.build()

    private val old = "https://github.com/Yigder/Prism/releases/latest"
    private val new = "https://github.com/Yigder/Prism-Music/releases/latest"

    @Test fun beforeTheRenameOneStepSaysTheVersion() {
        assertEquals("1.9.3", UpdateChecker.latestByRedirect(answering(old to "https://github.com/Yigder/Prism/releases/tag/v1.9.3")))
        assertEquals(listOf(old), asked)
    }

    @Test fun afterTheRenameTheStepToTheNewAddressIsFollowed() {
        assertEquals("1.9.3", UpdateChecker.latestByRedirect(answering(old to new, new to "https://github.com/Yigder/Prism-Music/releases/tag/v1.9.3")))
        assertEquals(listOf(old, new), asked)
    }

    @Test fun noOtherAddressIsFollowed() {
        for (other in listOf(
            "https://github.com/Yigder/Prism-Musicx/releases/latest", "https://github.com/Other/Prism-Music/releases/latest",
            "http://github.com/Yigder/Prism-Music/releases/latest", "https://github.com.evil.example/Yigder/Prism-Music/releases/latest", "https://github.com/login",
        )) {
            asked.clear()
            assertNull(other, UpdateChecker.latestByRedirect(answering(old to other, other to "https://github.com/x/y/releases/tag/v9.9")))
            assertEquals(listOf(old), asked)
        }
        // Round in a circle: two questions at most.
        asked.clear()
        assertNull(UpdateChecker.latestByRedirect(answering(old to new, new to old)))
        assertEquals(2, asked.size)
    }

    /** The API, the voice models and Looks go through the app's one client: it follows GitHub's 301s. */
    @Test fun theAppsClientFollowsRedirects() {
        val c = AppContainer(RuntimeEnvironment.getApplication())
        try { assertEquals(true to true, c.http.followRedirects to c.http.followSslRedirects) } finally { lazyOf(c).closeAfterTest() }
    }
}
