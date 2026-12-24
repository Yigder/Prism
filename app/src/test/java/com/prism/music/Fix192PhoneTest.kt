package com.prism.music

import android.app.Application
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.WindowCompat
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.player.MiniPlayerCard
import com.prism.music.ui.screens.BlendScanScreen
import com.prism.music.ui.screens.LocalSettingsFind
import com.prism.music.ui.screens.WelcomeScreen
import com.prism.music.ui.screens.settings.SheetRow
import com.prism.music.ui.screens.settings.playerIndex
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 1.9.2's small old faults on the phone, as they're seen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi", application = Application::class)
class Fix192PhoneTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    @org.junit.After fun close() = made.closeAfterTest()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun lightStatusBar(): Boolean {
        val window = compose.activity.window
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }

    /** Previous left of Next in Arabic too: the icons aren't mirrored, so a mirrored row points them inward. */
    @Test fun theMiniPlayersSkipArrowsPointOutwardRightToLeft() {
        val settings = AppSettings(miniPrevButton = true, miniSkipButtons = true)
        compose.setContent {
            PrismTheme(settings, artworkColor = null) {
                CompositionLocalProvider(
                    LocalContainer provides c, LocalAppSettings provides settings, LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    MiniPlayerCard(
                        Song("s", "Halo", listOf(ArtistRef("Band", null))), playing = false, position = mutableStateOf(0L), length = { 1000L },
                        onOpen = {}, onPlayPause = {}, onPrevious = {}, onNext = {}, onGesture = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        fun left(id: Int) = compose.onNodeWithContentDescription(text(id), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        assertTrue(left(R.string.widget_previous) < left(R.string.widget_next))
    }

    @Test fun theWidgetsSkipArrowsPointOutwardRightToLeft() {
        listOf(R.layout.widget_prism, R.layout.widget_apple, R.layout.widget_spotify, R.layout.widget_strip, R.layout.widget_ytmusic).forEach { layout ->
            val host = FrameLayout(compose.activity).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
            val v = compose.activity.layoutInflater.inflate(layout, host, false)
            host.addView(v)
            compose.runOnUiThread {
                compose.activity.setContentView(host, ViewGroup.LayoutParams(800, 400))
            }
            compose.waitForIdle()
            fun left(id: Int) = IntArray(2).also { v.findViewById<View>(id).getLocationOnScreen(it) }[0]
            val prev = left(R.id.widget_prev)
            val next = left(R.id.widget_next)
            assertTrue("${compose.activity.resources.getResourceEntryName(layout)}: previous at $prev, next at $next", prev < next)
        }
    }

    /** The welcome page is dark in the light theme too: light status bar icons on it. */
    @Test fun theWelcomePageAsksForLightStatusBarIcons() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PrismTheme(AppSettings(themeMode = ThemeMode.LIGHT), artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c) { WelcomeScreen({}, {}, {}) }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(false, lightStatusBar())
    }

    /** Refused for good (Android answers at once, without asking): the button opens Prism's page in its settings. */
    @Test fun allowTheCameraOpensTheSettingsWhenAndroidNoLongerAsks() {
        val refuses = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, false as O)
            }
        }
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = refuses }
        compose.setContent {
            val nav = Navigator(rememberNavController(), {})
            PrismTheme(AppSettings(themeMode = ThemeMode.LIGHT), artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalNavigator provides nav, LocalActivityResultRegistryOwner provides owner) {
                    BlendScanScreen(onCode = {})
                }
            }
        }
        compose.waitForIdle()
        assertEquals("the scan page is dark: light status bar icons", false, lightStatusBar())
        // The page asking by itself never leaves Prism.
        assertEquals(null, shadowOf(compose.activity).nextStartedActivity)
        compose.onNodeWithText(text(R.string.allow_the_camera)).performClick()
        compose.waitForIdle()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(compose.activity).nextStartedActivity?.action)
    }

    /** "warm" is a setting inside the Canvas sheet: its search result opens that sheet, not just the Cover group. */
    @Test fun aSearchResultInsideTheCanvasSheetOpensIt() {
        val canvas = text(R.string.canvas)
        val entry = playerIndex.first { it.title == text(R.string.canvas_moves_warm) }
        val opens = Uri.decode(entry.opens)
        assertTrue(opens, opens.endsWith("\u001f$canvas"))
        var find by mutableStateOf<String?>(null)
        compose.setContent {
            PrismTheme(AppSettings(), artworkColor = null) {
                CompositionLocalProvider(LocalContainer provides c, LocalSettingsFind provides find) {
                    SheetRow(canvas, "On") { Text("inside the sheet") }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("inside the sheet").assertDoesNotExist()
        find = entry.group + "\u001f" + canvas
        compose.waitForIdle()
        compose.onNodeWithText("inside the sheet").assertExists()
    }
}
