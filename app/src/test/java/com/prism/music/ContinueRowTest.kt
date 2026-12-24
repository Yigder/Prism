package com.prism.music

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.ContinuePlaces
import com.prism.music.data.ContinueRow
import com.prism.music.data.EpisodeProgress
import com.prism.music.data.HistoryPause
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.HomeSections
import com.prism.music.data.prefs.SectionStyle
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.Routes
import com.prism.music.ui.components.LocalFrosted
import com.prism.music.ui.screens.HomeScreen
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2 R4: Home's Continue row. Where a list was left (finished, changed and deleted lists), what counts as left
 * half-way, the row's offer to a Home from before, a new install, and the row itself on Home, offline.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp-xhdpi", application = android.app.Application::class)
class ContinueRowTest : HomePagesHarness() {

    private val app get() = RuntimeEnvironment.getApplication()
    private val ids = listOf("a", "b", "c", "d", "e")
    private val road = PlaylistItem("PLroad", "Road trip", "Playlist", null)
    private val album = AlbumItem("MPREalbum", "Night album", "Album", null)

    @Before fun emptyLists() {
        for (name in listOf("continue_places", "recent_collections", "episode_progress", "episode_played")) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun source(item: PlaylistItem = road, kind: QueueKind = QueueKind.PLAYLIST) =
        QueueSource(kind, item.title, originId = item.id, page = item)

    private fun ContinuePlaces.hear(src: QueueSource, vararg songs: String, shuffled: Boolean = false, filling: Boolean = false) =
        songs.forEach { heard(src, it, shuffled, filling) }

    private fun places() = ContinuePlaces(app).places.value

    // ------------------------------------------------------------------ Where a list was left

    @Test fun aListPlayedInOrderKeepsItsPlaceAndOneTappedSongDoesNot() {
        val p = ContinuePlaces(app)
        p.begin(source(), ids, false)
        p.hear(source(), "c")
        assertTrue("one song of a list leaves nothing", p.places.value.isEmpty())
        p.hear(source(), "d")
        assertEquals("d", p.places.value.getValue("PLroad").songId)
        assertEquals(3, p.places.value.getValue("PLroad").index)
        assertEquals(5, p.places.value.getValue("PLroad").total)
        assertEquals("kept on the phone", "d", places().getValue("PLroad").songId)
    }

    @Test fun aFinishedListLeavesTheRowAndSoDoesOneBackOnItsFirstSong() {
        val p = ContinuePlaces(app)
        p.begin(source(), ids, false)
        p.hear(source(), "a", "b", "c")
        assertEquals(2, p.places.value.getValue("PLroad").index)
        p.hear(source(), "d", "e")
        assertTrue("finished", p.places.value.isEmpty())
        p.hear(source(), "a", "b")
        assertEquals(1, p.places.value.getValue("PLroad").index)
        p.hear(source(), "a")
        assertTrue("repeat all went round", p.places.value.isEmpty())
    }

    @Test fun whileMoreOfALongListIsOnItsWayItsLastSongSoFarIsNotTheEnd() {
        val p = ContinuePlaces(app)
        p.begin(source(), listOf("a", "b"), false)
        p.hear(source(), "a", "b", filling = true)
        assertEquals(1, p.places.value.getValue("PLroad").index)
        p.more(source(), listOf("c", "d"))
        p.hear(source(), "c")
        assertEquals(2, p.places.value.getValue("PLroad").index)
        assertEquals(4, p.places.value.getValue("PLroad").total)
    }

    @Test fun shuffleRadioAndMixesLeaveNothing() {
        val p = ContinuePlaces(app)
        p.begin(source(), ids, true)
        p.hear(source(), "a", "b", "c")
        p.begin(source(kind = QueueKind.RADIO), ids, false)
        p.hear(source(kind = QueueKind.RADIO), "a", "b", "c")
        val mix = PlaylistItem("RDAMPLmix", "My mix", "Mix", null, isMix = true)
        assertTrue(mix.isMix)
        p.begin(source(mix), ids, false)
        p.hear(source(mix), "a", "b", "c")
        assertTrue(p.places.value.isEmpty())
        // Shuffle turned on half-way: the place stays where the list was last heard in order.
        p.begin(source(), ids, false)
        p.hear(source(), "a", "b")
        p.hear(source(), "d", "c", shuffled = true)
        assertEquals(1, p.places.value.getValue("PLroad").index)
    }

    @Test fun songsTheQueueLeftOutAreSteppedOverAndARestoredQueueStillCounts() {
        val p = ContinuePlaces(app)
        p.begin(source(), ids, false)
        // Offline, or explicit songs off: b isn't in the queue.
        p.queued(source(), listOf("a", "c", "d", "e"))
        p.hear(source(), "a", "c")
        assertEquals("song 3 of the list's 5", 2, p.places.value.getValue("PLroad").index)
        // Prism closed and opened again: the queue has only its title, and the place goes on from what was stored.
        val again = ContinuePlaces(app)
        again.hear(QueueSource(QueueKind.OTHER, "Road trip"), "d")
        assertEquals(3, again.places.value.getValue("PLroad").index)
        // Another queue's songs don't move it.
        again.hear(QueueSource(QueueKind.PLAYLIST, "Other", originId = "PLother"), "a", "b")
        assertEquals(3, again.places.value.getValue("PLroad").index)
    }

    @Test fun aListBroughtBackFromEarlierQueuesGoesOnFromItsPlace() {
        val other = PlaylistItem("PLother", "Other", "Playlist", null)
        fun between(p: ContinuePlaces) {
            p.begin(source(other), listOf("x", "y", "z"), false)
            p.hear(source(other), "x", "y")
        }
        val p = ContinuePlaces(app)
        p.begin(source(), ids, false)
        p.hear(source(), "a", "b")
        between(p)
        assertEquals(1, p.places.value.getValue("PLroad").index)
        // Back at the song it stopped at, and on.
        p.hear(source(), "b")
        assertEquals(1, p.places.value.getValue("PLroad").index)
        p.hear(source(), "c", "d")
        assertEquals("d", p.places.value.getValue("PLroad").songId)
        assertEquals("the other one's place stays", 1, p.places.value.getValue("PLother").index)
        // And back again after Prism was closed: the queue may have only its title.
        val again = ContinuePlaces(app)
        again.hear(QueueSource(QueueKind.OTHER, "Other"), "y", "z")
        assertNull("finished", again.places.value["PLother"])
        again.hear(source(), "d", "e")
        assertNull("finished", again.places.value["PLroad"])
        // Played from the start again, it isn't kept twice; taken off the row, it stays off.
        again.begin(source(), ids, false)
        again.hear(source(), "a", "b")
        between(again)
        again.remove("PLroad")
        again.hear(source(), "b", "c")
        assertNull(again.places.value["PLroad"])
    }

    @Test fun aChangedListCarriesOnAtItsSongOrAtTheNearestPlace() {
        val place = ContinuePlaces.Place("PLroad", "c", 2, 5, 1L)
        assertEquals("moved", 4, ContinueRow.resumeAt(listOf("x", "a", "b", "d", "c"), place))
        assertEquals("gone", 2, ContinueRow.resumeAt(listOf("a", "b", "d", "e"), place))
        assertEquals("gone and the list shorter", 1, ContinueRow.resumeAt(listOf("a", "b"), place))
    }

    @Test fun theRowIsNewestFirstAndDeletedListsAndRemovedEpisodesStayOff() {
        val places = mapOf(
            "PLroad" to ContinuePlaces.Place("PLroad", "c", 2, 5, 100L),
            "MPREalbum" to ContinuePlaces.Place("MPREalbum", "b", 1, 9, 300L),
        )
        val episode = EpisodeProgress.Entry(Song("ep", "An episode", isEpisode = true), 60_000, 780_000, 200L)
        fun row(hidden: Map<String, Long> = emptyMap(), there: (String) -> Boolean = { true }) =
            ContinueRow.cards(listOf(road, album, PlaylistItem("PLnoplace", "n", "", null)), places, listOf(episode), hidden) { there(it.id) }
                .map { it.item.id }
        assertEquals(listOf("MPREalbum", "ep", "PLroad"), row())
        assertEquals("deleted", listOf("MPREalbum", "ep"), row { it != "PLroad" })
        assertEquals("removed", listOf("MPREalbum", "PLroad"), row(mapOf("ep" to 200L)))
        assertEquals("heard again since", listOf("MPREalbum", "ep", "PLroad"), row(mapOf("ep" to 150L)))
        assertEquals(12, ContinueRow.minutesLeft(episode))
    }

    @Test fun removingAListDropsItsPlaceUntilItIsPlayedAgain() {
        val p = ContinuePlaces(app)
        p.begin(source(), ids, false)
        p.hear(source(), "a", "b")
        p.remove("PLroad")
        p.hear(source(), "c")
        assertNull(p.places.value["PLroad"])
        assertNull(places()["PLroad"])
    }

    @Test fun playingAListFromThePlayerStartsItsPlace() {
        val player = ExoPlayer.Builder(app).build()
        container.player.testPlayer = player
        try {
            container.player.playQueue(ids.map { Song(it, "Song $it") }, 1, source())
            container.continuePlaces.hear(container.queue.source.value, "b", "c")
            assertEquals(2, container.continuePlaces.places.value.getValue("PLroad").index)
        } finally {
            container.player.testPlayer = null
            player.release()
        }
    }

    // ------------------------------------------------------------------ Who gets the row

    private val oldHome = listOf(
        HomeSectionConfig(HomeSections.GREETING, HomeSections.TILES_TITLE),
        HomeSectionConfig(HomeSections.QUICK_PICKS, "Quick picks"),
    )

    private fun keys() = stored.home.layout.map { it.key }

    /** A Home as an older Prism left it: written to the store itself, not through today's setter. */
    private fun savedByAnOlderPrism(layout: List<HomeSectionConfig>) {
        runBlocking {
            container.settings.editNow {
                it[stringPreferencesKey("home_layout")] = Json.encodeToString(ListSerializer(HomeSectionConfig.serializer()), layout)
            }
        }
        until("saved by an older Prism") { it.home.layout.map { s -> s.key } == layout.map { s -> s.key } }
    }

    private fun update() {
        container.settings.addNewHomeSections()
        compose.waitForIdle()
    }

    private fun onboarded() {
        container.settings.setOnboarded(true)
        until("set up") { it.onboarded }
    }

    @Test fun aNewInstallHasTheRowAndIsNotAsked() {
        update()
        until("nothing to offer") { it.home.continueOffered }
        assertTrue(HomeSections.CONTINUE in keys())
    }

    @Test fun aSavedHomeFromBeforeIsUnchangedAndAskedOnce() {
        onboarded()
        savedByAnOlderPrism(oldHome)
        update()
        assertFalse(HomeSections.CONTINUE in keys())
        assertFalse(stored.home.continueOffered)
        container.settings.setContinueOffered(true)
        until("added") { it.home.continueOffered && it.home.layout.any { s -> s.key == HomeSections.CONTINUE } }
        assertEquals("under the shortcut tiles", keys().indexOf(HomeSections.GREETING) + 1, keys().indexOf(HomeSections.CONTINUE))
        update()
        assertTrue(stored.home.continueOffered)
    }

    @Test fun aHomeNeverCustomizedDoesNotChangeByItself() {
        onboarded()
        update()
        until("stored as it was") { it.home.layout.none { s -> s.key == HomeSections.CONTINUE } }
        assertEquals(HomeSections.initial.map { it.key } - HomeSections.CONTINUE - HomeSections.RADIOS, keys())
        assertFalse(stored.home.continueOffered)
        container.settings.setContinueOffered(false)
        until("answered") { it.home.continueOffered }
        assertFalse(HomeSections.CONTINUE in keys())
    }

    @Test fun aRowSwitchedInCustomizeHomeIsNotOfferedAfterwards() {
        onboarded()
        container.settings.setHomeLayout(oldHome + HomeSectionConfig(HomeSections.CONTINUE, "Continue"))
        until("added by hand") { it.home.continueOffered }
        container.settings.setHomeLayout(oldHome)
        until("removed by hand") { it.home.layout.size == 2 }
        assertTrue(stored.home.continueOffered)
    }

    // ------------------------------------------------------------------ On Home

    /** A playlist at song 3 of 5 and an episode with 12 minutes left, on a phone that is offline. */
    private fun leftHalfWay(layout: List<HomeSectionConfig> = listOf(HomeSectionConfig(HomeSections.CONTINUE, "Continue"))) {
        onboarded()
        container.settings.setOfflineMode(true)
        until("offline") { it.behavior.offlineMode }
        savedByAnOlderPrism(layout)
        container.recentCollections.played(road)
        container.continuePlaces.begin(source(), ids, false)
        container.continuePlaces.hear(source(), "a", "b", "c")
        container.episodes.save(Song("ep", "A long talk", isEpisode = true), 60_000, 780_000)
    }

    private fun showHome(fontScale: Float = 1f) {
        compose.setContent {
            val controller = rememberNavController().also { navController = it }
            val nav = Navigator(controller, openPlayer = {})
            val s by container.settings.stored.collectAsState()
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides container, LocalNavigator provides nav, LocalDensity provides Density(d.density, fontScale)) {
                PrismTheme(s, artworkColor = null) {
                    CompositionLocalProvider(LocalAppSettings provides s, LocalFrosted provides false) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            NavHost(controller, Routes.HOME) { composable(Routes.HOME) { HomeScreen(0.dp) } }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String) {
        val dir = File("build/continue-row").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun theRowSaysWhereEachStoppedAndALongPressRemovesIt() {
        leftHalfWay()
        showHome()
        compose.onNodeWithText(tr(R.string.section_continue)).assertExists()
        assertTrue(there(tr(R.string.continue_song_of, 3, 5)))
        assertTrue(there(tr(R.string.continue_min_left, 12)))
        assertFalse("already on Home: nothing to offer", there(tr(R.string.continue_offer_body)))

        compose.onNodeWithText("Road trip").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(tr(R.string.continue_remove)).performClick()
        compose.waitForIdle()
        assertFalse(there("Road trip"))
        compose.onNodeWithText("A long talk").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(tr(R.string.continue_remove)).performClick()
        compose.waitForIdle()
        assertFalse(there("A long talk"))
        assertFalse("an empty row has no heading", there(tr(R.string.section_continue)))
    }

    /** Customize Home offers these for the row too: each shows where it stopped and can still be taken off. */
    private fun inStyle(style: SectionStyle) {
        leftHalfWay(listOf(HomeSectionConfig(HomeSections.CONTINUE, "Continue", style = style)))
        showHome()
        shot("row-360-${style.name.lowercase()}")
        assertTrue(there(tr(R.string.continue_song_of, 3, 5)))
        assertTrue(there(tr(R.string.continue_min_left, 12)))
        // The list's rows and Spotlight's pictures are far wider than the carousel's cards.
        val wide = compose.onNodeWithText("Road trip").fetchSemanticsNode().size.width
        if (style != SectionStyle.GRID) assertTrue("$style is $wide px wide", wide > 500)
        compose.onNodeWithText("Road trip").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(tr(R.string.continue_remove)).performClick()
        compose.waitForIdle()
        assertFalse(there("Road trip"))
        assertTrue(there("A long talk"))
    }

    @Test fun drawnAsAGrid() = inStyle(SectionStyle.GRID)

    @Test fun drawnAsAList() = inStyle(SectionStyle.LIST)

    @Test fun drawnAsSpotlight() = inStyle(SectionStyle.HERO)

    @Test fun pausedHistoryKeepsNoPlace() {
        onboarded()
        container.settings.setHistoryPausedUntil(HistoryPause.FOREVER)
        until("paused") { it.behavior.historyPausedUntil == HistoryPause.FOREVER }
        container.continuePlaces.begin(source(), ids, false)
        container.continuePlaces.hear(source(), "a", "b", "c")
        assertTrue(container.continuePlaces.places.value.isEmpty())
        container.settings.setHistoryPausedUntil(0)
        until("not paused") { it.behavior.historyPausedUntil == 0L }
        container.continuePlaces.hear(source(), "d")
        assertTrue("one song since is not enough", container.continuePlaces.places.value.isEmpty())
    }

    @Test fun aHomeFromBeforeIsOfferedTheRowOnce() {
        leftHalfWay(oldHome)
        showHome()
        assertFalse(there(tr(R.string.section_continue)))
        compose.waitUntil(5_000) { there(tr(R.string.continue_offer_body)) }
        compose.onNodeWithText(tr(R.string.add)).performClick()
        until("added") { HomeSections.CONTINUE in it.home.layout.map { s -> s.key } }
        compose.waitUntil(5_000) { there(tr(R.string.section_continue)) }
        assertFalse(there(tr(R.string.continue_offer_body)))
        container.settings.setHomeLayout(oldHome)
        until("removed again") { it.home.layout.size == 2 }
        compose.waitForIdle()
        assertFalse("asked once", there(tr(R.string.continue_offer_body)))
    }

    @Test fun nothingLeftHalfWayMeansNoRowAndNoOffer() {
        onboarded()
        container.settings.setOfflineMode(true)
        until("offline") { it.behavior.offlineMode }
        savedByAnOlderPrism(oldHome)
        showHome()
        assertFalse(there(tr(R.string.continue_offer_body)))
        assertFalse(there(tr(R.string.section_continue)))
    }

    @Test fun drawn360() { leftHalfWay(); showHome(); shot("row-360") }

    @Test fun drawn360LargestText() { leftHalfWay(); showHome(2f); shot("row-360-large") }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280() { leftHalfWay(); showHome(); shot("row-1280") }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280LargestText() { leftHalfWay(); showHome(2f); shot("row-1280-large") }

    @Test fun offerDrawn360() { leftHalfWay(oldHome); showHome(); shot("offer-360") }

    @Test fun offerDrawn360LargestText() { leftHalfWay(oldHome); showHome(2f); shot("offer-360-large") }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun offerDrawn1280() { leftHalfWay(oldHome); showHome(); shot("offer-1280") }

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun offerDrawn1280LargestText() { leftHalfWay(oldHome); showHome(2f); shot("offer-1280-large") }
}
