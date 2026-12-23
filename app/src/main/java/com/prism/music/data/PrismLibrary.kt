package com.prism.music.data

import com.prism.music.R
import com.prism.music.tr
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.Song
import com.prism.music.data.model.songCount
import com.prism.music.playback.together.fromPeer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** A playlist kept on the phone, made in Prism without a YouTube Music account. */
@Serializable
data class PrismList(
    val id: String,
    val title: String,
    val description: String = "",
    val songs: List<Song> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * A smart playlist's rules (1.8.3): its songs are what they find, worked out again as it opens; [songs] keeps the
     * last of them for what plays it without opening it (Home, Android Auto, a tile's menu).
     */
    val smart: SmartRules? = null,
    /** The id it was deleted under, when it came back from "Recently deleted" ([PrismLibrary.restore]). */
    val restoredFrom: String? = null,
) {
    fun item() = PlaylistItem(
        id, title,
        if (smart != null) tr(R.string.smart_playlist_n, songCount(songs.size)) else tr(R.string.prism_playlist, songCount(songs.size)),
        songs.firstOrNull()?.thumbnail,
        owned = true,
    )
}

/** An album saved to the library on the phone (the bookmark on an album page, without an account). */
@Serializable
data class SavedAlbum(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String? = null,
    val playlistId: String? = null,
    val savedAt: Long,
) {
    fun item() = AlbumItem(id, title, subtitle, thumbnail, playlistId)
}

/**
 * A YouTube playlist saved to the library on the phone, without an account (H7): a bookmark, opened live from YouTube
 * each time, so it follows the playlist's own changes. [id] is the playlist's browse id or plain id, as it was opened.
 */
@Serializable
data class SavedPlaylist(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String? = null,
    val savedAt: Long,
) {
    fun item() = PlaylistItem(id, title, subtitle, thumbnail)
}

/** A folder of playlists in Library (1.7.6): Prism's own, YouTube's and saved ones alike, by id. */
@Serializable
data class PlaylistFolder(
    val id: String,
    val name: String,
    val playlists: List<String> = emptyList(),
    val createdAt: Long,
    /** The folder this one sits in (F12, two levels at most): read it through [PrismLibrary.parentOf], never alone. */
    val parent: String? = null,
)

/**
 * A deleted playlist's kept copy, for "Recently deleted" (30 days). [list]: one of Prism's own, as it was. [songs]: one
 * of the listener's on YouTube (restoring makes a new one). [saved]: one saved from someone else. Kept in a file of its
 * own, so it is never synced, mirrored or brought to another device as a playlist. [short]: YouTube didn't give all of
 * its songs before it was deleted.
 */
@Serializable
data class DeletedPlaylist(
    val id: String,
    val title: String,
    val deletedAt: Long,
    val list: PrismList? = null,
    val songs: List<Song> = emptyList(),
    val saved: SavedPlaylist? = null,
    val folder: String? = null,
    val thumbnail: String? = null,
    val short: Boolean = false,
) {
    /** Whole days left before it goes for good (1 on the last day); 0 once it's due. */
    fun daysLeft(now: Long): Int = ((deletedAt + KEEP_MS - now + DAY_MS - 1) / DAY_MS).coerceAtLeast(0).toInt()

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
        const val KEEP_MS = 30 * DAY_MS
    }
}

@Serializable
private data class DeletedFile(val playlists: List<DeletedPlaylist> = emptyList())

@Serializable
private data class PrismLibraryFile(
    val lists: List<PrismList> = emptyList(),
    val albums: List<SavedAlbum> = emptyList(),
    val playlists: List<SavedPlaylist> = emptyList(),
    val folders: List<PlaylistFolder> = emptyList(),
)

/**
 * Playlists and saved albums kept on the phone, for listeners who don't sign in (and anyone who wants a list that's only
 * Prism's). One JSON file in `files/library/` (so it's in backups), written whole on every change, through a temporary file.
 * Playlists' ids start with [PREFIX], which is how the playlist page knows one.
 */
