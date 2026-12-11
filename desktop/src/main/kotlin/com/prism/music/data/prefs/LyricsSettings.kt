package com.prism.music.data.prefs

/** Windows settings boundary for the shared lyrics engine. Source names are identical to Android. */
enum class LyricsSource(val label:String) {
    APPLE("Better Lyrics"),LYRICSPLUS("LyricsPlus"),BINI("Bini"),QQ("QQ / Portato"),LRCLIB("LRCLIB"),NETEASE("NetEase"),KUGOU("KuGou"),UNISON("Unison"),YTMUSIC("YouTube Music"),GENIUS("Genius"),EMBEDDED("Local file"),USER("Your lyrics")
}
data class LyricBehavior(val embeddedLyrics:Boolean=true)
data class AppSettings(val lyricsSources:List<LyricsSource>,val skipCensored:Boolean=false,val preferSynced:Boolean=true,val behavior:LyricBehavior=LyricBehavior())
