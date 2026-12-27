package desktop.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.withKeyDown
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import desktop.ui.debug.FakePlayer
import desktop.ui.input.LocalGamepadConnected
import desktop.ui.input.PadAction
import desktop.ui.input.PadKeyEvent
import desktop.ui.state.DesktopNavigator
import desktop.ui.state.SearchSections
import desktop.ui.state.SearchSource
import desktop.ui.theme.PrismDesktopTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class DesktopShellUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val emptySearch = SearchSource { SearchSections() }

    /** The box searches as you type, after a short pause: what it finds is waited for. */
    private fun shown(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun sidebarNavigationAndHistoryBackForward() {
        val player = FakePlayer.withDemoQueue()
        val nav = DesktopNavigator()
        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(player = player, searchSource = emptySearch, navigator = nav)
            }
        }

        rule.onNodeWithTag("screen_home").assertIsDisplayed()

        rule.onNodeWithTag("nav_explore").performClick()
        rule.onNodeWithTag("screen_explore").assertIsDisplayed()

        rule.onNodeWithTag("nav_library").performClick()
        rule.onNodeWithTag("screen_library").assertIsDisplayed()

        rule.onNodeWithTag("nav_replay").performClick()
        rule.onNodeWithTag("screen_replay").assertIsDisplayed()

        rule.onNodeWithTag("nav_back").performClick()
        rule.onNodeWithTag("screen_library").assertIsDisplayed()

        rule.onNodeWithTag("nav_forward").performClick()
        rule.onNodeWithTag("screen_replay").assertIsDisplayed()
    }

    @Test
    fun searchBoxNavigatesToSearchAndClickingSongCallsPlayQueue() {
        val player = FakePlayer()
        val songs = listOf(
            Song("s1", "Midnight Signal", listOf(ArtistRef("Aurora Wave")), durationSec = 200),
            Song("s2", "Silver Tide", listOf(ArtistRef("Coastline")), durationSec = 185),
        )
        val fakeSource = SearchSource { _ ->
            SearchSections(
                songs = songs,
                albums = listOf(AlbumItem("a1", "Signal Album", "Album · Aurora Wave", null)),
                artists = listOf(ArtistItem("ar1", "Solar Drift", "Artist", null)),
                playlists = listOf(PlaylistItem("p1", "Night Synth", "Playlist", null)),
            )
        }

        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(player = player, searchSource = fakeSource)
            }
        }

        rule.onNodeWithTag("sidebar_search_input").performClick()
        rule.onNodeWithTag("sidebar_search_input").performTextInput("midnight")
        shown("Midnight Signal")

        rule.onNodeWithTag("screen_search").assertIsDisplayed()
        rule.onNodeWithText("Midnight Signal").assertIsDisplayed()
        rule.onNodeWithText("Signal Album").assertIsDisplayed()

        rule.onNodeWithTag("search_tab_artists").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Solar Drift").assertIsDisplayed()

        rule.onNodeWithTag("search_tab_playlists").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Night Synth").assertIsDisplayed()

        rule.onNodeWithTag("search_tab_songs").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("search_song_s2").performClick()
        rule.waitForIdle()

        assertEquals(1, player.playQueueCalls.size)
        assertEquals(songs, player.playQueueCalls.first().first)
        assertEquals(1, player.playQueueCalls.first().second)
        assertEquals("Silver Tide", player.state.value.current?.title)
        assertTrue(player.state.value.playing)
    }

    @Test
    fun searchShowsLoadingAndErrorStates() {
        val player = FakePlayer()
        val gate = CompletableDeferred<SearchSections>()
        var fail = true
        val source = SearchSource {
            if (fail) {
                gate.await()
                error("Offline")
            } else {
                SearchSections(songs = listOf(Song("ok1", "Recovered Track", listOf(ArtistRef("Prism")), durationSec = 180)))
            }
        }

        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(player = player, searchSource = source)
            }
        }

        rule.onNodeWithTag("sidebar_search_input").performClick()
        rule.onNodeWithTag("sidebar_search_input").performTextInput("test")
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("search_loading").fetchSemanticsNodes().isNotEmpty() }

        gate.complete(SearchSections())
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("search_error").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("search_error").assertIsDisplayed()

        fail = false
        rule.onNodeWithTag("search_retry").performClick()
        shown("Recovered Track")
        rule.onNodeWithText("Recovered Track").assertIsDisplayed()
    }

    @Test
    fun playerBarReflectsPlayerStateAndSeek() {
        val player = FakePlayer.withDemoQueue()
        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(player = player, searchSource = emptySearch)
            }
        }

        rule.onNodeWithTag("player_bar_title", useUnmergedTree = true).assertTextEquals("Neon Harbor")
        rule.onNodeWithTag("player_bar_artist", useUnmergedTree = true).assertTextEquals("Lumen Bay")
        rule.onNodeWithTag("player_bar_position").assertTextEquals("1:24")
        rule.onNodeWithTag("player_bar_duration").assertTextEquals("3:41")
        rule.onNodeWithContentDescription("Play").assertIsDisplayed()

        rule.onNodeWithTag("player_bar_play_pause").performClick()
        rule.waitForIdle()
        assertTrue(player.state.value.playing)
        rule.onNodeWithContentDescription("Pause").assertIsDisplayed()

        // Seek via player state update reflects in position label
        player.seekTo(125_000L)
        rule.waitForIdle()
        rule.onNodeWithTag("player_bar_position").assertTextEquals("2:05")
    }

    @Test
    fun spaceIsIgnoredWhileSearchFieldHasFocus() {
        val player = FakePlayer.withDemoQueue()
        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(player = player, searchSource = emptySearch)
            }
        }

        assertFalse(player.state.value.playing)
        rule.onNodeWithTag("sidebar_search_input").performClick()
        rule.onNodeWithTag("sidebar_search_input").performKeyInput {
            pressKey(Key.Spacebar)
        }
        rule.waitForIdle()

        assertFalse("Space must not toggle playback while search box is focused", player.state.value.playing)
    }

    /** Send both halves of the mapped controller key to the real focus owner. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun tap(action: PadAction) {
        val target = java.awt.Canvas()
        fun send(type: Int) {
            val event = PadKeyEvent(target, type, action)
            rule.onRoot().performKeyPress(KeyEvent(
                Key(event.keyCode), if (type == java.awt.event.KeyEvent.KEY_PRESSED) KeyEventType.KeyDown else KeyEventType.KeyUp,
                isCtrlPressed = event.isControlDown, isShiftPressed = event.isShiftDown, nativeEvent = event,
            ))
        }
        send(java.awt.event.KeyEvent.KEY_PRESSED)
        send(java.awt.event.KeyEvent.KEY_RELEASED)
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test
    fun controllerKeysWorkFromLaunchAndAfterChangingPages() {
        val player = FakePlayer.withDemoQueue()
        val nav = DesktopNavigator()
        rule.setContent {
            CompositionLocalProvider(LocalGamepadConnected provides true) {
                PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = emptySearch, navigator = nav) }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        tap(PadAction.DOWN)
        rule.onNodeWithTag("nav_home").assertIsFocused()
        tap(PadAction.DOWN)
        rule.onNodeWithTag("nav_library").assertIsFocused()
        tap(PadAction.ACCEPT)
        rule.onNodeWithTag("screen_library").assertIsDisplayed()
        rule.onRoot().performKeyInput { pressKey(Key.Escape) }
        rule.onNodeWithTag("screen_library").assertIsDisplayed()
        tap(PadAction.BACK)
        rule.onNodeWithTag("screen_home").assertIsDisplayed()
        rule.onNodeWithTag("sidebar_search_input").performClick()
        rule.onRoot().performKeyInput {
            pressKey(Key.Spacebar)
            withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) }
        }
        assertFalse(player.state.value.playing)
        assertTrue(player.seeks.isEmpty())
        tap(PadAction.SEEK_FORWARD)
        assertEquals(94_000L, player.positionNow())
        tap(PadAction.PLAY)
        assertTrue(player.state.value.playing)
    }

    @Test
    fun gamepadTogglesNowPlayingAndStartsOnPlayPause() {
        val player = FakePlayer.withDemoQueue()
        var connected by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalGamepadConnected provides connected) {
                PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = emptySearch) }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("gamepad_hints").assertDoesNotExist()
        rule.runOnIdle { connected = true }
        rule.onNodeWithText("R3").assertIsDisplayed()
        tap(PadAction.PLAYER)
        rule.onNodeWithTag("full_player_play_pause").assertIsFocused()
        tap(PadAction.ACCEPT)
        assertTrue(player.state.value.playing)
        tap(PadAction.RIGHT)
        rule.onNodeWithTag("full_player_next").assertIsFocused()
        tap(PadAction.ACCEPT)
        assertEquals(1, player.state.value.index)
        tap(PadAction.PLAYER)
        rule.onNodeWithTag("screen_home").assertIsDisplayed()
        assertTrue(player.state.value.playing)
        tap(PadAction.PLAYER)
        tap(PadAction.SEARCH)
        rule.onNodeWithTag("sidebar_search_input").assertIsFocused()
        rule.onNodeWithTag("sidebar_search_input").performTextInput("music")
        tap(PadAction.PLAYER)
        rule.onNodeWithTag("full_player_view").assertIsDisplayed()
        tap(PadAction.BACK)
        rule.onNodeWithTag("screen_search").assertIsDisplayed()
        rule.onNodeWithTag("sidebar_search_input").assertIsFocused()
        rule.runOnIdle { connected = false }
        rule.onNodeWithTag("gamepad_hints").assertDoesNotExist()
        rule.onNodeWithTag("sidebar_search_input").assertIsFocused()
    }

    @Test
    fun seekShortcutsWorkWhileBrowsingAndStayInsideTheSong() {
        val player = FakePlayer.withDemoQueue()
        rule.setContent {
            CompositionLocalProvider(LocalGamepadConnected provides true) {
                PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = emptySearch) }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        tap(PadAction.SEEK_FORWARD)
        assertEquals(94_000L, player.positionNow())
        tap(PadAction.SEEK_BACK)
        assertEquals(84_000L, player.positionNow())
        player.seekTo(500L)
        tap(PadAction.SEEK_BACK)
        assertEquals(0L, player.positionNow())
        player.seekTo(220_000L)
        tap(PadAction.SEEK_FORWARD)
        assertEquals(221_000L, player.positionNow())
        assertFalse(player.state.value.playing)
        player.playQueue(listOf(Song("live", "Live", isLive = true)), 0)
        tap(PadAction.SEEK_FORWARD)
        assertEquals(0L, player.positionNow())
    }

    @Test
    fun queueReorderRemoveAndClickToPlay() {
        val player = FakePlayer.withDemoQueue()
        rule.setContent {
            // Songs already played move only with Player → In the queue → "Move songs you've played" (the phone's rule).
            PrismDesktopTheme(settings = com.prism.music.data.prefs.AppSettings().let { it.copy(themeMode = com.prism.music.data.prefs.ThemeMode.LIGHT, view = it.view.copy(queuePlayedMoves = true)) }) {
                PrismDesktopShell(
                    player = player,
                    searchSource = emptySearch,
                    initialFullPlayerOpen = true,
                )
            }
        }

        rule.onNodeWithTag("full_player_view").assertIsDisplayed()
        assertEquals("Neon Harbor", player.state.value.queue[0].title)
        assertEquals("Paper Moons", player.state.value.queue[1].title)

        // Click third item to play it
        rule.onNodeWithTag("queue_item_2").performClick()
        rule.waitForIdle()
        assertEquals(2, player.state.value.index)
        assertEquals("Slow Static", player.state.value.current?.title)

        // Drag first item down past the second item to reorder
        rule.onNodeWithTag("queue_drag_0", useUnmergedTree = true).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 130f, durationMillis = 150)
        }
        rule.waitForIdle()
        assertEquals("Paper Moons", player.state.value.queue[0].title)

        // Remove item at index 0
        val countBefore = player.state.value.queue.size
        rule.onNodeWithTag("queue_remove_0").performClick()
        rule.waitForIdle()
        assertEquals(countBefore - 1, player.state.value.queue.size)
        assertTrue(player.state.value.queue.none { it.title == "Paper Moons" })
    }

    @Test
    fun miniPlayerToggleViaButtonAndShortcut() {
        val player = FakePlayer.withDemoQueue()
        var miniOpen by mutableStateOf(false)
        rule.setContent {
            PrismDesktopTheme {
                PrismDesktopShell(
                    player = player,
                    searchSource = emptySearch,
                    onToggleMiniPlayer = { miniOpen = !miniOpen },
                )
            }
        }

        assertFalse(miniOpen)
        rule.onNodeWithTag("title_mini_player").performClick()
        rule.waitForIdle()
        assertTrue(miniOpen)

        // Toggle back off with Ctrl+M
        rule.onNodeWithTag("sidebar_search_input").performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.M)
            }
        }
        rule.waitForIdle()
        assertFalse(miniOpen)
    }

    /** W4 (1.9.0 check): `prism://play?list=` opened the playlist but never played it; `playlist?list=` only opens it. */
    @Test
    fun aPlayLinkOpensThePlaylistAndPlaysIt() {
        val player = FakePlayer()
        val songs = listOf(Song("p1", "First of It", listOf(ArtistRef("Nobody Real"))), Song("p2", "Second of It", listOf(ArtistRef("Nobody Real"))))
        val source = object : desktop.data.MusicSource by desktop.data.EmptyMusicSource {
            override suspend fun playlist(id: String) = com.prism.music.data.model.CollectionPage(
                id, com.prism.music.data.model.CollectionKind.PLAYLIST, "Made-up list", "", thumbnail = null, songs = songs,
            )
        }
        val links = kotlinx.coroutines.flow.MutableSharedFlow<List<String>>(replay = 1)
        val nav = DesktopNavigator()
        rule.setContent {
            PrismDesktopTheme { PrismDesktopShell(player = player, searchSource = emptySearch, navigator = nav, musicSource = source, incomingArgs = links) }
        }
        links.tryEmit(listOf("https://music.youtube.com/playlist?list=PLmade"))
        rule.waitForIdle()
        assertEquals(desktop.ui.state.Route.PlaylistPage("PLmade"), nav.current)
        assertEquals("a page link only opens the page", 0, player.playQueueCalls.size)

        links.tryEmit(listOf("prism://play?list=PLother"))
        rule.waitUntil(5_000) { player.playQueueCalls.isNotEmpty() }
        assertEquals(desktop.ui.state.Route.PlaylistPage("PLother"), nav.current)
        assertEquals(songs, player.playQueueCalls.single().first)
        assertEquals(0, player.playQueueCalls.single().second)
    }
}
