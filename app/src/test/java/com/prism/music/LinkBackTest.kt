package com.prism.music

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Back from a page a link from another app opened Prism on goes back to that app, not to Prism's Home (1.9.2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class LinkBackTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var screen: ActivityController<PrismActivity>? = null
    private val album = Uri.parse("https://music.youtube.com/browse/MPREb_madeup")

    @Before fun begin() {
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        org.robolectric.Shadows.shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, com.prism.music.playback.PlaybackService::class.java))
        runBlocking {
            c.settings.editNow { it.clear() }
            c.settings.setOnboarded(true); c.settings.setReduceMotion(true)
            withTimeout(10_000) { c.settings.flow.first { it.onboarded && it.reduceMotion } }
        }
        c.returningUser = true
        com.prism.music.ui.tour.Tour.markSeen(app)
    }

    @After fun end() {
        runCatching { screen?.pause()?.stop()?.destroy() }
        runBlocking { c.settings.editNow { it.clear() } }
    }

    /** A few seconds of frames and main-thread work (not waitForIdle: a page still loading never is). */
    private fun settle() = repeat(60) {
        compose.mainClock.advanceTimeBy(50)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }

    private fun link() = Intent(Intent.ACTION_VIEW, album, app, PrismActivity::class.java)

    /** Not ActivityScenario: it knows its activity by the intent, which Prism replaces as it reads the link. */
    private fun open(intent: Intent) {
        screen = Robolectric.buildActivity(PrismActivity::class.java, intent).setup()
        settle()
    }

    /** Back, and whether that left Prism. */
    private fun back(): Boolean {
        screen!!.get().onBackPressedDispatcher.onBackPressed()
        val left = screen!!.get().isFinishing
        settle()
        return left
    }

    /** As Android hands a second link to the Prism that is open. */
    private fun another() {
        screen!!.newIntent(link())
        settle()
    }

    @Test fun aLinkThatOpenedPrismGoesBackToItsApp() {
        open(link())
        assertTrue(back())
    }

    @Test fun sharedTextDoesToo() {
        open(Intent(Intent.ACTION_SEND).setClass(app, PrismActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Listen: $album"))
        assertTrue(back())
    }

    @Test fun withPrismAlreadyOpenBackStaysInPrism() {
        open(Intent(Intent.ACTION_MAIN).setClass(app, PrismActivity::class.java))
        another()
        assertFalse(back())
    }

    @Test fun aPageOfPrismsOwnLinksStaysInPrism() {
        open(Intent(Intent.ACTION_VIEW, Uri.parse("prism://downloads"), app, PrismActivity::class.java))
        assertFalse(back())
    }
}
