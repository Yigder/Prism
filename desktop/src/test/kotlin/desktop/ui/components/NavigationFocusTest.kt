package desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class NavigationFocusTest {
    @get:Rule val rule = createComposeRule()

    @Test fun ringTracksTheCardAfterVerticalAndHorizontalAutoScroll() {
        val root = FocusRequester()
        rule.setContent {
            // Model a scrolling page with horizontal shelves above a fixed player bar.
            Column(Modifier.size(300.dp, 250.dp).background(Color.Black).graphicsLayer().focusRequester(root).navigationFocus(enabled = true)) {
                Column(Modifier.size(240.dp, 160.dp).testTag("pane").navigationViewport().verticalScroll(rememberScrollState())) {
                    repeat(3) { row ->
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            repeat(3) { column ->
                                Box(Modifier.size(160.dp, 120.dp).testTag("card-$row-$column").focusable())
                            }
                        }
                    }
                }
            }
        }

        rule.runOnIdle { root.requestFocus() }
        val pane = rule.onNodeWithTag("pane").fetchSemanticsNode().boundsInRoot
        fun move(key: Key, tag: String) {
            rule.onRoot().performKeyInput { pressKey(key) }
            // Let the spring settle before comparing the layout and the separately captured frame.
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            val card = rule.onNodeWithTag(tag).assertIsFocused().fetchSemanticsNode().boundsInRoot
            val pixels = rule.onRoot().captureToImage().toPixelMap()
            val x = card.center.x.toInt()
            val y = card.center.y.toInt()
            // The stroke sits outside the label unless that would cross the edge of the pane.
            val bottom = minOf(card.bottom + 5, pane.bottom).toInt()
            val right = minOf(card.right + 5, pane.right).toInt()
            assertTrue("Bottom of $tag at $card", (bottom - 4 until bottom).any { pixels[x, it].red > .8f })
            assertTrue("Right of $tag at $card", (right - 4 until right).any { pixels[it, y].red > .8f })
            assertTrue("Outline below $tag at $card", (bottom until pixels.height).none { pixels[x, it].red > .8f })
            assertTrue("Outline to the right of $tag at $card", (right until pixels.width).none { pixels[it, y].red > .8f })
        }
        move(Key.DirectionDown, "card-0-0")
        move(Key.DirectionDown, "card-1-0")
        move(Key.DirectionRight, "card-1-1")
        move(Key.DirectionLeft, "card-1-0")
        move(Key.DirectionUp, "card-0-0")
    }

    @Test fun partiallyVisibleCardCannotDrawOverThePlayerBar() {
        val root = FocusRequester()
        rule.setContent {
            Column(Modifier.size(240.dp, 240.dp).background(Color.Black).graphicsLayer().focusRequester(root).navigationFocus(enabled = true)) {
                Column(Modifier.size(240.dp, 160.dp).navigationViewport().verticalScroll(rememberScrollState())) {
                    repeat(2) { Box(Modifier.size(160.dp, 110.dp).testTag("row-$it").focusable()) }
                }
                Box(Modifier.size(200.dp, 80.dp).testTag("player").focusable())
            }
        }
        rule.runOnIdle { root.requestFocus() }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.mainClock.advanceTimeByFrame()
        val row = rule.onNodeWithTag("row-1").assertIsFocused().fetchSemanticsNode()
        assertTrue("The card should still be moving into view", row.boundsInRoot.height < row.size.height)
        val bar = rule.onNodeWithTag("player").fetchSemanticsNode().boundsInRoot
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val barTop = bar.top.toInt()
        assertTrue("Outline must stay within the list", (barTop until pixels.height).none { y ->
            (0 until pixels.width).any { x -> pixels[x, y].red > .8f }
        })
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("player").assertIsFocused()
        val after = rule.onRoot().captureToImage().toPixelMap()
        assertTrue("Actual player controls still get an outline", (barTop..barTop + 4).any { after[bar.center.x.toInt(), it].red > .8f })
    }
}
