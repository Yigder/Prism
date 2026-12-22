package com.prism.music

import com.prism.music.data.looks.BuiltInLooks
import com.prism.music.ui.theme.Backdrop
import com.prism.music.ui.theme.PrismAvatar
import com.prism.music.ui.theme.SpectrumPresets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The app is named "Prism Music" (1.9.2) where it is a label or a title; "Prism" stays the short name, and the
 * application id, which updates and data hang on, never changes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppNameTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun words() { Strings.resources = app.resources }

    @After fun forget() { Strings.resources = null }

    @Test fun theApplicationIdStays() {
        val build = File("build.gradle.kts").readText()
        assertTrue("applicationId = \"com.prism.music\"" in build)
        assertTrue(app.packageName.startsWith("com.prism.music"))
    }

    @Test fun everyLanguageNamesTheAppPrismMusic() {
        val files = File("src/main/res").listFiles { f -> f.name.startsWith("values") }.orEmpty()
            .map { File(it, "strings.xml") }.filter { it.isFile && "name=\"app_name\"" in it.readText() }
        assertEquals("English and the 31 translations", 32, files.size)
        for (f in files) for (name in listOf("app_name", "tile_play")) {
            val value = Regex("<string name=\"$name\">([^<]*)</string>").find(f.readText())?.groupValues?.get(1)
            assertEquals("${f.parentFile?.name} $name", "Prism Music", value)
        }
        assertEquals("Prism Music", app.getString(R.string.app_name))
    }

    @Test fun thePresetLookBackdropAndAvatarStayPrism() {
        assertEquals("Prism", SpectrumPresets.preset("PRISM")!!.label)
        assertEquals("Prism", BuiltInLooks.all.first { it.id == "prism" }.name)
        assertEquals("Prism", Backdrop.PRISM.label)
        assertEquals("Prism", PrismAvatar.PRISM.label)
    }

    /** Other devices see "(Prism Dev)" after a test copy's name, and nothing after the real app's. */
    @Test fun theRealAppsNameIsNotAddedToTheDevicesName() {
        val made = lazy { AppContainer(app) }
        try {
            val name = made.value.handoff.name
            assertTrue(name, "(" !in name)
        } finally {
            made.closeAfterTest()
        }
    }
}
