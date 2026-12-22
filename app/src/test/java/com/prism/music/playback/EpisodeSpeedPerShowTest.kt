package com.prism.music.playback

import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/** Each podcast show keeps the speed picked while one of its episodes played. */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(UnstableApi::class)
class EpisodeSpeedPerShowTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var running: ServiceController<PlaybackService>? = null

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun started(): PlaybackService {
        val s = Robolectric.buildService(PlaybackService::class.java).create().also { running = it }.get()
        idle()
        return s
    }

    private fun stopped() { running?.let { runCatching { it.destroy() } }; running = null; PlaybackServices.running = null; idle() }

    @After fun tearDown() {
        casting(false)
        c.player.partySpeed = null
        stopped()
        runBlocking { c.settings.editNow { it.clear() } }
    }

    private fun casting(on: Boolean) = c.cast.javaClass.getDeclaredField("casting").apply { isAccessible = true }.set(c.cast, on)

    private fun episode(id: String, show: String?) = Song(id, id, durationSec = 600, isEpisode = true, podcastId = show)
    private val a1 = episode("episode000a", "show-a")
    private val a2 = episode("episode000b", "show-a")
    private val b1 = episode("episode000c", "show-b")
    private val c1 = episode("episode000d", "show-c")
    private val loose = episode("episode000e", null)
    private val music = Song("songsong001", "A song", durationSec = 200)

    private fun PlaybackService.plays(vararg songs: Song) { player.setMediaItems(songs.map { it.toMediaItem() }); idle() }
    private fun PlaybackService.goTo(i: Int) { player.seekTo(i, 0); idle() }
    private val PlaybackService.speed get() = player.playbackParameters.speed
    private fun pick(speed: Float) { c.player.setEpisodeSpeed(speed); idle() }

    private fun check(s: PlaybackService, at: Int, expected: Float) {
        s.goTo(at)
        assertEquals("playing at $at", expected, s.speed)
        assertEquals("the button at $at", expected, c.player.episodeSpeed.value)
    }

    @Test fun eachShowHasItsOwnAcrossAQueue() {
        val s = started()
        s.plays(a1, b1, a2, c1, loose, music)
        pick(1.5f)
        s.goTo(1)
        pick(2f)
        check(s, 0, 1.5f)
        check(s, 1, 2f)
        check(s, 2, 1.5f)
        // A show never set, and an episode without one: the last speed picked.
        check(s, 3, 2f)
        check(s, 4, 2f)
        s.goTo(5)
        assertEquals("music", 1f, s.speed)
        check(s, 2, 1.5f)
    }

    @Test fun itIsThereAfterARestartFromTheFirstMoment() {
        var s = started()
        s.plays(a1)
        pick(1.75f)
        stopped()
        s = started()
        s.plays(b1)
        pick(0.75f)
        stopped()
        s = started()
        s.plays(a2)
        assertEquals(1.75f, s.speed)
        assertEquals(1.75f, c.player.episodeSpeed.value)
        // Prism starts anew: each show's is stored, and nothing was picked yet for the others.
        val anew = com.prism.music.data.EpisodeSpeeds(app)
        assertEquals(1.75f, anew.of(a1))
        assertEquals(0.75f, anew.of(b1))
        assertEquals(1f, anew.of(c1))
        assertEquals(1f, anew.of(loose))
    }

    @Test fun itGoesInABackup() {
        assertEquals(com.prism.music.data.BackupPart.HISTORY, com.prism.music.data.Backup.prefsPart("episode_speed"))
    }

    @Test fun castingAndListenTogetherStayAtOne() {
        val s = started()
        s.plays(a1, b1)
        pick(1.5f)
        c.player.partySpeed = 1f; idle()
        assertEquals(1f, s.speed)
        s.goTo(1); s.goTo(0)
        assertEquals(1f, s.speed)
        c.player.partySpeed = null; idle()
        assertEquals(1.5f, s.speed)
        casting(true)
        s.player.setPlaybackSpeed(1f) // as handing over to the speaker does
        s.goTo(1); s.goTo(0)
        assertEquals(1f, s.speed)
        pick(2f)
        assertEquals(1f, s.speed)
    }
}
