package com.prism.music

import com.prism.music.data.foryou.RadioTopUp
import com.prism.music.data.foryou.SessionTaste
import com.prism.music.data.foryou.SongLanguages
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueEdit
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * 1.9.2 (R1, R2): whole made-up sessions of a radio, before (1.9.1: nothing listens) and after, with the same radio and
 * the same listener. The rules are the app's own ([SessionTaste], [SongLanguages], [RadioTopUp], [QueueEdit.pushedBack]);
 * the player and YouTube are stood in for. Everything is seeded, so the numbers are the same on every run; the table is
 * written to build/adapt-radio.md.
 */
class AdaptRadioSessionsTest {
    private class Track(val song: Song, val style: Int, val lang: String, val lyrics: String?)

    /** Songs by artists of very different size (the biggest are on every page, as on a real radio). */
    private class World(seed: Int, artists: Int, make: (artist: Int, n: Int, r: Random) -> Track) {
        val tracks: List<Track>
        private val weight: List<Double>
        init {
            val r = Random(seed)
            val w = ArrayList<Double>()
            tracks = (0 until artists).flatMap { a -> (0 until 10).map { n -> w += 1.0 / (a + 3); make(a, n, r) } }
            weight = w
        }
        val byId = tracks.associateBy { it.song.id }

        /** One answer of a radio: 50 songs, its own style more often than others. */
        fun page(style: Int, r: Random): List<Song> {
            val drawn = tracks.indices.map { i -> Math.pow(r.nextDouble(), 1 / (weight[i] * if (tracks[i].style == style) 4 else 1)) }
            return tracks.indices.sortedByDescending { drawn[it] }.take(50).map { tracks[it].song }
        }
    }

    private class Listener(val skips: (Track) -> Boolean, val likes: ((Track) -> Boolean)? = null)
    /** [near]: of the first batch after the like, how many are from the liked song's own radio. */
    private class Heard(val started: List<Track>, val skipped: Int, val likedAt: Int, val wrongly: Int, val near: Int)

    private val length = 80

    private fun play(world: World, listener: Listener, run: Int, adapt: Boolean, length: Int = this.length, right: (Track) -> Boolean): Heard = runBlocking {
        val r = Random(1000 + run)
        val played = HashSet<String>()
        val languages = SongLanguages(lyrics = { s -> world.byId.getValue(s.id).lyrics.takeIf { s.id in played } }, genres = { emptyMap() })
        val taste = SessionTaste(on = { adapt }, languageOf = languages::of, now = { 1L })
        val home = world.tracks.first { right(it) && !listener.skips(it) }
        val queue = mutableListOf(home.song)
        taste.chosen(home.song)
        var adaptedTo = -1; var skipped = 0; var likedAt = -1; var wrongly = 0; var nearCame = -1
        val started = ArrayList<Track>()
        suspend fun language() { languages.learn(taste.languageSongs(), again = true); taste.language() }
        while (started.size < length) {
            val at = started.size
            // What the app does as a song starts: tops the queue up near its end, then looks at the songs waiting.
            var landed = false
            if (queue.size - at <= 3) {
                language()
                val ids = queue.mapTo(HashSet()) { it.id }
                val rules = RadioTopUp.Rules(ids, emptySet(), { false }, { true })
                // Both kinds draw the same numbers, liked or not, so the radio is the same one before and after.
                val mine = Random(r.nextInt()); val near = Random(r.nextInt())
                var page = RadioTopUp.Page(world.page(home.style, mine), "more")
                val liked = taste.near(ids)
                val nearby = if (likedAt < 0) emptyList() else world.page(started[likedAt].style, near)
                if (liked != null) page = RadioTopUp.leaning(page, nearby) { it.id !in ids }
                languages.learn(page.songs)
                val add = RadioTopUp.next(page, home.song.id, null, emptyList(), songRadio = true, rules, pushedDown = taste::pushedDown).add
                queue += add
                if (likedAt >= 0 && nearCame < 0) nearCame = add.count { s -> nearby.any { it.id == s.id } }
                liked?.let(taste::followed)
                landed = true
            }
            language()
            if (taste.version != adaptedTo || landed) {
                val waiting = queue.drop(at + 1)
                languages.learn(waiting)
                val level = waiting.map { taste.pushedDown(it).let { l -> if (taste.version != adaptedTo || l > 1) l else 0 } }
                wrongly += waiting.indices.count { level[it] > 0 && right(world.byId.getValue(waiting[it].id)) && !listener.skips(world.byId.getValue(waiting[it].id)) }
                val order = QueueEdit.pushedBack(waiting.map { it.primaryArtist.lowercase() }, level, queue[at].primaryArtist.lowercase())
                while (queue.size > at + 1) queue.removeAt(queue.lastIndex)
                queue += order.map { waiting[it] }
                adaptedTo = taste.version
            }
            val track = world.byId.getValue(queue[at].id)
            started += track
            played += track.song.id
            if (listener.skips(track)) { skipped++; taste.skipped(track.song) } else {
                taste.heardThrough(track.song)
                if (likedAt < 0 && at >= 8 && listener.likes?.invoke(track) == true) { likedAt = at; taste.liked(track.song) }
            }
        }
        Heard(started, skipped, likedAt, wrongly, nearCame)
    }