class PrismLibrary(private val dir: File) {
    /**
     * Whether the file could be read (or there was none yet). False: sync leaves the library alone this run, so a file
     * that didn't read never deletes the other devices' playlists. Declared before [data], which reads the file.
     */
    val readable: Boolean get() = _whole.value
    private val _whole = MutableStateFlow(true)
    /** [readable], as it changes: Settings → Sync says when it's false and offers to [startAgain]. */
    val whole: StateFlow<Boolean> = _whole
    /** prism.json itself didn't read, and is still where it was (under [lock]). */
    private var unread = false
    private val file = File(dir, "prism.json")
    private val damaged = File(dir, DAMAGED)
    /**
     * Every change is read, applied once and written under this lock (review B1, 1.9.0): home sync and the YouTube
     * mirror write from background threads while the UI writes too. Without it a change could be applied twice (a
     * retry of the update), a check say it wrote when it didn't, a stale copy be written over a newer one, or two
     * writers' temporary files meet and take prism.json away.
     */
    private val lock = Any()
    private val data = MutableStateFlow(read())
    private val _lists = MutableStateFlow(data.value.lists)
    private val _albums = MutableStateFlow(data.value.albums)
    private val _playlists = MutableStateFlow(data.value.playlists)
    private val _folders = MutableStateFlow(data.value.folders)

    private val deletedFile = File(dir, DELETED)
    private val _deleted = MutableStateFlow(readDeleted())
    /** Deleted playlists' kept copies, the last deleted first ("Recently deleted"). */
    val deleted: StateFlow<List<DeletedPlaylist>> = _deleted

    /** Library's playlist folders, in the order they were made. */
    val folders: StateFlow<List<PlaylistFolder>> = _folders

    fun folderOf(playlistId: String): PlaylistFolder? = _folders.value.firstOrNull { f -> f.playlists.any { samePlaylist(it, playlistId) } }

    /** A new folder named [name], with [playlistId] in it if given; its id. */
    fun createFolder(name: String, playlistId: String? = null): String {
        val id = "folder:" + UUID.randomUUID().toString().replace("-", "").take(10)
        change { lib ->
            val out = lib.folders.map { f -> f.copy(playlists = f.playlists.filterNot { p -> playlistId != null && samePlaylist(p, playlistId) }) }
            lib.copy(folders = out + PlaylistFolder(id, name.trim().ifBlank { tr(R.string.folder) }, listOfNotNull(playlistId), System.currentTimeMillis()))
        }
        return id
    }

