package com.prism.music.playback

import com.prism.music.R
import com.prism.music.tr
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.prism.music.AppContainer
import com.prism.music.BuildConfig
import com.prism.music.data.artistSongsOnPhone
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.openArtist
import com.prism.music.data.model.AlbumItem
import com.prism.music.data.model.ArtistItem
import com.prism.music.data.model.CollectionPage
import com.prism.music.data.model.PlaylistItem
import com.prism.music.data.model.PodcastItem
import com.prism.music.data.model.Shelf
import com.prism.music.data.model.Song
import com.prism.music.data.model.SongItem
import com.prism.music.data.model.hiRes
import com.prism.music.data.podcast.song
import com.prism.music.ui.components.PLAYLIST_QUEUE_LIMIT
import com.prism.music.ui.components.orKept
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The browse tree Android Auto (and other media browsers) see:
 * Home · Liked songs · Library · Recently played, plus search.
 */
class MediaTree(private val c: AppContainer, private val feeds: CarFeeds = CarFeeds(c)) {
    companion object {
        /** 1.9.2 (#459): episodes under way and the listener's shows, in Library and, when chosen, as a tab. */
        const val PODCASTS = "podcasts"
        /** One show's episodes, newest first. */
        const val SHOW = "pod:"
        private const val EPISODES_EACH = 200
        /** How long the account's shows are kept before they're asked for again. */
        private const val KEPT_MS = 10 * 60_000L
        /** 1.9.2: YouTube Music's new releases, moods and genres, and charts, read only when opened. */
        const val EXPLORE = "explore"
        const val NEW_RELEASES = "xp:new"
        const val MOODS = "xp:moods"
        const val CHARTS = "xp:charts"
        /** One mood or genre: its page's id, then "|" and what that page is asked with. */
        const val MOOD = "xm:"
        private const val EXPLORE_KEPT_MS = 30 * 60_000L
        /** How long the network is gone before the car's lists leave out what needs it. */
        private const val AWAY_MS = 30_000L
        private const val SHELF_EACH = 25
        const val ROOT = "root"
        const val HOME = "home"
        const val LIKED = "liked"
        const val LIBRARY = "library"
        const val RECENT = "recent"
        const val DOWNLOADS = "downloads"
        /** Prism's own mixes (Daily Mixes, the time-of-day mix, Release Radar). */
        const val MADE_FOR_YOU = "foryou"
        const val SHUFFLE = "shuffle:"
        /** "Play as a DJ set" at the top of a list: the list in the order that blends best, mixed (DJ mode). */
        const val DJ = "dj:"
        /** I394 (#861 point 8): "Jump to the end" folder ("end:" + list folder id), listing the songs from the end up. */
        const val END = "end:"
        /** Lists with more than this many songs get a "Jump to the end" row at the top. */
        internal const val JUMP_TO_END_MIN = 50
        /** A Prism playlist's folder ("pp:" + its "prism:…" id). */
        const val PRISM_LIST = "pp:"
        /** A holiday mix's folder ("hm:" + its "season:…" id). */
        const val HOLIDAY = "hm:"
        /** Library's Albums and Artists folders. */
        const val ALBUMS = "albums"
        const val ARTISTS = "artists"
        /** Library's "Recent searches" (#556): the phone's own, each a folder ("sq:" + the search) of what it finds. */
        const val RECENT_SEARCHES = "searches"
        /** Library's "Local files" (I271): the music files on the phone, listed when there are any. */
        const val LOCAL = "local"
        const val SEARCHED = "sq:"
        /** How many recent searches the car lists. */
        private const val SEARCHES_SHOWN = 8
        /** How many albums or artists Library's folders list in the car. */
        private const val LIBRARY_EACH = 100
        /** How many of each Home section's items show as tiles in the car. */
        private const val HOME_TILES = 8
        /** The songs a search found, as a folder (a song tapped in the results plays them on from there). */
        private const val SEARCH = "search"
        /** How many of each kind a search lists, and how many searches are kept. */
        private const val SEARCH_EACH = 8
        private const val KEPT_SEARCHES = 4
        private val SEARCH_KINDS = setOf(SearchFilter.SONGS, SearchFilter.ALBUMS, SearchFilter.ARTISTS, SearchFilter.PLAYLISTS)
    }

    /** Every song handed out, so a mediaId coming back can be played. */
    private val songs = ConcurrentHashMap<String, Song>()
    /** Songs per browsed folder, so tapping one song plays the whole list from there. */
    private val folders = java.util.Collections.synchronizedMap(LinkedHashMap<String, Pair<String, List<Song>>>())
    private var homeShelves: List<Shelf> = emptyList()
    /** Episodes listed under Podcasts: one tapped plays on its own, from where it was left. */
    private val listedEpisodes: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** The account's shows: whose (the sign-in), when they were read, and what they were. */
    @Volatile private var accountKept: Triple<String, Long, List<PodcastItem>>? = null
    /** Search results by query (lower case), oldest first. */
    private val searches = LinkedHashMap<String, List<MediaItem>>()

