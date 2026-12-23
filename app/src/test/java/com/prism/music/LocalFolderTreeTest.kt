package com.prism.music

import android.net.Uri
import com.prism.music.data.local.LocalMusic
import com.prism.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.9.2 F7 (#775, #858): the tree behind Local files' Folders section. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LocalFolderTreeTest {
    private fun track(id: Int, folder: String) = LocalMusic.Track(
        song = Song("${Song.LOCAL_PREFIX}$id", "Song $id"), uri = Uri.EMPTY, albumId = 1, trackNumber = 0, year = 0,
        addedAt = 0, mime = "audio/mpeg", size = 1, folder = folder,
    )

    @Test fun foldersInFoldersThenSongs() {
        val tree = LocalMusic.folderTree(
            listOf(track(1, "Music/Old/A/"), track(2, "Music/Old/B/"), track(3, "Music/"), track(4, "Music 2/"), track(5, ""), track(6, "1234-ABCD:Music/")),
        )
        assertEquals(listOf("1234-ABCD:Music/", "Music 2/", "Music/"), tree.folders.map { it.path })
        assertEquals("the card's folder isn't the phone's", listOf("1234-ABCD: Music", "Music 2", "Music"), tree.folders.map { it.name })
        assertEquals("files at the top of a storage", listOf(5), tree.tracks.map { it.song.id.removePrefix(Song.LOCAL_PREFIX).toInt() })
        assertEquals(6, tree.count)
        val music = tree.find("Music/")!!
        assertEquals(3, music.count)
        assertEquals("a folder with no files of its own is there too", listOf("Old"), music.folders.map { it.name })
        assertEquals(listOf("A", "B"), music.folders[0].folders.map { it.name })
        assertEquals("Music/Old/", tree.parentOf("Music/Old/A/"))
        assertEquals("Music/", tree.parentOf("Music/Old/"))
        assertEquals("", tree.parentOf("Music/"))
        assertEquals(null, tree.find("Gone/"))
    }
}
