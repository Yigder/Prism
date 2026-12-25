package com.prism.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The texts behind the ⓘ marks name rows and choices by the names they have, in every language. */
class SettingsInfoWordsTest {
    private val languages: Map<String, Map<String, String>> = File("src/main/res").listFiles().orEmpty()
        .map { File(it, "strings.xml") }.filter { it.isFile }
        .associate { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            file.parentFile!!.name to (0 until nodes.length).map { nodes.item(it) }
                .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }

    private fun names(info: String, vararg wanted: String) {
        assertEquals(32, languages.size)
        val missing = languages.flatMap { (language, words) ->
            wanted.filter { words.getValue(it) !in words.getValue(info) }.map { "$language: $info lacks $it" }
        }
        assertTrue(missing.joinToString("\n"), missing.isEmpty())
    }

    @Test fun videoButtonsNameTheChoiceTheyBelongTo() = names("buttons_on_videos_wait_for_a_tap_info", "settings_player_buttons_wait_only")

    @Test fun barsOnTheCardNameTheSoftColorLook() = names("replay_card_graph_info", "wash")

    @Test fun playlistLengthExplainsBothChoices() =
        names("playlist_length_format_info", "playlist_length_days_hours", "playlist_length_hours_minutes")

    @Test fun loadAheadIsCalledByItsRowsName() = names("off_songs_are_only_loaded_ahead_here", "load_ahead")

    @Test fun letterSpacingIsExplainedOnItsOwnRow() {
        val english = languages.getValue("values")
        assertTrue("letters" !in english.getValue("how_heavy_all_of_prism_s"))
        assertTrue("letters" in english["letter_spacing_info"].orEmpty())
        for (page in listOf("src/main/java/com/prism/music/ui/screens/settings/TextIconsPage.kt", "../desktop/src/main/kotlin/desktop/ui/settings/pages/TextIconsPage.kt")) {
            assertTrue(page, "R.string.letter_spacing_info" in File(page).readText())
        }
    }

    @Test fun theLyricsMediumWeightHasAWordOfItsOwnThatAgreesInUkrainian() {
        assertEquals("Середня", languages.getValue("values-uk")["weight_medium"])
        assertTrue("MEDIUM(tr(R.string.weight_medium), 500)" in File("src/main/java/com/prism/music/data/prefs/Settings.kt").readText())
    }

    @Test fun controlsOverVideosNamesItsChoices() = names(
        "while_a_music_video_plays_the", "video_controls_always_shown", "settings_player_hide_controls", "settings_player_hide_controls_and_buttons",
    )
}
