package com.prism.music

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import com.prism.music.data.Backup
import com.prism.music.data.BackupPart
import com.prism.music.data.EpisodeAlerts
import com.prism.music.data.EpisodeAlertsWorker
import com.prism.music.data.ListedEpisode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 1.9.2: where "New episodes" is kept, when the job for it is there, and the permission it needs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class EpisodeAlertsTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val made = lazy { AppContainer(app) }
    private val asked = mutableListOf<Boolean>()
    private fun alerts() = EpisodeAlerts(app) { asked += it }
    private val listed = listOf(ListedEpisode("e1", "One"))

    @After fun close() {
        app.getSharedPreferences("episode_alerts", 0).edit().clear().commit()
        made.closeAfterTest()
    }

    @Test fun onlyShowsThatAreOnAreKeptAndTheJobFollows() {
        val a = alerts()
        assertFalse(a.any())
        a.turnOff("never on")
        assertEquals("nothing on, nothing asked of the scheduler", emptyList<Boolean>(), asked)
        a.turnOn("s", "Show", listed, now = 5)
        a.turnOn("t", "Other", emptyList())
        assertEquals("what its page shows is seen already", listOf("e1"), a.shows.value.getValue("s").seen)
        assertEquals("nothing listed: the first check looks", 0L, a.shows.value.getValue("t").look)
        a.turnOff("s")
        assertFalse("switched off while a check read it", a.looked("s", com.prism.music.data.AlertShow("Show", 9)))
        assertFalse(a.isOn("s"))
        a.turnAllOff()
        assertEquals(listOf(true, true, true, false), asked)
        assertFalse(alerts().any())
    }

    @Test fun theChoiceIsKeptAndBackedUp() {
        alerts().turnOn("s", "Show", listed, now = 5)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Show", alerts().shows.value.getValue("s").name)
        assertEquals(BackupPart.HISTORY, Backup.prefsPart("episode_alerts"))
    }

    @Test fun theYouTubeNoteIsNotAShow() {
        val a = alerts()
        a.noteYouTubeShows()
        assertTrue(a.followsYouTube)
        assertFalse(a.any())
    }

    @Test fun theJobIsSixHourlyNeedsANetworkAndSparesALowBattery() {
        val spec = EpisodeAlertsWorker.request().workSpec
        assertEquals(6 * 60 * 60 * 1000L, spec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertTrue(spec.constraints.requiresBatteryNotLow())
    }

    @Test fun refusedNotificationsLeaveTheSwitchOff() {
        val c = made.value
        var prompts = 0
        c.notificationPrompt = { prompts++; c.notificationAnswer?.invoke(false) }
        var allowed: Boolean? = null
        c.needNotifications { allowed = it }
        assertEquals(false, allowed)
        // Asked again on the next tap: this one was asked for.
        c.needNotifications { allowed = it }
        assertEquals(2, prompts)
        assertFalse(c.episodeAlerts.any())
    }
}
