package com.prism.music

import com.prism.music.data.friendlyMessage
import com.prism.music.data.stream.StreamException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException

/** A video that can't be played is said in plain words (1.9.2), not as NewPipe or YouTube worded it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RefusalWordsTest {
    /** As the stream lookup throws it: the message is the cause's. */
    private fun said(cause: Exception) = StreamException(cause.message!!, cause).friendlyMessage("fallback")
    private fun said(reason: String) = StreamException(reason).friendlyMessage("fallback")

    @Test fun privateVideos() {
        assertEquals("This video is private", said(PrivateContentException("This video is private")))
        assertEquals("This video is private", said("This is a private video. Please sign in to verify that you may see it."))
    }

    @Test fun blockedInTheCountry() {
        val words = "This video isn't available in your country"
        assertEquals(words, said(GeographicRestrictionException("This video is not available in client's country.")))
        assertEquals(words, said("The uploader has not made this video available in your country"))
    }

    @Test fun ageLimits() {
        assertEquals("This video is age-restricted", said(AgeRestrictedContentException("This age-restricted video cannot be watched.")))
        assertEquals("This video is age-restricted", said("Sign in to confirm your age"))
    }

    @Test fun removed() {
        assertEquals("This video was removed", said("This video has been removed by the uploader"))
        assertEquals("This video was removed", said(ContentNotAvailableException("This video is no longer available because the YouTube account associated with this video has been terminated.")))
    }

    @Test fun anythingElseThatIsGone() {
        assertEquals("This video isn't available", said(ContentNotAvailableException("Got error UNPLAYABLE: \"Video unavailable\"")))
        assertEquals("This video isn't available", said("Video unavailable"))
    }

    @Test fun otherReasonsStandAsTheyAre() {
        for (reason in listOf(
            "Sign in to play age-restricted songs",
            "This song needs YouTube Music Premium",
            "This content isn't available, try again later.",
            "Sign in to confirm you're not a bot",
            "Got error LOGIN_REQUIRED: \"Sign in to confirm you're not a bot\"",
            "The page needs to be reloaded.",
            "Dieses Video ist privat",
        )) assertEquals(reason, said(reason))
    }
}
