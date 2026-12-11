package com.prism.music

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.prism.music.ui.screens.CollectionArtwork
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** GPU/device regression for fallback artwork at the final guard band; not a replacement for actual cover tests. */
class Build4ArtworkPixelsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun terminalPixelsMatchPageInShortAndLongHeaders() {
        val height = mutableStateOf(100.dp)
        val color = mutableStateOf(Color(0xFF452B57))
        compose.setContent { CollectionArtwork(null, null, 180.dp, color.value, Modifier.size(160.dp, height.value).testTag("header")) }
        for (h in listOf(100.dp, 260.dp)) for (bg in listOf(Color(0xFF452B57), Color(0xFFF1F1F1))) {
            compose.runOnIdle { height.value = h; color.value = bg }
            val map = compose.onNodeWithTag("header").captureToImage().toPixelMap()
            for (x in listOf(0, map.width/2, map.width-1)) {
                assertEquals(bg.toArgb(), map[x,map.height-1].toArgb())
            }
        }
    }
}
