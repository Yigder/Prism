package com.prism.music

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.BringOver
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.Exclusions
import com.prism.music.data.looks.UndoNote
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.sync.PrefsKinds
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.components.SongActionsSheet
import com.prism.music.ui.screens.ArtistNotNowItem
import com.prism.music.ui.screens.ExclusionsScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * "Not now (30 days)" on a song or artist: out of Prism's picks until its date, never out of the taste, carried by sync
 * and backups, undone from the menu and from Exclusions. PNGs of the menu and the list go to app/build/not-now/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp-xhdpi", application = android.app.Application::class)
class NotNowTest {
    @get:Rule val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val made = lazy { AppContainer(app) }
    private val container by made
    @org.junit.After fun close() = made.closeAfterTest()

    private val day = 86_400_000L
    private var now = 1_800_000_000_000L
    private val song = Song(id = "dQw4w9WgXcQ", title = "A song", artists = listOf(ArtistRef(name = "An artist", id = "UC1")), album = null, durationSec = 200, thumbnail = null)
    private val entry = Excluded(song.id, "A song · An artist")
    private val artist = Excluded("UC1", "An artist")

    private fun exclusions(): Exclusions {
        app.getSharedPreferences("exclusions", Context.MODE_PRIVATE).edit().clear().commit()
        return Exclusions(app).also { it.clock = { now } }
    }

    @Test fun aSongOrArtistComesBackAfterThirtyDaysAndKeepsCountingForTaste() {
        for (byArtist in listOf(false, true)) {
            val ex = exclusions()
            val start = now
            if (byArtist) ex.setArtistNotNow(artist, true) else ex.setSongNotNow(entry, true)
            val stored = (ex.notNowSongs.value + ex.notNowArtists.value).single()
            assertEquals(30, ex.daysLeft(stored))
            now = start + 29 * day
            assertTrue("day 29", ex.blocks(song))
            assertEquals(1, ex.daysLeft(stored))
            assertFalse("never out of the taste", ex.outOfTaste(song, "PL1"))
            assertFalse(ex.blocksByChoice(song))
            now = start + 30 * day
            assertFalse("day 30", ex.blocks(song))
            now = start + 31 * day
            assertFalse("day 31", ex.blocks(song))
            assertEquals(0, ex.daysLeft(stored))
            // A clock set back a little keeps it; set back a long way, it doesn't last forever.
            now = start - day
            assertTrue(ex.blocks(song))
            assertEquals(30, ex.daysLeft(stored))
            now = start - 400 * day
            assertFalse(ex.blocks(song))
            now = start
        }
    }

    @Test fun forGoodAndNotNowReplaceEachOther() {
        val ex = exclusions()
        ex.setArtist(artist, true)
        ex.setArtistNotNow(artist, true)
        assertTrue(ex.artists.value.isEmpty())
        ex.setArtist(artist, true)
        assertTrue(ex.notNowArtists.value.isEmpty())

        val library = container.library
        library.setDisliked(song, true)
        val undo = library.setSongNotNow(song)
        assertFalse(library.isDisliked(song.id))
        assertTrue(container.exclusions.isSongNotNow(song.id))
        assertEquals(setOf(song.id), library.leftOut())
        undo()
        assertTrue("Undo puts Not for me back", library.isDisliked(song.id))
        assertFalse(container.exclusions.isSongNotNow(song.id))
        library.setDisliked(song, false)
        library.setSongNotNow(song)
        library.setDisliked(song, true)
        assertFalse(container.exclusions.isSongNotNow(song.id))
        library.setDisliked(song, false)
    }

