package com.prism.music

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.prism.music.playback.PlaybackService
import com.prism.music.playback.PlaybackServices
import com.prism.music.ui.tv.TAG_HOME
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/** An audio file opened with Prism on a TV plays and opens the player, as on the phone (the TV check, 1.9.2: nothing happened). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class TvOpenAudioFileTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private var service: ServiceController<PlaybackService>? = null
    private var screen: ActivityScenario<TvActivity>? = null
    private val file = Uri.parse("content://media/external/audio/media/42")

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun view(uri: Uri, type: String?) = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).setClass(app, TvActivity::class.java)

    @Before fun setUp() = runBlocking {
        shadowOf(app as android.app.Application).declareComponentUnbindable(android.content.ComponentName(app, PlaybackServices.target(app)))
        app.container.settings.editNow { it.clear() }
        app.container.settings.setOnboarded(true)
        app.container.settings.setTvWelcomed()
        withTimeout(5_000) { app.container.settings.stored.first { it.tv.welcomed } }
        service = Robolectric.buildService(PlaybackService::class.java).create()
        idle()
    }

    @After fun tearDown() {
        screen?.let { runCatching { it.close() } }
        service?.let { runCatching { it.destroy() } }
        PlaybackServices.running = null
        runBlocking { app.container.settings.editNow { it.clear() } }
        idle()
    }

    private fun home() = compose.onAllNodes(hasTestTag(TAG_HOME), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aFileOpensThePlayer() {
        screen = ActivityScenario.launch(view(file, "audio/x-wav"))
        val end = System.currentTimeMillis() + 5_000
        while (home() && System.currentTimeMillis() < end) { idle(); compose.waitForIdle(); Thread.sleep(20) }
        assertFalse("the player is open, not Home", home())
    }

    @Test fun onlyAnAudioFileThatIsNotPrismsOwnIsTaken() {
        assertFalse(openAudioFile(app, app.container, view(Uri.parse("https://music.youtube.com/watch?v=abc"), null)))
        assertFalse(openAudioFile(app, app.container, view(file, "video/mp4")))
        assertFalse(openAudioFile(app, app.container, view(Uri.parse("content://${app.packageName}.files/x.mp3"), "audio/mpeg")))
        assertFalse(openAudioFile(app, app.container, null))
        assertTrue(openAudioFile(app, app.container, view(file, "audio/x-wav")))
    }

    @Test fun aLinkStillGoesItsOwnWay() {
        val link = Uri.parse("https://music.youtube.com/channel/UCmadeup")
        assertFalse(openAudioFile(app, app.container, Intent(Intent.ACTION_VIEW, link)))
        assertEquals(com.prism.music.ui.tv.TvLink.Page(com.prism.music.ui.tv.TvRoute.Artist("UCmadeup")), com.prism.music.ui.tv.tvLinkFor(link))
    }
}
