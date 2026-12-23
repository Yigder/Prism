package com.prism.music

import com.prism.music.data.model.Song
import com.prism.music.playback.AudioDiagnostics
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** #870: a download nobody tapped for says in the diagnostics log which rule started it and how many, one line a batch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutomaticDownloadLogTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val made = lazy { AppContainer(app) }
    private val c by made
    private val log get() = File(app.filesDir, "diagnostics/audio.log")

    @Before fun on() {
        AudioDiagnostics.init(app)
        AudioDiagnostics.setEnabled(true) { "test" }
        AudioDiagnostics.clear { "test" }
    }

    @After fun off() {
        AudioDiagnostics.setEnabled(false) { "" }
        made.closeAfterTest()
    }

    private fun lines() = if (log.exists()) log.readText().lines().filter { "automatic, " in it }.map { it.substringAfter("automatic, ") } else emptyList()

    private fun waitFor(line: String) {
        val until = System.currentTimeMillis() + 15_000
        while (line !in lines()) {
            check(System.currentTimeMillis() < until) { "no \"$line\" in ${lines()}" }
            Thread.sleep(20)
        }
    }

    private fun songs(vararg ids: String) = ids.map { Song(it, "Title $it") }

    @Test fun likesAndAKeptPlaylistLogOneLineABatch() = runBlocking {
        c.settings.editNow { it.clear() }
        c.library.setLiked(songs("likedA", "likedB", "likedC"), true)
        waitFor("liked songs: 3 songs")
        c.library.setLiked(songs("likedD").single(), true)
        waitFor("liked song: 1 song")
        c.downloads.downloadAll(songs("restoredA", "restoredB"), rule = "restored backup")
        waitFor("restored backup: 2 songs")
        c.downloads.noteAutomatic("playlist kept downloaded", emptyList())
        assertEquals(listOf("liked songs: 3 songs", "liked song: 1 song", "restored backup: 2 songs"), lines())
        assertTrue(lines().none { "Title" in it || "liked" + "A" in it })
    }
}
