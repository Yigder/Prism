package com.prism.music.ui.player

import android.content.Context
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.prism.music.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #889: the card's preview comes back with the shape and style last picked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LyricCardChoiceTest {
    @get:Rule val compose = createComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun text(id: Int) = ctx.getString(id)

    @Test fun squareAndBlurStayWhenTheScreenAndTheStoreAreMadeAgain() {
        val screen = mutableStateOf(0)
        compose.setContent {
            key(screen.value) {
                val context = LocalContext.current
                val card = remember { LyricCardChoice(context) }
                LyricCardPreview(LyricCardContent(listOf("A made-up line"), "Made-up Song", "Made-up Artist", null), card, busy = false, onShare = {})
            }
        }
        compose.onNodeWithText(text(R.string.lyric_share_square)).performClick()
        compose.onNodeWithContentDescription(text(R.string.lyric_share_blur)).performClick()
        compose.waitForIdle()
        screen.value = 1
        compose.onNodeWithText(text(R.string.lyric_share_square)).assertIsSelected()
        compose.onNodeWithContentDescription(text(R.string.lyric_share_blur)).assertIsSelected()
        val again = LyricCardChoice(ctx)
        assertEquals(LyricCardShape.SQUARE, again.shape)
        assertEquals(LyricCardGround.BLUR, again.ground)
    }

    @Test fun anUnknownStoredNameGivesStoryAndColors() {
        ctx.getSharedPreferences("lyric_card", Context.MODE_PRIVATE).edit().putString("shape", "HEXAGON").putString("ground", "PLAID").commit()
        val card = LyricCardChoice(ctx)
        assertEquals(LyricCardShape.STORY, card.shape)
        assertEquals(LyricCardGround.COLORS, card.ground)
    }
}
