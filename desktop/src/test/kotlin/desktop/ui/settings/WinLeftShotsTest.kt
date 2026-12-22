package desktop.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.prism.music.data.MilestoneWatch
import com.prism.music.data.model.Shelf
import com.prism.music.data.model.SongItem
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import desktop.player.PlayerState
import desktop.replay.DatabaseReplay
import desktop.replay.Replay
import desktop.replay.ReplayFixtures
import desktop.replay.ui.ReplayPage
import desktop.ui.components.LocalDesktopImageLoader
import desktop.ui.homelib.FakeListening
import desktop.ui.homelib.FakeSource
import desktop.ui.homelib.HomeLibKit.song
import desktop.ui.player.PlayerTestKit
import desktop.ui.screens.FullPlayerView
import desktop.ui.screens.HomeScreen
import desktop.ui.state.FullPlayerTab
import desktop.ui.theme.PrismDesktopTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Pictures of 1.9.2's three phone settings on Windows, off and on, into `desktop/build/shots/win-left/`, for judging by
 * eye. Made-up songs; covers are Prism's placeholders.
 */
class WinLeftShotsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir = File("build/shots/win-left").apply { mkdirs() }

    private val base = AppSettings().copy(themeMode = ThemeMode.DARK)

    private fun shot(name: String, s: AppSettings, width: Int, height: Int, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CompositionLocalProvider(LocalDesktopImageLoader provides PlayerTestKit.imageLoader()) {
                PrismDesktopTheme(settings = s, systemDark = true) {
                    Box(Modifier.fillMaxSize().background(PrismDesktopTheme.colors.material.background)) { content() }
                }
            }
        }
        try {
            // Pages read their data off the main thread: give it time between frames.
            var t = 0L
            repeat(40) { scene.render(t); t += 50_000_000L; Thread.sleep(40) }
            val bytes = scene.render(t).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("no PNG for $name")
            File(dir, "$name.png").writeBytes(bytes)
        } finally {
            scene.close()
        }
    }

    @Test fun outputDevice() {
        for ((name, on) in listOf("off" to false, "on" to true)) {
            val s = base.copy(view = base.view.copy(outputIcon = on))
            shot("output-icon-$name", s, 1100, 800) {
                FullPlayerView(
                    state = PlayerState(queue = listOf(PlayerTestKit.songA, PlayerTestKit.songB), index = 0, positionMs = 40_000, durationMs = 200_000L, volume = 0f), liked = false, activeTab = FullPlayerTab.UP_NEXT, onSelectTab = {}, onClose = {},
                    onToggleLike = {}, onToggleShuffle = {}, onPrevious = {}, onTogglePlay = {}, onNext = {}, onSeek = {},
                    onSkipTo = {}, onRemoveAt = {}, onMove = { _, _ -> }, outputDevice = { "Headphones (Made-up Buds)" },
                )
            }
        }
    }

    @Test fun homeVideoCards() {
        val shelf = Shelf("Made-up video shelf", items = (20..23).map { SongItem(song(it, video = true)) })
        for ((name, on) in listOf("off" to false, "on" to true)) {
            val s = base.copy(view = base.view.copy(homeSquareVideos = on))
            shot("home-square-videos-$name", s, 1200, 900) {
                HomeScreen(musicSource = FakeSource(shelves = listOf(shelf)), onPlaySongs = { _, _ -> }, onNavigate = {}, listening = FakeListening())
            }
        }
    }

    @Test fun replayMilestones() {
        val now = ReplayFixtures.at(2026, 12, 5, 12)
        val db = ReplayFixtures.seeded(tmp.root, until = now)
        try {
            val watch = MilestoneWatch(
                stats = { DatabaseReplay(db) }, prefsOf = { android.content.FilePrefs(File(tmp.root, "milestones.json")) },
                on = { false }, notify = {}, scope = CoroutineScope(Dispatchers.Default),
            )
            val replay: Replay = ReplayFixtures.replay(db, tmp.root, now, milestones = watch)
            for ((name, hidden) in listOf("off" to false, "on" to true)) {
                val s = base.copy(behavior = base.behavior.copy(replayHidesMilestones = hidden))
                shot("replay-hide-milestones-$name", s, 1100, 2600) { ReplayPage(onPlaySongs = { _, _ -> }, onNavigate = {}, replay = replay, storyAutoAdvance = false) }
            }
        } finally {
            db.close()
        }
    }
}
