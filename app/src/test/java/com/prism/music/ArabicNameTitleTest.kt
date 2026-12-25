package com.prism.music

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import com.prism.music.ui.components.SignatureSample
import com.prism.music.ui.theme.ArtistTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An Arabic artist name as a big title in an English Prism: the tracking follows the name's script, not the language. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ArabicNameTitleTest {
    @get:Rule val compose = createComposeRule()

    private fun tracking(name: String): Float {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(name).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().layoutInput.style.letterSpacing.value
    }

    @Test fun anArabicNameIsNotTracked() {
        val type = ArtistTypography.standard
        assertTrue("the look tracks its letters", type.tracking < 0f && !type.caps)
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    SignatureSample("فيروز", type)
                    SignatureSample("Made-up Name", type)
                }
            }
        }
        assertEquals(0f, tracking("فيروز"), 0f)
        assertTrue("a Latin name stays tight", tracking("Made-up Name") < 0f)
    }
}