    @Test fun oldListsStillMeanForGoodAndSyncAndBackupsCarryTheDate() {
        val prefs = app.getSharedPreferences("exclusions", Context.MODE_PRIVATE)
        val old = """[{"id":"UC9","name":"Old one"}]"""
        prefs.edit().clear().putString("artists", old).commit()
        val ex = Exclusions(app).also { it.clock = { now } }
        assertTrue(ex.isArtistExcluded("UC9", null))
        ex.setArtist(Excluded("UC8", "Another"), true)
        assertFalse("for-good entries are written as before", prefs.getString("artists", "")!!.contains("until"))
        ex.setSongNotNow(entry, true)
        ex.setArtistNotNow(artist, true)

        // Sync: this device's items, applied on another.
        val items = PrefsKinds.Exclusions({ prefs }).read()
        val other = app.getSharedPreferences("other-device", Context.MODE_PRIVATE)
        PrefsKinds.Exclusions({ other }).applyIncoming(items)
        assertEquals(items, PrefsKinds.Exclusions({ other }).read())
        for (key in listOf("artists", "not_now_songs", "not_now_artists")) assertEquals(prefs.getString(key, null), other.getString(key, null))

        // Bringing one device's saved file onto another: the later date wins, nothing else is lost.
        val theirs = prefs.all.mapValues { BringOver.encode(it.value)!! }
        val earlier = """[{"id":"${song.id}","name":"A song","until":${now + day}}]"""
        val joined = BringOver.mergePrefs("exclusions", mapOf("not_now_songs" to earlier), theirs)
        fun read(text: String) = Json.decodeFromString(ListSerializer(Excluded.serializer()), text)
        for (key in listOf("not_now_songs", "not_now_artists")) assertEquals(read(prefs.getString(key, null)!!), read(joined[key]!!.removePrefix("s:")))

        // And the whole file read afresh (a restored backup) keeps the dates.
        val again = Exclusions(app).also { it.clock = { now + 29 * day } }
        assertTrue(again.blocks(song))
        again.clock = { now + 31 * day }
        assertFalse(again.blocks(song))
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            CompositionLocalProvider(LocalContainer provides container, LocalNavigator provides nav) {
                PrismTheme(AppSettings(), artworkColor = null) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() } }
            }
        }
        compose.waitForIdle()
    }

    /** The top window drawn to a PNG (a bottom sheet is a dialog, which captureToImage leaves blank here). */
    private fun picture(name: String) {
        compose.mainClock.advanceTimeBy(2_000)
        val bitmap = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let { view ->
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> compose.runOnUiThread { view.draw(android.graphics.Canvas(b)) } }
        } ?: compose.onNode(isRoot()).captureToImage().asAndroidBitmap()
        File("build/not-now").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun theSongsMenuLeavesItOutForNowAndUndoBringsItBack() {
        val notes = ArrayList<UndoNote>()
        CoroutineScope(Dispatchers.Unconfined).launch { container.looks.notes.collect { notes += it } }
        val open = mutableStateOf(true)
        show { if (open.value) SongActionsSheet(song) { open.value = false } }
        compose.onNodeWithText("Not for me", useUnmergedTree = true).assertExists()
        picture("song-menu")
        compose.onNodeWithText("Not now (30 days)", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(container.exclusions.isSongNotNow(song.id))
        assertEquals("Left out for 30 days", notes.single().label)
        notes.single().undo!!.invoke()
        assertFalse(container.exclusions.isSongNotNow(song.id))
    }

    @Test fun theArtistMenuItemDoesTheSameAndRestoresForGood() {
        val notes = ArrayList<UndoNote>()
        CoroutineScope(Dispatchers.Unconfined).launch { container.looks.notes.collect { notes += it } }
        container.exclusions.setArtist(artist, true)
        show { androidx.compose.foundation.layout.Column { ArtistNotNowItem(artist) {} } }
        compose.onNodeWithText("Not now (30 days)", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(container.exclusions.isArtistNotNow("UC1", null))
        assertFalse(container.exclusions.isArtistExcluded("UC1", null))
        compose.onNodeWithText("Recommend again", useUnmergedTree = true).assertExists()
        notes.single().undo!!.invoke()
        assertFalse(container.exclusions.isArtistNotNow("UC1", null))
        assertTrue(container.exclusions.isArtistExcluded("UC1", null))
    }

    @Test fun exclusionsListsThemWithTheDaysLeft() {
        container.exclusions.setSongNotNow(entry.copy(until = System.currentTimeMillis() + 12 * day - 60_000), true)
        container.exclusions.setArtistNotNow(artist, true)
        show { ExclusionsScreen(0.dp) }
        compose.onNodeWithText("12 days left", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("30 days left", useUnmergedTree = true).assertExists()
        picture("exclusions")
    }
}