    /**
     * A folder. [extras]: how a car shows what's inside it, or the section it sits under ([styled], [grouped]).
     */
    private fun folder(
        id: String, title: String, subtitle: String? = null, art: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        extras: android.os.Bundle? = null, fallback: String = AUTO_PLAYLIST,
    ) =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(artworkUri(art, fallback))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(type)
                .setExtras(extras)
                .build()
        ).build()

    private fun playable(song: Song, extras: android.os.Bundle? = null): MediaItem {
        songs[song.id] = song
        val item = song.toMediaItem()
        return item.buildUpon().setMediaMetadata(
            // The cover picked for the song or its album (#305) when there is one.
            item.mediaMetadata.buildUpon().setArtworkUri(artworkUri(c.covers.art(song))).setSubtitle(com.prism.music.data.SongVersions.shownOf(song).artistText)
                .apply { if (extras != null) setExtras(extras) }.build()
        ).build()
    }

    /** Settings → Lyrics → Android Auto → "Covers in a grid" (Reddit 1.7: "a home like Spotify's"). */
    private val grid get() = c.settings.current.autoGrid

    /** Explore's pages as last read, and when. */
    private val explored = ConcurrentHashMap<String, Pair<Long, List<Shelf>>>()

    /** A folder whose contents show as cover tiles ([androidx.media3.session.MediaConstants]), when the grid's on. */
    private fun styled(browsableGrid: Boolean, playableGrid: Boolean): android.os.Bundle? = if (!grid) null else android.os.Bundle().apply {
        putInt(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
            if (browsableGrid) androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
        putInt(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
            if (playableGrid) androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
    }

    /** An item listed under a heading ([title]) inside its folder, as Home's sections are. */
    private fun grouped(title: String) = android.os.Bundle().apply {
        putString(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, title)
    }

    fun root(): MediaItem = folder(ROOT, tr(R.string.app_name))

    /** The root's own hints for the car: lists of songs, folders as cover tiles (when the grid's on). */
    fun rootExtras(): android.os.Bundle? = styled(browsableGrid = true, playableGrid = false)

    fun recentRoot(): MediaItem = folder(RECENT, tr(R.string.recently_played), type = MediaMetadata.MEDIA_TYPE_PLAYLIST)

    suspend fun children(parentId: String): List<MediaItem> = when {
        // Four tabs, as cars show a root's first four folders along the top (Liked songs and Downloads open Library).
        // The listener may pick which and in what order (Settings > Car, I262); nothing picked is these four.
        parentId == ROOT -> {
            val chosen = c.settings.current.behavior.carFolders
            if (PODCASTS in rootFolderIds(chosen)) readShows()
            rootFolders(chosen)
        }
        parentId == PODCASTS -> podcasts()
        parentId == EXPLORE -> explore()
        parentId == NEW_RELEASES -> newReleases()
        parentId == MOODS -> moods()
        parentId.startsWith(MOOD) -> mood(parentId)
        parentId == CHARTS -> shelfRows(CHARTS, tr(R.string.explore_charts), kept(CHARTS) { feeds.charts() })
        parentId.startsWith(SHOW) -> show(parentId.removePrefix(SHOW))
        // Home: every section's albums, playlists and songs as tiles under its heading (with the grid), like Spotify's
        // home; without the grid, the sections as folders, as before.
        parentId == HOME -> {
            homeShelves = runCatching { c.ytm.fullHome(2) }.getOrDefault(homeShelves)
            if (!grid) homeShelves.mapIndexed { i, s -> folder("shelf:$i", s.title, s.strapline, s.items.firstOrNull()?.thumbnail) }
            else {
                // Last shelf first, so of a song on two shelves the upper one counts.
                homeShelves.withIndex().reversed().forEach { (i, s) ->
                    val shelfSongs = s.items.filterIsInstance<SongItem>().map { it.song }
                    if (shelfSongs.isNotEmpty()) opened("shelf:$i", s.title to shelfSongs)
                }
                homeShelves.flatMap { s ->
                    val group = grouped(s.title)
                    s.items.take(HOME_TILES).mapNotNull { item -> tile(item, group) }
                }
            }
        }
        parentId.startsWith("shelf:") -> {
            val shelf = homeShelves.getOrNull(parentId.removePrefix("shelf:").toIntOrNull() ?: -1) ?: return emptyList()
            val shelfSongs = shelf.items.filterIsInstance<SongItem>().map { it.song }
            if (shelfSongs.isNotEmpty()) opened(parentId, shelf.title to shelfSongs)
            shelf.items.mapNotNull { item -> tile(item, null) }
        }
        parentId == MADE_FOR_YOU -> {
            // What's kept is listed straight away (the car waits for nothing); anything due is made behind it.
            c.scope.launch { runCatching { c.forYou.refresh() } }
            // The season's holiday mixes first, in November and December (1.8.0), each made when it's opened.
            val holiday = c.seasonal.shown().map { m ->
                val cover = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.prism.music.ui.screens.HolidayCovers.file(c.app, m) }
                folder(HOLIDAY + m.id, tr(m.name), tr(m.blurb), cover, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            holiday + c.forYou.mixes.filterNotNull().first().filter { it.songs.isNotEmpty() }.map { m ->
                folder("fy:${m.id}", m.title, m.subtitle, m.covers.firstOrNull(), MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
        }
        parentId.startsWith("fy:") -> c.forYou.mix(parentId.removePrefix("fy:"))?.let { songList(parentId, it.title, com.prism.music.data.foryou.MadeForYou.filterDisliked(it.id, it.songs, c.library.leftOut())) } ?: emptyList()
        parentId.startsWith(HOLIDAY) -> c.seasonal.mix(parentId.removePrefix(HOLIDAY))?.let { songList(parentId, it.title, com.prism.music.data.foryou.MadeForYou.filterDisliked(it.id, it.songs, c.library.leftOut())) } ?: emptyList()
        parentId == LIKED -> songList(parentId, tr(R.string.liked_songs), c.library.likedShown.value)
        parentId == RECENT -> songList(parentId, tr(R.string.recently_played), c.library.recent.value)
        parentId == DOWNLOADS -> songList(parentId, tr(R.string.downloads), c.downloads.completedSongs())
        parentId == LOCAL -> songList(parentId, tr(R.string.local_files), localSongs())
        parentId == LIBRARY -> {
            var playlists = c.library.playlists.value
            if (playlists.isEmpty() && c.settings.current.isLoggedIn) playlists = runCatching { c.ytm.libraryPlaylistsToShow() }.getOrDefault(emptyList())
            readShows()
            libraryTop() + libraryLists(playlists).map { (folderId, it) ->
                folder(folderId, it.title, it.subtitle, c.covers.art(it), MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
        }
        // The app's Library's Albums and Artists (Reddit 1.8.8: "my library isn't showing up on Android Auto").
        parentId == ALBUMS -> libraryAlbums().map { folder("al:${it.id}", it.title, it.subtitle, c.covers.art(it), MediaMetadata.MEDIA_TYPE_ALBUM) }
        parentId == ARTISTS -> libraryArtists().map { a ->
            val art = c.covers.custom(c.covers.artistKey(a.id)) ?: a.thumbnail ?: c.library.artistThumbs.value[a.id]
            folder("ar:${a.id}", a.title, a.subtitle, art, MediaMetadata.MEDIA_TYPE_ARTIST)
        }
        parentId == RECENT_SEARCHES -> recentSearches().map { q ->
            folder(SEARCHED + q, q, art = null, type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, fallback = "ic_auto_search")
        }
        // A recent search, run again as the car's own search runs.
        parentId.startsWith(SEARCHED) -> searchItems(parentId.removePrefix(SEARCHED))
        parentId.startsWith(END) -> {
            val target = parentId.removePrefix(END)
            // Asked for again, it's the list being looked at now.
            folders[target]?.let { opened(target, it) } ?: children(target)
            folders[target]?.second?.asReversed()?.map(::playable).orEmpty()
        }
        parentId.startsWith(PRISM_LIST) -> c.prismLibrary.list(parentId.removePrefix(PRISM_LIST))?.let { songList(parentId, it.title, it.songs) } ?: emptyList()
        parentId.startsWith("pl:") -> {
            val id = parentId.removePrefix("pl:")
            pageList(id.removePrefix("VL")) { c.ytm.playlistAll(id, PLAYLIST_QUEUE_LIMIT) }
                ?.let { (title, list) -> songList(parentId, title, com.prism.music.data.foryou.MadeForYou.filterDisliked(id, list, c.library.leftOut())) }
                ?: emptyList()
        }
        parentId.startsWith("al:") -> parentId.removePrefix("al:").let { id -> pageList(id) { c.ytm.album(id) } }
            ?.let { (title, list) -> songList(parentId, title, withoutGreyed(list)) } ?: emptyList()
        parentId.startsWith("mix:") -> runCatching {
            // "mix:playlistId|seedVideoId|params" (stations need their seed song and params to start).
            val parts = parentId.removePrefix("mix:").split('|')
            c.radio(parts.getOrNull(1)?.ifBlank { null }, parts[0], parts.getOrNull(2)?.ifBlank { null }, keepFirst = true)
        }.getOrNull()
            ?.let { r -> songList(parentId, tr(R.string.mix_2), r.songs) } ?: emptyList()
        // Without a network, the songs of the artist's kept page and on the phone, those that play (1.8.2).
        parentId.startsWith("ar:") -> runCatching { c.openArtist(parentId.removePrefix("ar:")) }.getOrNull()
            ?.let { o ->
                val shelved = o.page.shelves.flatMap { s -> s.items.filterIsInstance<SongItem>().map { it.song } }
                // I262 (#791): the page lists 15 to 17 songs; the Songs shelf's "See all" is the artist's whole list.
                val listed = if (o.kept) shelved else fullTopSongs(o.page) + shelved
                val songs = if (!o.kept) listed else c.artistSongsOnPhone(o.page.id, o.page.name) + listed
                songList(parentId, o.page.name, songs.distinctBy { it.id }.filter { !o.kept || c.availableOffline(it.id) })
            }
            ?: emptyList()
        else -> emptyList()
    }

    /** A playlist's or album's songs: from YouTube, else the copy kept on the phone (of it, the songs that play now), as the phone plays it. */
    private suspend fun pageList(id: String, load: suspend () -> CollectionPage): Pair<String, List<Song>>? {
        var fresh = false
        val page = runCatching { orKept(c, id) { load().also { fresh = true } } }.getOrNull() ?: return null
        return page.title to if (fresh) page.songs else page.songs.filter { c.availableOffline(it.id) }
    }

    /** I262 (#791): the artist's Top songs shelf's "See all" playlist, up to 200 songs; none when it has none or can't load. */
    private suspend fun fullTopSongs(page: com.prism.music.data.model.ArtistPage): List<Song> {
        val id = topSongsBrowseId(page) ?: return emptyList()
        return runCatching { c.ytm.playlistAll(id, 200).songs }.getOrDefault(emptyList())
    }

    /** The root's folders for [chosen] ([rootFolderIds]): each with its own tab icon, in the listener's order. */
    private fun rootFolders(chosen: String): List<MediaItem> = rootIds(chosen).map { id ->
        when (id) {
            PODCASTS -> podcastsFolder("ic_auto_tab_podcasts")
            EXPLORE -> exploreFolder("ic_auto_tab_explore")
            HOME -> folder(HOME, tr(R.string.home), extras = styled(browsableGrid = true, playableGrid = true), fallback = "ic_auto_tab_home")
            MADE_FOR_YOU -> folder(MADE_FOR_YOU, tr(R.string.made_for_you), type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, extras = styled(browsableGrid = true, playableGrid = false), fallback = "ic_auto_tab_foryou")
            RECENT -> folder(RECENT, tr(R.string.recents), type = MediaMetadata.MEDIA_TYPE_PLAYLIST, fallback = "ic_auto_tab_recent")
            else -> folder(LIBRARY, tr(R.string.library), type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, extras = styled(browsableGrid = true, playableGrid = false), fallback = "ic_auto_tab_library")
        }
    }

    /** I169: an album's tracks YouTube greys out stay out of the car's lists and voice picks (all of them, if every one is greyed). */
    private fun withoutGreyed(songs: List<Song>): List<Song> = songs.filter { !it.unavailable }.ifEmpty { songs }

    private fun rootIds(chosen: String): List<String> =
        rootFolderIds(chosen).filter { (it != PODCASTS || hasPodcasts()) && (it != EXPLORE || !feeds.offline()) }.ifEmpty { CAR_ROOT_FOLDERS }

    private fun podcastsFolder(picture: String = "ic_auto_podcasts") =
        folder(PODCASTS, tr(R.string.podcasts), type = MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS, fallback = picture)

    /** The RSS shows are read from their file the first time they're asked for: off the main thread. */
    private suspend fun readShows() = withContext(Dispatchers.IO) { c.rssPodcasts.shows.value }

    /** Whether Podcasts has anything to open: offline, only what can play from the phone. */
    private fun hasPodcasts(): Boolean {
        val away = feeds.offline()
        fun can(id: String) = !away || c.availableOffline(id)
        return c.episodes.inProgress.value.any { can(it.song.id) } ||
            c.rssPodcasts.shows.value.any { show -> !away || show.episodes.any { can(it.id) } } ||
            (!away && feeds.signedIn())
    }

    /** Continue listening, then Your shows: the RSS ones and the account's. */
    private suspend fun podcasts(): List<MediaItem> = withContext(Dispatchers.IO) {
        val away = feeds.offline()
        val listening = c.episodes.inProgress.value.filter { !away || c.availableOffline(it.song.id) }
            .map { episode(it.song, tr(R.string.continue_listening)) }
        val yours = tr(R.string.your_shows)
        val rss = c.rssPodcasts.shows.value.filter { show -> !away || show.episodes.any { c.availableOffline(it.id) } }
            .map { showFolder(it.id, it.title, it.author, it.image, yours) }
        val account = if (away || !feeds.signedIn()) emptyList() else accountShows().map { showFolder(it.id, it.title, it.subtitle, it.thumbnail, yours) }
        listening + (rss + account).take(LIBRARY_EACH)
    }

    private fun showFolder(id: String, title: String, subtitle: String?, art: String?, group: String) =
        folder(SHOW + id, title, subtitle, art, MediaMetadata.MEDIA_TYPE_PODCAST, grouped(group), "ic_auto_podcasts")

    private suspend fun accountShows(): List<PodcastItem> {
        val who = c.settings.current.cookie
        val kept = accountKept?.takeIf { it.first == who }
        val now = android.os.SystemClock.elapsedRealtime()
        if (kept != null && now - kept.second < KEPT_MS) return kept.third
        return orNull { feeds.accountShows() }?.also { accountKept = Triple(who, now, it) } ?: kept?.third.orEmpty()
    }

    private suspend fun show(id: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val away = feeds.offline()
        val rss = c.rssPodcasts.show(id)
        val episodes = when {
            rss != null -> rss.episodes.take(EPISODES_EACH).map { it.song(rss) }
            // A feed that's been removed, or an account's show with no network: nothing to ask.
            away || id.startsWith(Song.RSS_PREFIX) -> emptyList()
            else -> orNull { feeds.episodes(id) }.orEmpty().take(EPISODES_EACH)
        }
        episodes.filter { !away || c.availableOffline(it.id) }.map { episode(it) }
    }

    /** An episode's row, marked as played, part played or new, as a car draws them. */
    private fun episode(song: Song, group: String? = null): MediaItem {
        listedEpisodes += song.id
        val extras = group?.let(::grouped) ?: android.os.Bundle()
        val entry = c.episodes.inProgress.value.firstOrNull { it.song.id == song.id }
        extras.putInt(
            androidx.media3.session.MediaConstants.EXTRAS_KEY_COMPLETION_STATUS,
            when {
                entry != null -> androidx.media3.session.MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                song.id in c.episodes.played.value -> androidx.media3.session.MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                else -> androidx.media3.session.MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
            },
        )
        if (entry != null && entry.durationMs > 0) {
            extras.putDouble(androidx.media3.session.MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, (entry.positionMs.toDouble() / entry.durationMs).coerceIn(0.0, 1.0))
        }
        return playable(song, extras)
    }

    /**
     * An episode tapped in the car, and where to start it: it plays on its own, as in the app, from where it was left.
     * Null for anything else (an episode in a music list plays on through that list).
     */
    suspend fun episodePick(mediaId: String): Pair<Song, Long>? {
        if (mediaId !in listedEpisodes && folderOf(mediaId) != null) return null
        val song = song(mediaId)?.takeIf { it.isEpisode } ?: return null
        return song to (c.episodes.positionOf(mediaId).takeIf { it > 0 } ?: androidx.media3.common.C.TIME_UNSET)
    }

    /** An episode the car still remembers after Prism was closed: one under way, or one of an RSS show's. */
    private suspend fun rememberedEpisode(id: String): Song? = c.episodes.inProgress.value.firstOrNull { it.song.id == id }?.song
        ?: if (!id.startsWith(Song.RSS_PREFIX)) null else withContext(Dispatchers.IO) {
            c.rssPodcasts.show(id.substringBeforeLast(':'))?.let { show -> show.episodes.firstOrNull { it.id == id }?.song(show) }
        }

    private inline fun <T> orNull(block: () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun exploreFolder(picture: String = "ic_auto_explore") = folder(EXPLORE, tr(R.string.explore), fallback = picture)

    /** Explore's three folders. Offline there's nothing to show, so none. Opening this asks nothing yet. */
    private fun explore(): List<MediaItem> = if (feeds.offline()) emptyList() else listOf(
        folder(NEW_RELEASES, tr(R.string.new_releases), type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, extras = styled(browsableGrid = true, playableGrid = false), fallback = "ic_auto_explore"),
        folder(MOODS, tr(R.string.moods_genres), type = MediaMetadata.MEDIA_TYPE_FOLDER_GENRES, fallback = "ic_auto_explore"),
        folder(CHARTS, tr(R.string.explore_charts), type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, extras = styled(browsableGrid = true, playableGrid = false), fallback = "ic_auto_explore"),
    )

    /** An Explore page, kept for half an hour. One that can't be read isn't kept: asked again, it tries again. */
    private suspend fun kept(key: String, load: suspend () -> List<Shelf>): List<Shelf> {
        if (feeds.offline()) return emptyList()
        val before = explored[key]
        val now = android.os.SystemClock.elapsedRealtime()
        if (before != null && now - before.first < EXPLORE_KEPT_MS) return before.second
        val fresh = orNull { load() }?.takeIf { it.isNotEmpty() } ?: return before?.second.orEmpty()
        explored[key] = now to fresh
        return fresh
    }

    /** The albums and singles on YouTube Music's Explore page (told by what they are: the titles are in any language). */
    private suspend fun newReleases(): List<MediaItem> = kept(NEW_RELEASES) { feeds.explore() }
        .flatMap { it.items }.filterIsInstance<com.prism.music.data.model.AlbumItem>().distinctBy { it.id }.take(LIBRARY_EACH)
        .mapNotNull { tile(it, null) }

    private suspend fun moods(): List<MediaItem> = kept(MOODS) { feeds.moods() }.flatMap { shelf ->
        shelf.items.filterIsInstance<com.prism.music.data.model.MoodItem>()
            .filter { !com.prism.music.data.meta.Genres.isRegional(it.title) }
            .map { folder(MOOD + it.id + "|" + it.params.orEmpty(), it.title, extras = grouped(shelf.title), fallback = "ic_auto_explore") }
    }.distinctBy { it.mediaId }.take(LIBRARY_EACH)

    private suspend fun mood(folderId: String): List<MediaItem> {
        val (id, params) = folderId.removePrefix(MOOD).split('|', limit = 2).let { it[0] to it.getOrNull(1)?.takeIf(String::isNotEmpty) }
        return shelfRows(folderId, tr(R.string.moods_genres), kept(folderId) { feeds.mood(id, params) })
    }

    /** A page's shelves as tiles under their headings; a song tapped plays on through the page's songs. */
    private fun shelfRows(folderId: String, title: String, shelves: List<Shelf>): List<MediaItem> {
        val rows = shelves.flatMap { shelf ->
            val group = grouped(shelf.title)
            shelf.items.take(SHELF_EACH).mapNotNull { tile(it, group) }
        }.distinctBy { it.mediaId }.take(LIBRARY_EACH)
        val songs = shelves.flatMap { it.items.take(SHELF_EACH) }.filterIsInstance<SongItem>().map { it.song }.distinctBy { it.id }
        if (songs.isNotEmpty()) folders[folderId] = title to songs
        return rows
    }

    /** One of Home's items for the car: a song to play, or an album, playlist or artist to open; [extras] its heading. */
    private fun tile(item: com.prism.music.data.model.BrowseItem, extras: android.os.Bundle?): MediaItem? = when (item) {
        is SongItem -> playable(item.song, extras)
        is AlbumItem -> folder("al:${item.id}", item.title, item.subtitle, item.thumbnail, MediaMetadata.MEDIA_TYPE_ALBUM, extras)
        is PlaylistItem -> folder(mixOrPlaylistId(item), item.title, item.subtitle, c.covers.art(item), MediaMetadata.MEDIA_TYPE_PLAYLIST, extras)
        is ArtistItem -> folder("ar:${item.id}", item.title, item.subtitle, item.thumbnail, MediaMetadata.MEDIA_TYPE_ARTIST, extras)
        else -> null
    }

    /** The music files on the phone (Library's Local files), newest first. */
    private fun localSongs(): List<Song> = c.localMusic.tracks.value.map { it.song }

    /** Library's fixed folders: Liked songs, Downloads, Local files (when there is any), Albums, Artists, and Recent searches when there are any. */
    private fun libraryTop() = listOfNotNull(
        folder(LIKED, tr(R.string.liked_songs), art = c.covers.custom("liked"), type = MediaMetadata.MEDIA_TYPE_PLAYLIST, fallback = "ic_auto_liked"),
        folder(DOWNLOADS, tr(R.string.downloads), type = MediaMetadata.MEDIA_TYPE_PLAYLIST, fallback = "ic_auto_downloads"),
        if (localSongs().isEmpty()) null
        else folder(LOCAL, tr(R.string.local_files), type = MediaMetadata.MEDIA_TYPE_PLAYLIST, fallback = "ic_auto_local"),
        folder(ALBUMS, tr(R.string.albums), type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, extras = styled(browsableGrid = true, playableGrid = false)),
        folder(ARTISTS, tr(R.string.artists), type = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, extras = styled(browsableGrid = true, playableGrid = false)),
        if (hasPodcasts()) podcastsFolder() else null,
        if (feeds.offline()) null else exploreFolder(),
        if (recentSearches().isEmpty()) null
        else folder(RECENT_SEARCHES, tr(R.string.recent_searches), type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, fallback = "ic_auto_search"),
    )

    /**
     * The searches made on the phone, newest first (#556): none while history is paused (a private session keeps no
     * searches, and shows none of the ones before it either).
     */
    internal fun recentSearches(): List<String> =
        if (com.prism.music.data.HistoryPause.paused(c.settings.current.behavior)) emptyList()
        else com.prism.music.ui.screens.RecentSearches.read(c.app).take(SEARCHES_SHOWN)

    /**
     * Library's playlists as the app's Library lists them, with their folder ids: Prism's own, then (signed out) the
     * YouTube playlists saved on the phone, then the account's; those hidden from Library (L7) left out.
     */
    private fun libraryLists(account: List<com.prism.music.data.model.BrowseItem> = c.library.playlists.value): List<Pair<String, PlaylistItem>> {
        val own = c.prismLibrary.lists.value.map { l -> (PRISM_LIST + l.id) to l.item() }
        val saved = if (c.settings.current.isLoggedIn) emptyList()
            else c.prismLibrary.playlists.value.map { s -> s.item().let { mixOrPlaylistId(it) to it } }
        val yours = account.filterIsInstance<PlaylistItem>().filter { it.id != "LM" }.map { mixOrPlaylistId(it) to it }
        val hidden = c.library.hiddenPlaylists.value
        return (own + saved + yours).filter { (_, it) -> it.id.removePrefix("VL") !in hidden }.distinctBy { it.first }
    }

    /** Library's albums: those saved in Prism, then the account's (as many as a car list holds well). */
    private fun libraryAlbums(): List<com.prism.music.data.model.BrowseItem> =
        (c.prismLibrary.albums.value.map { it.item() } + c.library.albums.value).distinctBy { it.id }.take(LIBRARY_EACH)

    /** Library's artists: the starred ones first, then the account's. */
    private fun libraryArtists(): List<com.prism.music.data.model.BrowseItem> =
        (c.artistPrefs.favorites.value.map { f -> ArtistItem(f.id, f.name, tr(R.string.favorite), f.thumbnail) } + c.library.artists.value)
            .distinctBy { it.id }.take(LIBRARY_EACH)

    /** How many items a car finds in the Library folder [id] now, without going to the network. */
    private fun countOf(id: String): Int = when (id) {
        LIBRARY -> libraryTop().size + libraryLists().size
        ALBUMS -> libraryAlbums().size
        ROOT -> rootIds(c.settings.current.behavior.carFolders).size
        PODCASTS -> c.episodes.inProgress.value.size + c.rssPodcasts.shows.value.size + accountKept?.third.orEmpty().size
        EXPLORE -> explore().size
        ARTISTS -> libraryArtists().size
        LIKED -> c.library.likedShown.value.size.let { if (it > 1) it + 2 + (if (it > JUMP_TO_END_MIN) 1 else 0) else it }
        else -> 0
    }

    /**
     * The Library folders whose contents changed, each once a change has settled: a car that opened Library or Liked
     * songs before the library had loaded is told to read it again, so it fills in. Only real changes (not the lists as
     * they are when this starts).
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    internal fun libraryChanges(settle: Long = 400L): kotlinx.coroutines.flow.Flow<String> {
        fun <T> kotlinx.coroutines.flow.Flow<T>.changes(id: String) =
            distinctUntilChanged().drop(1).debounce(settle).map { id }
        return kotlinx.coroutines.flow.merge(
            combine(
                c.library.playlists, c.prismLibrary.lists, c.prismLibrary.playlists, c.library.hiddenPlaylists,
                combine(c.settings.flow.map { it.isLoggedIn }.distinctUntilChanged(), c.localMusic.tracks.map { it.isNotEmpty() }.distinctUntilChanged()) { a, b -> a to b },
            ) { a, b, s, h, signedIn -> listOf(a, b, s, h, signedIn) }.changes(LIBRARY),
            combine(c.library.albums, c.prismLibrary.albums) { a, b -> a to b }.changes(ALBUMS),
            combine(c.library.artists, c.artistPrefs.favorites) { a, b -> a to b }.changes(ARTISTS),
            c.library.likedShown.changes(LIKED),
            tabChanges(settle),
            // Episodes started, finished or dropped, and shows added or removed (their places alone change too often).
            combine(
                c.episodes.inProgress.map { list -> list.map { it.song.id } }.distinctUntilChanged(),
                c.episodes.played,
                kotlinx.coroutines.flow.flow { emitAll(c.rssPodcasts.shows) }.flowOn(Dispatchers.IO),
            ) { a, b, s -> Triple(a, b, s.map { it.id to it.episodes.size }) }.changes(PODCASTS),
        )
    }

    /** Where Podcasts and Explore are listed right now: the tabs, and the two folders in Library. */
    private data class Places(val tabs: List<String>, val podcasts: Boolean, val explore: Boolean)

    /**
     * Podcasts or Explore appearing or going (a first episode, the network lost or back): only the lists that really
     * changed are read again, and a tab only when the tabs did. A network lost for less than [AWAY_MS] (a tunnel) changes
     * nothing: the list a driver is looking at isn't read again for it.
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    internal fun tabChanges(settle: Long, away: Long = AWAY_MS): kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.flow {
        var told: Places? = null
        combine(
            c.episodes.inProgress,
            kotlinx.coroutines.flow.flow { emitAll(c.rssPodcasts.shows) },
            c.settings.flow.map { it.isLoggedIn to it.behavior.carFolders }.distinctUntilChanged(),
            c.network.online,
        ) { _, _, (_, chosen), _ -> Places(rootIds(chosen), hasPodcasts(), !feeds.offline()) }
            .flowOn(Dispatchers.IO)
            .distinctUntilChanged()
            .onEach { if (told == null) told = it }
            .debounce { if (it.explore) settle else maxOf(settle, away) }
            .collect { now ->
                val before = told
                told = now
                if (before == null || before == now) return@collect
                if (before.tabs != now.tabs) emit(ROOT)
                if (before.podcasts != now.podcasts || before.explore != now.explore) { emit(LIBRARY); emit(PODCASTS) }
                if (before.explore != now.explore) emit(EXPLORE)
            }
    }

    /** Calls [notify] with each Library folder that changed and its item count, in [scope] (the session's), until it ends. */
    fun watchLibrary(scope: kotlinx.coroutines.CoroutineScope, settle: Long = 400L, notify: (parentId: String, count: Int) -> Unit) =
        scope.launch { libraryChanges(settle).collect { id -> runCatching { notify(id, countOf(id)) } } }

    /** Keeps a folder's songs, newest last: [folderOf] plays on in the one opened last. */
    private fun opened(id: String, folder: Pair<String, List<Song>>) {
        synchronized(folders) {
            folders.remove(id)
            folders[id] = folder
        }
    }

    private fun songList(id: String, title: String, list: List<Song>): List<MediaItem> {
        opened(id, title to list)
        // "Shuffle play" and "Play as a DJ set" rows first, as in the phone app (the car has no buttons of its own for them).
        val top = if (list.size > 1) listOf(
            startItem(SHUFFLE, id, tr(R.string.shuffle_play), com.prism.music.data.model.songCount(list.size), "ic_auto_shuffle"),
            startItem(DJ, id, tr(R.string.play_as_a_dj_set), tr(R.string.in_the_order_that_blends_best), "ic_auto_dj"),
        ) else emptyList()
        // I394 (#861 point 8): in a long list (> 50 rows), a row at the top to open the same list from its last rows up.
        val jump = if (list.size > JUMP_TO_END_MIN) listOf(
            folder(
                END + id, tr(R.string.jump_to_the_end),
                com.prism.music.data.model.songCount(list.size),
                type = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                fallback = "ic_auto_playlist",
            ),
        ) else emptyList()
        return top + jump + list.map(::playable)
    }

    private fun startItem(prefix: String, folderId: String, title: String, subtitle: String, icon: String) = MediaItem.Builder().setMediaId("$prefix$folderId").setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri(null, icon))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
    ).build()

    /** The songs behind a "Shuffle play" or "Play as a DJ set" row, loading the folder again if it's not to hand. */
    suspend fun shuffleSongs(mediaId: String): Pair<String, List<Song>>? {
        val folderId = mediaId.removePrefix(SHUFFLE).removePrefix(DJ)
        folders[folderId]?.let { return it }
        children(folderId)
        return folders[folderId]
    }

    /**
     * The car's search (its search button, or a spoken search on its screen): what Search's Top results would show, under
     * their headings, after the listener's own playlists and liked songs that match (those show offline too). Kept per
     * query, so a page asked for later (or by another browser) is of that search, not of whichever ran last.
     */
    suspend fun search(query: String): Int = searchItems(query).size

    /** The results of [search] for [query], searching first if it hasn't been. */
    suspend fun searchItems(query: String): List<MediaItem> {
        val key = query.trim().lowercase()
        synchronized(searches) { searches[key] }?.let { return it }
        val (items, complete) = buildSearch(query.trim())
        // A search that couldn't reach Prism Music isn't kept: asked again, it tries again.
        if (complete) synchronized(searches) {
            searches[key] = items
            while (searches.size > KEPT_SEARCHES) searches.remove(searches.keys.first())
        }
        return items
    }

    /** The items, and whether Prism Music's own search answered (else they're only the listener's own). */
    private suspend fun buildSearch(query: String): Pair<List<MediaItem>, Boolean> {
        if (query.isEmpty()) return emptyList<MediaItem>() to true
        val yours = grouped(tr(R.string.your_music))
        val lists = ownPlaylists().filter { VoiceSearch.names(it.title, query) > 0 }.take(SEARCH_EACH)
            .map { folder(it.folderId, it.title, it.subtitle, it.art, MediaMetadata.MEDIA_TYPE_PLAYLIST, yours) }
        val liked = c.library.likedShown.value.filter { VoiceSearch.names("${it.title} ${it.artistText}", query) >= 2 }
            .take(SEARCH_EACH).map { playable(it, yours) }
        val taste = runCatching { c.taste.searchTaste() }.getOrDefault(com.prism.music.data.innertube.SearchRank.Taste.NONE)
        val found = runCatching { c.ytm.searchTop(query, taste) }.getOrNull()
        val top = found?.top?.let { tile(it, grouped(tr(R.string.top_results))) }
        val sections = found?.sections.orEmpty().filter { (f, _) -> f in SEARCH_KINDS }.flatMap { (f, items) ->
            val heading = grouped(f.label)
            items.asSequence().filter { it.id != found?.top?.id && (it as? SongItem)?.song?.isLive != true }
                .mapNotNull { tile(it, heading) }.take(SEARCH_EACH).toList()
        }
        // A song's folder, so tapping one plays the songs found from there on (as a tapped song in a list does).
        val foundSongs = (listOfNotNull((found?.top as? SongItem)?.song) +
            found?.sections.orEmpty().firstOrNull { it.first == SearchFilter.SONGS }?.second.orEmpty().filterIsInstance<SongItem>().map { it.song })
            .distinctBy { it.id }
        if (foundSongs.isNotEmpty()) opened(SEARCH, query to foundSongs)
        return (lists + liked + listOfNotNull(top) + sections).distinctBy { it.mediaId } to (found != null)
    }

    /** A playlist of the listener's own, for the car: Prism's, then their YouTube library's. */
    private data class OwnList(val folderId: String, val title: String, val subtitle: String?, val art: String?)

    private fun ownPlaylists(): List<OwnList> =
        c.prismLibrary.lists.value.map { l -> l.item().let { OwnList(PRISM_LIST + l.id, l.title, it.subtitle, c.covers.art(it)) } } +
            c.library.playlists.value.filterIsInstance<PlaylistItem>().filter { it.id != "LM" }
                .map { OwnList(mixOrPlaylistId(it), it.title, it.subtitle, c.covers.art(it)) }

    // ------------------------------------------------------------ Voice ("play … on Prism")

    /** What a voice request plays: the songs, where to start, and the queue's title. [radio]: one song, a radio after it. */
    data class VoicePick(val title: String, val songs: List<Song>, val start: Int = 0, val radio: Boolean = false)

    /**
     * What [request] plays ([VoiceSearch]), or null when nothing was found. Network trouble is thrown, so the car can be
     * told it was that rather than "nothing found".
     */
    suspend fun voice(request: VoiceRequest): VoicePick? = when (request) {
        VoiceRequest.Resume -> null
        is VoiceRequest.Liked -> c.library.likedShown.value.takeIf { it.isNotEmpty() }?.let { VoicePick(tr(R.string.liked_songs), it) }
        is VoiceRequest.Downloads -> c.downloads.completedSongs().takeIf { it.isNotEmpty() }?.let { VoicePick(tr(R.string.downloads), it) }
        is VoiceRequest.Playlist -> ownPlaylist(request.name, exact = false) ?: foundPlaylist(request.name)
        is VoiceRequest.Artist -> artistPick(request.name) ?: songPick(request.name)
        is VoiceRequest.Album -> albumPick(request.title, request.artist) ?: songPick(listOfNotNull(request.title, request.artist).joinToString(" "))
        is VoiceRequest.Song -> songPick(request.text)
        // A playlist of the listener's own named exactly so comes before anything YouTube has under that name.
        is VoiceRequest.Top -> ownPlaylist(request.text, exact = true) ?: topPick(request.text)
    }

    private suspend fun ownPlaylist(name: String, exact: Boolean): VoicePick? {
        val best = ownPlaylists().map { it to VoiceSearch.names(it.title, name) }.filter { (_, s) -> if (exact) s >= 3 else s > 0 }
            .maxByOrNull { it.second }?.first ?: return null
        children(best.folderId)
        return folders[best.folderId]?.takeIf { it.second.isNotEmpty() }?.let { (title, list) -> VoicePick(title, list) }
    }

    private suspend fun foundPlaylist(name: String): VoicePick? {
        val item = listOf(SearchFilter.FEATURED_PLAYLISTS, SearchFilter.PLAYLISTS).firstNotNullOfOrNull { f ->
            c.ytm.search(name, f).items.filterIsInstance<PlaylistItem>().firstOrNull()
        } ?: return null
        return listPick(item)
    }

    private suspend fun artistPick(name: String): VoicePick? {
        val artists = c.ytm.search(name, SearchFilter.ARTISTS).items.filterIsInstance<ArtistItem>()
        val artist = artists.firstOrNull { VoiceSearch.names(it.title, name) >= 3 } ?: artists.firstOrNull() ?: return null
        val page = runCatching { c.ytm.artist(artist.id) }.getOrNull() ?: return null
        val list = page.shelves.flatMap { s -> s.items.filterIsInstance<SongItem>().map { it.song } }.filter { !it.isVideo }.distinctBy { it.id }
        return list.takeIf { it.isNotEmpty() }?.let { VoicePick(page.name, it) }
    }

    private suspend fun albumPick(title: String, artist: String?): VoicePick? {
        val albums = c.ytm.search(listOfNotNull(title, artist).joinToString(" "), SearchFilter.ALBUMS).items.filterIsInstance<AlbumItem>()
        val album = albums.firstOrNull { VoiceSearch.names(it.title, title) >= 3 } ?: albums.firstOrNull() ?: return null
        val page = runCatching { c.ytm.album(album.id) }.getOrNull() ?: return null
        return withoutGreyed(page.songs).takeIf { it.isNotEmpty() }?.let { VoicePick(page.title, it) }
    }

    /** The best song for [text] (the listener's own taste first, as in Search), and a radio after it. */
    private suspend fun songPick(text: String): VoicePick? {
        val found = c.ytm.search(text, SearchFilter.SONGS).items.filterIsInstance<SongItem>()
        val taste = runCatching { c.taste.searchTaste() }.getOrDefault(com.prism.music.data.innertube.SearchRank.Taste.NONE)
        val best = found.withIndex().maxByOrNull { (i, item) -> com.prism.music.data.innertube.SearchRank.score(text, item, i, taste) }?.value?.song
            ?: return null
        songs[best.id] = best
        return VoicePick(tr(R.string.autoplay), listOf(best), radio = true)
    }

    /** Whatever Search's Top result is for [text], played as tapping it would. */
    private suspend fun topPick(text: String): VoicePick? {
        val taste = runCatching { c.taste.searchTaste() }.getOrDefault(com.prism.music.data.innertube.SearchRank.Taste.NONE)
        val found = c.ytm.searchTop(text, taste)
        val candidates = listOfNotNull(found.top) + found.sections.firstOrNull { it.first == SearchFilter.SONGS }?.second.orEmpty()
        for (item in candidates) {
            val pick = when (item) {
                is SongItem -> if (item.song.isLive || item.song.isEpisode) null else {
                    songs[item.song.id] = item.song
                    VoicePick(tr(R.string.autoplay), listOf(item.song), radio = true)
                }
                is AlbumItem -> runCatching { c.ytm.album(item.id) }.getOrNull()?.takeIf { it.songs.isNotEmpty() }?.let { VoicePick(it.title, withoutGreyed(it.songs)) }
                is ArtistItem -> artistPick(item.title)
                is PlaylistItem -> listPick(item)
                else -> null
            }
            if (pick != null) return pick
        }
        return null
    }

    /** A playlist's songs, or a mix's / station's radio. */
    private suspend fun listPick(item: PlaylistItem): VoicePick? {
        val id = mixOrPlaylistId(item)
        children(id)
        return folders[id]?.takeIf { it.second.isNotEmpty() }?.let { (title, list) -> VoicePick(item.title.ifBlank { title }, list) }
    }

    suspend fun item(mediaId: String): MediaItem? = song(mediaId)?.let(::playable)

    /** Turns whatever a controller sent back into a playable song. */
    suspend fun song(mediaId: String, fallback: MediaItem? = null): Song? =
        songs[mediaId] ?: fallback?.toSong() ?: rememberedEpisode(mediaId) ?: c.db.songs().get(mediaId)?.toSong()
            ?: fallback?.mediaMetadata?.title?.let { Song(mediaId, it.toString()) }

    /** The folder a tapped song was listed in, for playing the rest of it after. */
    fun folderOf(mediaId: String): Pair<String, List<Song>>? =
        if (mediaId.startsWith(SHUFFLE)) null
        else synchronized(folders) { folders.values.toList() }.lastOrNull { (_, list) -> list.any { it.id == mediaId } }

    /**
     * A picture for the car, through [ArtworkProvider]. [fallback]: one of Prism's own `ic_auto_` tiles, shown when
     * there's no picture or it can't be had (the car leaves a tile blank, or draws a warning sign, otherwise).
     */
    private fun artworkUri(url: String?, fallback: String? = null): Uri? {
        val u = hiRes(url, 544)
        if (u != null && u.startsWith("android.resource:")) return Uri.parse(u)
        val target = u ?: fallback?.let { ArtworkProvider.RES + it } ?: return null
        val uri = ArtworkProvider.contentUri(target)
        return if (u != null && fallback != null) uri.buildUpon().appendQueryParameter(ArtworkProvider.OR, fallback).build() else uri
    }
}

/** What the car's Podcasts and Explore ask of the phone and of YouTube Music. */
class CarFeeds(
    c: AppContainer,
    val offline: () -> Boolean = { !c.network.online.value },
    val signedIn: () -> Boolean = { c.settings.current.isLoggedIn },
    val accountShows: suspend () -> List<PodcastItem> = { c.ytm.libraryPodcasts() },
    /** A show's episodes on YouTube Music, newest first, a page more at a time up to the car's 200. */
    val episodes: suspend (showId: String) -> List<Song> = { youTubeEpisodes(c, it) },
    val explore: suspend () -> List<Shelf> = { c.ytm.explore() },
    val moods: suspend () -> List<Shelf> = { c.ytm.moodsAndGenres() },
    /** The charts of the country YouTube picks, as Explore opens with. */
    val charts: suspend () -> List<Shelf> = { c.ytm.charts().shelves },
    val mood: suspend (browseId: String, params: String?) -> List<Shelf> = { id, params -> c.ytm.browseShelves(id, params) },
)

private suspend fun youTubeEpisodes(c: AppContainer, id: String): List<Song> {
    val page = c.ytm.podcast(id)
    val show = PodcastItem(page.id, page.title, page.author?.name.orEmpty(), page.thumbnail)
    val all = page.episodes.toMutableList()
    var next = page.continuation
    while (next != null && all.size < 200) {
        // A later page that can't be had leaves what's there.
        val (more, after) = runCatching { c.ytm.podcastEpisodes(next!!, show) }.getOrNull() ?: break
        if (more.isEmpty()) break
        all += more
        next = after
    }
    return all.map { it.song }.distinctBy { it.id }
}

/** The tile for a playlist, mix or album whose cover is missing. */
private const val AUTO_PLAYLIST = "ic_auto_playlist"

/**
 * Serves cover art to Android Auto, which only loads content:// images for
 * browse lists. Downloads the (Google-hosted) image once and caches it.
 */
class ArtworkProvider : ContentProvider() {
    private val allowedHosts = listOf("googleusercontent.com", "ggpht.com", "ytimg.com", "gstatic.com")
    /**
     * YouTube Music's own mixes in the library (My Supermix, Discover mix, Replay mix…) have their covers drawn by
     * music.youtube.com itself (`/image/mixart?…`): only that path is taken from there.
     */
    private fun youTubeImage(host: String, path: String?) =
        (host == "music.youtube.com" || host == "www.youtube.com") && path?.startsWith("/image/") == true

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val url = target(uri) ?: return null
        return runCatching { picture(ctx, url) }.getOrNull()
            ?: uri.getQueryParameter(OR)?.let { runCatching { tile(ctx, it) }.getOrNull() }
    }

    private fun picture(ctx: android.content.Context, url: String): ParcelFileDescriptor? {
        if (url.startsWith(RES)) return tile(ctx, url.removePrefix(RES))
        // A playlist picture the listener chose, kept in the app's own covers folder.
        if (url.startsWith("file:")) {
            val file = File(Uri.parse(url).path ?: return null)
            val covers = File(ctx.filesDir, "covers").canonicalPath
            // ...or a holiday mix's cover, drawn by Prism (1.8.0).
            val holiday = File(ctx.filesDir, "seasonal").canonicalPath
            val path = file.canonicalPath
            // ...or the cover inside a file on the phone (#350), which the scan kept as it found it: a PNG goes out as a JPEG too.
            if (path.startsWith(File(ctx.filesDir, "artwork/local").canonicalPath + File.separator)) {
                if (!file.exists()) return null
                return cached(ctx, "local:$path:${file.lastModified()}:${file.length()}") { file.readBytes() }
            }
            if (!(path.startsWith(covers + File.separator) || path.startsWith(holiday + File.separator)) || !file.exists()) return null
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        // A local song's album art (Library → On this phone), passed on from Android's media store; nothing else there.
        if (url.startsWith(LOCAL_ALBUM_ART)) {
            val id = url.removePrefix(LOCAL_ALBUM_ART).toLongOrNull() ?: return null
            return runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(LOCAL_ALBUM_ART + id), "r") }.getOrNull()
        }
        val parsed = Uri.parse(url)
        val host = parsed.host ?: return null
        if (!url.startsWith("https://")) return null
        val container = runCatching { (ctx.applicationContext as? com.prism.music.PrismApp)?.container }.getOrNull()
        if (allowedHosts.none { host == it || host.endsWith(".$it") } && !youTubeImage(host, parsed.path)) {
            if (container == null || !isShowArt(container, url)) return null
            return cached(ctx, url) { feedArt(container, url) }
        }
        return cached(ctx, url) {
            // A cover already kept on the phone (what the app itself shows, offline too), else from the network.
            container?.artwork?.fileFor(url)?.takeIf { it.exists() }?.readBytes()
                ?: (container?.http ?: okhttp3.OkHttpClient.Builder().addInterceptor(com.prism.music.data.OfflineMode.Interceptor()).build())
                    .newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (r.isSuccessful) r.body.bytes() else null
                    }
        }
    }

    /** Whether [url] is the cover of an RSS show the listener added, of one of its episodes, or of one under way. */
    private fun isShowArt(c: AppContainer, url: String): Boolean =
        c.rssPodcasts.shows.value.any { show -> show.image == url || show.episodes.any { it.image == url } } ||
            c.episodes.inProgress.value.any { it.song.isRss && it.song.thumbnail == url }

    /** A feed's picture through the same guarded client its feed is read with, no larger than a car needs. */
    private fun feedArt(c: AppContainer, url: String): ByteArray? =
        c.artwork.fileFor(url)?.takeIf { it.exists() }?.readBytes()?.let(::smallArt)
            ?: com.prism.music.data.podcast.RssGuard.feedClient(com.prism.music.TestHooks.network)
                .newCall(Request.Builder().url(url).build()).execute().use { r ->
                    val source = r.body.source()
                    if (!r.isSuccessful || source.request(MAX_ART_BYTES + 1)) null else smallArt(source.readByteArray())
                }

    /** Podcast covers are often 3000 pixels across: halved until a car's size. */
    private fun smallArt(bytes: ByteArray): ByteArray? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= ART_PX) sample *= 2
        if (sample == 1) return bytes
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        return java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    /**
     * One of Prism's own `ic_auto_` pictures, drawn once per version of the app: a tile as a JPEG, a tab's icon
     * (`ic_auto_tab_`) as a PNG. The car colors a tab icon by its see-through parts: a tile there was a white square (#900).
     */
    private fun tile(ctx: android.content.Context, name: String): ParcelFileDescriptor? {
        if (!name.matches(Regex("ic_auto_[a-z_]+"))) return null
        @Suppress("DiscouragedApi")
        val id = ctx.resources.getIdentifier(name, "drawable", ctx.packageName).takeIf { it != 0 } ?: return null
        return cached(ctx, "$RES$name@${BuildConfig.VERSION_CODE}", seeThrough = name.startsWith(TAB)) {
            val d = androidx.core.content.ContextCompat.getDrawable(ctx, id) ?: return@cached null
            val bitmap = android.graphics.Bitmap.createBitmap(TILE_PX, TILE_PX, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, TILE_PX, TILE_PX)
            d.draw(android.graphics.Canvas(bitmap))
            java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }

    /**
     * The picture for [key] from the cache, else made by [make] and kept as a JPEG. Every cover and tile goes to the car
     * as a JPEG, as [getType] says: YouTube's own mixes and "Liked Music" come as PNGs, and those were left blank.
     * [seeThrough]: a PNG kept as it is.
     */
    private fun cached(ctx: android.content.Context, key: String, seeThrough: Boolean = false, make: () -> ByteArray?): ParcelFileDescriptor? {
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val dir = File(ctx.cacheDir, "auto_art2").apply { mkdirs() }
        val file = File(dir, if (seeThrough) "$name.png" else "$name.jpg")
        if (!file.exists()) {
            // The old cache kept YouTube's PNGs under a JPEG name and type; this one only holds JPEGs.
            File(ctx.cacheDir, "auto_art").takeIf { it.exists() }?.deleteRecursively()
            val bytes = make()?.let { if (seeThrough) it else asJpeg(it) } ?: return null
            val tmp = File(dir, "$name.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) { tmp.delete(); if (!file.exists()) return null }
            trim(dir, keep = file)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Past [CACHE_BYTES] the oldest pictures go, down to three quarters of it (so not at every new one). */
    private fun trim(dir: File, keep: File) {
        val files = dir.listFiles { f -> !f.name.endsWith(".tmp") }?.map { Triple(it, it.length(), it.lastModified()) } ?: return
        var left = files.sumOf { it.second }
        if (left <= CACHE_BYTES) return
        for ((f, size, _) in files.sortedBy { it.third }) {
            if (left <= CACHE_BYTES / 4 * 3) break
            if (f != keep && f.delete()) left -= size
        }
    }

    companion object {
        /** In place of an address: one of Prism's own `ic_auto_` tiles ([MediaTree]'s Downloads, Shuffle play…). */
        const val RES = "res:"
        /** Those of them that are a tab's icon: white lines on nothing. */
        const val TAB = "ic_auto_tab_"
        /** The query parameter naming the tile shown when the picture can't be had. */
        const val OR = "or"
        const val LOCAL_ALBUM_ART = "content://media/external/audio/albumart/"
        private const val TILE_PX = 288
        private const val ART_PX = 512
        private const val MAX_ART_BYTES = 8L * 1024 * 1024
        /** The most the pictures kept for the car take. */
        internal const val CACHE_BYTES = 40L * 1024 * 1024

        /** [url] served through this provider (a car can't open the app's own files, nor every web address). */
        fun contentUri(url: String): Uri {
            val encoded = Base64.encodeToString(url.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            return Uri.parse("content://${BuildConfig.APPLICATION_ID}.artwork/$encoded")
        }
    }

    private fun target(uri: Uri): String? = runCatching {
        String(Base64.decode(uri.lastPathSegment, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
    }.getOrNull()

    override fun getType(uri: Uri) = if (target(uri)?.startsWith(RES + TAB) == true) "image/png" else "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/**
 * [bytes] as a JPEG: as they are when they already are one, else decoded and drawn on an opaque ground (a tile's
 * rounded corners take the tile's own color, a see-through picture goes on near-black). Null if it isn't a picture.
 */
internal fun asJpeg(bytes: ByteArray): ByteArray? {
    if (bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return bytes
    // A car tile is 544 px: a much larger picture is read smaller.
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val read = android.graphics.BitmapFactory.Options()
    while (maxOf(bounds.outWidth, bounds.outHeight) / (read.inSampleSize.coerceAtLeast(1) * 2) >= 544) {
        read.inSampleSize = read.inSampleSize.coerceAtLeast(1) * 2
    }
    val src = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, read) ?: return null
    val edge = src.getPixel(src.width / 2, minOf(1, src.height - 1))
    val ground = if (android.graphics.Color.alpha(edge) == 255) edge else 0xFF121212.toInt()
    val out = android.graphics.Bitmap.createBitmap(src.width, src.height, android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).apply { drawColor(ground); drawBitmap(src, 0f, 0f, null) }
    return java.io.ByteArrayOutputStream().also { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
}

/** What the car's root can list, by folder id, in the usual order. */
val CAR_ROOT_FOLDERS: List<String> = listOf(MediaTree.HOME, MediaTree.MADE_FOR_YOU, MediaTree.RECENT, MediaTree.LIBRARY)

/** Everything that can be chosen as a tab: the usual four, and since 1.9.2 Podcasts and Explore. */
val CAR_TAB_CHOICES: List<String> = CAR_ROOT_FOLDERS + MediaTree.PODCASTS + MediaTree.EXPLORE

/** Cars show a root's first four folders along the top. */
const val CAR_TABS = 4

/**
 * The ids the car's root lists for the stored [chosen] comma list: only known folders, each once, in the listener's order.
 * Nothing (or nothing known) chosen is the usual four.
 */
fun rootFolderIds(chosen: String): List<String> =
    chosen.split(',').map { it.trim() }.filter { it in CAR_TAB_CHOICES }.distinct().take(CAR_TABS).ifEmpty { CAR_ROOT_FOLDERS }

/**
 * I262 (#791, #872): the `VL…` "See all" playlist id of an artist page's top-songs shelf, matched by its non-video
 * song items rather than an English title so non-English YouTube Music pages (e.g. Italian "Brani") load the full list.
 */
internal fun topSongsBrowseId(page: com.prism.music.data.model.ArtistPage): String? =
    page.shelves.filter { s ->
        s.items.isNotEmpty() &&
            s.items.all { it is SongItem && !it.song.isVideo } &&
            s.moreBrowseId?.startsWith("VL") == true
    // The one called songs where the page is in English, should there be another list of songs before it.
    }.let { l -> l.firstOrNull { it.title.contains("song", ignoreCase = true) } ?: l.firstOrNull() }?.moreBrowseId

/** A playlist's browse folder id; mixes and stations keep their seed song and params for [MediaTree]'s "mix:" folders. */
private fun mixOrPlaylistId(item: PlaylistItem): String =
    if (!item.isMix) "pl:${item.id}"
    else if (item.seedVideoId == null && item.params == null) "mix:${item.id}"
    else "mix:${item.id}|${item.seedVideoId.orEmpty()}|${item.params.orEmpty()}"
