package com.prism.music.ui.player.live

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.prism.music.R
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.PlayerGesture
import com.prism.music.sync.live.LiveClock
import com.prism.music.sync.live.LiveKind
import com.prism.music.sync.live.LiveResult
import com.prism.music.sync.live.LiveSong
import com.prism.music.sync.live.LiveState
import com.prism.music.sync.live.LiveWhy
import com.prism.music.tr
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 1.9.1 (I379), "Playing on your other device" on the phone: the mini player and the full player of the other device's
 * song, what each button asks of it, Play here, and what happens as it comes and goes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
internal class LiveScreensTest : LiveHarness() {
    private val mine = Song("m1", "My own song", listOf(ArtistRef("Someone")), durationSec = 200)
    private fun press(id: Int, vararg args: Any) { compose.onNodeWithContentDescription(tr(id, *args)).performClick(); compose.waitForIdle() }
    private fun seen(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private val playingOn get() = tr(R.string.playing_on, pc.name)

    // ------------------------------------------------------------ The mini player

    @Test fun theMiniPlayerShowsTheOtherDevicesSongWithNoneHere() {
        show()
        assertFalse(there(LiveTags.MINI))
        elsewhere()
        assertTrue(there(LiveTags.MINI))
        assertTrue(seen("Northern Lights"))
        assertTrue("where it plays, in the artist's place", seen(playingOn))
        assertFalse(seen("Ava Lune"))
    }

    @Test fun itTakesThePlaceOfThisPhonesPausedSong() {
        here(mine)
        show()
        assertTrue(there("miniPlayer"))
        elsewhere()
        assertTrue(there(LiveTags.MINI))
        assertFalse("one mini player", there("miniPlayer"))
        gone()
        waitFor("this phone's own back") { there("miniPlayer") && !there(LiveTags.MINI) }
    }

    @Test fun itsButtonsActOnTheOtherDevice() {
        settings(change = { it.setMiniPrevButton(true); it.setMiniSkipButtons(true) }) { it.miniPrevButton && it.miniSkipButtons }
        show()
        elsewhere()
        press(R.string.play_pause)
        press(R.string.widget_next)
        press(R.string.widget_previous)
        elsewhere(now(playing = false))
        press(R.string.play_pause)
        assertEquals(listOf("pause", "next", "previous", "play"), remote.asked)
    }

    @Test fun itsSwipesActOnTheOtherDeviceAndUpOpensItsPlayer() {
        show()
        elsewhere()
        val mini = compose.onNodeWithTag(LiveTags.MINI)
        mini.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        mini.performTouchInput { swipeRight() }
        compose.waitForIdle()
        // Down is "Stop the music" as Prism comes: this phone's only.
        mini.performTouchInput { swipeDown(startY = centerY, endY = centerY + 400f) }
        compose.waitForIdle()
        assertEquals(listOf("next", "previous"), remote.asked)
        assertFalse(screens.open)
        mini.performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f) }
        compose.waitForIdle()
        assertTrue(there(LiveTags.PLAYER))
        assertFalse(mainOpen)
    }

    @Test fun onlyGesturesThatMeanSomethingThereDoAnything() {
        val does = PlayerGesture.entries.filter { liveDoes(it, known = true) }.toSet()
        assertEquals(
            setOf(
                PlayerGesture.NEXT, PlayerGesture.PREVIOUS, PlayerGesture.PLAY_PAUSE, PlayerGesture.SEEK_BACK, PlayerGesture.SEEK_AHEAD, PlayerGesture.SEEK_SIDES,
                PlayerGesture.OPEN, PlayerGesture.QUEUE, PlayerGesture.LYRICS, PlayerGesture.LIKE,
            ),
            does,
        )
        assertFalse("a file can't be liked", liveDoes(PlayerGesture.LIKE, known = false))
    }

    @Test fun aTapOpensTheOtherDevicesPlayerAndNotThisPhones() {
        here(mine)
        show()
        elsewhere()
        compose.onNodeWithTag(LiveTags.MINI).performClick()
        compose.waitForIdle()
        assertTrue(there(LiveTags.PLAYER))
        assertFalse(mainOpen)
    }

    @Test fun thisPhonesOwnMiniPlayerIsAsItWas() {
        here(mine)
        show()
        val tree = { compose.onNodeWithTag("miniPlayer").fetchSemanticsNode().let { it.size to it.children.size } }
        val before = tree()
        assertTrue(seen("My own song") && seen("Someone"))
        // The other device plays too: one line over it, and nothing else of it changes.
        also()
        assertEquals(before, tree())
        assertTrue(seen("My own song") && seen("Someone"))
        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitForIdle()
        assertTrue("it opens this phone's player", mainOpen)
        assertTrue(remote.asked.isEmpty())
    }

    // ------------------------------------------------------------ Both play

    @Test fun whileBothPlayOneLineOpensTheOthersPlayer() {
        here(mine)
        show()
        also()
        assertTrue(there("miniPlayer") && !there(LiveTags.MINI))
        compose.onNodeWithText(tr(R.string.live_playing_too, pc.name)).performClick()
        compose.waitForIdle()
        assertTrue(there(LiveTags.PLAYER))
        // Opened from the line, it stays while this phone goes on playing.
        playsHere.value = true
        compose.waitForIdle()
        assertTrue(there(LiveTags.PLAYER))
    }

    // ------------------------------------------------------------ The player

    @Test fun thePlayerSaysWhereItPlays() {
        show()
        elsewhere()
        openPlayer()
        compose.onNodeWithText(playingOn).assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, playingOn)).assertExists()
        assertTrue(seen("Northern Lights") && seen("Ava Lune"))
        compose.onNodeWithTag(LiveTags.PLAY_HERE).assertIsDisplayed().assertIsEnabled()
        // What belongs to this phone's own playing isn't here.
        for (id in listOf(R.string.song_options, R.string.sleep_timer, R.string.play_on, R.string.shuffle, R.string.download, R.string.sing))
            assertTrue(tr(id), compose.onAllNodes(hasContentDescription(tr(id))).fetchSemanticsNodes().isEmpty())
    }

    @Test fun itsControlsActOnTheOtherDevice() {
        show()
        elsewhere()
        openPlayer()
        press(R.string.widget_pause)
        press(R.string.widget_next)
        press(R.string.widget_previous)
        assertEquals(listOf("pause", "next", "previous"), remote.asked)
        remote.asked.clear()
        // The middle of the bar, of 244 s.
        compose.onNodeWithTag("progressBar").performTouchInput { down(centerLeft); moveTo(center); up() }
        compose.waitForIdle()
        val ms = remote.asked.last().removePrefix("seek ").toLong()
        assertTrue("$ms", ms in 110_000..134_000)
        remote.asked.clear()
        compose.onNodeWithTag("volumeBar").performTouchInput { down(centerLeft); moveTo(center); up() }
        compose.waitForIdle()
        val level = remote.asked.last().removePrefix("volume ").toInt()
        assertTrue("$level", level in 40..60)
    }

    @Test fun theVolumeBarIsGoneWhenTheDeviceDoesntSay() {
        show()
        elsewhere(now(volume = null))
        openPlayer()
        assertFalse(there("volumeBar"))
    }

    @Test fun theQueueIsTheOtherDevicesAndATapPlaysThere() {
        show()
        elsewhere()
        openPlayer()
        press(R.string.up_next)
        waitFor("the queue") { there(LiveTags.QUEUE) }
        assertTrue(seen(tr(R.string.live_up_next, pc.name)))
        // To look at: nothing to take out, drag or open a menu with.
        assertTrue(compose.onAllNodes(hasContentDescription(tr(R.string.remove))).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription(tr(R.string.drag_to_reorder))).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Slow Light").performClick()
        compose.waitForIdle()
        assertEquals(listOf("coming 1 Slow Light"), remote.asked)
    }

    @Test fun anEmptyQueueSaysSoAndNextIsOff() {
        show()
        elsewhere(now(coming = emptyList()))
        openPlayer()
        press(R.string.widget_next)
        assertTrue(remote.asked.isEmpty())
        press(R.string.up_next)
        waitFor("the queue") { there(LiveTags.QUEUE) }
        assertTrue(seen(tr(R.string.live_nothing_next)))
    }

    @Test fun aTappedLyricLineSeeksThere() {
        c.userLyrics.put("s1", "[00:10.00]First line\n[00:20.00]Second line\n[01:00.00]Third line\n[02:00.00]Fourth line")
        show()
        elsewhere()
        openPlayer()
        compose.onAllNodes(hasContentDescription(tr(R.string.lyrics)))[0].performClick()
        waitFor("the lyrics") { seen("Fourth line") }
        compose.waitForIdle()
        compose.onNode(hasText("Fourth line")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("seek 120000"), remote.asked)
        c.userLyrics.put("s1", "")
    }

    @Test fun aFileHasNoHeartAndItsOwnCover() {
        show()
        elsewhere(now(song = LiveSong(null, "Garage demo", "", kind = LiveKind.FILE)))
        openPlayer()
        assertTrue(seen("Garage demo"))
        assertTrue("the made cover's initial", seen("G"))
        assertFalse("it isn't on this phone", seen(tr(R.string.on_this_phone)))
        assertTrue(compose.onAllNodes(hasContentDescription(tr(R.string.widget_like))).fetchSemanticsNodes().isEmpty())
    }

    @Test fun aStationHasNoTimes() {
        show()
        elsewhere(now(song = LiveSong("st", "Night radio", "FM", kind = LiveKind.STATION), length = 0, coming = emptyList()))
        openPlayer()
        assertTrue(seen("LIVE"))
        assertFalse(there("progressBar"))
        assertFalse(seen("1:01"))
    }

    @Test fun aPausedSongCanBePlayedOn() {
        show()
        elsewhere(now(playing = false))
        openPlayer()
        press(R.string.widget_play)
        assertEquals(listOf("play"), remote.asked)
    }

    @Test fun pulledDownItCloses() {
        show()
        elsewhere()
        openPlayer()
        compose.onNodeWithTag(LiveTags.DEVICE, useUnmergedTree = true).performTouchInput { swipeDown(startY = centerY, endY = centerY + 900f, durationMillis = 300) }
        waitFor("closed") { !there(LiveTags.PLAYER) }
        assertTrue("its mini player is back", there(LiveTags.MINI))
        openPlayer()
        assertTrue("and it opens again", there(LiveTags.PLAYER))
    }

    @Test fun backGoesFromTheQueueToTheCoverThenCloses() {
        show()
        elsewhere()
        openPlayer()
        press(R.string.up_next)
        waitFor("the queue") { there(LiveTags.QUEUE) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("the cover") { !there(LiveTags.QUEUE) }
        assertTrue(screens.open)
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("closed") { !there(LiveTags.PLAYER) }
    }

    // ------------------------------------------------------------ Play here

    @Test fun playHereWorksOnceThenHandsOverToThisPhonesPlayer() {
        val answer = CompletableDeferred<LiveResult>().also { remote.moving = it }
        show()
        elsewhere()
        openPlayer()
        compose.onNodeWithTag(LiveTags.PLAY_HERE).performClick()
        waitFor("working") { screens.moving }
        compose.mainClock.autoAdvance = false // its spinner turns for as long as it works
        compose.onNodeWithTag(LiveTags.PLAY_HERE).assertIsNotEnabled()
        assertTrue(seen(tr(R.string.live_moving)))
        screens.playHere {}
        assertEquals("not twice", listOf("here"), remote.asked)
        // As the link does it: this phone plays, the other device is let go of, then the answer.
        here(mine)
        playsHere.value = true
        remote.state.value = LiveState.None
        compose.mainClock.advanceTimeBy(100)
        assertTrue("still up until it's done", there(LiveTags.PLAYER))
        answer.complete(LiveResult.Done)
        compose.mainClock.autoAdvance = true
        waitFor("this phone's player") { mainOpen && !there(LiveTags.PLAYER) }
        assertTrue(said.isEmpty())
    }

    private fun playHereSays(r: LiveResult.Failed): String {
        said.clear()
        remote.answer = r
        compose.onNodeWithTag(LiveTags.PLAY_HERE).performClick()
        waitFor("a message") { said.isNotEmpty() }
        compose.waitForIdle()
        assertTrue("it stays open", there(LiveTags.PLAYER) && !mainOpen)
        compose.onNodeWithTag(LiveTags.PLAY_HERE).assertIsEnabled()
        return said.single()
    }

    @Test fun playHereSaysWhyItDidnt() {
        show()
        elsewhere()
        openPlayer()
        assertEquals("Its own words.", playHereSays(LiveResult.Failed(LiveWhy.DIDNT_START, "Its own words.")))
        assertEquals(tr(R.string.live_no_answer, pc.name), playHereSays(LiveResult.Failed(LiveWhy.NO_ANSWER)))
        assertEquals(tr(R.string.live_stays, pc.name), playHereSays(LiveResult.Failed(LiveWhy.STAYS)))
        assertEquals(tr(R.string.live_busy), playHereSays(LiveResult.Failed(LiveWhy.BUSY)))
        for (why in listOf(LiveWhy.OFF, LiveWhy.REFUSED, LiveWhy.GONE, LiveWhy.NOTHING_SHOWN, LiveWhy.DIDNT_START))
            assertEquals("$why", tr(R.string.live_not_now), playHereSays(LiveResult.Failed(why)))
    }

    @Test fun theOtherButtonsSayOneShortThingAndNothingForWhatsGone() {
        show()
        elsewhere()
        openPlayer()
        remote.answer = LiveResult.Failed(LiveWhy.GONE)
        press(R.string.widget_next)
        assertTrue(said.isEmpty())
        remote.answer = LiveResult.Failed(LiveWhy.NO_ANSWER)
        repeat(3) { press(R.string.widget_next) }
        assertEquals("pressed again and again, said once", listOf(tr(R.string.live_no_answer, pc.name)), said)
        assertNull(LiveWords.ofButton(LiveResult.Done, pc.name))
        assertNotNull(LiveWords.ofButton(LiveResult.Failed(LiveWhy.REFUSED), pc.name))
    }

    // ------------------------------------------------------------ Coming and going

    @Test fun aMomentBetweenTwoSongsTakesNothingAway() {
        show()
        elsewhere()
        waitFor("past the first seconds on screen") { LiveClock.steady() - started > LiveScreens.BACK_MS }
        openPlayer()
        gone()
        compose.mainClock.advanceTimeBy(LiveScreens.GAP_MS / 2)
        assertTrue(there(LiveTags.PLAYER))
        elsewhere(now(song = LiveSong("s2", "Second song", "Ava Lune")))
        compose.mainClock.advanceTimeBy(LiveScreens.GAP_MS * 3)
        compose.waitForIdle()
        assertTrue(there(LiveTags.PLAYER) && seen("Second song"))
    }

    private val started = LiveClock.steady()

    @Test fun theOtherDeviceGoneItsPlayerClosesCalmly() {
        show()
        elsewhere()
        openPlayer()
        gone()
        waitFor("closed", 15_000) { !there(LiveTags.PLAYER) && !there(LiveTags.MINI) }
        assertFalse(mainOpen)
        assertTrue("nothing to say: it's gone", said.isEmpty())
    }

    @Test fun aSongStartedHereTakesTheMiniPlayerAtOnce() {
        show()
        elsewhere()
        here(mine)
        playsHere.value = true
        remote.state.value = LiveState.None
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
        assertTrue(there("miniPlayer"))
        assertFalse(there(LiveTags.MINI))
    }

    // ------------------------------------------------------------ Off

    @Test fun switchedOffNothingIsFollowedOrDrawn() {
        remote.state.value = LiveState.Elsewhere(now())
        show(on = false)
        assertEquals("nobody listens to it", 0, remote.state.subscriptionCount.value)
        assertNull(screens.away)
        assertFalse(screens.mini || screens.also || screens.open)
        assertFalse(there(LiveTags.MINI) || there(LiveTags.ALSO) || there(LiveTags.PLAYER))
        compose.runOnIdle { screens.open = true }
        compose.waitForIdle()
        assertFalse(there(LiveTags.PLAYER))
        here(mine)
        compose.waitForIdle()
        assertTrue("this phone's mini player", there("miniPlayer"))
    }
}
