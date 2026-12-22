package com.prism.music

import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.LayoutChoice
import com.prism.music.data.prefs.SettingsRepository
import com.prism.music.ui.theme.WindowLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #895: Settings → Tabs & mini player → Layout (Automatic, Phone, Tablet). The choice lives in [WindowLayout], which
 * every screen reads. It describes this device: no Look carries it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LayoutChoiceTest {
    /** rail, two-pane player, wide player, list beside its page, collection's cover beside its songs: 1 or 0 each. */
    private fun WindowLayout.shape() = listOf(rail, twoPanePlayer, widePlayer, listDetail, coverBeside).joinToString("") { if (it) "1" else "0" }

    private val windows = linkedMapOf(
        "360x780" to WindowLayout(360, 780, false),
        "640x360" to WindowLayout(640, 360, true),
        "412x915" to WindowLayout(412, 915, false),
        "600x960" to WindowLayout(600, 960, false),
        "800x1280" to WindowLayout(800, 1280, false),
        "1280x800" to WindowLayout(1280, 800, true),
        "884x768 half-open" to WindowLayout(884, 768, true, tabletop = true),
        "400x400" to WindowLayout(400, 400, false),
    )

    private fun shapes(choice: LayoutChoice) = windows.mapValues { it.value.copy(choice = choice).shape() }

    @Test fun automaticIsAsItWas() {
        assertEquals(
            mapOf(
                "360x780" to "00000", "640x360" to "11100", "412x915" to "00000", "600x960" to "10000",
                "800x1280" to "10000", "1280x800" to "11111", "884x768 half-open" to "10111", "400x400" to "00000",
            ),
            shapes(LayoutChoice.AUTOMATIC),
        )
    }

    /** One column and tabs along the bottom; a phone on its side and a half-open foldable stay as they are. */
    @Test fun phoneKeepsThePhonesLayoutOnAWideScreen() {
        assertEquals(
            mapOf(
                "360x780" to "00000", "640x360" to "11100", "412x915" to "00000", "600x960" to "00000",
                "800x1280" to "00000", "1280x800" to "00000", "884x768 half-open" to "10111", "400x400" to "00000",
            ),
            shapes(LayoutChoice.PHONE),
        )
    }

    /** From 600 dp the rail and two-pane player, upright too; side-by-side pages from 720. Under 600 nothing changes. */
    @Test fun tabletStartsAt600() {
        assertEquals(
            mapOf(
                "360x780" to "00000", "640x360" to "11100", "412x915" to "00000", "600x960" to "11100",
                "800x1280" to "11111", "1280x800" to "11111", "884x768 half-open" to "10111", "400x400" to "00000",
            ),
            shapes(LayoutChoice.TABLET),
        )
    }

    @Test fun itIsKeptOnThisDeviceAndNotInALook() {
        assertEquals(LayoutChoice.AUTOMATIC, AppSettings().behavior.screenLayout)
        val r = SettingsRepository(
            org.robolectric.RuntimeEnvironment.getApplication(),
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
        )
        assertEquals(true, "screen_layout" in r.notLookNames)
        assertEquals(false, "screen_layout" in r.lookKinds.keys)
        runBlocking {
            r.setScreenLayout(LayoutChoice.TABLET)
            assertEquals(LayoutChoice.TABLET, r.flow.first { it.behavior.screenLayout != LayoutChoice.AUTOMATIC }.behavior.screenLayout)
        }
    }
}
