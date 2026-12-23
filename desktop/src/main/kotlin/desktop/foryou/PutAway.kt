package desktop.foryou

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.prism.music.data.foryou.Excluded
import com.prism.music.data.foryou.Exclusions
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.sync.SyncSignal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The window's [PutAway], for Settings' list of what is put away; null shows no such row. */
val LocalPutAway = staticCompositionLocalOf<PutAway?> { null }

/**
 * What the listener put away on this computer, kept exactly as the phone keeps it so sync carries it both ways: "Not for
 * me" (`dislikes`, the set "ids") and "Not now" and the rest (`exclusions`, [Exclusions]). The phone's rules
 * (LibraryRepository.setDisliked and setSongNotNow); what else a "Not for me" does (the like, the download, telling
 * YouTube) is [onDisliked], set by the window.
 */
class PutAway(context: Context) {
    val exclusions = Exclusions(context)
    private val dislikes = context.getSharedPreferences("dislikes", Context.MODE_PRIVATE)
    /** The names of the songs disliked here, for the list that brings them back. This computer's only. */
    private val names = context.getSharedPreferences("dislike_names", Context.MODE_PRIVATE)

    /** Names of songs this computer's library knows (set by [ForYouService]). */
    @Volatile var libraryNames: suspend (List<String>) -> Map<String, String> = { emptyMap() }

    /** [ids] with their names, as far as they're known: the ones disliked here, then the library's (the phone's list). */
    suspend fun namesOf(ids: Set<String>): List<Pair<String, String>> {
        val here = ids.mapNotNull { id -> nameOf(id)?.let { id to it } }
        val rest = ids - here.mapTo(HashSet()) { it.first }
        return here + if (rest.isEmpty()) emptyList() else libraryNames(rest.toList()).map { it.key to it.value }
    }

    @Volatile var onDisliked: (Song, Boolean) -> Unit = { _, _ -> }

    private val _changes = MutableStateFlow(0)
    /** Counts "Not for me" set and taken back here, for screens to read [dislikedIds] again. */
    val changes: StateFlow<Int> = _changes

    fun dislikedIds(): Set<String> = dislikes.getStringSet("ids", emptySet()).orEmpty()

    fun isDisliked(id: String) = id in dislikedIds()

    /** Songs Prism's own mixes and radios drop right away (the phone's leftOut). */
    fun songsPutAway(): Set<String> = dislikedIds() + exclusions.songsNotNow()

    /** The name kept for a disliked song, or null. */
    fun nameOf(id: String): String? = names.getString(id, null)

    /** "Not for me" on or off; it replaces "Not now". */
    fun setDisliked(song: Song, disliked: Boolean) {
        synchronized(this) {
            if (disliked) exclusions.setSongNotNow(Excluded(song.id, song.title), false)
            dislikes.edit().putStringSet("ids", if (disliked) dislikedIds() + song.id else dislikedIds() - song.id).apply()
            if (disliked) names.edit().putString(song.id, label(song)).apply() else names.edit().remove(song.id).apply()
        }
        SyncSignal.changed()
        _changes.value++
        Exclusions.reloadAll()
        onDisliked(song, disliked)
    }

    /** "Not now (30 days)" on a song; it replaces "Not for me". Returns what Undo does. */
    fun setSongNotNow(song: Song): () -> Unit {
        val wasDisliked = isDisliked(song.id)
        if (wasDisliked) setDisliked(song, false)
        val e = Excluded(song.id, label(song), song.thumbnail)
        exclusions.setSongNotNow(e, true)
        Exclusions.reloadAll()
        return {
            exclusions.setSongNotNow(e, false)
            Exclusions.reloadAll()
            if (wasDisliked) setDisliked(song, true)
        }
    }

    fun recommendSongAgain(song: Song) {
        exclusions.setSongNotNow(Excluded(song.id, song.title), false)
        Exclusions.reloadAll()
    }

    /** "Not now (30 days)" on an artist, as the phone's artist menu. Returns what Undo does. */
    fun setArtistNotNow(artist: ArtistRef): () -> Unit {
        val e = entry(artist)
        val forGood = exclusions.isArtistExcluded(artist.id, artist.name)
        exclusions.setArtistNotNow(e, true)
        Exclusions.reloadAll()
        return {
            exclusions.setArtistNotNow(e, false)
            if (forGood) exclusions.setArtist(e, true)
            Exclusions.reloadAll()
        }
    }

    fun recommendArtistAgain(artist: ArtistRef) {
        exclusions.setArtistNotNow(entry(artist), false)
        Exclusions.reloadAll()
    }

    private fun entry(a: ArtistRef) = Excluded(a.id ?: a.name, a.name)

    private fun label(song: Song) = if (song.artistText.isBlank()) song.title else "${song.title} · ${song.artistText}"
}
