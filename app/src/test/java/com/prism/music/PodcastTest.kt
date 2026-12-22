package com.prism.music

import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.music.data.lyrics.Lrc
import com.prism.music.data.model.PodcastItem
import com.prism.music.data.model.SongItem
import com.prism.music.data.model.parseDuration
import com.prism.music.data.prefs.AppSettings
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Podcasts (live against YouTube Music, signed out) and the parsing they and the lyric timing fixes rely on. */
class PodcastTest {
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private var settings = AppSettings()
    private val ytm = YouTubeMusic(InnerTube(http, { settings }, { settings = settings.copy(visitorData = it) }))

    @Test
    fun episodeLengthsInWords() {
        assertEquals(2 * 3600 + 54 * 60, parseDuration("2 hr 54 min"))
        assertEquals(47 * 60, parseDuration("47 min"))
        assertEquals(3600, parseDuration("1 hr"))
        assertEquals(3 * 60 + 5, parseDuration("3:05"))
    }

    /** streama-B13: the lengths as YouTube Music wrote them in each of the app's languages. */
    @Test
    fun episodeLengthsInEveryLanguage() {
        val cases = listOf(
                // ar
                "20 د" to 1200, "11 د و16 ث" to 676, "1 س و24 د" to 5040, "1 س" to 3600,
                // fil
                "20 min." to 1200, "11 min. 16 seg." to 676, "1 oras 24 min." to 5040, "1 oras" to 3600,
                // bn
                "20 মিনিট" to 1200, "11 মিনিট, 16 সেকেন্ড" to 676, "1 ঘণ্টা, 24 মিনিট" to 5040, "1 ঘণ্টা" to 3600,
                // cs
                "20 min" to 1200, "11 min 16 s" to 676, "1 h 24 min" to 5040, "1 h" to 3600,
                // de
                "20 Min." to 1200, "11 Min., 16 Sek." to 676, "1 Std., 24 Min." to 5040, "1 Std." to 3600,
                // el
                "20 λ." to 1200, "11 λ. 16 δευτ." to 676, "1 ώ. 24 λ." to 5040, "1 ώ." to 3600,
                // es
                "20 min" to 1200, "11 min 16 s" to 676, "1 h 24 min" to 5040, "1 h" to 3600,
                // fa
                "20 دقیقه" to 1200, "11 دقیقه 16 ثانیه" to 676, "1 ساعت 24 دقیقه" to 5040, "1 ساعت" to 3600,
                // fr
                "20\u00a0min" to 1200, "11\u00a0min 16\u202fs" to 676, "1\u202fh 24\u00a0min" to 5040, "1\u202fh" to 3600,
                // hi
                "20 मि॰" to 1200, "11 मि॰ 16 से॰" to 676, "1 घं॰ 24 मि॰" to 5040, "1 घं॰" to 3600,
                // hu
                "20 p" to 1200, "11 p és 16 mp" to 676, "1 ó és 24 p" to 5040, "1 ó" to 3600,
                // id
                "20 mnt" to 1200, "11 mnt, 16 dtk" to 676, "1 j, 24 mnt" to 5040, "1 j" to 3600,
                // it
                "20 min" to 1200, "11 min 16 s" to 676, "1 h 24 min" to 5040, "1 h" to 3600,
                // iw
                "20 דק׳" to 1200, "11 דק׳ 16 שנ׳" to 676, "1 שעה 24 דק׳" to 5040, "שעתיים 49 דק׳" to 10140, "1 שעה" to 3600,
                // ja
                "20 分" to 1200, "11 分 16 秒" to 676, "1 時間 24 分" to 5040, "1 時間" to 3600,
                // ko
                "20분" to 1200, "11분 16초" to 676, "1시간 24분" to 5040, "1시간" to 3600,
                // ms
                "20 min" to 1200, "11 min 16 saat" to 676, "1 j 24 min" to 5040, "1 j" to 3600,
                // nl
                "20 min" to 1200, "11 min, 16 sec" to 676, "1 uur, 24 min" to 5040, "1 uur" to 3600,
                // pl
                "20 min" to 1200, "11 min i 16 sek." to 676, "1 godz. i 24 min" to 5040, "1 godz." to 3600,
                // pt-BR
                "20 min" to 1200, "11 min 16 s" to 676, "1 h 24 min" to 5040, "1 h" to 3600,
                // pt-PT
                "20 min" to 1200, "11 min e 16 s" to 676, "1 h e 24 min" to 5040, "1 h" to 3600,
                // ro
                "20 min." to 1200, "11 min., 16 s" to 676, "1 oră, 24 min." to 5040, "2 ore, 49 min." to 10140, "1 oră" to 3600,
                // ru
                "20 мин" to 1200, "11 мин 16 с" to 676, "1 ч 24 мин" to 5040, "1 ч" to 3600,
                // sv
                "20 min" to 1200, "11 min 16 s" to 676, "1 tim 24 min" to 5040, "1 tim" to 3600,
                // th
                "20 นาที" to 1200, "11 นาที 16 วิ" to 676, "1 ชม. 24 นาที" to 5040, "1 ชม." to 3600,
                // tr
                "20 dk." to 1200, "11 dk. 16 sn." to 676, "1 sa. 24 dk." to 5040, "1 sa." to 3600,
                // uk
                "20 хв" to 1200, "11 хв і 16 с" to 676, "1 год і 24 хв" to 5040, "1 год" to 3600,
                // ur
                "20 منٹ" to 1200, "11 منٹ اور 16 سیکنڈ" to 676, "1 گھنٹہ اور 24 منٹ" to 5040, "2 گھنٹے اور 49 منٹ" to 10140, "1 گھنٹہ" to 3600,
                // vi
                "20 phút" to 1200, "11 phút 16 giây" to 676, "1 tiếng 24 phút" to 5040, "1 tiếng" to 3600,
                // zh-CN
                "20分钟" to 1200, "11分钟16秒" to 676, "1小时24分钟" to 5040, "1小时" to 3600,
                // zh-TW
                "20 分鐘" to 1200, "11 分鐘 16 秒" to 676, "1 小時 24 分鐘" to 5040, "1 小時" to 3600,
        )
        for ((text, seconds) in cases) assertEquals(text, seconds, parseDuration(text))
    }

