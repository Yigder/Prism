package com.prism.music

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import com.prism.music.data.PrismLibrary
import com.prism.music.ui.screens.settings.SettingsPageId
import com.prism.music.ui.screens.settings.SettingsTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.9.2: the playlists' file didn't read, so sync leaves them alone. Settings → Speakers, TVs & browser → Sync says so,
 * and its sheet starts again from what's here (the real container, end to end); the damaged file stays.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h4000dp-xhdpi", application = android.app.Application::class)
class SyncOffSettingsTest : ListeningPageHarness(SettingsPageId.SPEAKERS_TVS_BROWSER) {
    private val library get() = File(RuntimeEnvironment.getApplication().filesDir, "library")

    /** Before the container reads it. */
    @get:Rule val damaged = object : ExternalResource() {
        override fun before() { library.mkdirs(); File(library, "prism.json").writeText(TORN) }
        override fun after() { library.deleteRecursively() }
    }

    @Test fun aDamagedPlaylistFileIsSaidAndCanBeStartedAgain() {
        show()
        assertBudgets("playlist sync off")
        val off = tr(R.string.device_sync_off)
        assertEquals(SettingsTags.ROW_LINK, typeOf(off))
        assertEquals(tr(R.string.device_sync_start_again), valueOf(off))
        tap(off)
        compose.onNode(hasText(tr(R.string.device_sync_off_why)) and hasTestTag("settings:connect:text")).assertExists()
        assertEquals(tr(R.string.device_sync_start_again_detail), valueOf(tr(R.string.device_sync_start_again_detail)))
        assertFalse(container.prismLibrary.readable)
        tap(tr(R.string.device_sync_start_again_detail))
        compose.waitUntil(10_000) { container.prismLibrary.readable }
        compose.waitUntil(5_000) { !hasRow(off) }
        assertEquals(TORN, File(library, PrismLibrary.KEPT).readText())
        assertTrue(PrismLibrary(library).readable)
    }

    private companion object { const val TORN = """{"lists":[{"id":"prism:1","title":"Road""" }
}
