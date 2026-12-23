package com.prism.music

import com.prism.music.data.GoneSongs
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 (1.9.2): songs a playlist can't play any more, found again and only replaced after a yes. */
class GoneSongsTest {
    private fun song(id: String, title: String = "Song $id", artist: String = "Ann", sec: Int = 200, gone: Boolean = false) =
        Song(id, title, listOf(ArtistRef(artist)), durationSec = sec, unavailable = gone)

    // Gone, not out yet and region-locked rows look the same in YouTube's answer, so all greyed songs count, once.
    @Test fun `only greyed songs with nothing to play them count`() {
        val list = listOf(
            song("fine"), song("gone", gone = true), song("picked", gone = true), song("saved", gone = true),
            song("local:1", gone = true),
        )
        assertEquals(listOf("gone"), GoneSongs.of(list, setOf("picked"), onPhone = { it == "saved" }).map { it.id })
    }

    @Test fun `a song with a picked version is no longer greyed`() {
        val list = listOf(song("a", gone = true), song("b", gone = true))
        assertEquals(listOf(false, true), GoneSongs.withPicks(list, setOf("a")).map { it.unavailable })
    }

    @Test fun `the same song by the same artist and length is sure`() = runBlocking {
        val old = song("old", "Golden Hour", gone = true)
        val found = GoneSongs.find(old, songs = { listOf(old, song("new", "Golden Hour", sec = 201)) }, videos = { emptyList() })
        assertEquals("new", found.sure?.id)
    }

    @Test fun `another artist's song of the same name is never sure`() = runBlocking {
        val old = song("old", "Golden Hour", gone = true)
        val found = GoneSongs.find(old, songs = { listOf(song("other", "Golden Hour", artist = "Bob", sec = 200)) }, videos = { emptyList() })
        assertNull(found.sure)
        assertEquals(listOf("other"), found.choices.map { it.id })
    }

    @Test fun `a video found instead is a choice, not a sure match, and greyed finds are left out`() = runBlocking {
        val old = song("old", "Golden Hour", gone = true)
        val video = song("video", "Golden Hour (Official Video)").copy(isVideo = true)
        val found = GoneSongs.find(old, songs = { listOf(song("greyed", "Golden Hour", gone = true)) }, videos = { listOf(video) })
        assertNull(found.sure)
        assertEquals(listOf("video"), found.choices.map { it.id })
    }

    @Test fun `replacing keeps the place in the list`() {
        val list = listOf(song("a"), song("old", gone = true), song("c"))
        val (out, done) = GoneSongs.replaced(list, mapOf("old" to song("new")))
        assertEquals(listOf("a", "new", "c"), out.map { it.id })
        assertEquals(setOf("old"), done)
    }

    @Test fun `a new song already in the list leaves the old one`() {
        val list = listOf(song("a"), song("old", gone = true), song("older", gone = true))
        val (out, done) = GoneSongs.replaced(list, mapOf("old" to song("a"), "older" to song("new")))
        assertEquals(listOf("a", "old", "new"), out.map { it.id })
        assertEquals(setOf("older"), done)
    }

    /** A playlist of ids, whose slot is "s:" + id, that can be told to fail a step. */
    private class Fake(val ids: MutableList<String>, val failing: Set<String> = emptySet()) : GoneSongs.Playlist {
        private fun step(name: String) { if (name in failing) throw java.io.IOException(name) }
        private var reads = 0
        override suspend fun slots(): Map<String, String> { step("read${++reads}"); return ids.associateWith { "s:$it" } }
        override suspend fun add(ids: List<String>) { step("add"); this.ids += ids }
        override suspend fun move(slot: String, before: String) {
            step("move")
            val id = slot.removePrefix("s:")
            ids.remove(id)
            ids.add(ids.indexOf(before.removePrefix("s:")), id)
        }
        override suspend fun remove(videoId: String, slot: String) { step("remove"); ids.remove(videoId) }
    }

    private val pair = listOf(song("old", gone = true) to song("new"))
    private fun run(fake: Fake, pairs: List<Pair<Song, Song>> = pair) = runBlocking { GoneSongs.replaceInPlaylist(pairs, fake) }
    private fun fake(vararg failing: String) = Fake(mutableListOf("a", "old", "c"), failing.toSet())

    @Test fun `on YouTube the new song takes the old one's place`() {
        val fake = fake()
        val out = run(fake)
        assertEquals(listOf("a", "new", "c"), fake.ids)
        assertEquals(1, out.done.size)
    }

    @Test fun `if adding fails nothing is taken out`() {
        val fake = fake("add")
        val out = run(fake)
        assertEquals(listOf("a", "old", "c"), fake.ids)
        assertEquals(listOf("old"), out.notAdded.map { it.id })
    }

    @Test fun `if the playlist can't be read after adding nothing is taken out`() {
        val fake = fake("read2")
        val out = run(fake)
        assertTrue(out.unread)
        assertTrue("old" in fake.ids)
    }

    @Test fun `if moving fails the new song stays at the end`() {
        val fake = fake("move")
        val out = run(fake)
        assertEquals(listOf("a", "c", "new"), fake.ids)
        assertEquals(setOf("old"), out.atEnd)
    }

    @Test fun `if taking the old one out fails both stay and it says so`() {
        val fake = fake("remove")
        val out = run(fake)
        assertEquals(listOf("a", "new", "old", "c"), fake.ids)
        assertEquals(1, out.bothThere.size)
    }

    @Test fun `a new song the playlist already has never costs the old one`() {
        val fake = fake()
        val out = run(fake, listOf(song("old", gone = true) to song("c")))
        assertEquals(listOf("a", "old", "c"), fake.ids)
        assertEquals(listOf("old"), out.notAdded.map { it.id })
    }
}
