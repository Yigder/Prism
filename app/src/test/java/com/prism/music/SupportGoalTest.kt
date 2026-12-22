package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.screens.SettingsIndex
import com.prism.music.ui.screens.settings.BackupAboutContent
import com.prism.music.ui.screens.settings.SettingsPageId
import com.prism.music.ui.screens.settings.SettingsTags
import com.prism.music.ui.support.SupportAsks
import com.prism.music.ui.support.SupportGoal
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/**
 * 1.9.2, the support goal under Settings → Backup & about → Support Prism: read from a file in the app, and nothing at
 * all without one. Every amount here is made up, from the tests' own resources.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h4000dp-xhdpi", application = android.app.Application::class)
class SupportGoalTest : ListeningPageHarness(SettingsPageId.BACKUP_ABOUT) {
    private fun made(name: String) = javaClass.getResource("/support/$name.json")!!.readText()

    private val goal get() = SupportGoal.parse(made("goal"))!!

    @Test fun theLineSaysTheAmountsAsGivenAndTheDateTheListenersWay() {
        assertEquals("Test phone: \$40 of \$200, as of Mar 5, 2026", goal.line(Locale.US))
        assertTrue(goal.line(Locale.GERMANY), goal.line(Locale.GERMANY).endsWith("05.03.2026"))
        assertEquals(0.2f, goal.fraction)
        val reached = SupportGoal.parse(made("goal-reached"))!!
        assertEquals("Test phone: \$200 reached. Thank you!", reached.line(Locale.US))
        assertEquals("a full bar, never more", 1f, reached.fraction)
        assertEquals("cents are kept", "Test phone: \$92.50 of \$200, as of Mar 5, 2026", goal.copy(raised = 92.5).line(Locale.US))
    }

    @Test fun noGoalOrADamagedFileIsNothing() {
        val good = made("goal")
        assertNotNull(SupportGoal.parse(good))
        for (bad in listOf(
            "", "{}", "{\"goal\": null}", "[1]", "not json", good.dropLast(4),
            good.replace("test_phone", "a_boat"), good.replace("200", "0"), good.replace("40", "-1"),
            good.replace("2026-03-05", "March"), good.replace("\"raised\": 40, ", ""),
        )) assertNull(bad, SupportGoal.parse(bad))
    }

    /** The file that ships: a typo in it would show nothing and say nothing, so a goal written there has to be readable. */
    @Test fun theShippedFileCanBeRead() {
        val text = File("src/main/assets/${SupportGoal.ASSET}").readText()
        val names = "goal" in Json.parseToJsonElement(text).jsonObject
        assertEquals(names, SupportGoal.parse(text) != null)
    }

    // ------------------------------------------------------------------ The page

    private val dark = mutableStateOf(false)
    private val scale = mutableStateOf(1f)
    private val opened = ArrayList<String>()

    private fun showPage(file: String, sponsors: String = SupportAsks.SPONSORS_URL) {
        compose.setContent {
            val controller = rememberNavController().also { navController = it }
            val nav = Navigator(controller, openPlayer = {})
            val stored = container.settings.stored.value
            val s = stored.copy(themeMode = if (dark.value) ThemeMode.DARK else ThemeMode.LIGHT)
            val links = object : UriHandler { override fun openUri(uri: String) { opened += uri } }
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalContainer provides container, LocalNavigator provides nav, LocalUriHandler provides links,
                LocalDensity provides Density(d.density, scale.value),
            ) {
                PrismTheme(s, artworkColor = null) {
                    CompositionLocalProvider(LocalAppSettings provides s) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            NavHost(controller, "page") {
                                composable("page") { BackupAboutContent(0.dp, null, true, {}, { null }, {}, readGoal = { SupportGoal.parse(file) }, sponsors = sponsors) }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun goals() = compose.onAllNodes(hasTestTag(SupportGoal.TAG), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun withNoGoalThePageShowsNone() {
        showPage("{}")
        assertEquals(0, goals())
        assertTrue(hasRow(tr(R.string.support_prism)))
    }

    @Test fun withADamagedFileThePageShowsNone() {
        showPage("{\"goal\": {")
        assertEquals(0, goals())
    }

    /** GitHub Sponsors: no address yet, so no row, nothing in search, and About's rows as they were. */
    @Test fun withNoSponsorsAddressNothingIsShown() {
        assertEquals("", SupportAsks.SPONSORS_URL)
        showPage("{}")
        assertTrue(!hasRow(tr(R.string.support_on_github)))
        assertTrue(SettingsIndex.entries.none { it.title == tr(R.string.support_on_github) })
    }

    /** With an address (made up): a row beside Ko-fi that opens it, the group still within its budget. */
    @Test fun withASponsorsAddressItIsOfferedBesideKofi() {
        showPage("{}", sponsors = "https://example.invalid/sponsors")
        assertEquals("GitHub Sponsors", valueOf(tr(R.string.support_on_github)))
        assertBudgets("with GitHub Sponsors")
        tap(tr(R.string.support_on_github))
        tap(tr(R.string.support_prism))
        assertEquals(listOf("https://example.invalid/sponsors", SupportAsks.KOFI_URL), opened)
    }

    /** With a test goal: one quiet line in the Support Prism row, within the group's budget, the row still opening Ko-fi. */
    @Test fun theGoalSitsInTheSupportRow() {
        showPage(made("goal"))
        assertEquals(1, goals())
        assertEquals(1, compose.onAllNodes(hasText(goal.line(Locale.getDefault())), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertBudgets("with a goal")
        tap(tr(R.string.support_prism))
        assertEquals(listOf(SupportAsks.KOFI_URL), opened)
        // Pictures of the group, to look at: light and dark, normal and the largest text.
        for ((name, night, size) in listOf(Triple("light", false, 1f), Triple("dark", true, 1f), Triple("light-large", false, 2f), Triple("dark-large", true, 2f))) {
            dark.value = night
            scale.value = size
            compose.waitForIdle()
            assertNoTextCutOff(name)
            val shot = compose.onAllNodes(hasTestTag(SettingsTags.GROUP))[2].captureToImage().asAndroidBitmap()
            val out = File("build/settings-pages/support").apply { mkdirs() }
            File(out, "phone-$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