    fun renameFolder(id: String, name: String) = change { lib ->
        lib.copy(folders = lib.folders.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    }

    /**
     * The folder goes and what was inside moves up: folders in it come to Library's list, its playlists to the folder it
     * sat in, or to Library's list.
     */
    fun deleteFolder(id: String) = change { lib ->
        val gone = lib.folders.firstOrNull { it.id == id } ?: return@change lib
        val outer = parentOf(gone, lib.folders)?.id
        lib.copy(folders = lib.folders.filterNot { it.id == id }.map { f ->
            val freed = if (f.parent == id) f.copy(parent = null) else f
            if (freed.id == outer) freed.copy(playlists = freed.playlists + gone.playlists) else freed
        })
    }

    /** Puts the folder [id] in the folder [into], or back in Library's list when it's null. Ignored if [canHold] says no. */
    fun moveFolder(id: String, into: String?) = change { lib ->
        val folder = lib.folders.firstOrNull { it.id == id } ?: return@change lib
        if (into != null && lib.folders.none { it.id == into && canHold(it, folder, lib.folders) }) return@change lib
        lib.copy(folders = lib.folders.map { f ->
            when (f.id) {
                id -> f.copy(parent = into)
                // It shows at the top, so whatever it still says it sits in (two moves at once on two devices) goes.
                into -> f.copy(parent = null)
                else -> f
            }
        })
    }

    /** Puts the playlist in [folderId] (out of any other), or out of every folder when it's null. */
    fun moveToFolder(playlistId: String, folderId: String?) = change { lib ->
        lib.copy(folders = lib.folders.map { f ->
            val without = f.playlists.filterNot { samePlaylist(it, playlistId) }
            if (f.id == folderId) f.copy(playlists = without + playlistId) else f.copy(playlists = without)
        })
    }

    private fun List<PlaylistFolder>.without(ids: Set<String>): List<PlaylistFolder> =
        map { f -> f.copy(playlists = f.playlists.filterNot { p -> ids.any { samePlaylist(it, p) } }) }

    /** A YouTube playlist was deleted: out of its folder, which would go on counting it. */
    fun leaveFolder(playlistId: String) { if (folderOf(playlistId) != null) moveToFolder(playlistId, null) }

    /** Newest change first. */
    val lists: StateFlow<List<PrismList>> = _lists
    /** Newest saved first. */
    val albums: StateFlow<List<SavedAlbum>> = _albums
    /** YouTube playlists saved on the phone, newest saved first. */
    val playlists: StateFlow<List<SavedPlaylist>> = _playlists

    fun list(id: String): PrismList? = _lists.value.firstOrNull { it.id == id }
    fun isSaved(albumId: String) = _albums.value.any { it.id == albumId }
    fun isPlaylistSaved(id: String) = _playlists.value.any { samePlaylist(it.id, id) }

    /** A new playlist named [title] (with [songs] in it); its id. */
    fun create(title: String, songs: List<Song> = emptyList(), description: String = ""): String =
        add(title.trim().ifBlank { tr(R.string.my_playlist) }, description, songs.distinctBy { it.id })

    /** A new smart playlist (1.8.3); its id. Its songs come when it's first worked out. */
    fun createSmart(title: String, rules: SmartRules): String =
        add(title.trim().ifBlank { tr(R.string.smart_playlist) }, "", emptyList(), rules.ordered())

    private fun add(title: String, description: String, songs: List<Song>, smart: SmartRules? = null): String {
        val now = System.currentTimeMillis()
        val id = newId()
        change { it.copy(lists = listOf(PrismList(id, title, description, songs, now, now, smart = smart)) + it.lists) }
        return id
    }

    private fun newId() = PREFIX + UUID.randomUUID().toString().replace("-", "").take(12)

    /** A smart playlist's new name and rules. */
    fun setSmart(id: String, title: String, rules: SmartRules) = edit(id) { it.copy(title = title.trim().ifBlank { it.title }, smart = rules.ordered()) }

    /**
     * What a smart playlist found, kept for what plays it unopened: neither its place among the playlists nor its
     * "changed" time moves (it's the same playlist), and nothing is written when it found the same.
     */
    fun keepFound(id: String, songs: List<Song>) {
        val l = _lists.value.firstOrNull { it.id == id } ?: return
        if (l.smart == null || l.songs.map { it.id } == songs.map { it.id }) return
        change { lib -> lib.copy(lists = lib.lists.map { if (it.id == id) it.copy(songs = songs) else it }) }
    }

    fun rename(id: String, title: String, description: String) = edit(id) { it.copy(title = title.trim().ifBlank { it.title }, description = description.trim()) }

    /** Deletes one of Prism's playlists; a copy stays in [deleted] for 30 days. */
    fun delete(id: String) {
        // Kept first: a stop between the two writes leaves the playlist, not neither.
        list(id)?.let { keepDeleted(copyOf(it, folderOf(id)?.id)) }
        change { it.copy(lists = it.lists.filterNot { l -> l.id == id }, folders = it.folders.without(setOf(id))) }
        deleteListeners.forEach { runCatching { it(id) } }
    }

    private fun copyOf(l: PrismList, folder: String?) = DeletedPlaylist(l.id, l.title, System.currentTimeMillis(), list = l, folder = folder)

    fun deletedCopy(id: String): DeletedPlaylist? = _deleted.value.firstOrNull { samePlaylist(it.id, id) }

    /** Keeps [copy] in "Recently deleted" (in place of an older one of the same playlist). */
    fun keepDeleted(copy: DeletedPlaylist) {
        var over = emptyList<DeletedPlaylist>()
        changeDeleted { all ->
            val next = listOf(copy) + all.filterNot { samePlaylist(it.id, copy.id) }
            over = next.drop(MAX_DELETED)
            next.take(MAX_DELETED)
        }
        over.forEach { onDeleted(it.id) }
    }

    /**
     * Brings a kept copy back: one of Prism's own as it was (and into its folder), a saved one saved again. The id it
     * is back under; null: nothing kept that this can bring back (a playlist of the listener's on YouTube is made again
     * by the app).
     *
     * One of Prism's own gets a new id ([PrismList.restoredFrom] keeps the old one): to sync it is a new playlist, so no
     * older deletion can take it, and a paired Prism of an earlier version takes its songs too (under the old id its
     * sync engine would read the empty playlist it first makes as every song removed).
     */
    fun restore(id: String): String? = synchronized(lock) { restoreNow(id) }

    private fun restoreNow(id: String): String? {
        val copy = deletedCopy(id) ?: return null
        val list = copy.list
        val saved = copy.saved
        if (list == null && saved == null) return null
        val now = System.currentTimeMillis()
        // Here again already, with all its songs (a stop before the copy went, say): it stays as it is.
        val here = returned(copy, _lists.value)
        val back = if (list == null) copy.id else here?.id ?: newId()
        change { lib ->
            val next = when {
                list == null -> lib.copy(playlists = listOf(saved!!.copy(savedAt = now)) + lib.playlists.filterNot { samePlaylist(it.id, saved.id) })
                here != null -> lib
                else -> lib.copy(lists = listOf(list.copy(id = back, updatedAt = now, restoredFrom = list.id)) + lib.lists)
            }
            next.copy(folders = next.folders.map { f ->
                if (f.id == copy.folder && f.playlists.none { samePlaylist(it, back) }) f.copy(playlists = f.playlists + back) else f
            })
        }
        dropDeleted(copy.id)
        return back
    }

    /** The kept copy goes, without [onDeleted]: the playlist is back. */
    fun dropDeleted(id: String) = changeDeleted { all -> all.filterNot { samePlaylist(it.id, id) } }

    /** "Delete now": the kept copy goes for good. */
    fun deleteForever(id: String) {
        val copy = deletedCopy(id) ?: return
        dropDeleted(copy.id)
        onDeleted(copy.id)
    }

    /** Copies kept for 30 days go for good. */
    fun purgeDeleted(now: Long = System.currentTimeMillis()) {
        _deleted.value.filter { it.daysLeft(now) == 0 }.forEach { deleteForever(it.id) }
    }

    /**
     * The playlist among [lists] that [copy] is back as (restored here or on another device); null while it has fewer
     * songs than the copy (they come after its details, and songs on the phone never do).
     */
    private fun returned(copy: DeletedPlaylist, lists: List<PrismList>): PrismList? = copy.list?.let { was ->
        lists.firstOrNull { l ->
            (l.id == was.id || l.restoredFrom == was.id) && (l.smart != null || l.songs.mapTo(HashSet()) { it.id }.containsAll(was.songs.map { it.id }))
        }
    }

    /** A kept copy of a playlist that is here again has nothing left to do. */
    private fun dropReturned() {
        if (_deleted.value.isNotEmpty()) changeDeleted { all -> all.filter { returned(it, _lists.value) == null } }
    }

    private fun readDeleted(): List<DeletedPlaylist> = runCatching {
        if (!deletedFile.isFile) emptyList()
        else InnerTube.json.decodeFromString(DeletedFile.serializer(), deletedFile.readText()).playlists
    }.getOrElse {
        // Put aside, not written over.
        runCatching { Files.move(deletedFile.toPath(), File(dir, "$DELETED.bad").toPath(), StandardCopyOption.REPLACE_EXISTING) }
        emptyList()
    }

    private fun changeDeleted(f: (List<DeletedPlaylist>) -> List<DeletedPlaylist>) {
        synchronized(lock) {
            val next = f(_deleted.value)
            if (next == _deleted.value) return
            _deleted.value = next
            runCatching {
                dir.mkdirs()
                val tmp = File(dir, "$DELETED.tmp")
                java.io.FileOutputStream(tmp).use {
                    it.write(InnerTube.json.encodeToString(DeletedFile.serializer(), DeletedFile(next)).toByteArray())
                    it.fd.sync()
                }
                Files.move(tmp.toPath(), deletedFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
        }
    }

    /** A playlist is gone for good (1.8.8: its saved transitions go with it, [TransitionStore.forgetPlaylist]). */
    @Volatile var onDeleted: (String) -> Unit = {}

    /** More to tell when a playlist is deleted (sync 1b: its YouTube mirror goes too, [PrismPlaylistMirror]). */
    private val deleteListeners = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()

    fun addDeleteListener(f: (String) -> Unit) { deleteListeners += f }

    /**
     * Sync 1b: the playlist as its YouTube mirror has it, changed elsewhere (title, description and songs in one change).
     * A smart playlist's songs are its rules', so it's never taken from a mirror. Only if the playlist still passes
     * [still] at the moment it's written (checked and written under the file's own lock): an edit made while a sync ran
     * is never written over. Whether it was written.
     */
    fun fromMirrorIf(id: String, still: (PrismList) -> Boolean, title: String, description: String, songs: List<Song>): Boolean {
        var wrote = false
        change { lib ->
            val l = lib.lists.firstOrNull { it.id == id } ?: return@change lib
            if (l.smart != null || !still(l)) return@change lib
            // [change] runs this once, under the lock, and writes what it returns: true means it was written.
            wrote = true
            val changed = l.copy(
                title = title.trim().ifBlank { l.title }.take(200), description = description.trim().take(2_000),
                songs = songs.distinctBy { s -> s.id }, updatedAt = System.currentTimeMillis(),
            )
            lib.copy(lists = listOf(changed) + lib.lists.filterNot { it.id == id })
        }
        return wrote
    }

    /** Adds the songs not in it yet, at the end; how many were added. */
    fun add(id: String, songs: List<Song>): Int {
        // A smart playlist's songs are what its rules find.
        if (list(id)?.smart != null) return 0
        var added = 0
        edit(id) { l ->
            val have = l.songs.map { it.id }.toHashSet()
            val fresh = songs.filter { have.add(it.id) }
            added = fresh.size
            l.copy(songs = l.songs + fresh)
        }
        return added
    }

    fun remove(id: String, songId: String) = edit(id) { l -> l.copy(songs = l.songs.filterNot { it.id == songId }) }

    /** Takes these songs out in one change (L5: Undo after adding to several playlists). */
    fun removeAll(id: String, songIds: Set<String>) { if (songIds.isNotEmpty()) edit(id) { l -> l.copy(songs = l.songs.filterNot { it.id in songIds }) } }

    /** Puts the songs in this order (a reordered copy of the playlist's own songs). */
    fun reorder(id: String, songs: List<Song>) = edit(id) { l ->
        val ids = l.songs.map { it.id }.toSet()
        l.copy(songs = songs.filter { it.id in ids }.distinctBy { it.id })
    }

    /** Makes the playlist exactly [songs] (a copy brought up to date). */
    fun replace(id: String, songs: List<Song>) = edit(id) { l -> l.copy(songs = songs.distinctBy { it.id }) }

    fun saveAlbum(album: SavedAlbum) = change { it.copy(albums = listOf(album) + it.albums.filterNot { a -> a.id == album.id }) }

    /** Saves [albums] in one write, the last one first (as when they're saved one by one). */
    fun saveAlbums(albums: List<SavedAlbum>) {
        if (albums.isEmpty()) return
        val ids = albums.mapTo(HashSet()) { it.id }
        change { it.copy(albums = albums.asReversed().distinctBy { a -> a.id } + it.albums.filterNot { a -> a.id in ids }) }
    }

    fun unsaveAlbum(id: String) = change { it.copy(albums = it.albums.filterNot { a -> a.id == id }) }

    fun savePlaylist(p: SavedPlaylist) = change { it.copy(playlists = listOf(p) + it.playlists.filterNot { s -> samePlaylist(s.id, p.id) }) }
    fun unsavePlaylist(id: String) = change { it.copy(playlists = it.playlists.filterNot { s -> samePlaylist(s.id, id) }) }

    /**
     * The library for another of the listener's devices ("Bring your Prism", 1.8.0), in this file's own format: the
     * phone's files leave their playlists (their names never go).
     */
    fun forBringing(): String {
        val lib = data.value
        val out = lib.copy(lists = lib.lists.map { l -> l.copy(songs = l.songs.filterNot { it.isLocal }) })
        return InnerTube.json.encodeToString(PrismLibraryFile.serializer(), out)
    }

    /**
     * Another device's library ([forBringing]) merged into this one: playlists by id (one on both keeps the copy changed
     * last), saved albums and playlists added if missing, folders by id (their playlists joined). Nothing here goes.
     * Songs only from YouTube ([com.prism.music.playback.together.fromPeer]). How many playlists and albums came.
     */
    fun mergeFrom(text: String): Pair<Int, Int> {
        val theirs = runCatching { InnerTube.json.decodeFromString(PrismLibraryFile.serializer(), text) }.getOrNull() ?: return 0 to 0
        var lists = 0
        var albums = 0
        change { mine ->
            val byId = mine.lists.associateBy { it.id }.toMutableMap()
            for (l in theirs.lists.take(MAX_BROUGHT)) {
                if (!isPrismList(l.id) || l.id.length > 80) continue
                val have = byId[l.id]
                if (have != null && have.updatedAt >= l.updatedAt) continue
                val songs = l.songs.filterNot { it.isLocal }.mapNotNull { it.fromPeer() }.distinctBy { it.id }.take(MAX_SONGS)
                byId[l.id] = l.copy(title = l.title.take(200), description = l.description.take(2_000), songs = songs)
                if (have == null) lists++
            }
            val outAlbums = mine.albums.toMutableList()
            for (a in theirs.albums.take(MAX_BROUGHT)) if (a.id.length <= 80 && outAlbums.none { it.id == a.id }) {
                outAlbums += a.copy(title = a.title.take(300), subtitle = a.subtitle.take(300), thumbnail = a.thumbnail?.takeIf { it.startsWith("https://") })
                albums++
            }
            val outPlaylists = mine.playlists.toMutableList()
            for (p in theirs.playlists.take(MAX_BROUGHT)) if (p.id.length <= 120 && outPlaylists.none { samePlaylist(it.id, p.id) }) {
                outPlaylists += p.copy(title = p.title.take(300), subtitle = p.subtitle.take(300), thumbnail = p.thumbnail?.takeIf { it.startsWith("https://") })
            }
            // A playlist sits in one folder at most: one already in a folder here stays where it is.
            val placed = mine.folders.flatMapTo(HashSet()) { it.playlists }
            val outFolders = mine.folders.toMutableList()
            for (f in theirs.folders.take(MAX_BROUGHT)) {
                if (f.id.length > 80) continue
                val i = outFolders.indexOfFirst { it.id == f.id }
                val fresh = f.playlists.filter { p -> p.length <= 120 && placed.none { samePlaylist(it, p) } }
                placed += fresh
                if (i >= 0) outFolders[i] = outFolders[i].copy(playlists = outFolders[i].playlists + fresh)
                else outFolders += f.copy(name = f.name.take(100), playlists = fresh)
            }
            mine.copy(
                lists = byId.values.sortedByDescending { it.updatedAt },
                albums = outAlbums.sortedByDescending { it.savedAt },
                playlists = outPlaylists.sortedByDescending { it.savedAt },
                folders = outFolders,
            )
        }
        dropReturned()
        return lists to albums
    }

    // ------------------------------------------------------------ Sync (plan-sync.md, Part 2: com.prism.music.sync.LibraryKinds)

    /**
     * Other devices' playlist changes, in one write: id → its new title, description, created time and smart rules (its
     * songs stay as they are; a new one starts empty, its songs come with [syncSongs]), or null: it was deleted.
     */
    fun syncLists(changed: Map<String, PrismList?>) {
        if (changed.isEmpty()) return
        checkReadable()
        val gone = ArrayList<String>()
        change { lib ->
            val now = System.currentTimeMillis()
            val byId = LinkedHashMap<String, PrismList>()
            lib.lists.forEach { byId[it.id] = it }
            val front = ArrayList<PrismList>()
            for ((id, l) in changed) {
                if (!isPrismList(id)) continue
                if (l == null) {
                    val was = byId.remove(id) ?: continue
                    gone += id
                    // Kept before the library is written without it, as in [delete].
                    keepDeleted(copyOf(was, lib.folders.firstOrNull { f -> id in f.playlists }?.id))
                    continue
                }
                val title = l.title.take(200)
                val description = l.description.take(2_000)
                val have = byId[id]
                // The same details again (a retry, an echo): the list stays as it is, where it is.
                if (have != null && have.title == title && have.description == description && have.createdAt == l.createdAt &&
                    have.smart == l.smart && have.restoredFrom == l.restoredFrom
                ) continue
                byId.remove(id)
                // When the details last changed, as the other device says (now, if it doesn't).
                val at = l.updatedAt.takeIf { it > 0 } ?: now
                front += (have ?: PrismList(id, title, createdAt = l.createdAt, updatedAt = at)).copy(
                    title = title, description = description, createdAt = l.createdAt, smart = l.smart, updatedAt = at,
                    restoredFrom = l.restoredFrom,
                )
            }
            lib.copy(lists = front + byId.values, folders = if (gone.isEmpty()) lib.folders else lib.folders.without(gone.toSet()))
        }
        dropReturned()
    }

    /** Other devices' changes to playlists' songs: each list made exactly these songs (smart ones and unknown ids left alone). */
    fun syncSongs(changed: Map<String, List<Song>>) {
        if (changed.isEmpty()) return
        checkReadable()
        change { lib ->
            val now = System.currentTimeMillis()
            var moved = false
            val out = lib.lists.map { l ->
                val songs = changed[l.id]
                val next = songs?.distinctBy { it.id }?.take(MAX_SONGS)
                // The same songs again (a retry, an echo): the list stays as it is.
                if (next == null || l.smart != null || next == l.songs) l
                else { moved = true; l.copy(songs = next, updatedAt = now) }
            }
            if (!moved) lib else lib.copy(lists = out.sortedByDescending { it.updatedAt })
        }
        dropReturned()
    }

    /** Other devices' saved albums: id → the album, or null: unsaved. */
    fun syncAlbums(changed: Map<String, SavedAlbum?>) {
        if (changed.isEmpty()) return
        checkReadable()
        change { lib ->
            val out = lib.albums.filterNot { it.id in changed }.toMutableList()
            changed.values.filterNotNull().forEach { out += it }
            lib.copy(albums = out.sortedByDescending { it.savedAt })
        }
    }

    /** Other devices' saved YouTube playlists: id (either form, [samePlaylist]) → the bookmark, or null: unsaved. */
    fun syncSavedPlaylists(changed: Map<String, SavedPlaylist?>) {
        if (changed.isEmpty()) return
        checkReadable()
        change { lib ->
            val out = lib.playlists.filterNot { p -> changed.keys.any { samePlaylist(it, p.id) } }.toMutableList()
            changed.values.filterNotNull().forEach { out += it }
            lib.copy(playlists = out.sortedByDescending { it.savedAt })
        }
    }

    /** Other devices' folders: id → its name and created time (the playlists in it stay as they are), or null: deleted. */
    fun syncFolders(changed: Map<String, PlaylistFolder?>) {
        if (changed.isEmpty()) return
        checkReadable()
        change { lib ->
            val out = lib.folders.filter { f -> f.id !in changed || changed[f.id] != null }
                .map { f -> changed[f.id]?.let { c -> f.copy(name = c.name.take(100), createdAt = c.createdAt) } ?: f }
                .toMutableList()
            for ((id, f) in changed) if (f != null && out.none { it.id == id }) out += f.copy(name = f.name.take(100), playlists = emptyList())
            lib.copy(folders = out.sortedBy { it.createdAt })
        }
    }

    /**
     * Other devices' nesting (F12): folder id → the folder it sits in, or null: none. Kept as it comes, even when that
     * folder isn't here: [parentOf] shows it at the top until it is.
     */
    fun syncFolderParents(changed: Map<String, String?>, comesLater: (String) -> Boolean = { false }) {
        if (changed.isEmpty()) return
        checkReadable()
        changed.entries.firstOrNull { (id, parent) -> parent != null && _folders.value.none { it.id == id } && comesLater(id) }
            ?.let { throw IllegalStateException("the folder ${it.key} isn't here yet") }
        change { lib -> lib.copy(folders = lib.folders.map { f -> if (f.id in changed) f.copy(parent = changed[f.id]?.take(80)) else f }) }
    }

    /**
     * Other devices' placings: playlist id → the folder it is in, or null: in none. A folder this library doesn't have is
     * left alone (it was deleted here; the placing goes with it).
     */
    fun syncFolderOf(changed: Map<String, String?>, comesLater: (String) -> Boolean = { false }) {
        if (changed.isEmpty()) return
        checkReadable()
        // A folder that's on its way (sync has it, the library not yet): the placing waits for it rather than being lost.
        changed.values.filterNotNull().firstOrNull { f -> _folders.value.none { it.id == f } && comesLater(f) }
            ?.let { throw IllegalStateException("the folder $it isn't here yet") }
        change { lib ->
            var folders = lib.folders
            for ((playlist, folder) in changed) {
                if (folder != null && folders.none { it.id == folder }) continue
                folders = folders.map { f ->
                    val without = f.playlists.filterNot { samePlaylist(it, playlist) }
                    if (f.id == folder) f.copy(playlists = without + (f.playlists.firstOrNull { samePlaylist(it, playlist) } ?: playlist)) else f.copy(playlists = without)
                }
            }
            lib.copy(folders = folders)
        }
    }

    /** The saved albums, YouTube playlists and folders as they are now (sync reads them with the playlists). */
    fun savedPlaylists(): List<SavedPlaylist> = _playlists.value

    private fun edit(id: String, f: (PrismList) -> PrismList) = change { lib ->
        val l = lib.lists.firstOrNull { it.id == id } ?: return@change lib
        val changed = f(l).copy(updatedAt = System.currentTimeMillis())
        lib.copy(lists = listOf(changed) + lib.lists.filterNot { it.id == id })
    }

    /** Sync never writes a library file that didn't read (it would replace the listener's playlists with nothing). */
    private fun checkReadable() = check(readable) { "the library file couldn't be read" }

    /**
     * One change: read, [f] applied once, the new library set and written, all under [lock] (so [f] may count or note
     * what it did; it runs exactly once). [f] must be quick and must not call back into this library.
     */
    private fun change(f: (PrismLibraryFile) -> PrismLibraryFile) {
        synchronized(lock) {
            val next = f(data.value)
            data.value = next
            _lists.value = next.lists
            _albums.value = next.albums
            _playlists.value = next.playlists
            _folders.value = next.folders
            write(next)
        }
        com.prism.music.sync.SyncSignal.changed()
    }

    private fun read(): PrismLibraryFile {
        // A library that didn't read was put aside in an earlier run ([write]): what was made since isn't all of it, and
        // sync would send the rest out as deleted.
        if (damaged.isFile) _whole.value = false
        return runCatching {
            if (!file.isFile) PrismLibraryFile()
            else InnerTube.json.decodeFromString(PrismLibraryFile.serializer(), file.readText())
        }.getOrElse { _whole.value = false; unread = true; PrismLibraryFile() }
    }

    /**
     * The playlists here now are the library from here on, though its file didn't read once ([readable] false): sync and
     * the YouTube mirror go by them again. Nothing is deleted: the damaged file stays beside this one, under a name of its
     * own ([KEPT]). Only once the old sync store and the mirrors' links are gone (PhoneSync.startAgain and the desktop's):
     * against them, a playlist missing here would read as deleted. False: a file couldn't be written or renamed, and
     * sync still leaves the library alone.
     */
    fun startAgain(): Boolean {
        synchronized(lock) {
            if (readable) return true
            if (!write(data.value)) return false
            // Last: while it has its name, the next start leaves the library alone too.
            if (damaged.isFile && runCatching { Files.move(damaged.toPath(), keptAside().toPath(), StandardCopyOption.ATOMIC_MOVE) }.isFailure) return false
            _whole.value = true
        }
        com.prism.music.sync.SyncSignal.changed()
        return true
    }

    /** A name no kept file has yet: [KEPT], "[KEPT]-2" and so on. */
    private fun keptAside(): File = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) KEPT else "$KEPT-$it") }.first { !it.exists() }

