package com.prism.music.data.foryou

import com.prism.music.data.lyrics.roman.Script
import com.prism.music.data.model.Song

/**
 * A guess at the language a song is sung in (1.9.2), from what is on the phone already: the letters of its title and
 * artist, its lyrics if they're saved, and what Apple files it under if that's known. Nothing is asked of the network.
 *
 * The answer is every language it could be; empty means there's no telling, and that is the usual answer for a title in
 * Latin letters: "Tum Hi Ho" is Hindi, "Dynamite" is Korean pop in English, and the letters say neither. So two songs only
 * clash when both are known and nothing they could be is the same ([clash]).
 */
object SongLanguage {
    fun guess(title: String, artist: String, lyrics: String? = null, genres: List<String> = emptyList()): Set<String> {
        val out = HashSet<String>()
        out += ofLetters("$title $artist")
        out += ofLatinLetters(title)
        lyrics?.let { out += ofLyrics(it) }
        genres.forEach { out += ofGenre(it) }
        return out
    }

    fun clash(a: Set<String>, b: Set<String>): Boolean = a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }

    /** What [text]'s writing says, Latin letters aside. */
    private fun ofLetters(text: String): Set<String> {
        val scripts = Script.foreignIn(text)
        val out = HashSet<String>()
        for (s in scripts) out += when (s) {
            Script.KANA -> setOf("ja")
            // Characters alone are Chinese or a Japanese title in kanji; with kana beside them, Japanese.
            Script.HAN -> if (Script.KANA in scripts) emptySet() else setOf("zh", "ja")
            Script.HANGUL -> setOf("ko")
            Script.CYRILLIC -> cyrillic(text.lowercase())
            Script.ARABIC -> arabic(text)
            Script.DEVANAGARI -> setOf("hi", "mr", "ne", "bho")
            Script.BENGALI -> setOf("bn", "as")
            Script.GURMUKHI -> setOf("pa")
            Script.GUJARATI -> setOf("gu")
            Script.TAMIL -> setOf("ta")
            Script.TELUGU -> setOf("te")
            Script.KANNADA -> setOf("kn")
            Script.MALAYALAM -> setOf("ml")
            Script.GREEK -> setOf("el")
            Script.HEBREW -> setOf("he")
            Script.THAI -> setOf("th")
            Script.GEORGIAN -> setOf("ka")
            Script.ARMENIAN -> setOf("hy")
            Script.LATIN, Script.OTHER -> emptySet()
        }
        return out
    }

    /** Ukrainian and Russian each have letters the other doesn't; without one of them it could be any that writes so. */
    private fun cyrillic(text: String): Set<String> {
        val ukrainian = text.any { it in "їєґі" }
        val russian = text.any { it in "ыэёъ" }
        return when {
            ukrainian == russian -> setOf("ru", "uk", "be", "bg", "sr", "mk", "kk", "ky", "mn")
            ukrainian -> if (text.any { it in "їєґ" }) setOf("uk") else setOf("uk", "be", "kk")
            else -> setOf("ru", "be", "bg", "kk", "ky", "mn")
        }
    }

    private fun arabic(text: String): Set<String> = when {
        text.any { it in "ٹڈڑںے" } -> setOf("ur", "pa")
        text.any { it in "پچژگکی" } -> setOf("fa", "ur", "ps", "ku")
        text.any { it in "ةيىكأإ" } -> setOf("ar")
        else -> setOf("ar", "fa", "ur")
    }

    /** The few Latin letters that only one language's titles have. (Not ñ, é or ö: "Señorita" and "Motörhead" are English.) */
    private fun ofLatinLetters(title: String): Set<String> {
        val t = title.lowercase()
        return when {
            t.any { it in "ơưẽểễệẻếềấầẩẫậắằẳẵặốồổỗộớờởỡợứừửữựỳỷỹ" } -> setOf("vi")
            t.any { it in "ğı" } -> setOf("tr", "az")
            t.any { it == 'ł' } -> setOf("pl")
            t.any { it in "őű" } -> setOf("hu")
            t.any { it in "řů" } -> setOf("cs")
            else -> emptySet()
        }
    }

    /**
     * The languages a lyric is in: a fifth of its letters is enough (Korean pop is often half English, and it's both).
     * In Latin letters it goes by the small words every line is full of, and says nothing when they don't settle it.
     */
    internal fun ofLyrics(lyrics: String): Set<String> {
        val count = HashMap<Script, Int>()
        for (c in lyrics) Script.of(c)?.let { count.merge(it, 1, Int::plus) }
        val all = count.values.sum()
        if (all < 40) return emptySet()
        val out = HashSet<String>()
        val kana = count[Script.KANA] ?: 0
        val eastAsian = kana + (count[Script.HAN] ?: 0)
        // A whole lyric of characters and no kana is Chinese.
        if (eastAsian * 5 >= all) out += if (kana * 10 >= eastAsian) "ja" else "zh"
        for ((script, n) in count) {
            if (n * 5 < all || script == Script.LATIN || script == Script.HAN || script == Script.KANA) continue
            out += ofLetters(lyrics.filter { Script.of(it) == script })
        }
        if ((count[Script.LATIN] ?: 0) * 5 >= all) out += ofWords(lyrics)
        return out
    }

    private fun ofWords(lyrics: String): Set<String> {
        val words = Regex("[\\p{IsLatin}]+").findAll(lyrics.lowercase()).map { it.value }.toList()
        if (words.size < 30) return emptySet()
        // Three different ones at least: "na na na" is no Polish, though "na" is.
        val share = smallWords.mapValues { (_, theirs) -> words.filter { it in theirs }.let { if (it.toSet().size < 3) 0.0 else it.size / words.size.toDouble() } }
        val best = share.values.max()
        if (best < 0.10) return emptySet()
        return share.filterValues { it >= 0.08 && it >= best / 2 }.keys.flatMapTo(HashSet()) { it.split(' ') }
    }

    /** Words that come in nearly every line of a language and hardly ever in the others here. */
    private val smallWords: Map<String, Set<String>> = mapOf(
        "en" to "the you and my it your that with for of this what all we be when just know don was are have is",
        "es" to "el los las mi yo tú tu una con por pero cuando está estoy quiero lo del y muy todo sin ti eres",
        "pt" to "não você eu meu minha uma com pra em seu mas quando tudo tá sou vou é do ao mim quero o",
        "fr" to "je les des est pas dans moi toi une pour mon et qu sur nous mais ça suis elle avec du",
        "de" to "ich und nicht der die das ist mich mir ein wir auf du bin mit wenn dich dir zu es wie so",
        "it" to "che non di sono il per una più è della mi ti io ma ho sei gli questa senza cosa nel",
        "nl" to "ik je het een niet van jij dat mij en jou wat zijn maar voor er met naar ben",
        "sv" to "jag och det är du att inte som för mig dig vi en på när kan har så med",
        "pl" to "nie się że jest na to ja mnie jak co ty tylko mi już wszystko gdy ze być",
        "ro" to "nu să mă eu și sunt că din cu mai pe când inima mea fi",
        "tr" to "bir ben sen bu ne gibi için beni seni var yok çok bana sana her aşk ki",
        "id ms" to "yang aku kau di ku tak dan ini itu cinta hati kamu untuk tuk akan kan dalam dia lagi",
        "tl" to "ang ng mga sa ako ikaw ko mo na hindi kita ay lang pa kung ka sayo",
        // Written the way it's typed; spoken Hindi and Urdu are one here.
        "hi ur" to "hai main tera mera ki ke ka dil tu hain nahi kya se ko teri meri jo hoon mein toh tere mere bhi",
    ).mapValues { (_, words) -> words.split(' ').toSet() }

    /** Apple's categories that name a language's own music. The broad ones ("Indian", "Asia", "Worldwide") say nothing. */
    private val genreWords: List<Pair<Regex, Set<String>>> = listOf(
        "k-pop|korean" to setOf("ko"),
        "j-pop|japanese|anime|enka|kayokyoku" to setOf("ja"),
        "mandopop|cantopop|c-pop|chinese|tai-pop|taiwanese" to setOf("zh"),
        "bollywood|hindi" to setOf("hi", "ur"), "punjabi|bhangra" to setOf("pa"), "urdu" to setOf("ur"),
        "tamil" to setOf("ta"), "telugu" to setOf("te"), "malayalam" to setOf("ml"), "kannada" to setOf("kn"),
        "bengali" to setOf("bn"), "marathi" to setOf("mr"), "gujarati" to setOf("gu"), "bhojpuri" to setOf("bho", "hi"),
        "latin|latino|latina|música mexicana|regional mexicano|música tropical|salsa y tropical" to setOf("es", "pt"),
        "brazilian|sertanejo|mpb|pagode|samba|forró|fado|portuguese" to setOf("pt"),
        "turkish|halk|arabesque" to setOf("tr"), "russian|russian chanson" to setOf("ru"), "arabic|khaleeji" to setOf("ar"),
        "french|chanson|variété française" to setOf("fr"), "german|schlager" to setOf("de"), "italian" to setOf("it"),
        "opm|filipino|tagalog|pinoy" to setOf("tl"), "indo pop|indonesian" to setOf("id", "ms"), "malaysian" to setOf("ms", "id"),
        "thai" to setOf("th"), "vietnamese" to setOf("vi"), "greek" to setOf("el"), "israeli" to setOf("he"),
    ).map { (words, of) -> Regex("(^|[^\\p{L}])($words)([^\\p{L}]|$)") to of }

    private fun ofGenre(genre: String): Set<String> {
        val g = genre.lowercase()
        // "Russian Chanson" isn't French.
        return genreWords.firstOrNull { it.first.containsMatchIn(g) }?.second.orEmpty()
    }
}

