package com.prism.music

import android.content.Context
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.SavedRadios
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.PickKind
import com.prism.music.data.foryou.RadioBlend
import com.prism.music.data.foryou.RadioChip
import com.prism.music.data.foryou.RadioPick
import com.prism.music.data.foryou.RadioRecipe
import com.prism.music.data.foryou.RadioTopUp
import com.prism.music.data.foryou.RadioTune
import com.prism.music.data.foryou.radioPick
import com.prism.music.data.innertube.YouTubeRefusedException
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.HomeSections
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.playback.RadioBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** F17, "Build a radio": fair shares, one pick failing, the chips, what stays out, and the radios kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BuildRadioTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val made = lazy { AppContainer(app) }
    private val c by made
    private var player: ExoPlayer? = null
    private val heard = Job()
    private val errors = mutableListOf<String>()

    @Before fun words() {
        Strings.resources = app.resources
        player = ExoPlayer.Builder(app).build().also { c.player.testPlayer = it }
        CoroutineScope(Dispatchers.Unconfined + heard).launch { c.player.errors.collect { errors += it } }
    }

    @After fun close() {
        heard.cancel()
        c.player.testPlayer = null
        player?.release()
        made.closeAfterTest()
        Strings.resources = null
    }

    private fun song(id: String, artist: String = "Artist $id", title: String = "Title $id") =
        Song(id, title, listOf(ArtistRef(artist)), durationSec = 200)

    private fun songs(pick: Int, n: Int = 30) = (1..n).map { song("p$pick-$it") }

    private fun artist(i: Int) = RadioPick(PickKind.ARTIST, "artist$i", "Made Up $i")

    /** Answers each pick with its own songs; [fails] throw, [empty] answer nothing, [refused] is YouTube saying no. */
    private inner class Fake(
        val fails: Set<Int> = emptySet(), val empty: Set<Int> = emptySet(), val refused: Int = -1,
        val answers: (Int) -> List<Song> = { songs(it) },
    ) : RadioBuilder.Source {
        val asked = mutableListOf<String>()
        var ownAsked = 0
        /** The picks whose answer waits for [gate]. */
        var slow = emptySet<String>()
        val gate = CompletableDeferred<Unit>()
        override suspend fun fetch(pick: RadioPick): RadioBuilder.Answer? {
            asked += pick.id
            if (pick.id in slow) gate.await()
            val i = pick.id.filter { it.isDigit() }.toInt()
            if (i == refused) throw YouTubeRefusedException(403)
            if (i in fails) throw java.io.IOException("no")
            if (i in empty) return null
            return answers(i).let { RadioBuilder.Answer(it, it.first().id, "next$i") }
        }

        override suspend fun own(seed: String): List<Song> {
            ownAsked++
            return (1..10).map { song("own-$it") }
        }
    }

    private fun builder(source: RadioBuilder.Source, online: Boolean = true) = RadioBuilder(c, source, { online }, pace = 0)

    private fun queue() = player!!.let { p -> (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId } }

    private fun until(what: String, ok: () -> Boolean) {
        repeat(600) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
            if (ok()) return
            Thread.sleep(5)
        }
        fail("$what: queue ${queue()}, errors $errors")
    }

    private fun started() = until("started") { tr(R.string.radio_started) in errors }

    private fun shares(ids: List<String>, picks: Int) = (1..picks).map { i -> ids.count { it.startsWith("p$i-") } }

    // ---- the draw

    @Test fun fivePicksEachGetTheirShare() {
        val mix = RadioBlend.mix((1..5).map { songs(it) })
        val shares = shares(mix.map { it.id }, 5)
        assertEquals(RadioTopUp.BATCH, mix.size)
        assertTrue("$shares", shares.max() - shares.min() <= 1)
    }

    @Test fun noSongTwiceAndWhatsThereStaysOut() {
        val same = listOf(song("a", "X", "One"), song("b", "Y", "Two"))
        val again = listOf(song("a", "X", "One"), song("c", "Y", "Two"), song("d", "Z", "Three"))
        val mix = RadioBlend.mix(listOf(same, again), taken = listOf(song("d", "Z", "Three")))
        // "c" is "b" under another id: whichever pick comes to it first, it plays once.
        assertEquals(listOf("a", "c"), mix.map { it.id }.sorted())
    }

    @Test fun atMostFivePicksAndNoneTwice() {
        var picks = emptyList<RadioPick>()
        (1..7).forEach { picks = RadioRecipe.added(picks, artist(it)) }
        assertEquals(RadioRecipe.MAX, picks.size)
        assertEquals(1, RadioRecipe.added(listOf(artist(1)), artist(1)).size)
    }

    @Test fun chipsChangeOnlyWhatTheyName() {
        val saved = RadioTune(newness = 0.3f, depth = 0.4f, energy = -0.2f)
        assertEquals(saved, RadioRecipe(emptyList()).tune(saved))
        val tuned = RadioRecipe(emptyList(), setOf(RadioChip.NEW, RadioChip.ENERGETIC)).tune(saved)
        assertTrue(tuned.newness > 0f && tuned.energy > 0f)
        assertEquals(saved.depth, tuned.depth, 0f)
        assertEquals(setOf(RadioChip.FAMILIAR), RadioRecipe.toggled(setOf(RadioChip.NEW), RadioChip.FAMILIAR))
        assertEquals(setOf(RadioChip.CALM), RadioRecipe.toggled(setOf(RadioChip.ENERGETIC), RadioChip.CALM))
        assertEquals(emptySet<RadioChip>(), RadioRecipe.toggled(setOf(RadioChip.DEEP), RadioChip.DEEP))
    }

    // ---- the radio

    @Test fun theFirstSongPlaysAndEveryPickJoins() {
        val first = song("p1-seed", "Seed", "Seed")
        val source = Fake()
        assertTrue(builder(source).start(RadioRecipe(listOf(first.radioPick().copy(id = "song1", song = first)) + (2..5).map(::artist))))
        started()
        val q = queue()
        assertEquals("p1-seed", q.first())
        assertEquals("no song twice", q, q.distinct())
        val shares = shares(q, 5)
        assertTrue("$shares", shares.all { it >= 3 })
        assertEquals("asked one after another, each once", listOf("song1", "artist2", "artist3", "artist4", "artist5"), source.asked)
    }

    @Test fun onePickFailingDoesNotStopTheRest() {
        builder(Fake(fails = setOf(1), empty = setOf(3))).start(RadioRecipe((1..4).map(::artist)))
        started()
        val shares = shares(queue(), 4)
        assertEquals(0, shares[0])
        assertEquals(0, shares[2])
        assertTrue("$shares", shares[1] >= 8 && shares[3] >= 8)
    }

    @Test fun aRefusalIsNeverAskedAgain() {
        val source = Fake(refused = 2)
        builder(source).start(RadioRecipe((1..5).map(::artist)))
        started()
        assertEquals(listOf("artist1", "artist2"), source.asked)
        assertTrue(queue().all { it.startsWith("p1-") })
    }

    @Test fun noPickAnsweringSaysSoAndPlaysNothing() {
        builder(Fake(empty = setOf(1, 2))).start(RadioRecipe(listOf(artist(1), artist(2))))
        until("said") { tr(R.string.couldn_t_start_the_radio) in errors }
        assertEquals(emptyList<String>(), queue())
    }

    @Test fun whatWasPutOnMeanwhileKeepsPlaying() {
        val source = Fake().apply { slow = setOf("artist1") }
        builder(source).start(RadioRecipe(listOf(artist(1), artist(2))))
        until("asked") { source.asked.isNotEmpty() }
        c.player.playQueue(listOf(song("album1"), song("album2")), 0, QueueSource(QueueKind.ALBUM, "An album"))
        until("album") { queue() == listOf("album1", "album2") && player!!.playWhenReady }
        source.gate.complete(Unit)
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60)); Thread.sleep(5) }
        assertEquals(listOf("album1", "album2"), queue())
    }

    @Test fun aRadioLeftHalfAskedGoesOnWhenTheNextOneFails() {
        val source = Fake(empty = setOf(9)).apply { slow = setOf("artist2") }
        val radios = builder(source)
        radios.start(RadioRecipe(listOf(artist(1), artist(2))))
        until("second pick asked") { "artist2" in source.asked && queue().isNotEmpty() }
        val first = c.queue.source.value
        assertTrue(radios.filling(first))
        radios.start(RadioRecipe(listOf(artist(9))))
        until("said") { tr(R.string.couldn_t_start_the_radio) in errors }
        assertEquals(first, c.queue.source.value)
        assertTrue("autoplay waits for ever", !radios.filling(first))
    }

    @Test fun offlineAndListeningAlongDoNotStart() {
        val source = Fake()
        assertTrue(!builder(source, online = false).start(RadioRecipe(listOf(artist(1)))))
        c.queue.followingHost = true
        assertTrue(!builder(source).start(RadioRecipe(listOf(artist(1)))))
        c.queue.followingHost = false
        assertEquals(emptyList<String>(), source.asked)
        assertTrue(tr(R.string.you_re_offline_check_your_connection) in errors && tr(R.string.build_radio_listening_along) in errors)
    }

    @Test fun familiarLeansOnOwnMusicAndLeavesTheSavedChoices() {
        val before = c.settings.current.behavior.radioTune
        val source = Fake()
        val radios = builder(source)
        radios.start(RadioRecipe(listOf(artist(1)), setOf(RadioChip.FAMILIAR)))
        started()
        assertTrue(source.ownAsked > 0)
        assertTrue("${queue()}", queue().any { it.startsWith("own-") })
        assertTrue(radios.tuneFor(c.queue.source.value, before).newness < 0f)
        assertEquals(before, c.settings.current.behavior.radioTune)
    }

    @Test fun notNowAndDislikedStayOut() {
        c.exclusions.setSongNotNow(Excluded("p1-1", "one"), true)
        c.library.setDisliked(song("p1-2"), true)
        builder(Fake()).start(RadioRecipe(listOf(artist(1), artist(2))))
        started()
        assertTrue("${queue()}", queue().none { it == "p1-1" || it == "p1-2" })
        assertTrue("p1-3" in queue())
    }

    @Test fun aLaterTopUpGoesOnFromTheNextPick() {
        val radios = builder(Fake())
        radios.start(RadioRecipe(listOf(artist(1), artist(2))))
        started()
        val src = c.queue.source.value
        assertEquals("next1", c.queue.autoplayContinuation)
        radios.turn(src)
        assertEquals("next2", c.queue.autoplayContinuation)
        assertEquals("p2-1", c.queue.reseededFor(src))
    }

    // ---- the radios kept

    @Test fun keptStartedRenamedAndRemoved() {
        val kept = SavedRadios(app)
        val one = kept.save(RadioRecipe(listOf(artist(1), artist(2)), setOf(RadioChip.CALM)))
        assertEquals("Made Up 1, Made Up 2", one.name)
        kept.save(RadioRecipe(listOf(artist(3))))
        assertEquals("the same radio twice is one", one.id, kept.save(RadioRecipe(listOf(artist(1), artist(2)), setOf(RadioChip.CALM))).id)
        assertEquals(2, kept.items.value.size)
        kept.rename(one.id, "Night")
        kept.rename(one.id, "  ")
        assertEquals("kept again, it keeps its name", "Night", kept.save(one.recipe).name)
        val again = SavedRadios(app).items.value.first { it.id == one.id }
        assertEquals("Night", again.name)
        assertEquals(setOf(RadioChip.CALM), again.recipe.chips)
        kept.remove(one.id)
        assertEquals(1, SavedRadios(app).items.value.size)
    }

    @Test fun aDamagedListBreaksNothingAndIsKeptAside() {
        app.getSharedPreferences(SavedRadios.PREFS, Context.MODE_PRIVATE).edit().putString("list", "{not json").commit()
        val kept = SavedRadios(app)
        assertEquals(0, kept.items.value.size)
        kept.save(RadioRecipe(listOf(artist(1))))
        assertEquals(1, SavedRadios(app).items.value.size)
        assertNotNull(app.getSharedPreferences(SavedRadios.PREFS, Context.MODE_PRIVATE).getString("damaged", null))
    }

    @Test fun nothingIsKeptUnaskedAndSavingPutsTheRowOnHome() {
        val radios = builder(Fake())
        radios.start(RadioRecipe(listOf(artist(1))))
        started()
        assertEquals(0, c.savedRadios.items.value.size)
        radios.save(RadioRecipe(listOf(artist(1))))
        assertEquals(1, c.savedRadios.items.value.size)
        until("the row") { c.settings.current.home.layout.any { it.key == HomeSections.RADIOS } }
    }
}
