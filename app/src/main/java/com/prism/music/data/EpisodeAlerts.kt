package com.prism.music.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder

/** A show whose new episodes are announced: its name, when it was last looked at (0: not yet) and the episodes seen. */
@Serializable
data class AlertShow(val name: String, val look: Long = 0, val seen: List<String> = emptyList())

/** An episode as a look finds it. [publishedAt] is null where the source gives no usable date (YouTube). */
data class ListedEpisode(val id: String, val title: String, val publishedAt: Long? = null)

/** A show with something new. */
data class ShowNews(val id: String, val name: String, val episodes: List<ListedEpisode>)

/** The one notification a check posts. */
data class EpisodeNotice(val title: String, val text: String, val link: String)

/** What counts as a new episode (1.9.2), apart from Android. */
object EpisodeAlertRules {
    /** Ids kept for each show: more than a feed lists (RssPodcasts.MAX_EPISODES), so the list stays bounded and whole. */
    const val SEEN_MAX = 1000
    /** A feed's date is when the publisher says, which can be a little before the episode shows up in it. */
    const val GRACE_MS = 24 * 60 * 60 * 1000L

    /**
     * [show] after a look that found [listed] (newest first) at [now], and the episodes to announce. The first look only
     * remembers. So does one where nothing listed was seen before: the feed renamed everything. [dated] sources (feeds)
     * need a date after the last look too; YouTube's dates are words, so there the episodes above the newest one already
     * seen are the new ones.
     */
    fun look(show: AlertShow, listed: List<ListedEpisode>, now: Long, dated: Boolean): Pair<AlertShow, List<ListedEpisode>> {
        // Nothing listed is more likely a page that didn't read than a show that lost everything.
        if (listed.isEmpty()) return show to emptyList()
        val seen = show.seen.toHashSet()
        val fresh = when {
            show.look == 0L || listed.none { it.id in seen } -> emptyList()
            dated -> listed.filter { it.id !in seen && it.publishedAt != null && it.publishedAt > show.look - GRACE_MS }
            else -> listed.takeWhile { it.id !in seen }
        }
        val kept = (listed.map { it.id } + show.seen).distinct().take(SEEN_MAX)
        return show.copy(look = now, seen = kept) to fresh
    }

    /**
     * Looks at every show of [shows]. [fetch] gives a show's episodes, or null when the show is gone (it is then
     * forgotten); a show that fails keeps what it had and doesn't stop the others.
     */
    suspend fun check(
        shows: Map<String, AlertShow>,
        now: Long,
        dated: (id: String) -> Boolean,
        fetch: suspend (id: String) -> List<ListedEpisode>?,
        store: (id: String, AlertShow) -> Boolean,
        forget: (id: String) -> Unit,
    ): List<ShowNews> = shows.mapNotNull { (id, show) ->
        try {
            val listed = fetch(id)
            if (listed == null) {
                forget(id)
                return@mapNotNull null
            }
            val (after, fresh) = look(show, listed, now, dated(id))
            // Not stored: switched off while it was being read.
            if (!store(id, after) || fresh.isEmpty()) null else ShowNews(id, show.name, fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** The one notification for [news], or null for none. [countTitle] words "3 new episodes". */
    fun notice(news: List<ShowNews>, countTitle: (Int) -> String): EpisodeNotice? {
        if (news.isEmpty()) return null
        val count = news.sumOf { it.episodes.size }
        val link = news.singleOrNull()?.let { "prism://podcast?id=" + URLEncoder.encode(it.id, "UTF-8") } ?: "prism://podcasts"
        return if (count == 1) EpisodeNotice(news[0].name, news[0].episodes[0].title, link)
        else EpisodeNotice(countTitle(count), news.joinToString(", ") { it.name }, link)
    }
}

/**
 * The shows with "New episodes" on, by show id, in a small prefs file of their own beside [EpisodeSpeeds] (and backed up
 * with it). Only shows that are on are kept. [schedule] is told after each switch whether any is left.
 */
class EpisodeAlerts(context: Context, private val schedule: (anyOn: Boolean) -> Unit) {
    private val prefs = context.getSharedPreferences("episode_alerts", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _shows = MutableStateFlow(read())
    val shows: StateFlow<Map<String, AlertShow>> = _shows

    // Held here: the preferences only keep listeners weakly. A restored backup is seen too.
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _shows.value = read() }

    init {
        prefs.registerOnSharedPreferenceChangeListener(changed)
    }

    private fun read(): Map<String, AlertShow> = prefs.all.mapNotNull { (id, v) ->
        val show = (v as? String)?.let { runCatching { json.decodeFromString(AlertShow.serializer(), it) }.getOrNull() }
        show?.let { id to it }
    }.sortedBy { it.second.name.lowercase() }.toMap()

    private fun write(id: String, show: AlertShow) {
        prefs.edit().putString(id, json.encodeToString(AlertShow.serializer(), show)).apply()
        _shows.value = read()
    }

    fun any(): Boolean = read().isNotEmpty()

    fun isOn(id: String): Boolean = id in _shows.value

    /** On, with [listed] (what its page shows) as already seen; an empty list leaves that to the first check. */
    @Synchronized
    fun turnOn(id: String, name: String, listed: List<ListedEpisode>, now: Long = System.currentTimeMillis()) {
        write(id, EpisodeAlertRules.look(AlertShow(name), listed, now, dated = false).first)
        schedule(true)
    }

    @Synchronized
    fun turnOff(id: String) {
        if (!prefs.contains(id)) return
        prefs.edit().remove(id).apply()
        _shows.value = read()
        schedule(_shows.value.isNotEmpty())
    }

    @Synchronized
    fun turnAllOff() {
        read().keys.forEach(::turnOff)
    }

    /** What a check saw, kept only while the show is still on. */
    @Synchronized
    fun looked(id: String, show: AlertShow): Boolean {
        if (!prefs.contains(id)) return false
        write(id, show)
        return true
    }

    /** A show saved on YouTube has been seen, so Settings has its row even with no show added by a feed. */
    val followsYouTube: Boolean get() = prefs.getBoolean(YOUTUBE, false)

    fun noteYouTubeShows() {
        if (!followsYouTube) prefs.edit().putBoolean(YOUTUBE, true).apply()
    }

    private companion object {
        const val YOUTUBE = "_youtube"
    }
}
