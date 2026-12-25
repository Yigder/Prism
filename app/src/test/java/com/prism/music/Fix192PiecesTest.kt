package com.prism.music

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import com.prism.music.connect.phoneLabel
import com.prism.music.data.model.Song
import com.prism.music.data.model.SongItem
import com.prism.music.playback.MainThreadWatch
import com.prism.music.ui.screens.monthBarLabel
import com.prism.music.ui.screens.monthBarsFit
import com.prism.music.ui.screens.oneFullStop
import com.prism.music.ui.screens.prismDeleteWords
import com.prism.music.ui.screens.speedDialTiles
import com.prism.music.ui.screens.storyFile
import com.prism.music.ui.theme.LocalContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/** 1.9.2's small old faults on the phone: the pieces behind them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Fix192PiecesTest {
    @get:org.junit.Rule val compose = createComposeRule()
    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    @org.junit.After fun close() { if (made.isInitialized()) made.closeAfterTest() }

    @Test fun aBarsNumberDropsItsUnitWhereItWouldTouchTheNext() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("8", monthBarLabel(8 * 3_600_000L, hours = true, unit = false))
            assertEquals("<1", monthBarLabel(20_000, hours = true, unit = false))
        } finally { Locale.setDefault(before) }
        assertTrue(monthBarsFit(widest = 30, bar = 28f, gap = 6f))
        assertFalse(monthBarsFit(widest = 34, bar = 28f, gap = 6f))
    }

    @Test fun anAbbreviationEndsASentenceWithOneFullStop() {
        assertEquals("mit 37 Min.", oneFullStop("mit 37 Min.."))
        assertEquals("Wait...", oneFullStop("Wait..."))
        assertEquals("37 min.", oneFullStop("37 min."))
    }

    @Test fun noStackSamplesWhileThePhoneRunsLate() {
        val late = MainThreadWatch.LateGuard()
        late.slept(askedMs = 16, tookMs = 30, now = 1_000)
        assertFalse(late.runsLate(1_000))
        late.slept(askedMs = 16, tookMs = 400, now = 2_000)
        assertTrue(late.runsLate(2_000))
        assertTrue(late.runsLate(4_900))
        assertFalse(late.runsLate(5_100))
    }

    @Test fun aLoadingTileAnOlderVersionLeftIsLeftOut() {
        val stuck = SongItem(Song("stuck", "Loading…", emptyList()))
        val fine = SongItem(Song("ok", "Halo", emptyList()))
        val tiles = speedDialTiles(listOf(stuck, fine), emptyList(), emptyList(), false, false, emptySet(), 3, standIn = "Loading…")
        assertEquals(listOf("ok"), tiles.map { it.id })
    }

    @Test fun thePhoneGoesByItsAndroidName() {
        assertEquals("Sam's Galaxy A16", phoneLabel("Sam", "Galaxy A16", "SM-A165F"))
        assertEquals("Sam's phone", phoneLabel("Sam", "Sam's phone", "SM-A165F"))
        assertEquals("Pocket Sam", phoneLabel("Sam", "Pocket Sam", "SM-A165F"))
        // A short name inside another word isn't the owner's name.
        assertEquals("Al's Galaxy A16", phoneLabel("Al", "Galaxy A16", "SM-A165F"))
        assertEquals("Galaxy A16", phoneLabel("", "Galaxy A16", "SM-A165F"))
        assertEquals("Sam's SM-A165F", phoneLabel("Sam", " ", "SM-A165F"))
    }

    /** A playlist deleted here goes from a computer it syncs with too, and the question says so. */
    @Test fun deletingAPlaylistNamesTheSyncedComputer() {
        val words = mutableStateOf("")
        compose.setContent {
            CompositionLocalProvider(LocalContainer provides c) { words.value = prismDeleteWords("Mix") }
        }
        compose.waitForIdle()
        assertEquals(c.app.getString(R.string.will_be_deleted_from_this_phone, "Mix"), words.value)
        c.handoff.savePairing("pc-1", "PC", "ab".repeat(32))
        c.handoff.syncSetup.paired(com.prism.music.sync.control.SyncPeer("pc-1", "PC"))
        compose.waitForIdle()
        assertEquals(c.app.getString(R.string.will_be_deleted_from_synced, "Mix"), words.value)
    }

    @Test fun theStoryPlaysAPhonesOwnSongFromItsFile() {
        assertEquals(c.localMusic.uriFor(Song.LOCAL_PREFIX + "7"), storyFile(c, Song.LOCAL_PREFIX + "7"))
        assertNull(storyFile(c, "dQw4w9WgXcQ"))
    }
}
