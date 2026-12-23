package com.prism.music

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.local.LocalLossless
import com.prism.music.data.local.LocalMusic
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.data.prefs.LocalSection
import com.prism.music.ui.screens.LocalMusicScreen
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 1.9.2 F7: opening folders in Local files and playing from one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-mdpi", application = Application::class)
class LocalFoldersSectionTest : WidePagesHarness() {
    private fun track(id: Int, title: String, folder: String) = LocalMusic.Track(
        song = song("${Song.LOCAL_PREFIX}$id", title), uri = Uri.parse("content://media/external/audio/media/$id"), albumId = id.toLong(),
        trackNumber = 0, year = 0, addedAt = id.toLong(), mime = "audio/mpeg", size = 1, folder = folder,
    )

    @Test fun openAFolderAndPlayFromIt() {
        val player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()
        c.player.testPlayer = player
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(LocalLossless.permission)
        c.localMusic.setTracksForTest(listOf(track(1, "Loose one", "Books/"), track(2, "Chapter one", "Books/Tales/"), track(3, "Elsewhere", "Music/")))
        show(LayoutChoice.AUTOMATIC, AppSettings(localSections = listOf(LocalSection.FOLDERS))) { LocalMusicScreen(0.dp) }
        waitForText("Books")
        compose.onNode(hasText("Books")).performClick()
        waitForText("Tales")
        waitForText("Loose one")
        compose.onNode(hasText("Tales")).performClick()
        waitForText("Chapter one")
        compose.onNode(hasText("Chapter one")).performClick()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        c.player.refreshForTest()
        assertEquals("${Song.LOCAL_PREFIX}2", c.player.currentSong.value?.id)
        c.player.testPlayer = null
        player.release()
    }
}