/**
 * [SongLanguage]'s guesses for the songs of this session. The lyrics and genres are read off the main thread ([learn]);
 * a song not looked up yet goes by its title and artist alone ([of]).
 */
class SongLanguages(
    /** The lyrics saved on the phone. */
    private val lyrics: suspend (Song) -> String?,
    /** What Apple files each song under, where that's known, by song id. */
    private val genres: suspend (List<Song>) -> Map<String, List<String>>,
) {
    private val known = object : LinkedHashMap<String, Set<String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Set<String>>?) = size > 1000
    }

    fun of(song: Song): Set<String> = synchronized(known) { known[song.id] } ?: SongLanguage.guess(song.title, names(song))

    private fun names(song: Song) = song.artists.joinToString(" ") { it.name }

    /** Looks [songs] up, once each. With [again], also those there was no telling of: a song's lyrics are often saved only as it plays. */
    suspend fun learn(songs: List<Song>, again: Boolean = false) {
        val todo = songs.distinctBy { it.id }.filter { s ->
            !s.isEpisode && synchronized(known) { known[s.id] }.let { it == null || again && it.isEmpty() }
        }
        if (todo.isEmpty()) return
        val filed = genres(todo)
        for (s in todo) {
            val its = SongLanguage.guess(s.title, names(s), lyrics(s), filed[s.id].orEmpty())
            synchronized(known) { known[s.id] = its }
        }
    }
}
