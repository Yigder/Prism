package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.localFileFailure
import com.prism.music.ui.tv.TvProgress
import com.prism.music.ui.tv.TvProgressLine
import com.prism.music.ui.tv.TvSettingAction
import com.prism.music.ui.tv.TvTheme
import com.prism.music.ui.tv.tvChoices
import com.prism.music.ui.tv.tvSleepChoices
import com.prism.music.ui.tv.tvSleepLeft
import com.prism.music.ui.tv.tvSleepPicked
import com.prism.music.ui.tv.tvSleepRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.FileNotFoundException
import java.io.IOException

/** What the second TV check of 1.9.2 found: the running sleep timer's choice, a file that can't be opened, the bar right to left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = android.app.Application::class)
class TvSecondCheckTest {
    @get:Rule val compose = createComposeRule()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val player get() = made.value.player

    @After fun close() = made.closeAfterTest()

    private fun shown() = tvSleepLeft(player).let { left -> tvChoices(tvSleepPicked(player, left), tvSleepChoices(player, left)) }

    /** One choice is always the one in use, and OK on it straight away changes nothing: the timer runs on. */
    @Test fun aRunningTimerIsItsOwnChoiceAndIsKept() {
        assertEquals(listOf("Off"), shown().filter { it.inUse }.map { it.label })
        assertEquals("nothing extra while it is off", 6, shown().size)

        player.setSleepTimer(15)
        val at = player.sleepAt.value
        val running = shown().single { it.inUse }
        assertEquals(running, shown().first())
        assertTrue(running.label, "15" in running.label)
        running.onClick()
        assertEquals(at, player.sleepAt.value)
        val row = tvSleepRow(player, "x").action as TvSettingAction.Choose
        assertEquals("Settings' row too", row.options.first().first, row.picked)

        shown().single { it.label == "Off" }.onClick()
        assertEquals(0L, player.sleepAt.value)
        assertEquals("Off", shown().single { it.inUse }.label)

        player.setSleepEndOfSong(true)
        assertEquals("End of song", shown().single { it.inUse }.label)
        assertEquals(6, shown().size)
        player.setSleepEndOfSong(false)
    }

    @Test fun aFileThatCannotBeOpenedSaysSoInPlainWords() {
        val file = Song(Song.LOCAL_PREFIX + "content://media/external/audio/media/42", "A file")
        val refused = RuntimeException("Source error", IOException("open", SecurityException("com.prism.music has no access to content://media/42")))
        assertEquals("Its file can't be opened any more", localFileFailure(file, refused))
        assertEquals("Its file can't be opened any more", localFileFailure(file, IOException(FileNotFoundException("/x"))))
        assertNull("a file that opens but won't play keeps its own reason", localFileFailure(file, IOException("bad data")))
        assertNull("a song from YouTube Music", localFileFailure(Song("abc", "A song"), refused))
        assertNull(localFileFailure(null, refused))
    }

    @Test fun theSongsBarRunsLeftToRightInArabicAndATransferDoesNot() {
        compose.setContent {
            TvTheme(AppSettings()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    androidx.compose.foundation.layout.Column {
                        Box { TvProgress(0.4f, "1:04", "3:00", Modifier.width(400.dp)) }
                        Box { TvProgressLine(0.4f, "4 MB", "9 MB", Modifier.width(400.dp)) }
                    }
                }
            }
        }
        fun left(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().left
        assertTrue("played, then the length", left("1:04") < left("3:00"))
        assertTrue("mirrored", left("4 MB") > left("9 MB"))
    }
}