    /**
     * The whole library to prism.json, through a temporary file beside it moved over it in one step (called under
     * [lock]). Only the atomic move: a plain one may delete the old file first. If it fails, prism.json stays as it was
     * and the next change writes it again. The new file is on the disk before the move: a power cut right after it left
     * an empty one. A file that didn't read is kept as [DAMAGED], not written over (a second one as [KEPT]). Whether it
     * went through.
     */
    private fun write(lib: PrismLibraryFile): Boolean =
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "prism.json.tmp")
            java.io.FileOutputStream(tmp).use {
                it.write(InnerTube.json.encodeToString(PrismLibraryFile.serializer(), lib).toByteArray())
                it.fd.sync()
            }
            if (unread) {
                if (file.isFile) Files.move(file.toPath(), (if (damaged.isFile) keptAside() else damaged).toPath(), StandardCopyOption.ATOMIC_MOVE)
                unread = false
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.isSuccess

    companion object {
        /** Prism playlists' ids start with this. */
        const val PREFIX = "prism:"
        /** A library file that didn't read, kept beside the new one. While it's there, sync leaves the library alone. */
        const val DAMAGED = "prism.json.bad"
        /** The same file once the listener chose to go on from what's here ([startAgain]): kept, and nothing reads it. */
        const val KEPT = "prism.json.kept"
        /**
         * The folder [f] sits in, among [all]; null when it's in Library's list. A folder that says it sits in one that
         * is gone, or in one that is itself inside another (two devices moving at once), shows in Library's list, so
         * there are never loops or a third level.
         */
        fun parentOf(f: PlaylistFolder, all: List<PlaylistFolder>): PlaylistFolder? {
            val outer = all.firstOrNull { it.id == f.parent && it.id != f.id } ?: return null
            return outer.takeIf { all.none { it.id == outer.parent } }
        }

        /** The folders inside the folder [id]. */
        fun insideOf(id: String, all: List<PlaylistFolder>): List<PlaylistFolder> = all.filter { parentOf(it, all)?.id == id }

        /** Whether [folder] can go into [outer]: [outer] is at the top, and [folder] has no folders of its own. */
        fun canHold(outer: PlaylistFolder, folder: PlaylistFolder, all: List<PlaylistFolder>): Boolean =
            outer.id != folder.id && parentOf(outer, all) == null && insideOf(folder.id, all).isEmpty()

        /** [f]'s playlists, then those of the folders inside it. */
        fun playlistsIn(f: PlaylistFolder, all: List<PlaylistFolder>): List<String> = f.playlists + insideOf(f.id, all).flatMap { it.playlists }

        /** The deleted playlists' kept copies, beside the library. */
        const val DELETED = "deleted.json"
        private const val MAX_DELETED = 100
        /** A damaged library file kept beside the one in use: not for a backup. */
        fun isKeptAside(name: String) = name == DAMAGED || name.startsWith(KEPT) || name == "$DELETED.bad"
        /** The most playlists, albums or folders, and songs in one playlist, another device's library brings. */
        private const val MAX_BROUGHT = 5_000
        private const val MAX_SONGS = 20_000
        fun isPrismList(id: String) = id.startsWith(PREFIX)

        /** A playlist's browse id ("VLPL…") and its plain id ("PL…") are the same playlist. */
        fun samePlaylist(a: String, b: String) = a.removePrefix("VL") == b.removePrefix("VL")

        /**
         * A YouTube Music mix (made for you, different each time): not something to keep (H7). YouTube Music's own
         * featured playlists ("RDCLAK5uy_…") start the same way but stay as they are, so they can be kept.
         */
        fun isMix(id: String) = id.removePrefix("VL").let { it.startsWith("RD") && !it.startsWith("RDCLAK") }
    }
}
