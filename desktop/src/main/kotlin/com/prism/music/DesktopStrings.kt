package com.prism.music

/** Desktop English localization boundary for the shared catalogue model and search filters. */
object R {
    object string {
        const val top_results = "Top results"
        const val songs = "Songs"
        const val videos = "Videos"
        const val albums = "Albums"
        const val artists = "Artists"
        const val featured_playlists = "Featured playlists"
        const val community_playlists = "Community playlists"
        const val podcasts = "Podcasts"
        const val episodes = "Episodes"
        const val live = "Live"
        const val kind_song = "Song"
        const val kind_video = "Video"
        const val kind_album = "Album"
        const val kind_single = "Single"
        const val kind_ep = "EP"
        const val kind_artist = "Artist"
        const val kind_playlist = "Playlist"
        const val kind_episode = "Episode"
        const val kind_podcast = "Podcast"
        const val kind_profile = "Profile"
        const val kind_station = "Station"
    }
    object plurals { const val n_songs = "songs" }
}
fun tr(value: String): String = value
fun trp(value: String, n: Int): String = if (n == 1) "1 song" else "$n songs"
