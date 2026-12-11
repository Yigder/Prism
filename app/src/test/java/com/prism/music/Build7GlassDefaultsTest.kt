package com.prism.music

import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.prism.music.data.prefs.PrismGlassDefaults
import com.prism.music.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class Build7GlassDefaultsTest {
    @Test fun savedCustomizationsWinAndResetOnlyChangesGlass() = runBlocking {
        val prefs = SettingsRepository(RuntimeEnvironment.getApplication(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        fun glass(s: com.prism.music.data.prefs.AppSettings) = s.view.glass.let { listOf(it.frost, it.blur, it.wash, it.highlights, it.shadow) }
        val official = listOf(.5f, .2f, .5f, .4f, .6f)
        assertEquals(official, glass(prefs.officialDefaults()))
        try {
            prefs.editNow { p ->
                p.clear()
                for (key in PrismGlassDefaults.values.keys) p[floatPreferencesKey(key)] = .91f
                p[floatPreferencesKey("menu_tint")] = .63f
                p[stringPreferencesKey("theme_mode")] = "DARK"
            }
            val before = withTimeout(5000) { prefs.stored.first { glass(it) == List(5) { .91f } && it.menuTint == .63f } }
            assertEquals(List(5) { .91f }, glass(before))
            prefs.resetGlassDefaults()
            val after = withTimeout(5000) { prefs.stored.first { glass(it) == official } }
            assertEquals(official, glass(after))
            assertEquals(before.menuTint, after.menuTint)
            assertEquals(before.themeMode, after.themeMode)
        } finally { prefs.editNow { it.clear() } }
    }
}