    @Test
    fun aDateOrAPlayCountIsNoLength() {
        for (text in listOf("54M plays", "123K views", "Feb 14, 2025", "3 days ago")) assertEquals(text, 0, parseDuration(text))
    }

    @Test
    fun lrcOffsetMovesEveryLine() {
        // [offset:+500]: the lyrics come half a second sooner than their stamps.
        val lines = Lrc.parse("[offset:+500]\n[00:10.00]first\n[00:12.50]second").filter { !it.isGap }
        assertEquals(9_500L, lines[0].timeMs)
        assertEquals(12_000L, lines[1].timeMs)
        val later = Lrc.parse("[offset:-250]\n[00:10.00]first").filter { !it.isGap }
        assertEquals(10_250L, later[0].timeMs)
    }

    @org.junit.experimental.categories.Category(LiveNetwork::class)
    @Test
    fun podcastsPageHasShowsAndEpisodes() = runBlocking {
        val shelves = ytm.podcastsHome()
        shelves.take(4).forEach { s -> println("${s.title}: ${s.items.take(3).joinToString { it.title }}") }
        val items = shelves.flatMap { it.items }
        assertTrue("no shows", items.any { it is PodcastItem })
        assertTrue("no episodes", items.any { it is SongItem && it.song.isEpisode && !it.song.isVideo })
    }

    @org.junit.experimental.categories.Category(LiveNetwork::class)
    @Test
    fun showPageListsEpisodesAndMore() = runBlocking {
        val show = ytm.search("joe rogan experience", SearchFilter.PODCASTS).items.filterIsInstance<PodcastItem>().first()
        println("show ${show.id} ${show.title} — ${show.subtitle}")
        assertTrue(show.id.startsWith("MPSP"))
        val page = ytm.podcast(show.id)
        page.episodes.take(3).forEach { println("${it.song.id}  ${it.song.title}  ${it.date}  ${it.song.durationSec}s") }
        assertTrue("no episodes", page.episodes.isNotEmpty())
        assertTrue(page.episodes.all { it.song.isEpisode && it.song.podcastId == page.id })
        assertTrue("no lengths", page.episodes.any { it.song.durationSec > 600 })
        val token = page.continuation
        if (token != null) {
            val (more, _) = ytm.podcastEpisodes(token, show)
            println("next page: ${more.size} episodes")
            assertTrue(more.isNotEmpty())
            assertTrue(more.none { m -> page.episodes.any { it.song.id == m.song.id } })
        }
    }

    @org.junit.experimental.categories.Category(LiveNetwork::class)
    @Test
    fun episodeSearchFindsEpisodesWithTheirShow() = runBlocking {
        val eps = ytm.search("joe rogan", SearchFilter.EPISODES).items.filterIsInstance<SongItem>().map { it.song }
        eps.take(3).forEach { println("${it.id}  ${it.title} — ${it.artistText} (${it.podcastId})") }
        assertTrue(eps.isNotEmpty())
        assertTrue(eps.all { it.isEpisode })
        assertTrue(eps.any { it.podcastId?.startsWith("MPSP") == true })
    }
}
