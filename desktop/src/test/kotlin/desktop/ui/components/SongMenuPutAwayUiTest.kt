package desktop.ui.components

import android.content.FilePrefsContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.Exclusions
import com.prism.music.data.model.AlbumRef
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import desktop.foryou.PutAway
import desktop.ui.theme.PrismDesktopTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The song menu's Start radio, Go to artist and album, Not for me and Not now (PC2), as the phone's. */
@OptIn(ExperimentalTestApi::class)
class SongMenuPutAwayUiTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val one = Song("abcdefghij1", "Made-up One", listOf(ArtistRef("Lumen Bay", "UC1")), AlbumRef("Made-up Album", "alb1"), 200)
    private val two = one.copy(artists = listOf(ArtistRef("Lumen Bay", "UC1"), ArtistRef("Harbor Kid", "UC2")))
    private val bare = one.copy(artists = listOf(ArtistRef("Lumen Bay")), album = null)

    private val radios = mutableListOf<String>()
    private val artists = mutableListOf<String>()
    private val albums = mutableListOf<String>()
    private val liked = mutableListOf<String>()
    private val notes = mutableListOf<Pair<String, () -> Unit>>()
    private var open by mutableStateOf(true)

    private val context by lazy { FilePrefsContext(tmp.newFolder()) }
    private val putAway by lazy { PutAway(context) }

    private fun actions(likedIds: Set<String> = emptySet()) = SongActions(
        enabled = true, likedIds = likedIds, onStartRadio = { radios += it.id }, onOpenArtist = { artists += it.name },
        onOpenAlbum = { albums += it.id!! }, onToggleLike = { liked += it.id }, putAway = putAway, onUndo = { t, u -> notes += t to u },
    )

    private fun show(song: Song, actions: SongActions = actions()) {
        rule.setContent {
            PrismDesktopTheme(settings = AppSettings(), systemDark = false) {
                SongMenuButton(song, actions, expanded = open, onExpandedChange = { open = it })
            }
        }
        rule.waitForIdle()
    }

    private fun has(tag: String, shown: Boolean = true) = rule.onAllNodesWithTag("song_menu_$tag").assertCountEquals(if (shown) 1 else 0)

    private val new = listOf("radio", "album", "artist", "not_for_me", "not_now", "artist_not_now")

    /** Picks a row and opens the menu again for the next one. */
    private fun pick(tag: String) {
        rule.onNodeWithTag("song_menu_$tag").performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun reopen() { open = true; rule.waitForIdle() }

    @Test fun aSongWithEverythingShowsEveryRow() {
        show(one)
        new.forEach { has(it) }
    }

    @Test fun aSongWithoutIdsHasNoGoToRows() {
        show(bare)
        listOf("album", "artist").forEach { has(it, false) }
        listOf("radio", "not_for_me", "not_now", "artist_not_now").forEach { has(it) }
    }

    @Test fun aLocalFileHasNoRadioOrGoTo() {
        show(one.copy(id = "local:5"))
        listOf("radio", "album", "artist").forEach { has(it, false) }
        listOf("not_for_me", "not_now", "artist_not_now").forEach { has(it) }
    }

    @Test fun anEpisodeHasNoRadioOrPutAway() {
        show(one.copy(isEpisode = true, album = null))
        listOf("radio", "not_for_me", "not_now", "artist_not_now").forEach { has(it, false) }
    }

    @Test fun withoutADatabaseNothingThatWouldDoNothingIsOffered() {
        show(one, SongActions(enabled = true))
        new.forEach { has(it, false) }
    }

    @Test fun radioAlbumAndArtistActOnceAndCloseTheMenu() {
        show(one)
        for (tag in listOf("radio", "album", "artist")) {
            pick(tag)
            assertFalse(tag, open)
            reopen()
        }
        assertEquals(listOf(one.id), radios)
        assertEquals(listOf("alb1"), albums)
        assertEquals(listOf("Lumen Bay"), artists)
    }

    @Test fun severalArtistsAskWhichOne() {
        show(two)
        pick("artist")
        assertFalse(open)
        rule.onNodeWithTag("song_menu_which_artist_1").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Harbor Kid"), artists)
        rule.onAllNodesWithTag("song_menu_which_artist").assertCountEquals(0)
    }

    @Test fun notForMeAndItsUndoPutBackTheLikeAndNotNow() {
        val told = mutableListOf<Boolean>()
        putAway.onDisliked = { _, on -> told += on }
        putAway.exclusions.setSongNotNow(Excluded(one.id, one.title), true)
        show(one, actions(likedIds = setOf(one.id)))
        pick("not_for_me")
        assertFalse(open)
        assertEquals(setOf(one.id), putAway.dislikedIds())
        assertFalse("it replaces Not now", putAway.exclusions.isSongNotNow(one.id))
        assertEquals(listOf(true), told)
        assertEquals("Made-up One · Lumen Bay", putAway.nameOf(one.id))
        notes.single().second()
        assertTrue(putAway.dislikedIds().isEmpty())
        assertTrue(putAway.exclusions.isSongNotNow(one.id))
        assertEquals(listOf(one.id), liked)
        assertEquals(listOf(true, false), told)
    }

    @Test fun notForMeAgainTakesItBack() {
        putAway.setDisliked(one, true)
        show(one)
        pick("not_for_me")
        assertTrue(putAway.dislikedIds().isEmpty())
        assertTrue(notes.isEmpty())
    }

    @Test fun notNowIsKeptAsThePhoneKeepsItAndUndoTakesItBack() {
        putAway.setDisliked(one, true)
        show(one)
        pick("not_now")
        assertFalse(open)
        // Another reader of the same file, as sync and the mixes are.
        val kept = Exclusions(context).notNowSongs.value.single()
        assertEquals(one.id, kept.id)
        assertEquals("Made-up One · Lumen Bay", kept.name)
        assertTrue(kept.until > System.currentTimeMillis() + 29 * 86_400_000L)
        assertTrue("Not now replaces Not for me", putAway.dislikedIds().isEmpty())
        notes.single().second()
        assertFalse(putAway.exclusions.isSongNotNow(one.id))
        assertEquals(setOf(one.id), putAway.dislikedIds())
    }

    @Test fun theArtistCanBeLeftOutToo() {
        putAway.exclusions.setArtist(Excluded("UC1", "Lumen Bay"), true)
        show(one)
        pick("artist_not_now")
        assertTrue(putAway.exclusions.isArtistNotNow("UC1", "Lumen Bay"))
        assertFalse(putAway.exclusions.isArtistExcluded("UC1", "Lumen Bay"))
        assertTrue(putAway.exclusions.blocks(one))
        notes.single().second()
        assertFalse(putAway.exclusions.isArtistNotNow("UC1", "Lumen Bay"))
        assertTrue("back to Don't play this artist", putAway.exclusions.isArtistExcluded("UC1", "Lumen Bay"))
        reopen()
        pick("artist_not_now")
        reopen()
        pick("artist_not_now")
        assertFalse("the row takes it back while it's on", putAway.exclusions.isArtistNotNow("UC1", "Lumen Bay"))
    }

    @Test fun theKeyboardPicksARowAndEscapeCloses() {
        show(one)
        rule.onNodeWithTag("song_menu_radio").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("song_menu_radio").performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf(one.id), radios)
        assertFalse(open)
        reopen()
        rule.onNodeWithTag("song_menu_not_now").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithTag("song_menu_not_now").performKeyInput { pressKey(Key.Escape) }
        rule.waitForIdle()
        assertFalse(open)
        assertTrue(notes.isEmpty())
    }

    @Test fun inASmallWindowTheMenuScrolls() = runDesktopComposeUiTest(640, 500) {
        val actions = actions()
        setContent {
            PrismDesktopTheme(settings = AppSettings(), systemDark = false) {
                SongMenuButton(two, actions, expanded = true, onExpandedChange = {})
            }
        }
        waitForIdle()
        onNodeWithTag("song_menu_artist_not_now").performScrollTo().assertIsDisplayed()
        onNodeWithTag("song_menu_play_next").performScrollTo().assertIsDisplayed()
    }
}
