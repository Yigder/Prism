package com.prism.music

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.requestFocus
import com.prism.music.data.PrismList
import com.prism.music.data.SmartField
import com.prism.music.data.SmartMatch
import com.prism.music.data.SmartResult
import com.prism.music.data.SmartRule
import com.prism.music.data.SmartRules
import com.prism.music.data.SmartSort
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.HomeSections
import com.prism.music.sync.LibraryKinds
import com.prism.music.sync.RegisterKind
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.tv.LocalTvFocusMemory
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.tv.TAG_COLLECTION
import com.prism.music.ui.tv.TvCollectionPage
import com.prism.music.ui.tv.TvCollectionScreen
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvNav
import com.prism.music.ui.tv.TvRoute
import com.prism.music.ui.tv.TvSmartFound
import com.prism.music.ui.tv.TvSong
import com.prism.music.ui.tv.TvTheme
import com.prism.music.ui.tv.rememberTvSmartPin
import com.prism.music.ui.tv.tvAwaitStarted
import com.prism.music.ui.tv.tvCanRun
import com.prism.music.ui.tv.tvSmartSongs
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/** TV: a smart playlist's page shows what its rules find now, and keeps nothing of it (1.9.2, TV2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = Application::class)
class TvSmartListTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private val old = Song("aaaaaaaaaaa", "Old favorite", durationSec = 200)
    private val new = Song("bbbbbbbbbbb", "New like", durationSec = 200)

    @Before fun online() {
        val cm = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @After fun close() {
        TvSmartFound.clear()
        made.closeAfterTest()
    }

    private val likes = SmartRules(listOf(SmartRule(SmartField.LIKED)), SmartMatch.ALL, SmartSort.TITLE, null)

    /** A smart list that kept [old], with [old] and [new] liked here. */
    private fun list(rules: SmartRules = likes): PrismList {
        val id = c.prismLibrary.createSmart("Likes", rules)
        c.prismLibrary.keepFound(id, listOf(old))
        runBlocking { c.db.songs().upsertAll(listOf(old, new).map { it.toEntity().copy(liked = true, likedAt = 1_000) }) }
        return c.prismLibrary.list(id)!!
    }

    private fun focusedOn(row: Int) = compose.onAllNodes(hasTestTag("$TAG_COLLECTION/song/$row") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aRunThatCantBeTrustedKeepsThePhonesList() = runBlocking {
        val l = list()
        assertEquals(listOf(new.id, old.id), tvSmartSongs(c, l, online = true)!!.map { it.id })
        assertNull("offline", tvSmartSongs(c, l, online = false))
        assertNull("nothing found", tvSmartSongs(c, l, online = true) { SmartResult(emptyList(), 0) })
        assertNull("failed", tvSmartSongs(c, l, online = true) { error("no database") })
        assertNull("and forgotten", TvSmartFound.of(l))
        val sound = l.copy(smart = SmartRules(listOf(SmartRule(SmartField.BPM, min = 1.0))))
        assertNull("rules on data the TV lacks", tvSmartSongs(c, sound, online = true) { SmartResult(listOf(new), 0) })
        val elsewhere = l.copy(songs = l.songs + Song("ccccccccccc", "Only on the phone"))
        assertNull("a kept song this TV never heard of", tvSmartSongs(c, elsewhere, online = true) { SmartResult(listOf(new), 0) })
    }

    @Test fun whichRulesATvCanAnswer() {
        val yes = setOf(
            SmartField.LIKED, SmartField.PLAYS, SmartField.NEVER_PLAYED, SmartField.GENRE, SmartField.ARTIST, SmartField.ALBUM, SmartField.TITLE,
        )
        SmartField.entries.forEach { assertEquals(it.name, it in yes, tvCanRun(SmartRules(listOf(SmartRule(it))))) }
        assertFalse("one of them is enough", tvCanRun(SmartRules(listOf(SmartRule(SmartField.LIKED), SmartRule(SmartField.TAG)), SmartMatch.ANY)))
        val no = setOf(SmartSort.BPM, SmartSort.ENERGY, SmartSort.RECENTLY_PLAYED, SmartSort.LEAST_RECENTLY_PLAYED)
        SmartSort.entries.forEach { assertEquals(it.name, it !in no, tvCanRun(likes.copy(sort = it))) }
    }

    @Test fun aPinnedSmartListOnHomeShowsWhatItFinds() {
        val l = list()
        var row: List<Song>? = null
        compose.setContent { row = rememberTvSmartPin(c, HomeSections.pinKey("playlist", l.id), true, listOf(l)) }
        compose.waitUntil(10_000) { row?.map { it.id } == listOf(new.id, old.id) }
        assertEquals("nothing kept of it", l, c.prismLibrary.list(l.id))
    }

    @Test fun theSwappedListKeepsFocusOnTheSameSong() {
        fun rows(vararg ids: String) = ids.map { TvSong(it, "Song $it", "", null) }
        var songs by mutableStateOf(rows("b", "c"))
        compose.setContent {
            TvTheme(AppSettings()) {
                val memory = remember { TvFocusMemory() }
                CompositionLocalProvider(LocalTvFocusMemory provides memory, LocalTvScreen provides "c") {
                    TvCollectionScreen("A list", "", null, songs, {}, {}, {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasTestTag("$TAG_COLLECTION/song/1")).requestFocus()
        compose.waitUntil(5_000) { focusedOn(1) }
        songs = rows("a", "b", "c")
        compose.waitUntil(5_000) { focusedOn(2) }
        // The focused song gone: its place.
        songs = rows("a", "b")
        runCatching { compose.waitUntil(5_000) { focusedOn(1) } }.onFailure {
            val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().map { n -> n.config.toString() }
            throw AssertionError("focus is on $focused", it)
        }
    }

    @Test fun aStartingSongHoldsTheSwap() = runBlocking {
        val buffering = MutableStateFlow(true)
        val asked = MutableStateFlow(true)
        val waited = async { tvAwaitStarted(buffering, asked) }
        yield()
        assertFalse(waited.isCompleted)
        buffering.value = false
        withTimeout(5_000) { waited.await() }
    }

    private fun says(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aNewLikeShowsAndNothingKeptChanges() {
        val rules = SmartRules(listOf(SmartRule(SmartField.LIKED)), SmartMatch.ALL, SmartSort.TITLE, null)
        val id = c.prismLibrary.createSmart("Likes", rules)
        c.prismLibrary.keepFound(id, listOf(old))
        runBlocking { c.db.songs().upsertAll(listOf(old, new).map { it.toEntity().copy(liked = true, likedAt = 1_000) }) }
        val file = File(RuntimeEnvironment.getApplication().filesDir, "library/prism.json")
        val before = file.readBytes()
        val kept = c.prismLibrary.list(id)
        fun synced() = LibraryKinds.all(c.prismLibrary).mapNotNull { (it as? RegisterKind)?.rows() }
        val sent = synced()
        compose.setContent {
            TvTheme(AppSettings()) {
                val memory = remember { TvFocusMemory() }
                CompositionLocalProvider(LocalContainer provides c, LocalTvFocusMemory provides memory, LocalTvScreen provides "c") {
                    TvCollectionPage(PlaylistItem(id, "Likes", "", null), TvNav(mutableStateListOf<TvRoute>(), TvFocusMemory()) { "" })
                }
            }
        }
        compose.waitUntil(10_000) { says("New like") }
        assertArrayEquals("the file that syncs and is brought", before, file.readBytes())
        assertEquals("with its changed time", kept, c.prismLibrary.list(id))
        assertEquals("nothing new for sync", sent, synced())
    }
}