    private class Row(val different: Double, val artists: Double, val top: Double, val overlap: Double, val asked: Double, val also: Double?)

    private fun row(runs: List<Heard>, asked: (Heard) -> Double, also: ((Heard) -> Double)?) = Row(
        runs.map { h -> h.started.map { it.song.id }.toSet().size.toDouble() }.average(),
        runs.map { h -> h.started.map { it.song.primaryArtist }.toSet().size.toDouble() }.average(),
        runs.map { h -> h.started.groupingBy { it.song.primaryArtist }.eachCount().values.max() * 100.0 / h.started.size }.average(),
        runs.zipWithNext().map { (a, b) -> a.started.map { it.song.id }.toSet().let { s -> b.started.count { it.song.id in s } * 100.0 / b.started.size } }.average(),
        runs.map(asked).average(),
        also?.let { runs.map(it).average() },
    )

    private fun compare(name: String, what: String, world: World, listener: Listener, right: (Track) -> Boolean, asked: (Heard) -> Double, alsoWhat: String = "", also: ((Heard) -> Double)? = null, songs: Int = length): Triple<Row, Row, Int> {
        val before = (0 until 20).map { play(world, listener, it, adapt = false, songs, right) }
        val after = (0 until 20).map { play(world, listener, it, adapt = true, songs, right) }
        val a = row(before, asked, also); val b = row(after, asked, also)
        fun line(which: String, r: Row) = "| %s | %s | %.1f | %.1f | %.1f%% | %.1f%% | %s: %.1f%s |".format(java.util.Locale.US, name, which, r.different, r.artists, r.top, r.overlap, what, r.asked,
            r.also?.let { "; $alsoWhat: %.1f".format(java.util.Locale.US, it) }.orEmpty())
        table += line("before", a); table += line("after", b)
        // As varied as it was, whatever was adapted.
        assertEquals("$name: every song a different one", songs.toDouble(), b.different, 0.0)
        assertTrue("$name: no artist takes over (${a.top} -> ${b.top})", b.top <= a.top + 1.5)
        assertTrue("$name: as many artists (${a.artists} -> ${b.artists})", b.artists >= a.artists * 0.93)
        assertTrue("$name: two runs no more alike (${a.overlap} -> ${b.overlap})", b.overlap <= a.overlap + 3)
        return Triple(a, b, after.sumOf { it.wrongly })
    }

    private fun track(a: Int, n: Int, title: String, lang: String, lyrics: String?, style: Int = a % 5) =
        Track(Song("$a-$n", title, listOf(ArtistRef("Artist $a")), durationSec = 200), style, lang, lyrics)
    private val plain = World(1, 80) { a, n, _ -> track(a, n, "Song $a $n", "en", null) }

    @Test fun manySkips() {
        val listener = Listener({ it.song.primaryArtist in setOf("Artist 1", "Artist 5") })
        val (a, b) = compare("Many skips (two big artists)", "skipped songs", plain, listener, { true }, { it.skipped.toDouble() })
        // Two skips to know, and one more song at the back of a batch, for each of the two: about six is all it takes.
        assertTrue("${a.asked} -> ${b.asked}", b.asked <= 6.5 && b.asked < a.asked * 0.75)
        // …so twice as long a session has hardly any more of them.
        val (c, d) = compare("The same, 160 songs", "skipped songs", plain, listener, { true }, { it.skipped.toDouble() }, songs = 160)
        assertTrue("${c.asked} -> ${d.asked}", d.asked <= 7 && d.asked < c.asked / 2)
    }

    @Test fun aLike() {
        val listener = Listener({ false }, likes = { it.style == 3 })
        val near = { h: Heard -> h.started.drop(h.likedAt + 1).take(40).count { it.style == 3 }.toDouble() }
        val (a, b) = compare("One like", "songs near it in the next 40", plain, listener, { it.style == 0 }, near,
            "of the next batch, on the liked song's own radio", { it.near.toDouble() })
        assertTrue("${a.asked} -> ${b.asked}", b.asked > a.asked)
        assertTrue("some songs near it: ${a.also} -> ${b.also}", b.also!! >= a.also!! + 2)
        assertTrue("not a new radio: ${b.also} of ${RadioTopUp.BATCH}", b.also!! <= RadioTopUp.BATCH / 2.0)
    }

