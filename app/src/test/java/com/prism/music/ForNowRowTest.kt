package com.prism.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.prism.music.data.db.PlayEventEntity
import com.prism.music.data.db.toEntity
import com.prism.music.data.foryou.ForNow
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.HomeSectionConfig
import com.prism.music.data.prefs.HomeSections
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.Routes
import com.prism.music.ui.components.LocalFrosted
import com.prism.music.ui.screens.HomeScreen
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** 1.9.2 R5: the "For now" row on Home, offline, from plays in the phone's own history. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = android.app.Application::class)
class ForNowRowTest : HomePagesHarness() {

    private val row = listOf(HomeSectionConfig(HomeSections.FOR_NOW, HomeSections.FOR_NOW_TITLE, style = com.prism.music.data.prefs.SectionStyle.LIST))
    private val oldHome = listOf(HomeSectionConfig(HomeSections.QUICK_PICKS, "Quick picks"))
    private val titles = listOf("Morning light", "Second cup", "The long way to work")

    private fun keys() = stored.home.layout.map { it.key }

    private fun savedByAnOlderPrism(layout: List<HomeSectionConfig>) {
        runBlocking {
            container.settings.editNow {
                it[stringPreferencesKey("home_layout")] = Json.encodeToString(ListSerializer(HomeSectionConfig.serializer()), layout)
            }
        }
        until("saved by an older Prism") { it.home.layout.map { s -> s.key } == layout.map { s -> s.key } }
    }

    /** Each song heard at this time of day on each of the last eight days of today's kind. */
    private fun history() {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val days = generateSequence(1L) { it + 1 }.map { now.minusDays(it) }
            .filter { (it.dayOfWeek.value >= 6) == (now.dayOfWeek.value >= 6) }.take(8).toList()
        runBlocking {
            titles.forEachIndexed { i, title ->
                val song = Song("${Song.LOCAL_PREFIX}${i + 1}", title, listOf(ArtistRef("Artist ${i + 1}", null)), durationSec = 200)
                container.db.songs().upsert(song.toEntity())
                days.forEach { day ->
                    val at = day.atZone(zone).toInstant().toEpochMilli()
                    container.db.plays().insert(PlayEventEntity(songId = song.id, timestamp = at, playedMs = 180_000 - i * 1_000L))
                }
                container.db.songs().touch(song.id, days.first().atZone(zone).toInstant().toEpochMilli())
            }
        }
    }

    private fun home(layout: List<HomeSectionConfig>) {
        container.settings.setOnboarded(true)
        container.settings.setOfflineMode(true)
        until("offline") { it.onboarded && it.behavior.offlineMode }
        history()
        savedByAnOlderPrism(layout)
        ForNow.reads = 0
    }

    private fun showHome(fontScale: Float = 1f) {
        compose.setContent {
            val controller = rememberNavController().also { navController = it }
            val nav = Navigator(controller, openPlayer = {})
            val s by container.settings.stored.collectAsState()
            val d = LocalDensity.current
            CompositionLocalProvider(LocalContainer provides container, LocalNavigator provides nav, LocalDensity provides Density(d.density, fontScale)) {
                PrismTheme(s, artworkColor = null) {
                    CompositionLocalProvider(LocalAppSettings provides s, LocalFrosted provides false) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            NavHost(controller, Routes.HOME) { composable(Routes.HOME) { HomeScreen(0.dp) } }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun offTheDatabaseIsNotAsked() {
        home(oldHome)
        showHome()
        Thread.sleep(500)
        compose.waitForIdle()
        assertFalse(there(tr(R.string.section_for_now)))
        assertEquals(0, ForNow.reads)
    }

    @Test fun addedItShowsTheSongsWithTheUsualMenu() {
        home(row)
        showHome()
        compose.waitUntil(5_000) { there(titles[0]) }
        assertTrue(there(tr(R.string.section_for_now)))
        assertTrue(titles.all { there(it) })
        assertEquals(1, ForNow.reads)
        compose.onNodeWithText(titles[0]).performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue("the song's menu", there(tr(R.string.play_next)))
    }

    @Test fun addedWhileHomeIsOpenItAppearsAndANotNowSongLeavesAtOnce() {
        home(oldHome)
        showHome()
        container.settings.setHomeLayout(row)
        // Quick picks showed the same songs: wait for the row itself.
        compose.waitUntil(5_000) { there(tr(R.string.section_for_now)) && there(titles[1]) }
        container.library.setSongNotNow(Song("${Song.LOCAL_PREFIX}2", titles[1]))
        compose.waitUntil(5_000) { there(titles[0]) && !there(titles[1]) }
        assertEquals("worked out again", 2, ForNow.reads)
    }

    @Test fun aHomeFromBeforeAndANewInstallDoNotGetIt() {
        savedByAnOlderPrism(oldHome)
        container.settings.addNewHomeSections()
        compose.waitForIdle()
        until("migrated") { true }
        assertFalse(HomeSections.FOR_NOW in keys())
        assertTrue("there to be added", HomeSections.defaults.any { it.key == HomeSections.FOR_NOW })
        assertFalse(HomeSections.initial.any { it.key == HomeSections.FOR_NOW })
    }

    private fun shot(name: String) {
        val dir = File("build/for-now").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun picture(name: String, theme: ThemeMode, fontScale: Float) {
        home(row)
        container.settings.setThemeMode(theme)
        until("themed") { it.themeMode == theme }
        showHome(fontScale)
        compose.waitUntil(5_000) { there(titles[0]) }
        shot(name)
    }

    @Test fun drawn360Light() = picture("360-light", ThemeMode.LIGHT, 1f)
    @Test fun drawn360Dark() = picture("360-dark", ThemeMode.DARK, 1f)
    @Test fun drawn360LightLargest() = picture("360-light-large", ThemeMode.LIGHT, 2f)
    @Test fun drawn360DarkLargest() = picture("360-dark-large", ThemeMode.DARK, 2f)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280Light() = picture("1280-light", ThemeMode.LIGHT, 1f)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280Dark() = picture("1280-dark", ThemeMode.DARK, 1f)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280LightLargest() = picture("1280-light-large", ThemeMode.LIGHT, 2f)

    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    @Test fun drawn1280DarkLargest() = picture("1280-dark-large", ThemeMode.DARK, 2f)
}
