package desktop.foryou

import com.prism.music.data.foryou.ForYou
import com.prism.music.data.foryou.RecFeedback
import com.prism.music.data.model.NextResult
import desktop.ui.debug.FakePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is put away from the song menu (PC2) stays out of the next radio batch and the next mixes. */
class PutAwayTest {
    private val kit = ForYouTestKit()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() { scope.cancel(); kit.close() }

    @Test
    fun aRadioLeavesOutWhatIsPutAway() = runBlocking {
        val ctx = kit.context()
        val putAway = PutAway(ctx)
        val seed = kit.song("seed", "Band S")
        val hated = kit.song("hated", "Band H")
        val later = kit.song("later", "Band L")
        val away = kit.song("away", "Band A")
        val fine = kit.song("fine", "Band F")
        putAway.setDisliked(hated, true)
        putAway.setSongNotNow(later)
        putAway.setArtistNotNow(away.artists.first())
        val radio = filtered(listOf(seed, hated, later, away, fine), putAway)
        val player = FakePlayer()
        val forYou = ForYou(kit.db, { FakeSources() }, ctx, RecFeedback(ctx), putAway.exclusions, putAway::dislikedIds, now = { kit.now }, zone = { kit.zone })
        val service = ForYouService(forYou, null, radio, QueueEndRadio(player, { _, _, _, _ -> null }), scope, putAway = putAway)
        assertTrue(service.startRadio(seed))
        assertEquals(listOf("seed", "fine"), player.state.value.queue.map { it.id })
    }

    @Test
    fun theNextMixesLeaveOutWhatIsPutAway() = runBlocking {
        val ctx = kit.context()
        val putAway = PutAway(ctx)
        val byArtist = kit.weekOfPlays()
        val hated = byArtist.getValue("Band A")
        val later = byArtist.getValue("Band B")
        hated.forEach { putAway.setDisliked(it, true) }
        putAway.setArtistNotNow(later.first().artists.first())
        val f = ForYou(kit.db, { FakeSources() }, ctx, RecFeedback(ctx), putAway.exclusions, putAway::dislikedIds, now = { kit.now }, zone = { kit.zone })
        f.refresh()
        val songs = f.mixes.value!!.flatMap { it.songs }.map { it.id }.toSet()
        assertTrue("mixes were made", songs.isNotEmpty())
        assertEquals(emptySet<String>(), songs.intersect((hated + later).map { it.id }.toSet()))
    }

    /** The radio as YouTubeRadio filters it: the disliked and "not now" songs out by id. */
    private fun filtered(songs: List<com.prism.music.data.model.Song>, putAway: PutAway) = RadioSource { _, _, _, keepFirst ->
        NextResult(com.prism.music.data.foryou.MadeForYou.filterRadio(songs, putAway.songsPutAway(), keepFirst), null, null, emptyMap())
    }
}
