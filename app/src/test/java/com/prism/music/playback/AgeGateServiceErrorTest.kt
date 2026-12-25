package com.prism.music.playback

import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import com.prism.music.PrismApp
import com.prism.music.data.model.Song
import com.prism.music.data.stream.SongStreamException
import com.prism.music.data.stream.StreamException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException

/** An age-restricted video link, signed out: the reason by itself, not "the music video didn't load, so the song is playing". */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(UnstableApi::class)
class AgeGateServiceErrorTest {
    private var controller: org.robolectric.android.controller.ServiceController<PlaybackService>? = null
    private val listening = CoroutineScope(Dispatchers.Unconfined)

    @After fun clean() {
        listening.cancel()
        runCatching { controller?.destroy() }
        shadowOf(Looper.getMainLooper()).idle()
        PlaybackServices.running = null
    }

    @Test fun theReasonIsSaidAloneAndAtOnce() {
        val c = (RuntimeEnvironment.getApplication() as PrismApp).container
        controller = Robolectric.buildService(PlaybackService::class.java).create()
        val service = controller!!.get()
        shadowOf(Looper.getMainLooper()).idle()
        val song = Song("agegated001", "A rather long title of a video that needs an age check", isVideo = true)
        service.player.setMediaItem(song.toMediaItem(song.id))
        val said = mutableListOf<String>()
        listening.launch { c.player.errors.collect { said += it } }

        val why = "Sign in to play age-restricted songs"
        val cause = SongStreamException(song.id, why, StreamException(why, AgeRestrictedContentException("Sign in to confirm your age"), refused = true))
        service.onPlayerError(PlaybackException("Source error", cause, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(why), said)
    }
}
