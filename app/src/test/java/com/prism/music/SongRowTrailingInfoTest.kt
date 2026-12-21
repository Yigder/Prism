package com.prism.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.components.SongRowLayout
import com.prism.music.ui.components.SongRowSubtitle
import com.prism.music.ui.components.splitSubtitleWidths
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * I447: History cuts off the time and play count ("10:45 ..." instead of "10:45 PM · 44×") when the artist line is
 * long. The artist must give way first with its own ellipsis while `trailingInfo` stays whole; long `trailingInfo`
 * (like an album name in CollectionScreen) may ellipsize while the artist keeps a readable share; works at large font
 * scale, RTL, and with explicit/liked/downloaded/video marks; TalkBack still reads the subtitle line once.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", application = android.app.Application::class)
class SongRowTrailingInfoTest {
    @get:Rule val compose = createComposeRule()

    private val longArtist = "King Gizzard & The Lizard Wizard, Mild High Club & The Murlocs"
    private val historyTrailing = "10:45 PM · 44×"
    private val longAlbumTrailing = "3:42 · The Dark Side of the Moon (50th Anniversary Deluxe Remaster)"

    @Test fun splitSubtitleWidthsPrioritizesShortTrailingAndSharesWithLongTrailing() {
        // Both fit: natural widths kept.
        assertEquals(80 to 60, splitSubtitleWidths(available = 200, sep = 10, artistNatural = 80, trailingNatural = 60))
        // Long artist + short trailing: artist gives way first, trailing stays whole.
        assertEquals(110 to 80, splitSubtitleWidths(available = 200, sep = 10, artistNatural = 300, trailingNatural = 80))
        // Long artist + long trailing: trailing ellipsizes and artist keeps a readable 35% share.
        val (artistLong, trailingLong) = splitSubtitleWidths(available = 200, sep = 10, artistNatural = 300, trailingNatural = 250)
        assertTrue("artist keeps readable share ($artistLong)", artistLong >= 60)
        assertTrue("trailing gets remaining room ($trailingLong)", trailingLong == 190 - artistLong)
        // Short artist + very long trailing: short artist stays whole, trailing gets the rest.
        assertEquals(40 to 150, splitSubtitleWidths(available = 200, sep = 10, artistNatural = 40, trailingNatural = 250))
    }

    @Test fun historyTimeAndCountStayWholeWhenArtistIsLongWithMarks() {
        var artistLayout: TextLayoutResult? = null
        var trailingLayout: TextLayoutResult? = null
        compose.setContent {
            val settings = AppSettings()
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    // 230dp is the text column width of SongRowLayout on a 360dp phone.
                    Row(Modifier.width(230.dp), verticalAlignment = Alignment.CenterVertically) {
                        val mark = Modifier.size(13.dp).padding(end = 3.dp)
                        Icon(PrismIcons.Explicit, tr(R.string.explicit), mark)
                        Icon(PrismIcons.HeartFilled, tr(R.string.liked), mark)
                        Icon(PrismIcons.DownloadDone, tr(R.string.downloaded), mark)
                        Icon(PrismIcons.Video, tr(R.string.video_saved), mark)
                        SongRowSubtitle(
                            artist = longArtist,
                            trailing = historyTrailing,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            onArtistLayout = { artistLayout = it },
                            onTrailingLayout = { trailingLayout = it },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        assertNotNull(artistLayout)
        assertNotNull(trailingLayout)
        assertTrue("artist gives way first", artistLayout!!.isLineEllipsized(0))
        assertFalse("trailing info stays whole", trailingLayout!!.isLineEllipsized(0))
        assertEquals(1, artistLayout!!.lineCount)
        assertEquals(1, trailingLayout!!.lineCount)
    }

    @Test fun historyTrailingStaysWholeAtLargestFontScaleAndRtl() {
        var artistLayout: TextLayoutResult? = null
        var trailingLayout: TextLayoutResult? = null
        compose.setContent {
            val settings = AppSettings()
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalAppSettings provides settings,
                LocalDensity provides Density(d.density, fontScale = 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                PrismTheme(settings, artworkColor = null) {
                    Row(Modifier.width(230.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PrismIcons.Explicit, tr(R.string.explicit), Modifier.size(13.dp).padding(end = 3.dp))
                        SongRowSubtitle(
                            artist = longArtist,
                            trailing = historyTrailing,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            onArtistLayout = { artistLayout = it },
                            onTrailingLayout = { trailingLayout = it },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("artist ellipsizes at 2x font scale", artistLayout!!.isLineEllipsized(0))
        assertFalse("trailing info stays whole at 2x font scale in RTL", trailingLayout!!.isLineEllipsized(0))
        assertTrue("artist still has non-zero visible width", artistLayout!!.size.width > 0)
    }

    @Test fun longAlbumTrailingEllipsizesWhileArtistKeepsReadableShare() {
        var artistLayout: TextLayoutResult? = null
        var trailingLayout: TextLayoutResult? = null
        compose.setContent {
            val settings = AppSettings()
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    Box(Modifier.width(230.dp)) {
                        SongRowSubtitle(
                            artist = longArtist,
                            trailing = longAlbumTrailing,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            onArtistLayout = { artistLayout = it },
                            onTrailingLayout = { trailingLayout = it },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("artist ellipsizes", artistLayout!!.isLineEllipsized(0))
        assertTrue("long album trailing may ellipsize", trailingLayout!!.isLineEllipsized(0))
        val total = artistLayout!!.size.width + trailingLayout!!.size.width
        assertTrue(
            "artist keeps a readable share (${artistLayout!!.size.width} of $total)",
            artistLayout!!.size.width >= total * 0.30f,
        )
    }

    @Test fun talkBackReadsTheSubtitleLineOnceInSongRowLayout() {
        val song = Song("s1", "Countdown", listOf(ArtistRef(longArtist)), explicit = true)
        compose.setContent {
            val settings = AppSettings()
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    Box(Modifier.width(360.dp)) {
                        SongRowLayout(
                            song,
                            modifier = Modifier.testTag("row"),
                            trailingInfo = historyTrailing,
                            liked = true,
                            downloaded = true,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val expected = "$longArtist · $historyTrailing"
        // Merged semantics on the clickable row: [title, subtitle] — subtitle appears exactly once.
        val mergedTexts = compose.onNodeWithTag("row").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(listOf("Countdown", expected), mergedTexts)
        // Unmerged tree also has only one text node carrying the subtitle (children are cleared from accessibility).
        val unmerged = compose.onAllNodes(hasText(historyTrailing, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(1, unmerged.size)
        assertEquals(expected, unmerged.single().config.getOrNull(SemanticsProperties.Text)?.single()?.text)
        // Marks remain accessible.
        compose.onAllNodesWithText("Countdown", useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(1, it.size) }
    }
}
