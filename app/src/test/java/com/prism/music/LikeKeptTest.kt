package com.prism.music

import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.prism.music.data.db.SongEntity
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 1.9.1 (LikeSignalTest failing now and then): a song's row was read, changed and written back whole, by several parts of
 * Prism at once. The download a like starts, a play or a tag that had read the row just before an unlike put the like back.
 * Each case holds the database's writes until both changes are under way, so both have read the row if they read it early.
 */
@RunWith(RobolectricTestRunner::class)
class LikeKeptTest {
    private val song = Song("vid_likekept", "Made-up Keeper", listOf(ArtistRef("Made-up Artist", "UCmadeup")), durationSec = 200)
    private val c get() = ApplicationProvider.getApplicationContext<PrismApp>().container

    @Test fun anUnlikeAndAPlayAreBothKept() {
        val row = unlikedBeside { c.library.recordPlayed(song) }
        assertTrue("the play is kept", row.lastPlayed > 0)
    }

    @Test fun anUnlikeStaysBesideTheSongsDownload() { unlikedBeside { c.downloads.download(song) } }

    @Test fun anUnlikeStaysBesideATag() { unlikedBeside { c.tags.add("Made-up tag", listOf(song)) } }

    /** The song's row after [other] and an unlike at the same moment. */
    private fun unlikedBeside(other: suspend () -> Unit): SongEntity = runBlocking {
        val db = c.db
        db.songs().upsert(SongEntity(song.id, song.title, "Made-up Artist", "UCmadeup", null, null, 200, null, liked = true, likedAt = 5))
        val held = CompletableDeferred<Unit>()
        val letGo = CompletableDeferred<Unit>()
        val writes = launch(Dispatchers.IO) { db.withTransaction { held.complete(Unit); letGo.await() } }
        held.await()
        val beside = launch(Dispatchers.IO) { other() }
        c.library.setLiked(song, false)
        delay(700)
        letGo.complete(Unit)
        writes.join(); beside.join()
        withTimeoutOrNull(5_000) { while (db.songs().get(song.id)?.liked != false) delay(20) }
        // A write still on its way would put the like back after that.
        delay(500)
        val row = db.songs().get(song.id)!!
        assertEquals("unliked", false to 0L, row.liked to row.likedAt)
        row
    }
}
