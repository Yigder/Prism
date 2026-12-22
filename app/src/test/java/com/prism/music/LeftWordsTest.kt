package com.prism.music

import android.app.Application
import com.prism.music.ui.theme.SpectrumPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** English that stayed English in the other languages, left over from 1.9.1's review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LeftWordsTest {
    // Another test in the same process may have left the English resources behind.
    @org.junit.Before fun freshLanguage() { Strings.resources = null }
    @org.junit.After fun forgetLanguage() { Strings.resources = null }

    /** [text] written in the code of [file] (under the app's main package). */
    private fun written(file: String, text: String) = File("src/main/java/com/prism/music/$file").readText().contains(text)

    /** uisharedb-B4. */
    @Test @Config(qualifiers = "de") fun theCoversLightIsNamedInTheListenersLanguage() {
        assertEquals("Aus dem Cover", SpectrumPresets.label(SpectrumPresets.COVER))
        assertEquals("Verlauf", tr(R.string.gradient))
    }

    /** uisharedb-B4: the artist signature picker's styles (read once per process, so checked in the code). */
    @Test fun theSignatureStylesHaveNoEnglishNames() {
        for (name in listOf("Outline", "Neon", "Gradient")) assertFalse(name, written("ui/theme/ArtistType.kt", "label = \"$name\""))
    }

    /** screens1-B18: the words on the artist page, the color samples and the Blend. */
    @Test fun theLastEnglishWordsOfTheScreensAreTranslated() {
        assertFalse(written("ui/screens/ArtistScreen.kt", "Text(\"MORE\""))
        assertFalse(written("ui/screens/ColorSamples.kt", "Text(\"MORE\""))
        assertFalse(written("ui/screens/BlendScreens.kt", "ifBlank { \"You\" }"))
        assertFalse(written("ui/screens/BlendScreens.kt", "\"Discover together\""))
    }

    /** screens1-B18: a name that starts with an emoji keeps it whole in its round picture. */
    @Test fun anInitialIsNeverHalfAnEmoji() {
        assertEquals("\uD83C\uDFA7", com.prism.music.ui.screens.initialOf(" \uD83C\uDFA7 Max"))
        assertEquals("M", com.prism.music.ui.screens.initialOf("max"))
        assertEquals("", com.prism.music.ui.screens.initialOf("  "))
    }

    /** screens2-B16: the stored preset stays "Custom", and is only said in the listener's language. */
    @Test @Config(qualifiers = "de") fun aHandSetCurveIsStoredAsCustomAndShownTranslated() {
        assertEquals(tr(R.string.eq_custom), com.prism.music.playback.EqPresets.label("Custom"))
        assertFalse(written("ui/screens/EqualizerScreen.kt", "preset = tr(R.string.custom)"))
        assertFalse(written("ui/screens/EqualizerScreen.kt", "{ it ?: tr(R.string.as_set) }"))
    }

    /** screens3-B11. */
    @Test fun theYearsChartAndAnUnnamedPlaylistHaveNoEnglishOfTheirOwn() {
        assertFalse(written("ui/screens/ReplayScreen.kt", "listOf(\"J\", \"F\""))
        assertFalse(written("ui/screens/LikedPlaylistSheet.kt", "\"Playlist\""))
    }
}
