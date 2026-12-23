package com.prism.music

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.feed.FeedPicks
import com.prism.music.data.feed.FeedSongs
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.FeedModel
import com.prism.music.ui.screens.FeedScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * I455 (#899): the swipe feed showed the same songs again on the next visit, because it only knew this visit's cards.
 * The real [FeedSongs], [FeedModel] and [FeedScreen]; what is remembered is read from the file itself.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class FeedSeenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<PrismApp>()
    private val c get() = app.container
    private val prefs get() = app.getSharedPreferences("for_you_feedback", Context.MODE_PRIVATE)
    private lateinit var model: FeedModel

    @After fun tearDown() {
        c.library.dislikedIds.value = emptySet()
    }

    private fun song(id: String) = Song(id, "Title $id", listOf(ArtistRef("Artist $id", null)), durationSec = 200)

    /** The file as a visit [days] ago left it, written before anything reads it. */
    private fun seenBefore(vararg songs: Pair<String, Int>) {
        val feed = JSONObject()
        songs.forEach { (id, days) -> feed.put(FeedPicks.key(song(id)), System.currentTimeMillis() - days * 86_400_000L) }
        prefs.edit().putString("state", JSONObject().put("feed", feed).toString()).commit()
    }

    /** The next visit's first batch, from a Daily Mix of [ids] (no network: no seeds for radios). */
    private fun nextVisit(vararg ids: String): List<String> = runBlocking {
        c.forYou.saveMix("daily:1", "Mix", "", emptyList(), 0, ids.map(::song))
        withTimeout(30_000) { c.forYou.mixes.first { !it.isNullOrEmpty() } }
        val got = ArrayList<String>()
        val rest = FeedSongs(c).more(emptySet(), first = { got += it.id })
        got + rest.map { it.id }
    }

    @Test fun aSongShownYesterdayIsLeftOutAndOneFrom31DaysAgoComesBack() {
        seenBefore("yesterday" to 1, "old" to 31)
        assertEquals(setOf("old", "fresh", "other"), nextVisit("yesterday", "old", "fresh", "other").toSet())
    }

    @Test fun aSmallPoolStillFillsLongestAgoFirst() {
        seenBefore("a" to 1, "b" to 9, "c" to 3, "d" to 20, "e" to 6)
        assertEquals(listOf("new", "d", "b", "e", "c", "a"), nextVisit("a", "b", "c", "d", "e", "new"))
    }

    private fun field(name: String) = FeedModel::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun <T> flow(name: String) = field(name).get(model) as MutableStateFlow<T>

    private fun idleUntil(what: () -> String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!done()) {
            check(System.currentTimeMillis() < until, what)
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** A model whose own first fetch is over, with no players and no more fetching. */
    private fun quietModel() {
        compose.runOnUiThread {
            // With this test's own app: the default factory keeps the first one it saw, so the model of a later test
            // would write into an earlier test's file. The screen then finds this same model.
            val own = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = FeedModel(app) as T
            }
            model = ViewModelProvider(compose.activity, own)[FeedModel::class.java]
            model.viewModelScope.coroutineContext.cancelChildren()
        }
        idleUntil({ "the first fetch never ended" }) { !field("fetching").getBoolean(model) }
        compose.runOnUiThread {
            field("fetching").setBoolean(model, true)
            field("released").setBoolean(model, true)
        }
    }

    private fun remembered(): Set<String> =
        JSONObject(prefs.getString("state", null) ?: "{}").optJSONObject("feed")?.keys()?.asSequence()?.toSet().orEmpty()

    private fun keys(vararg ids: String) = ids.map { FeedPicks.key(song(it)) }.toSet()

    @Test fun onlyCardsThatWereOnScreenAreRememberedAndNoneCountsAsSkipped() {
        quietModel()
        compose.runOnUiThread {
            flow<List<FeedModel.Card>>("_cards").value = listOf("s0", "s1", "s2", "s3").map { FeedModel.Card(song(it), 0L) }
            flow<FeedModel.Loading>("_loading").value = FeedModel.Loading.READY
        }
        compose.setContent {
            val nav = Navigator(rememberNavController(), openPlayer = {})
            CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav) {
                PrismTheme(AppSettings(), artworkColor = null) { FeedScreen() }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("feedPager").performTouchInput { swipeUp() }
        compose.waitForIdle()
        idleUntil({ "the two cards on screen weren't remembered: ${remembered()}" }) { remembered().containsAll(keys("s0", "s1")) }
        assertEquals("s2 and s3 were never on screen", keys("s0", "s1"), remembered())
        listOf("s0", "s1").forEach {
            assertFalse(c.recFeedback.turnedDown(it, known = false))
            assertNull(c.recFeedback.servedDaysAgo(it))
            assertEquals(0.0, c.recFeedback.artistDoubt("Artist $it"), 0.0)
        }
        // "Not for me" puts the next card on screen without the pager moving.
        compose.onNodeWithTag("feedNotForMe").performClick()
        compose.waitForIdle()
        idleUntil({ "the card that took its place wasn't remembered: ${remembered()}" }) { remembered() == keys("s0", "s1", "s2") }
    }

    /** #899: the next card's stream is asked for before its start is known, and nothing further or after leaving. */
    @Test fun theNextSongsStreamIsAskedForAtOnceAndNotAfterLeaving() {
        quietModel()
        val asked = ConcurrentHashMap.newKeySet<String>()
        compose.runOnUiThread {
            model.askForStream = { asked += it }
            flow<List<FeedModel.Card>>("_cards").value = listOf("s0", "s1", "s2", "s3").map { FeedModel.Card(song(it)) }
            model.onScreen(0)
        }
        idleUntil({ "the next song's stream wasn't asked for: $asked" }) { asked.containsAll(setOf("s0", "s1")) }
        assertEquals(setOf("s0", "s1"), asked.toSet())
        idleUntil({ "the card on screen wasn't remembered" }) { remembered().isNotEmpty() }
        assertEquals("the next one is ready, not shown", keys("s0"), remembered())
        compose.runOnUiThread {
            compose.activity.viewModelStore.clear()
            model.onScreen(2)
        }
        repeat(20) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() }
        assertEquals("nothing is asked for once the feed is closed", setOf("s0", "s1"), asked.toSet())
    }

    @Test fun cardsThatArriveWithNoScreenAreNotRemembered() {
        quietModel()
        compose.runOnUiThread {
            FeedModel::class.java.getDeclaredMethod("add", List::class.java).apply { isAccessible = true }
                .invoke(model, listOf(song("s0"), song("s1")))
        }
        repeat(20) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue(remembered().isEmpty())
    }
}
