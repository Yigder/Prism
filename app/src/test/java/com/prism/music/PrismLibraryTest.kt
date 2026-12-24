package com.prism.music

import com.prism.music.data.PrismLibrary
import com.prism.music.data.SavedAlbum
import com.prism.music.data.SmartField
import com.prism.music.data.SmartMatch
import com.prism.music.data.SmartRule
import com.prism.music.data.SmartRules
import com.prism.music.data.SmartSort
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Playlists and saved albums kept on the phone (no account): edits, and that they're still there next time. */
class PrismLibraryTest {
    private fun song(id: String) = Song(id, "Song $id", listOf(ArtistRef("Artist")), durationSec = 200)

    @Test
    fun playlistsAreMadeEditedAndKept() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road trip", listOf(song("a"), song("b"), song("a")))
        assertTrue(PrismLibrary.isPrismList(id))
        assertEquals(listOf("a", "b"), lib.list(id)!!.songs.map { it.id })

        assertEquals("only the new one is added", 1, lib.add(id, listOf(song("b"), song("c"))))
        lib.remove(id, "a")
        lib.reorder(id, listOf(song("c"), song("b")))
        lib.rename(id, "  Summer  ", "Windows down")
        lib.create("Second")

        // A fresh store reads what the first one wrote.
        val again = PrismLibrary(dir)
        val l = again.list(id)!!
        assertEquals("Summer", l.title)
        assertEquals("Windows down", l.description)
        assertEquals(listOf("c", "b"), l.songs.map { it.id })
        assertEquals(2, again.lists.value.size)
        assertEquals("the last one changed comes first", "Second", again.lists.value.first().title)

