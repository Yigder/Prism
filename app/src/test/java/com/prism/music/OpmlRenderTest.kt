package com.prism.music

import android.graphics.Bitmap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prism.music.data.podcast.OpmlProgress
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.screens.OpmlChoices
import com.prism.music.ui.screens.OpmlProgressDialog
import com.prism.music.ui.screens.OpmlResultDialog
import com.prism.music.ui.theme.PrismTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The Podcasts page's import and export, drawn for a look by eye (build/opml). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = android.app.Application::class)
class OpmlRenderTest {
    @get:Rule val compose = createComposeRule()

    private fun save(name: String) {
        val shot = compose.onAllNodes(isDialog())[0].captureToImage().asAndroidBitmap()
        val dir = File("build/opml").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val dark = AppSettings().copy(themeMode = ThemeMode.DARK)

    /**
     * The two actions under the dialog's title. Not the whole "Add a podcast by RSS" dialog: with its address field
     * Compose never goes idle here (with or without these actions).
     */
    @Test fun theAddDialogsImportAndExport() {
        compose.setContent {
            PrismTheme(dark, null) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text(tr(R.string.rss_add_a_podcast)) },
                    text = { OpmlChoices(canImport = true, canExport = true, onImport = {}, onExport = {}) },
                    confirmButton = {},
                )
            }
        }
        compose.onNodeWithText(tr(R.string.opml_import)).assertExists()
        compose.onNodeWithText(tr(R.string.opml_export)).assertExists()
        save("add-dialog")
    }

    @Test fun theProgress() {
        compose.setContent { PrismTheme(dark, null) { OpmlProgressDialog(OpmlProgress(total = 40, done = 12, added = 10), {}, {}) } }
        save("progress")
    }

    @Test fun theResult() {
        val p = OpmlProgress(total = 40, done = 40, added = 30, already = 4, failed = listOf("A dead show", "old.example.com"), overLimit = 4, finished = true)
        compose.setContent { PrismTheme(dark, null) { OpmlResultDialog(p) {} } }
        save("result")
    }
}
