package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.prism.music.data.foryou.PickKind
import com.prism.music.data.foryou.RadioChip
import com.prism.music.data.foryou.RadioPick
import com.prism.music.data.foryou.RadioRecipe
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.HomeSections
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.screens.BuildRadioContent
import com.prism.music.ui.screens.RadiosSection
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F17's sheet and Home row, drawn with made-up names into build/buildradio/. Start radio is in reach in every one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = android.app.Application::class)
class BuildRadioShotsTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val made = lazy { AppContainer(app) }

    @Before fun words() { Strings.resources = app.resources }

    @After fun close() {
        made.closeAfterTest()
        Strings.resources = null
    }

    private val picks = listOf(
        RadioPick(PickKind.ARTIST, "a1", "The Paper Lanterns"),
        RadioPick(PickKind.SONG, "s1", "Slow Orbit"),
        RadioPick(PickKind.GENRE, "Jazz", "Jazz"),
    )
    private val three = RadioRecipe(picks, setOf(RadioChip.NEW, RadioChip.CALM))

    @Test fun emptyDark() = sheet("sheet-empty-dark", RadioRecipe(emptyList()))

    @Test fun emptyLight() = sheet("sheet-empty-light", RadioRecipe(emptyList()), ThemeMode.LIGHT)

    @Test fun threePicksDark() = sheet("sheet-picks-dark", three)

    @Test fun threePicksLight() = sheet("sheet-picks-light", three, ThemeMode.LIGHT)

    @Test fun threePicksAtLargeTextDark() = sheet("sheet-picks-200-dark", three, scale = 2f)

    @Test fun threePicksAtLargeTextLight() = sheet("sheet-picks-200-light", three, ThemeMode.LIGHT, scale = 2f)

    @Test fun whatASearchFinds() = sheet(
        "sheet-search-dark", RadioRecipe(picks.take(1)), query = "moon",
        found = listOf(
            RadioPick(PickKind.ARTIST, "a2", "Moon Harbor"),
            RadioPick(PickKind.SONG, "s2", "Moonlit Road", "Ada Vale"),
            RadioPick(PickKind.GENRE, "moon", "moon"),
        ),
    )

    @Test fun homeRowDark() = home("home-row-dark", ThemeMode.DARK)

    @Test fun homeRowLight() = home("home-row-light", ThemeMode.LIGHT)

    private fun sheet(
        file: String, recipe: RadioRecipe, mode: ThemeMode = ThemeMode.DARK, scale: Float = 1f,
        query: String = "", found: List<RadioPick>? = null,
    ) {
        draw(mode, scale) {
            Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).testTag("shot")) {
                BuildRadioContent(
                    recipe, query, found, listOf("Pop", "Jazz", "Rock", "Hip-hop", "Classical", "Indie & alternative"),
                    blocked = null, saved = false, onQuery = {}, onRecipe = {}, onAdd = {}, onStart = {}, onSave = {},
                )
            }
        }
        compose.onNodeWithTag("radioStart").assertIsDisplayed()
        write(file)
    }

    private fun home(file: String, mode: ThemeMode) {
        made.value.savedRadios.save(three, "Rainy evening")
        made.value.savedRadios.save(RadioRecipe(listOf(RadioPick(PickKind.ARTIST, "a3", "Copper Fields"))), "Morning drive")
        draw(mode, 1f) {
            Box(Modifier.background(MaterialTheme.colorScheme.background).testTag("shot")) {
                RadiosSection(HomeSectionConfig(HomeSections.RADIOS, "Radios"))
            }
        }
        write(file)
    }

    private fun draw(mode: ThemeMode, scale: Float, page: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides made.value, LocalDensity provides Density(d.density, scale)) {
                PrismTheme(AppSettings(themeMode = mode), artworkColor = null) { page() }
            }
        }
        compose.waitForIdle()
    }

    private fun write(file: String) {
        val out = File("build/buildradio").apply { mkdirs() }
        File(out, "$file.png").outputStream().use { compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
