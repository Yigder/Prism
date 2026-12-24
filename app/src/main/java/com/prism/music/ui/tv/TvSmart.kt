package com.prism.music.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.prism.music.AppContainer
import com.prism.music.data.PrismList
import com.prism.music.data.SmartField
import com.prism.music.data.SmartResult
import com.prism.music.data.SmartRules
import com.prism.music.data.SmartSort
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.HomeSections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/*
 * Smart playlists on the TV (1.9.2, TV2): what their rules find now, in place of the list the phone kept. A TV gets the
 * phone's listening once (Bring; home sync never runs on a TV) and likes from the account, so it only runs rules it has
 * the data for. What it finds is shown, never stored: the kept list, its "changed" time and what syncs stay as they are.
 */

/** Whether this TV's own run of [rules] can stand in for the phone's list. */
internal fun tvCanRun(rules: SmartRules): Boolean {
    // Ordered by sound (measured on the phone, never brought) or by when the phone last played.
    if (rules.sort in listOf(SmartSort.BPM, SmartSort.ENERGY, SmartSort.RECENTLY_PLAYED, SmartSort.LEAST_RECENTLY_PLAYED)) return false
    return rules.rules.all { rule ->
        when (rule.field) {
            SmartField.LIKED, SmartField.PLAYS, SmartField.NEVER_PLAYED, SmartField.GENRE,
            SmartField.ARTIST, SmartField.ALBUM, SmartField.TITLE -> true
            // Sound measurements, the phone's downloads, files and tags, and release years it has seen: not on the TV.
            SmartField.BPM, SmartField.KEY, SmartField.GOES_WITH, SmartField.ENERGY, SmartField.LOUDNESS,
            SmartField.DOWNLOADED, SmartField.ON_PHONE, SmartField.TAG, SmartField.YEAR,
            // "In the last N days": the TV never hears of the phone's later plays.
            SmartField.LAST_PLAYED, SmartField.ADDED, SmartField.ARTIST_LAST_PLAYED,
            // A newer Prism's rule.
            SmartField.UNKNOWN -> false
        }
    }
}

/** What the rules found, for this run of Prism only: coming back to a list shows it at once, on the same row. */
internal object TvSmartFound {
    private val found = ConcurrentHashMap<String, Pair<SmartRules, List<Song>>>()
    fun of(list: PrismList): List<Song>? = found[list.id]?.takeIf { it.first == list.smart }?.second
    fun keep(list: PrismList, songs: List<Song>?) {
        val rules = list.smart
        if (songs == null || rules == null) found.remove(list.id) else found[list.id] = rules to songs
    }
    fun clear() = found.clear()
}

/**
 * The smart playlist [list]'s songs as this TV finds them now; null: the kept list stands (offline, rules the TV can't
 * answer, a kept song it has never heard of, nothing found, or the run failed).
 */
internal suspend fun tvSmartSongs(
    c: AppContainer, list: PrismList, online: Boolean, run: suspend (SmartRules) -> SmartResult = { c.smart.run(it) },
): List<Song>? = withContext(Dispatchers.IO) {
    val rules = list.smart ?: return@withContext null
    val songs = if (!online || !tvCanRun(rules)) null else try {
        // A kept song without a row here: this TV hasn't got the phone's listening, so it would find less.
        val kept = list.songs.map { it.id }.distinct()
        if (kept.chunked(500).sumOf { c.db.songs().getAll(it).size } < kept.size) null
        else run(rules).songs.takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("PrismSmart", "smart playlist didn't run", e)
        null
    }
    TvSmartFound.keep(list, songs)
    songs
}

/** Returns once no song is starting (asked to play, still loading): a list isn't swapped under it. */
internal suspend fun tvAwaitStarted(buffering: Flow<Boolean>, playAsked: Flow<Boolean>) {
    combine(buffering, playAsked) { loading, asked -> loading && asked }.first { !it }
}

/** A Home row pinned to a smart playlist ([key]): what the TV finds for it; null: the row's own songs stand. */
@Composable
internal fun rememberTvSmartPin(c: AppContainer, key: String, online: Boolean, lists: List<PrismList>): List<Song>? {
    val list = lists.firstOrNull { it.smart != null && key == HomeSections.pinKey("playlist", it.id) }
    val found by produceState(list?.takeIf { online }?.let(TvSmartFound::of), list, online) {
        value = list?.let { tvSmartSongs(c, it, online) }
    }
    return found
}
