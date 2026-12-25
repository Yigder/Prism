package com.prism.music

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.stream.StreamException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException

/** Signed out, an age-restricted link ends at the player's first answer: no other way is tried, and nothing asks again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AgeGateSignedOutTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun thePlayersAgeAnswerIsTheEndOfTheLookup() {
        val yt = StreamFakeYouTube(context, account = false, status = mutableMapOf("VISIONOS" to StreamFakeYouTube.SIGN_IN))
        try {
            yt.streams.resolve("agegated001")
            fail("it played")
        } catch (e: StreamException) {
            assertEquals("Sign in to play age-restricted songs", e.message)
            assertTrue("Media3 doesn't ask again", e.refused)
            assertTrue(generateSequence<Throwable>(e) { it.cause }.any { it is AgeRestrictedContentException })
        }
        assertEquals(listOf("VISIONOS agegated001"), yt.asked)
        assertEquals("NewPipe isn't asked", 0, yt.newPipeAsks.get())
    }
}