        again.delete(id)
        assertNull(PrismLibrary(dir).list(id))
        dir.deleteRecursively()
    }

    @Test
    fun albumsAreSavedOnThePhone() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        lib.saveAlbum(SavedAlbum("MPREb_1", "Hot Fuss", "Album • The Killers • 2004", null, "OLAK5uy_1", 1L))
        lib.saveAlbum(SavedAlbum("MPREb_2", "Sam's Town", "Album • The Killers • 2006", null, null, 2L))
        lib.saveAlbum(SavedAlbum("MPREb_1", "Hot Fuss", "Album • The Killers • 2004", null, "OLAK5uy_1", 3L))
        assertEquals(listOf("MPREb_1", "MPREb_2"), PrismLibrary(dir).albums.value.map { it.id })
        lib.unsaveAlbum("MPREb_1")
        assertFalse(PrismLibrary(dir).isSaved("MPREb_1"))
        assertTrue(PrismLibrary(dir).isSaved("MPREb_2"))
        dir.deleteRecursively()
    }

    /**
     * A smart playlist's rules are kept in prism.json (so a Library backup carries them); songs can't be added by hand,
     * and what it found is kept without moving it up the list.
     */
    @Test
    fun smartPlaylistsKeepTheirRules() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val rules = SmartRules(
            listOf(SmartRule(SmartField.BPM, min = 120.0, max = 140.0), SmartRule(SmartField.TAG, not = true, text = "gym")),
            SmartMatch.ANY, SmartSort.ENERGY, null,
        )
        val id = lib.createSmart("Fast", rules)
        val plain = lib.create("Plain")
        assertEquals("nothing added by hand", 0, lib.add(id, listOf(song("a"))))
        lib.keepFound(id, listOf(song("b"), song("c")))
        assertEquals("finding songs doesn't move it up", plain, lib.lists.value.first().id)

        val again = PrismLibrary(dir).list(id)!!
        assertEquals(rules, again.smart)
        assertEquals(listOf("b", "c"), again.songs.map { it.id })
        assertNull("a plain playlist has no rules", PrismLibrary(dir).list(plain)!!.smart)

        lib.setSmart(id, "Faster", rules.copy(limit = 25))
        assertEquals(25, PrismLibrary(dir).list(id)!!.smart!!.limit)
        assertEquals("Faster", PrismLibrary(dir).list(id)!!.title)
        dir.deleteRecursively()
    }

    /** A playlist copied from YouTube Music again is brought up to date: new songs in, removed ones out, no repeats. */
    @Test
    fun aCopiedPlaylistIsReplacedNotAddedTo() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road trip", listOf(song("a"), song("b")), "From YouTube Music")
        lib.replace(id, listOf(song("b"), song("c"), song("c")))
        assertEquals(listOf("b", "c"), PrismLibrary(dir).list(id)!!.songs.map { it.id })
        assertEquals("From YouTube Music", PrismLibrary(dir).list(id)!!.description)
        dir.deleteRecursively()
    }

    /** The YouTube mirror writes back only onto the playlist it read: an edit made in between is never written over. */
    @Test
    fun aMirrorWriteOnlyLandsOnThePlaylistItRead() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road trip", listOf(song("a")))
        val read = lib.list(id)!!
        lib.add(id, listOf(song("b")))
        val stale = lib.fromMirrorIf(id, { it.songs.map { s -> s.id } == read.songs.map { s -> s.id } }, "Road trip", "", listOf(song("a"), song("c")))
        assertFalse("the playlist changed after the read", stale)
        assertEquals(listOf("a", "b"), lib.list(id)!!.songs.map { it.id })
        val now = lib.list(id)!!
        assertTrue(lib.fromMirrorIf(id, { it.songs.map { s -> s.id } == now.songs.map { s -> s.id } }, "Road trip", "", listOf(song("a"), song("b"), song("c"))))
        assertEquals(listOf("a", "b", "c"), PrismLibrary(dir).list(id)!!.songs.map { it.id })
        dir.deleteRecursively()
    }

    /**
     * Review B1: the mirror's "written only if unchanged" said it wrote when another change won the race and nothing was
     * written (the old CAS retry ran the check again, found it false, but kept `wrote = true`). Another thread renames
     * the playlist while the check runs; whatever the order, the answer must match what the file holds.
     */
    @Test
    fun fromMirrorIfNeverReportsAWriteItDidNotMake() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("A", listOf(song("a")))
        val renamed = java.util.concurrent.CountDownLatch(1)
        var first = true
        val other = Thread { lib.rename(id, "X", ""); renamed.countDown() }
        val wrote = lib.fromMirrorIf(id, {
            if (first) {
                first = false
                other.start()
                // The old code lets the rename land here; with the write lock it waits until this write is done.
                renamed.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
            it.title == "A"
        }, "A", "", listOf(song("a"), song("m")))
        other.join(5_000)
        val songs = lib.list(id)!!.songs.map { it.id }
        if (wrote) assertEquals("it said it wrote: the mirror's songs are there", listOf("a", "m"), songs)
        else assertEquals("it said it didn't write: the songs are as they were", listOf("a"), songs)
        assertEquals("the rename is kept either way", "X", lib.list(id)!!.title)
        assertEquals(lib.lists.value, PrismLibrary(dir).lists.value)
        dir.deleteRecursively()
    }

    /**
     * Review B1: home sync and the UI write the library at once. After every round the file is there, reads, and holds
     * exactly what the library shows (no lost, stale or deleted write).
     */
    @Test
    fun concurrentWritersNeverLoseOrDeleteTheFile() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val a = lib.create("A", listOf(song("a")))
        val b = lib.create("B", listOf(song("b")))
        val file = java.io.File(dir, "prism.json")
        repeat(700) { round ->
            val gate = java.util.concurrent.CyclicBarrier(2)
            val sync = Thread {
                gate.await()
                lib.syncSongs(mapOf(a to listOf(song("a"), song("s$round"))))
            }
            val ui = Thread {
                gate.await()
                // The list stays small (five songs at most), so a round costs little: every call still writes.
                if (round % 2 == 0) lib.rename(b, "B$round", "") else lib.add(b, listOf(song("u${round % 5}")))
            }
            sync.start(); ui.start(); sync.join(); ui.join()
            assertTrue("round $round: prism.json is there", file.isFile)
            val again = PrismLibrary(dir)
            assertTrue("round $round: prism.json reads", again.readable)
            assertEquals("round $round: the file is what the library shows", lib.lists.value, again.lists.value)
        }
        dir.deleteRecursively()
    }

    /**
     * 1.9.1: a prism.json that doesn't read is kept beside the new one, and the library stays "not read" after a restart:
     * sync and the YouTube copies would take what's missing for deleted.
     */
    @Test
    fun aDamagedFileIsKeptAndSyncStaysAway() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val file = java.io.File(dir, "prism.json")
        file.writeText("""{"lists":[{"id":"prism:1","title":"Road""")
        val lib = PrismLibrary(dir)
        assertFalse(lib.readable)
        lib.create("After", listOf(song("a")))
        val kept = java.io.File(dir, PrismLibrary.DAMAGED)
        assertEquals("""{"lists":[{"id":"prism:1","title":"Road""", kept.readText())
        // The next start: what was made since is there, and it still isn't the whole library.
        val again = PrismLibrary(dir)
        assertEquals(listOf("After"), again.lists.value.map { it.title })
        assertFalse(again.readable)
        assertFalse(com.prism.music.data.PrismLists(again).loaded())
        again.create("Later")
        assertTrue("the damaged one isn't written over", kept.readText().endsWith("Road"))
        assertEquals(2, PrismLibrary(dir).lists.value.size)
        dir.deleteRecursively()
    }

    /** 1.9.2: "Start again from what's here": the playlists here are the library again, and the damaged file is still kept. */
    @Test
    fun startingAgainTakesWhatIsHereAndKeepsTheDamagedFile() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val torn = """{"lists":[{"id":"prism:1","title":"Road"""
        java.io.File(dir, "prism.json").writeText(torn)
        val lib = PrismLibrary(dir)
        assertFalse(lib.whole.value)
        lib.create("After", listOf(song("a")))
        // A file that can't be written: nothing changes, and it can be asked again.
        val blocked = java.io.File(dir, "prism.json.tmp").apply { mkdirs() }
        assertFalse(lib.startAgain())
        assertFalse(lib.readable)
        assertEquals(torn, java.io.File(dir, PrismLibrary.DAMAGED).readText())
        blocked.delete()

        assertTrue(lib.startAgain())
        assertTrue(lib.readable)
        assertTrue(lib.whole.value)
        assertTrue(com.prism.music.data.PrismLists(lib).loaded())
        assertEquals(torn, java.io.File(dir, PrismLibrary.KEPT).readText())
        val again = PrismLibrary(dir)
        assertTrue("and after a restart", again.readable)
        assertEquals(listOf("After"), again.lists.value.map { it.title })
        dir.deleteRecursively()
    }

    /** The same before anything was changed (the damaged file is still prism.json), and for a second damaged file: each is kept. */
    @Test
    fun everyDamagedFileIsKept() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val file = java.io.File(dir, "prism.json")
        file.writeText("first")
        assertTrue(PrismLibrary(dir).startAgain())
        assertTrue(PrismLibrary(dir).readable)
        file.writeText("second")
        PrismLibrary(dir).create("B")
        file.writeText("third")
        val lib = PrismLibrary(dir)
        lib.create("C")
        assertTrue(lib.startAgain())
        assertEquals(
            setOf("first", "second", "third"),
            dir.listFiles()!!.filter { it.name.startsWith(PrismLibrary.KEPT) }.map { it.readText() }.toSet(),
        )
        assertFalse(java.io.File(dir, PrismLibrary.DAMAGED).exists())
        assertEquals(listOf("C"), PrismLibrary(dir).lists.value.map { it.title })
        dir.deleteRecursively()
    }

    /** 1.9.1: a deleted playlist leaves its folder, which went on counting it. */
    @Test
    fun aDeletedPlaylistLeavesItsFolder() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val a = lib.create("A")
        val b = lib.create("B")
        lib.createFolder("Weekend", a)
        val folder = lib.folders.value.single().id
        lib.moveToFolder(b, folder)
        lib.moveToFolder("PL1", folder)
        lib.delete(a)
        assertEquals(setOf(b, "PL1"), lib.folders.value.single().playlists.toSet())
        // Deleted on another device.
        lib.syncLists(mapOf(b to null))
        assertEquals(listOf("PL1"), PrismLibrary(dir).folders.value.single().playlists)
        // A YouTube one, by its browse id.
        lib.leaveFolder("VLPL1")
        assertEquals(emptyList<String>(), PrismLibrary(dir).folders.value.single().playlists)
        dir.deleteRecursively()
    }

    /** 1.9.2: picked songs leave a playlist in one change (one write), however many they are, and the rest keep their order. */
    @Test
    fun pickedSongsLeaveInOneGo() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road", (1..6).map { song("$it") })
        var changes = 0
        val before = com.prism.music.sync.SyncSignal.listener
        com.prism.music.sync.SyncSignal.listener = { changes++ }
        try {
            lib.removeAll(id, setOf("1", "3", "6", "not in it"))
            lib.removeAll(id, emptySet())
        } finally { com.prism.music.sync.SyncSignal.listener = before }
        assertEquals(1, changes)
        assertEquals(listOf("2", "4", "5"), PrismLibrary(dir).list(id)!!.songs.map { it.id })
        dir.deleteRecursively()
    }

    /** 1.9.1: many albums in one write come out as they did one by one. */
    @Test
    fun manyAlbumsAreSavedInOneGo() {
        val one = Files.createTempDirectory("prismlib").toFile()
        val many = Files.createTempDirectory("prismlib").toFile()
        val albums = listOf("1", "2", "3").map { SavedAlbum("MPREb_$it", "Album $it", "", null, null, 5L) }
        val first = SavedAlbum("MPREb_0", "First", "", null, null, 1L)
        PrismLibrary(one).apply { saveAlbum(first); albums.forEach { a -> saveAlbum(a) } }
        PrismLibrary(many).apply { saveAlbum(first); saveAlbums(albums); saveAlbums(emptyList()) }
        assertEquals(PrismLibrary(one).albums.value, PrismLibrary(many).albums.value)
        one.deleteRecursively(); many.deleteRecursively()
    }

    /** F9: a deleted playlist is kept for 30 days, comes back as it was, and only then is gone for good. */
    @Test
    fun aDeletedPlaylistIsKeptThirtyDays() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val gone = ArrayList<String>()
        lib.onDeleted = { gone += it }
        val id = lib.create("Road", listOf(song("a"), song("local:1")))
        val folder = lib.createFolder("Trips", id)
        lib.delete(id)
        assertNull(lib.list(id))
        assertEquals("nothing of it is forgotten yet", emptyList<String>(), gone)
        assertFalse("never brought to another device", "Road" in lib.forBringing())

        // It is still there next time, and comes back with its songs and folder.
        val again = PrismLibrary(dir)
        again.onDeleted = { gone += it }
        assertEquals(listOf("Road"), again.deleted.value.map { it.title })
        assertEquals(30, again.deleted.value.single().daysLeft(again.deleted.value.single().deletedAt))
        val back = again.restore(id)!!
        assertEquals(listOf("a", "local:1"), again.list(back)!!.songs.map { it.id })
        assertEquals(folder, again.folderOf(back)?.id)
        assertTrue(again.deleted.value.isEmpty())

        again.delete(back)
        val at = again.deleted.value.single().deletedAt
        val day = 24L * 60 * 60 * 1000
        again.purgeDeleted(at + 30 * day - 1)
        assertEquals(1, again.deleted.value.size)
        again.purgeDeleted(at + 30 * day)
        assertTrue(again.deleted.value.isEmpty())
        assertEquals(listOf(back), gone)
        assertNull(again.restore(back))

        val other = again.create("Second")
        again.delete(other)
        again.deleteForever(other)
        assertTrue(PrismLibrary(dir).deleted.value.isEmpty())
        assertEquals(listOf(back, other), gone)
        dir.deleteRecursively()
    }

    /** F9: a kept copy goes only once a playlist here has all its songs, and a restore never makes a second one. */
    @Test
    fun aKeptCopyStaysUntilItsSongsAreBack() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road", listOf(song("a"), song("b")))
        val was = lib.list(id)!!
        lib.delete(id)
        // Restored on another device: its details come first, its songs after.
        val there = was.copy(id = "prism:there", songs = emptyList(), restoredFrom = id)
        lib.syncLists(mapOf(there.id to there))
        assertEquals("a stop here would lose the songs", listOf("a", "b"), lib.deletedCopy(id)!!.list!!.songs.map { it.id })
        lib.syncSongs(mapOf(there.id to listOf(song("b"), song("a"), song("c"))))
        assertNull(lib.deletedCopy(id))

        // An older, shorter one brought from another device doesn't take the copy, nor stand in for it.
        val second = lib.create("Second", listOf(song("vid_aaaaaa1")))
        val older = lib.forBringing()
        lib.add(second, listOf(song("vid_bbbbbb2")))
        lib.delete(second)
        lib.mergeFrom(older)
        assertEquals(listOf("vid_aaaaaa1"), lib.list(second)!!.songs.map { it.id })
        val back = lib.restore(second)!!
        assertEquals(listOf("vid_aaaaaa1", "vid_bbbbbb2"), lib.list(back)!!.songs.map { it.id })

        // Stopped after the playlist was back and before its copy went: the next Restore only takes the copy away.
        lib.delete(back)
        val copies = java.io.File(dir, PrismLibrary.DELETED).readText()
        val again = lib.restore(back)!!
        java.io.File(dir, PrismLibrary.DELETED).writeText(copies)
        val next = PrismLibrary(dir)
        assertEquals(again, next.restore(back))
        assertEquals(1, next.lists.value.count { it.title == "Second" && it.songs.size == 2 })
        assertTrue(next.deleted.value.isEmpty())
        dir.deleteRecursively()
    }

    /** F9: another device's delete: the copy is kept before the playlist goes, so a stop between the two loses nothing. */
    @Test
    fun anotherDevicesDeleteKeepsTheCopyFirst() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val id = lib.create("Road", listOf(song("a")))
        var kept: Boolean? = null
        val before = com.prism.music.sync.SyncSignal.listener
        com.prism.music.sync.SyncSignal.listener = { if (kept == null) kept = PrismLibrary(dir).deletedCopy(id) != null }
        try { lib.syncLists(mapOf(id to null)) } finally { com.prism.music.sync.SyncSignal.listener = before }
        assertEquals(true, kept)
        dir.deleteRecursively()
    }

    /** F12: a folder can sit in one other folder, never deeper or in a loop, and deleting the outer one keeps what's in it. */
    @Test
    fun foldersGoOneLevelDeep() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        val lib = PrismLibrary(dir)
        val outer = lib.createFolder("Outer", "p1")
        val inner = lib.createFolder("Inner", "p2")
        val third = lib.createFolder("Third")
        fun parent(id: String) = lib.folders.value.let { all -> PrismLibrary.parentOf(all.first { it.id == id }, all)?.id }
        lib.moveFolder(inner, outer)
        assertEquals(outer, parent(inner))
        assertEquals(listOf("p1", "p2"), PrismLibrary.playlistsIn(lib.folders.value.first { it.id == outer }, lib.folders.value))
        lib.moveFolder(third, inner) // no third level
        lib.moveFolder(outer, third) // a folder with folders stays at the top
        lib.moveFolder(outer, inner) // no loop
        lib.moveFolder(outer, outer)
        assertNull(parent(third))
        assertNull(parent(outer))
        assertEquals(outer, parent(inner))
        assertEquals("still there next time", outer, PrismLibrary(dir).folders.value.first { it.id == inner }.parent)

        // Two devices moving at once: both show at the top, nothing loops.
        lib.syncFolderParents(mapOf(outer to inner))
        assertNull(parent(outer))
        assertNull(parent(inner))
        lib.syncFolderParents(mapOf(outer to null))

        lib.deleteFolder(outer)
        assertNull(parent(inner))
        assertEquals(listOf("p2"), lib.folders.value.first { it.id == inner }.playlists)
        lib.moveFolder(third, inner)
        lib.moveToFolder("p3", third)
        lib.deleteFolder(third)
        assertEquals("an inner folder's playlists move up", listOf("p2", "p3"), lib.folders.value.first { it.id == inner }.playlists)
        dir.deleteRecursively()
    }

    /** F12: a library file from before folders could nest reads as it did, and a brought one keeps its nesting. */
    @Test
    fun nestedFoldersInFilesAndBackups() {
        val dir = Files.createTempDirectory("prismlib").toFile()
        File(dir, "prism.json").writeText("""{"folders":[{"id":"folder:a","name":"Old","playlists":["p1"],"createdAt":1}]}""")
        val lib = PrismLibrary(dir)
        assertNull(lib.folders.value.single().parent)
        val inner = lib.createFolder("Inner")
        lib.moveFolder(inner, "folder:a")
        val fresh = Files.createTempDirectory("prismlib").toFile()
        val other = PrismLibrary(fresh)
        other.mergeFrom(lib.forBringing())
        assertEquals("folder:a", other.folders.value.first { it.id == inner }.parent)
        dir.deleteRecursively(); fresh.deleteRecursively()
    }
}
