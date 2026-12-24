package com.prism.music

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.media3.exoplayer.ExoPlayer
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.tv.LocalTvFocusMemory
import com.prism.music.ui.tv.LocalTvScreen
import com.prism.music.ui.tv.TAG_ACTIONS
import com.prism.music.ui.tv.TAG_PLAYER
import com.prism.music.ui.tv.TAG_SETTINGS
import com.prism.music.ui.tv.TvFocusMemory
import com.prism.music.ui.tv.TvNav
import com.prism.music.ui.tv.TvPlayerPage
import com.prism.music.ui.tv.TvRoute
import com.prism.music.ui.tv.TvSettingsPlace
import com.prism.music.ui.tv.TvTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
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

/** 1.9.2 TV3: the sleep timer, Autoplay, Mono and translation only, on the TV (the engine's own, the phone's words). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = Application::class)
class TvPlaybackControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val made = lazy { AppContainer(RuntimeEnvironment.getApplication()) }
    private val c by made
    private lateinit var player: ExoPlayer
    private val stack = mutableStateListOf<TvRoute>()
    private val nav = TvNav(stack, TvFocusMemory()) { "" }

    @Before fun setUp() {
        runBlocking { c.settings.editNow { it.clear() } }
        player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()
        player.addListener(c.player)
        c.player.testPlayer = player
    }

    @After fun close() {
        c.player.setSleepTimer(0)
        c.player.testPlayer = null
        player.release()
        made.closeAfterTest()
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            TvTheme(AppSettings()) {
                val memory = remember { TvFocusMemory() }
                CompositionLocalProvider(LocalContainer provides c, LocalTvFocusMemory provides memory, LocalTvScreen provides "p") {
                    Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) { content() }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun panelOpen() = compose.onAllNodes(hasTestTag(TAG_ACTIONS), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Settings' list is lazy: brings the row with [text] into it first (nothing to bring when it isn't listed). */
    private fun see(text: String) {
        if (!panelOpen()) runCatching { compose.onNode(hasTestTag("$TAG_SETTINGS/panel")).performScrollToNode(hasText(text, substring = true)) }
        compose.waitForIdle()
    }

    private fun says(text: String): Boolean {
        see(text)
        return compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** A button saying [text]: in the panel while one is open (the rows under it say the same words). */
    private fun button(text: String): SemanticsNodeInteraction {
        see(text)
        var m = hasText(text, substring = true) and hasClickAction()
        if (panelOpen()) m = m and hasAnyAncestor(hasTestTag(TAG_ACTIONS))
        return compose.onAllNodes(m).onFirst()
    }
    private fun focusedOn(tag: String) = compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun focusedText(text: String) = compose.onAllNodes(hasText(text, substring = true) and isFocused()).fetchSemanticsNodes().isNotEmpty()
    private fun ok(text: String) {
        button(text).requestFocus(); compose.waitForIdle()
        button(text).performKeyInput { pressKey(Key.DirectionCenter) }; compose.waitForIdle()
    }
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        val file = File("build/tv3/$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun openSettings(group: Int) {
        show { TvSettingsPlace(nav) }
        compose.onNode(hasTestTag("$TAG_SETTINGS/group/$group"), useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test fun theSoundSettingsHaveSleepTimerWhenTheQueueEndsAndMono() {
        openSettings(2)
        assertTrue(says(tr(R.string.sleep_timer)))
        assertTrue(says(tr(R.string.when_the_queue_ends)))
        assertTrue(says(tr(R.string.mono_sound)))
        picture("sound-settings")
    }

    /** Set this very moment, 30 minutes are 30, not 31. */
    @Test fun theSleepTimersMinutesAreRoundedUp() {
        for ((left, says) in listOf(1_800_000L to 30L, 1_799_999L to 30L, 1_740_000L to 29L, 1L to 1L, 0L to 1L, -5L to 1L))
            assertEquals("$left ms", says, com.prism.music.playback.sleepMinutesLeft(1_000_000L + left, 1_000_000L))
    }

    @Test fun sleepTimerInSettingsStartsAndTurnsOff() {
        openSettings(2)
        ok(tr(R.string.sleep_timer))
        for (m in listOf(15, 30, 45, 60)) assertTrue(says(tr(R.string.min, m)))
        assertTrue(says(tr(R.string.end_of_song)))
        picture("sleep-choices")
        ok(tr(R.string.min, 30))
        assertTrue(c.player.sleepAt.value > System.currentTimeMillis() + 29 * 60_000L)
        assertTrue("the time left shows on the row", says(tr(R.string.stops_in_min, 30)))
        ok(tr(R.string.sleep_timer))
        ok(tr(R.string.end_of_song))
        assertTrue(c.player.sleepEndOfSong.value)
        assertEquals(0L, c.player.sleepAt.value)
        ok(tr(R.string.sleep_timer))
        ok(tr(R.string.off))
        assertEquals(false, c.player.sleepEndOfSong.value)
        assertEquals(0L, c.player.sleepAt.value)
    }

    @Test fun monoStoresThePhonesSettingAndSaysSpatialIsOff() {
        openSettings(2)
        ok(tr(R.string.mono_sound))
        runBlocking { withTimeout(5_000) { c.settings.stored.first { it.sound.monoSound } } }
        compose.waitForIdle()
        assertTrue(says(tr(R.string.off_while_mono_sound_is_on)))
    }

    @Test fun whenTheQueueEndsStoresThePhonesSetting() {
        openSettings(2)
        ok(tr(R.string.when_the_queue_ends))
        ok(tr(R.string.stop))
        runBlocking { withTimeout(5_000) { c.settings.stored.first { !it.autoplay } } }
    }

    @Test fun translationOnlyShowsWithTranslationOnAndStores() {
        openSettings(3)
        assertEquals(false, says(tr(R.string.show_only_the_translation)))
        c.settings.setLyricsTranslate(true)
        compose.waitUntil(5_000) { says(tr(R.string.show_only_the_translation)) }
        ok(tr(R.string.show_only_the_translation))
        runBlocking { withTimeout(5_000) { c.settings.stored.first { it.lyrics.translateOnly } } }
        picture("lyrics-settings")
    }

    @Test fun thePlayersMenuHasTheSleepTimerWithTheTimeLeft() {
        c.player.playQueue(listOf(Song("s0", "Song 0"), Song("s1", "Song 1")), 0, QueueSource(QueueKind.PLAYLIST, "A list", originId = "PLtv"))
        c.player.refreshForTest()
        show { TvPlayerPage(nav) }
        compose.waitUntil(5_000) { focusedOn("$TAG_PLAYER/playpause") }
        compose.onNode(hasTestTag("$TAG_PLAYER/more"), useUnmergedTree = true).requestFocus()
        compose.onNode(hasTestTag("$TAG_PLAYER/more"), useUnmergedTree = true).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        ok(tr(R.string.sleep_timer))
        compose.waitUntil(5_000) { focusedText(tr(R.string.off)) }
        // Back leaves the choices for the menu, focus on Sleep timer.
        back()
        compose.waitUntil(5_000) { focusedText(tr(R.string.sleep_timer)) }
        ok(tr(R.string.sleep_timer))
        ok(tr(R.string.min, 15))
        assertTrue(c.player.sleepAt.value > 0)
        compose.waitUntil(5_000) { focusedText(tr(R.string.sleep_timer)) }
        assertTrue("the menu says how long is left", says(tr(R.string.stops_in_min, 15)))
        picture("player-menu")
        back()
        compose.waitUntil(5_000) { focusedOn("$TAG_PLAYER/more") }
        assertEquals(false, compose.onAllNodes(hasTestTag(TAG_ACTIONS)).fetchSemanticsNodes().isNotEmpty())
    }

    /** 1.9.2: the Sing check's answer was a toast cut off after two lines; it's a card over Settings now. */
    @Test fun theSingCheckAnswersOnACard() {
        show { TvSettingsPlace(nav) }
        compose.onNode(hasTestTag("$TAG_SETTINGS/group/4"), useUnmergedTree = true).requestFocus()
        compose.waitForIdle()
        compose.onNode(hasTestTag("$TAG_SETTINGS/setting/0"), useUnmergedTree = true).requestFocus()
        compose.onNode(hasTestTag("$TAG_SETTINGS/setting/0"), useUnmergedTree = true).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("$TAG_SETTINGS/infocard"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
