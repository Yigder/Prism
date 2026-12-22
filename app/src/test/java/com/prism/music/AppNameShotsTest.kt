package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.screens.SetupScreen
import com.prism.music.ui.screens.WelcomeScreen
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** "Prism Music" on the welcome page and the first set-up step, at normal and at the largest text; pictures go to build/appname/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi", application = android.app.Application::class)
class AppNameShotsTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val made = lazy { AppContainer(app) }

    @Before fun words() { Strings.resources = app.resources }

    @After fun close() {
        made.closeAfterTest()
        Strings.resources = null
    }

    @Test fun welcomeAtNormalText() = shot(1f, "welcome", welcome)

    @Test fun welcomeAtTheLargestText() = shot(2f, "welcome-largest", welcome)

    @Test fun setUpAtNormalText() = shot(1f, "setup", setUp)

    @Test fun setUpAtTheLargestText() = shot(2f, "setup-largest", setUp)

    private val welcome: @Composable () -> Unit = { WelcomeScreen(onSignIn = {}, onAccount = {}, onSkip = {}) }

    private val setUp: @Composable () -> Unit = { SetupScreen(onAccount = {}, onSignIn = {}, onImport = {}, onDone = {}) }

    private fun shot(fontScale: Float, file: String, page: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides made.value, LocalDensity provides Density(d.density, fontScale)) {
                PrismTheme(AppSettings(), artworkColor = null) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        page()
                    }
                }
            }
        }
        compose.waitForIdle()
        // The page opens scrolled to its buttons when it doesn't fit; the title is brought back for the picture.
        val title = compose.onNodeWithText("Prism Music")
        runCatching { title.performScrollTo() }
        compose.waitForIdle()
        title.assertIsDisplayed()
        val bounds = title.fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$bounds in $root", bounds.left >= root.left && bounds.right <= root.right)
        val out = File("build/appname").apply { mkdirs() }
        File(out, "$file.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
