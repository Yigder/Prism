package com.prism.music.playback

import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.prism.music.PrismApp
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import java.io.File

/**
 * 1.9.2: paused with no blend under way, the crossfade engine looks every five seconds, so everything that could bring a
 * blend must wake it. Each of those in the real service: the engine's own loop is stopped, and the wake is waiting there.
 */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(UnstableApi::class)
class MixWakesTest {
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private var controller: ServiceController<PlaybackService>? = null
    private lateinit var service: PlaybackService
    private lateinit var wakes: Channel<*>

    private fun pass() { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(2) }

    private fun song(id: String) = Song(id, "Title $id", listOf(ArtistRef("Someone")), durationSec = 200)

    private fun engineField(name: String): Any? {
        val mix = PlaybackService::class.java.getDeclaredField("mix").apply { isAccessible = true }.get(service)
        return MixEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.get(mix)
    }

    @Before fun start() {
        File(app.filesDir, "queue.json").delete(); File(app.filesDir, "queue-place.json").delete()
        service = Robolectric.buildService(PlaybackService::class.java).create().also { controller = it }.get()
        pass()
        c.player.attach(service)
        c.queue.source.value = QueueSource(QueueKind.PLAYLIST, "A playlist", originId = LIST)
        service.player.setMediaItems(listOf("a", "b", "c").map { song(it).toMediaItem() }, 0, 0)
        c.transitions.follow(LIST)
        pass()
        (engineField("loop") as Job).cancel()
        wakes = engineField("wakes") as Channel<*>
        settle()
    }

    @After fun tearDown() {
        controller?.let { runCatching { it.destroy() } }; controller = null
        PlaybackServices.running = null
        c.dj.setOn(false)
        c.queue.source.value = QueueSource(QueueKind.OTHER, "")
        pass()
        runBlocking { c.transitions.reset(LIST, "a", "b"); c.settings.editNow { it.clear() } }
    }

    /** Whatever the start still had to say has been said: no wake for a good while. */
    private fun settle() {
        var quiet = 0
        repeat(2_000) {
            pass()
            quiet = if (wakes.tryReceive().isSuccess) 0 else quiet + 1
            if (quiet >= 100) return
        }
        error("the engine is woken all the time")
    }

    private fun woken(by: String, change: () -> Unit) {
        change()
        repeat(2_500) { if (wakes.tryReceive().isSuccess) return; pass() }
        assertTrue("$by didn't wake the engine", false)
    }

    @Test fun playWakesIt() = woken("play") { service.onIsPlayingChanged(true) }

    @Test fun crossfadeTurnedOnWakesIt() = woken("Crossfade") { c.settings.setMix(!c.settings.current.mix.on) }

    @Test fun crossfadesLengthWakesIt() = woken("its length") { c.settings.setMixSeconds(if (c.settings.current.mix.seconds == 9) 8 else 9) }

    @Test fun djModeWakesIt() = woken("DJ mode") { c.dj.setOn(true) }

    @Test fun aSongQueuedWakesIt() = woken("the queue") { service.player.addMediaItem(1, song("d").toMediaItem()) }

    @Test fun anotherSongWakesIt() = woken("another song") { service.player.seekTo(1, 0) }

    @Test fun anotherPlaylistWakesIt() =
        woken("the queue's playlist") { c.queue.source.value = QueueSource(QueueKind.PLAYLIST, "Another", originId = "PLother") }

    @Test fun aSavedTransitionWakesIt() {
        val t = Transition(170_000, 0, 8_000)
        woken("a saved transition") { runBlocking { c.transitions.save(LIST, "a", "b", t) } }
        // And the engine finds it there when it looks.
        assertTrue(c.transitions.cached(LIST, "a", "b") == t)
    }

    private companion object { const val LIST = "PLmine" }
}
