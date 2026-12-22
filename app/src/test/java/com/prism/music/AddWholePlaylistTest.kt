package com.prism.music

import android.app.Application
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.songCount
import com.prism.music.ui.components.Playable
import com.prism.music.ui.components.songsOrSay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** uishareda-B10: "Add to playlist" reads the whole of a long playlist, and says so when some of it couldn't be read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AddWholePlaylistTest {
    private val net = FakeAccountNet()
    private val made = lazy { TestHooks.network = net.interceptor; AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private val app = RuntimeEnvironment.getApplication()

    @After fun close() { TestHooks.network = null; made.closeAfterTest() }

    private val target = Playable.Of(PlaylistItem("PLmadeup", "Long one", "Someone", null))
    private fun ids(from: Int) = (from until from + 600).map { "s%010d".format(it) }

    /** Three pages of 600 songs; [lastPage]: whether the third one answers. */
    private fun playlist(lastPage: Boolean) {
        net.answer = { endpoint, body, _ ->
            when {
                endpoint != "browse" -> null
                "second" in body -> 200 to FakeAccountNet.moreSongs(ids(600), "third")
                "third" in body -> if (lastPage) 200 to FakeAccountNet.moreSongs(ids(1200)) else null
                else -> 200 to FakeAccountNet.songs(ids(0), "second")
            }
        }
    }

    private fun add() = runBlocking { songsOrSay(c, app, target, "Long one", all = true)!!.first }

    @Test fun addingTakesTheWholePlaylist() {
        playlist(lastPage = true)
        assertEquals(1800, add().size)
        assertEquals(null, ShadowToast.getTextOfLatestToast()?.takeIf { "Not all" in it })
    }

    @Test fun aPlaylistThatCouldntBeReadToItsEndSaysSo() {
        playlist(lastPage = false)
        assertEquals(1200, add().size)
        assertEquals(tr(R.string.list_cut_at, "Long one", songCount(1200)), ShadowToast.getTextOfLatestToast())
    }
}
