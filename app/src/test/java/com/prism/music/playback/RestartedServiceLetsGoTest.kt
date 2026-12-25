package com.prism.music.playback

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * Android closed Prism mid-play and started its playback service again by itself (a start with no intent): the queue comes
 * back paused, and the service stayed in the foreground with its notification for as long as nobody touched it (31 hours).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestartedServiceLetsGoTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val files get() = listOf(File(app.filesDir, "queue.json"), File(app.filesDir, "queue-place.json"))
    private var service: ServiceController<PlaybackService>? = null

    @Before fun setUp() {
        app.getSharedPreferences("playback_service", Context.MODE_PRIVATE).edit().clear().commit()
        files.forEach { it.delete() }
        val songs = listOf("a", "b").map { Song("restart_$it", "Track $it", listOf(ArtistRef("Artist")), durationSec = 200) }
        files[0].writeText(InnerTube.json.encodeToString(SavedQueue.serializer(), SavedQueue(songs, index = 1, positionMs = 45_000L, title = "Evening Mix")))
    }

    @After fun tearDown() {
        service?.let { runCatching { it.destroy() } }
        PlaybackServices.running = null
        files.forEach { it.delete() }
    }

    private fun start(intent: Intent?): PlaybackService {
        val s = Robolectric.buildService(PlaybackService::class.java).also { service = it }.create().get()
        s.onStartCommand(intent, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the saved queue is back", 2, s.player.mediaItemCount)
        return s
    }

    private fun minutes(n: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(n))

    @Test fun leftAloneForTenMinutesItLeavesTheForegroundAndKeepsItsNotification() {
        val s = start(null)
        minutes(9)
        assertFalse("still within the ten minutes", shadowOf(s).isForegroundStopped)
        minutes(2)
        assertTrue("out of the foreground", shadowOf(s).isForegroundStopped)
        assertFalse("the notification stays, as after a pause", shadowOf(s).notificationShouldRemoved)
        assertFalse(s.player.playWhenReady)
    }

    @Test fun playedInTheMeantimeItStays() {
        val s = start(null)
        minutes(5)
        s.player.play()
        minutes(6)
        assertFalse(shadowOf(s).isForegroundStopped)
    }

    @Test fun aStartSomebodyAskedForIsNotCounted() {
        val s = start(Intent(app, PlaybackService::class.java))
        minutes(11)
        assertFalse(shadowOf(s).isForegroundStopped)
    }

    /** The one still up is from before Android closed Prism: it says playing, and Android keeps it from being swiped away. */
    @Test fun theOldNotificationIsReplacedByThePausedQueuesOwn() {
        val notes = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        val id = androidx.media3.session.DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
        val s = start(null)
        val old = android.app.Notification.Builder(app, "old").setSmallIcon(com.prism.music.R.drawable.ic_notification).setContentTitle("Old").setOngoing(true).build()
        app.getSystemService(android.app.NotificationManager::class.java).notify(id, old)
        minutes(11)
        var up = notes.getNotification(id)
        repeat(50) { if (up?.extras?.getString(android.app.Notification.EXTRA_TITLE) == "Old") { Thread.sleep(20); minutes(0); up = notes.getNotification(id) } }
        assertEquals("the queue's own song", "Track b", up.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        assertEquals("it can be swiped away", 0, up.flags and (android.app.Notification.FLAG_ONGOING_EVENT or android.app.Notification.FLAG_NO_CLEAR))
        assertFalse(s.player.playWhenReady)
    }
}