    // Made-up lines, enough of them to be told by.
    private val hindi = "tera mera pyaar hai ye dil ki baat hai main tu jo mile toh kya baat ho tere bin main nahi jo tu hai mera ye dil bhi tera hai meri jaan se tu ho"
    private val english = "I was walking in the rain and you were on my mind all the things that we have said are what I want to find it is just the way you are when the night is over"
    private val korean = "오늘 밤 너와 나 춤을 춰 끝까지 달려가 baby you and me all night long 심장이 뛰는 소리를 들어 봐 I just want to be with you and the music is all we have in this night".let { "$it $it" }

    private val hi = { a: Int, n: Int, r: Random -> if (r.nextBoolean()) track(a, n, "तेरा गीत $n", "hi", hindi) else track(a, n, "Tera Geet $a $n", "hi", hindi) }
    private val en = { a: Int, n: Int, r: Random -> track(a, n, "Night Song $a $n", "en", english.takeIf { r.nextInt(10) < 8 }) }
    private val kpop = { a: Int, n: Int, r: Random -> if (r.nextInt(10) < 6) track(a, n, "Midnight $a $n", "ko", korean) else track(a, n, "밤편지 $n", "ko", korean) }
    private val ja = { a: Int, n: Int, _: Random -> track(a, n, "夜のうた $n", "ja", null) }

    private fun others(lang: String) = { h: Heard -> h.started.count { it.lang != lang }.toDouble() }

    @Test fun fullyMixed() {
        val kinds = listOf(hi, en, kpop, ja)
        val world = World(2, 80) { a, n, r -> kinds[a % 4](a, n, r) }
        compare("Fully mixed, all heard", "songs not in Hindi", world, Listener({ false }), { true }, others("hi"))
        // Now and then four of five do agree by chance; what's heard must be nearly the same mix all the same.
        for (lang in listOf("hi", "en", "ko", "ja")) {
            fun share(adapt: Boolean) = (0 until 20).map { play(world, Listener({ false }), it, adapt) { true } }.sumOf { h -> h.started.count { it.lang == lang } } / (20.0 * length)
            assertEquals("$lang keeps its share", share(false), share(true), 0.05)
        }
    }

    @Test fun hindiRadioWithEnglish() {
        val world = World(3, 80) { a, n, r -> (if (a % 4 == 1) en else hi)(a, n, r) }
        val (a, b, wrongly) = compare("Hindi radio, English skipped", "English songs", world, Listener({ it.lang == "en" }), { it.lang == "hi" }, others("hi"))
        assertTrue("${a.asked} -> ${b.asked}", b.asked <= a.asked)
        assertEquals("no Hindi song pushed down, romanized or not", 0, wrongly)
    }

    @Test fun englishRadioWithHindi() {
        val world = World(4, 80) { a, n, r -> (if (a % 4 == 1) hi else en)(a, n, r) }
        val (a, b, wrongly) = compare("English radio, Hindi skipped", "Hindi songs", world, Listener({ it.lang == "hi" }), { it.lang == "en" }, others("en"))
        assertTrue("${a.asked} -> ${b.asked}", b.asked < a.asked * 0.75)
        assertEquals(0, wrongly)
    }

    @Test fun koreanPopWithEnglishTitles() {
        val world = World(5, 80) { a, n, r -> (if (a % 5 == 1) ja else kpop)(a, n, r) }
        val (a, b, wrongly) = compare("K-pop, many English titles; some Japanese", "Japanese songs", world, Listener({ false }), { it.lang == "ko" }, others("ko"))
        assertTrue("${a.asked} -> ${b.asked}", b.asked < a.asked)
        assertEquals("no Korean song pushed down for its English title", 0, wrongly)
    }

    @Test fun oneStraySong() {
        // One small artist in Japanese, heard through whenever they come.
        val world = World(6, 80) { a, n, r -> (if (a % 12 == 7) ja else kpop)(a, n, r) }
        val (a, b, wrongly) = compare("K-pop, a stray song now and then", "Japanese songs", world, Listener({ false }), { it.lang == "ko" }, others("ko"))
        assertTrue("${a.asked} -> ${b.asked}", b.asked <= a.asked)
        assertEquals("the stray never turns the session", 0, wrongly)
    }

    companion object {
        private val table = mutableListOf<String>()

        @JvmStatic @AfterClass fun write() {
            val head = listOf("| Session | | Different songs | Artists | Top artist | Same in two runs | |", "|---|---|---|---|---|---|---|")
            File("build/adapt-radio.md").apply { parentFile?.mkdirs() }.writeText((head + table).joinToString("\n", postfix = "\n"))
        }
    }
}
