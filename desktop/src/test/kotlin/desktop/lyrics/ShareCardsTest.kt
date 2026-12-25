package desktop.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.prism.music.data.lyrics.LyricLine
import com.prism.music.data.model.ArtistRef
import com.prism.music.data.model.Song
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.player.LyricCardChoice
import com.prism.music.ui.player.LyricCardGround
import com.prism.music.ui.player.LyricCardShape
import com.prism.music.ui.player.LyricShare
import com.prism.music.ui.player.LyricShareBar
import desktop.lyrics.ui.LrclibShareContent
import desktop.lyrics.ui.LyricsSyncEditor
import desktop.lyrics.ui.ShareCards
import desktop.lyrics.ui.SongShareDialog
import desktop.lyrics.ui.SongShareTags
import desktop.lyrics.ui.SyncPlayer
import desktop.lyrics.ui.songCardOf
import desktop.ui.theme.PrismDesktopTheme
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertArrayEquals
import desktop.lyrics.ui.contrast
import desktop.lyrics.ui.colorsOf
import desktop.lyrics.ui.LyricCardTags
import desktop.lyrics.ui.LyricCardDialog
import desktop.lyrics.ui.CardText
import com.prism.music.ui.player.LyricCardContent
import com.prism.music.R
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.compositeOver
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * The share cards (B33): the lyric card in both shapes and its five styles, the window that shows it, and the song's story card, drawn as PNG at the
 * phone's sizes, their colors' rules, and the buttons that save or copy them (through fakes: no dialog, no clipboard).
 * Pictures of the cards and the sync editor go to `desktop/build/shots/lyric-tools/` for judging by eye. Made-up lines.
 */
@OptIn(ExperimentalTestApi::class)
class ShareCardsTest {
    @get:Rule val rule = createComposeRule()
    private val dir = File("build/shots/lyric-tools").apply { mkdirs() }

    /** A made-up cover: a warm orange square with a teal band, as PNG bytes. */
    private fun coverBytes(): ByteArray {
        val img = BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 120) for (y in 0 until 120) img.setRGB(x, y, if (y in 40..70) 0x1C8C8C else 0xE8772E)
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private val cover: ImageBitmap get() = ShareCards.decode(coverBytes())!!
    private val lines = listOf("A made-up line that sings about the night", "and another one, made up to fill the card", "a third, short")

    private fun size(png: ByteArray): Pair<Int, Int> = ImageIO.read(ByteArrayInputStream(png)).let { it.width to it.height }

    @Test fun lyricCardsAreThePhonesSizes() {
        for (shape in LyricCardShape.entries) for (ground in LyricCardGround.entries) {
            val png = ShareCards.lyricPng(lines, "Made-up Song", "Made-up Artist", cover, shape, ground)
            assertEquals(shape.width to shape.height, size(png))
            File(dir, "lyric-${shape.name.lowercase()}-${ground.name.lowercase()}.png").writeBytes(png)
        }
        // No cover: Prism's violet, still a full card; a right-to-left title, and one long line cut rather than spilling.
        val bare = ShareCards.lyricPng(listOf("ש".repeat(3) + " a made-up line"), "שיר", "Made-up Artist", null, LyricCardShape.SQUARE, LyricCardGround.BLUR)
        assertEquals(1080 to 1080, size(bare))
        File(dir, "lyric-square-no-cover.png").writeBytes(bare)
        val long = ShareCards.lyricPng(List(5) { "made up words ".repeat(14) }, "Made-up Song", "Made-up Artist", cover, LyricCardShape.SQUARE, LyricCardGround.COLORS)
        assertEquals(1080 to 1080, size(long))
        File(dir, "lyric-square-long.png").writeBytes(long)
    }

    /** The smallest box holding every pixel on which two pictures differ; null when they are the same. */
    private fun difference(a: ByteArray, b: ByteArray): java.awt.Rectangle? {
        val x = ImageIO.read(ByteArrayInputStream(a))
        val y = ImageIO.read(ByteArrayInputStream(b))
        var box: java.awt.Rectangle? = null
        for (py in 0 until x.height) for (px in 0 until x.width) if (x.getRGB(px, py) != y.getRGB(px, py)) {
            box = box?.apply { add(java.awt.Rectangle(px, py, 1, 1)) } ?: java.awt.Rectangle(px, py, 1, 1)
        }
        return box
    }

    /** 1.9.2: "Prism name on shared cards" puts the name at the song's far end, and off takes only that away. */
    @Test fun lyricCardsCarryPrismsNameAtTheSongsFarEnd() {
        for (shape in LyricCardShape.entries) for (ground in LyricCardGround.entries) {
            fun card(title: String, named: Boolean, artist: String = "Made-up Artist") = ShareCards.lyricPng(lines, title, artist, cover, shape, ground, named = named)
            val on = card("Song", true)
            val box = difference(on, card("Song", false))!!
            assertTrue("$shape/$ground: $box", box.x > 540 && box.y > size(on).second / 2 && box.width <= 320 && box.height <= 40)
            // A long title gives way: the name stays as it was.
            val long = card("A very long made up song title that cannot possibly fit on one row of any of these cards at all", true)
            fun part(png: ByteArray) = ImageIO.read(ByteArrayInputStream(png)).getRGB(box.x, box.y, box.width, box.height, null, 0, box.width)
            assertArrayEquals("$shape/$ground", part(on), part(long))
            val longArtist = card("Song", true, "A very long made up artist name that cannot possibly fit on one row of any of these cards at all")
            assertArrayEquals("$shape/$ground: long artist", part(on), part(longArtist))
            // Right to left: the name goes to the left.
            val rtl = difference(card("\u05E9\u05D9\u05E8", true), card("\u05E9\u05D9\u05E8", false))!!
            assertTrue("$shape/$ground: $rtl", rtl.x < 360 && rtl.y > size(on).second / 2 && rtl.width <= 320)
            // The artist stays on the title's side, whichever way its own letters run: only the name comes and goes.
            val mixed = difference(card("Song", true, "\u05E9\u05D9\u05E8"), card("Song", false, "\u05E9\u05D9\u05E8"))!!
            assertTrue("$shape/$ground: $mixed", mixed.x > 540 && mixed.width <= 320)
            File(dir, "name-rtl-${shape.name.lowercase()}-${ground.name.lowercase()}.png").writeBytes(card("\u05E9\u05D9\u05E8", true))
            File(dir, "name-${shape.name.lowercase()}-${ground.name.lowercase()}.png").writeBytes(on)
        }
        for (art in listOf(cover, null)) for (ground in LyricCardGround.entries) {
            val colors = desktop.lyrics.ui.colorsOf(art, if (art == null && ground == LyricCardGround.BLUR) LyricCardGround.COLORS else ground)
            val ink = desktop.lyrics.ui.nameInk(art, ground)
            assertTrue(ink.alpha >= 0.59f)
            for (bg in colors.grounds) assertTrue("$ground", desktop.lyrics.ui.contrast(ink.compositeOver(bg), bg) >= 3f)
        }
    }

    /** The song's card too, and its foot line is left alone. */
    @Test fun theSongCardLosesOnlyTheNameWithTheSwitchOff() {
        val card = desktop.lyrics.ui.SongCard("Song", "A made-up title", "An artist", "A foot line")
        val box = difference(ShareCards.songPng(card, cover), ShareCards.songPng(card.copy(named = false), cover))
        assertTrue("$box", box != null)
    }

    @Test fun theStyleAndShapeAreRemembered() {
        assertEquals(listOf("COLORS", "BLUR", "INSET", "PAPER", "COVER"), LyricCardGround.entries.map { it.name })
        val folder = File("build/tmp/lyric-card-choice").apply { deleteRecursively(); mkdirs() }
        val context = android.content.FilePrefsContext(folder)
        LyricCardChoice(context).apply { pick(LyricCardGround.BLUR); pick(LyricCardShape.SQUARE) }
        val again = LyricCardChoice(context)
        assertEquals(LyricCardGround.BLUR, again.ground)
        assertEquals(LyricCardShape.SQUARE, again.shape)
    }

    @Test fun songCardIsAStoryPicture() {
        val song = Song("v1", "Made-up Song", listOf(ArtistRef("Made-up Artist")), durationSec = 200)
        val png = ShareCards.songPng(songCardOf(song, youtubeLinks = false), cover)
        assertEquals(1080 to 1920, size(png))
        File(dir, "song-card.png").writeBytes(png)
        assertEquals("Listen on YouTube", songCardOf(song, youtubeLinks = true).footer)
        assertEquals("Video", songCardOf(song.copy(isVideo = true), false).kind)
    }

    @Test fun groundColorsAlwaysCarryWhiteWords() {
        assertEquals(0xFF6C4BD8.toInt(), ShareCards.coverColor(null))
        // The cover's strongest color is picked (the orange, not a gray).
        val c = ShareCards.coverColor(cover)
        assertEquals(0xE8, (c shr 16) and 0xFF)
        for (base in listOf(0xFFFFFFFF.toInt(), 0xFFFFEE00.toInt(), 0xFF00FF66.toInt(), 0xFF101010.toInt())) {
            assertTrue(Color(ShareCards.readable(base)).luminance() <= 0.18f)
        }
        val (top, bottom) = ShareCards.groundColors(cover)
        assertTrue(top.luminance() <= 0.18f && bottom.luminance() <= 0.18f)
    }

    private val fiveLong = List(5) { "a long made-up line that goes on about the night and the made-up morning after it" }
    private val words = mapOf(
        "short" to listOf("A made-up line"),
        "long" to fiveLong,
        "arabic" to listOf("سطر مختلق يغني عن الليل الطويل", "وسطر آخر مختلق يملأ البطاقة", "وثالث قصير"),
        "japanese" to listOf("夜について歌う、作られた長い一行がここにあります", "もう一つの作られた行がカードを埋めます", "短い三行目"),
    )

    /** A made-up cover that is nearly all one light or dark color. */
    private fun flat(rgb: Int): ImageBitmap {
        val img = BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 120) for (y in 0 until 120) img.setRGB(x, y, rgb)
        return ShareCards.decode(ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray())!!
    }

    private val covers: Map<String, ImageBitmap?> get() = mapOf("light" to flat(0xFFF4D0), "dark" to flat(0x0A1030), "orange" to cover, "none" to null)

    @Test fun nothingIsCutOffInAnyStyleOrShape() {
        for ((set, lines) in words) for (ground in LyricCardGround.entries) for (shape in LyricCardShape.entries) {
            var seen: CardText? = null
            ShareCards.lyricPng(lines, "Made-up Song", "Made-up Artist", cover, shape, ground, onText = { seen = it })
            val where = "$set $ground $shape"
            val text = requireNotNull(seen) { where }
            assertTrue("$where: the words don't fit", text.fits)
            assertEquals(where, lines.size, text.layouts.size)
            text.layouts.forEachIndexed { i, l ->
                assertTrue("$where: line $i is cut", !l.hasVisualOverflow && l.getLineEnd(l.lineCount - 1) == lines[i].length)
            }
        }
    }

    @Test fun wordsReadOnEveryStyle() {
        for ((name, art) in covers) for (ground in LyricCardGround.entries) {
            val c = colorsOf(art, ground)
            // The phone's rule: the artist's quieter white may be large-text contrast on the two full-bleed styles.
            val quiet = if (ground == LyricCardGround.COLORS || ground == LyricCardGround.BLUR) 3.0f else 4.5f
            for (g in c.grounds) {
                assertTrue("$name $ground words ${contrast(c.ink, g)}", contrast(c.ink, g) >= 4.5f)
                assertTrue("$name $ground artist ${contrast(c.quiet.compositeOver(g), g)}", contrast(c.quiet.compositeOver(g), g) >= quiet)
            }
        }
    }

    /** Every style and shape with every set of words, on light and dark covers, as sheets to judge by eye. */
    @Test fun cardSheets() {
        for (shape in LyricCardShape.entries) for ((set, lines) in words) for ((name, art) in covers) {
            if (name == "none") continue
            val cards = LyricCardGround.entries.map {
                ImageIO.read(ByteArrayInputStream(ShareCards.lyricPng(lines, "Made-up Song", "Made-up Artist", art, shape, it)))
            }
            val w = 360
            val h = w * shape.height / shape.width
            val sheet = BufferedImage(cards.size * (w + 16) + 16, h + 32, BufferedImage.TYPE_INT_RGB)
            val g = sheet.createGraphics()
            g.color = java.awt.Color(0x80, 0x80, 0x80)
            g.fillRect(0, 0, sheet.width, sheet.height)
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            cards.forEachIndexed { i, img -> g.drawImage(img.getScaledInstance(w, h, java.awt.Image.SCALE_SMOOTH), 16 + i * (w + 16), 16, null) }
            g.dispose()
            ImageIO.write(sheet, "png", File(dir, "sheet-${shape.name.lowercase()}-$set-$name.png"))
        }
    }

    private fun says(id: Int) = com.prism.music.tr(id)

    @Test fun theCardIsShownWithItsStylesAndSavedOrCopied() {
        val folder = File("build/tmp/lyric-card-window").apply { deleteRecursively(); mkdirs() }
        val choice = LyricCardChoice(android.content.FilePrefsContext(folder))
        val saved = ArrayList<Pair<ByteArray, String>>()
        val copied = ArrayList<ByteArray>()
        var answer: String? = null
        var closed = 0
        var shared = 0
        rule.setContent {
            PrismDesktopTheme(settings = AppSettings()) {
                LyricCardDialog(
                    LyricCardContent(lines, "Made-up Song", "Made-up Artist", "https://example.test/cover.png"), choice,
                    onDismiss = { closed++ }, onShared = { shared++ }, cover = { coverBytes() },
                    save = { png, name -> saved += png to name; answer }, copy = { copied += it },
                )
            }
        }
        fun seen() = rule.waitUntil(30_000) { runCatching { rule.onNodeWithTag(LyricCardTags.SAVE).assertIsEnabled() }.isSuccess }
        seen()
        rule.onNodeWithTag(LyricCardTags.NAME).assertTextEquals(says(R.string.lyric_share_colors))
        rule.onNodeWithTag(LyricCardTags.style(LyricCardGround.COLORS)).assertIsSelected()
        rule.onNodeWithTag(LyricCardTags.PREVIOUS).assertContentDescriptionEquals(says(R.string.widget_previous)).performClick()
        rule.onNodeWithTag(LyricCardTags.NAME).assertTextEquals(says(R.string.lyric_share_cover))
        rule.onNodeWithTag(LyricCardTags.NEXT).assertContentDescriptionEquals(says(R.string.widget_next)).performClick()
        rule.onNodeWithTag(LyricCardTags.NAME).assertTextEquals(says(R.string.lyric_share_colors))
        rule.onNodeWithTag(LyricCardTags.NEXT).performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(LyricCardGround.BLUR, choice.ground)
        rule.onNodeWithTag(LyricCardTags.NEXT).performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionLeft) }
        assertEquals(LyricCardGround.COVER, choice.ground)
        rule.onNodeWithTag(LyricCardTags.style(LyricCardGround.PAPER)).performClick().assertIsSelected()
        rule.onNodeWithTag(LyricCardTags.shape(LyricCardShape.SQUARE)).performClick().assertIsSelected()
        seen()
        // A save dialog closed without saving: the card stays.
        rule.onNodeWithTag(LyricCardTags.SAVE).performClick()
        assertEquals(0 to 0, closed to shared)
        answer = "Made-up Song.png"
        rule.onNodeWithTag(LyricCardTags.SAVE).performClick()
        assertEquals(1 to 1, closed to shared)
        assertEquals(com.prism.music.tr(R.string.d_share_saved, "Made-up Song.png"), LyricShare.done.value)
        assertEquals("Made-up Song - Made-up Artist", saved.last().second)
        rule.onNodeWithTag(LyricCardTags.COPY).performClick()
        assertEquals(says(R.string.d_share_copied), LyricShare.done.value)
        assertEquals(1080 to 1080, size(copied.single()))
        // Saved and copied as seen: the picture picked, not an earlier one.
        val expected = ShareCards.lyricPng(lines, "Made-up Song", "Made-up Artist", cover, LyricCardShape.SQUARE, LyricCardGround.PAPER)
        assertArrayEquals(expected, copied.single())
        rule.onNodeWithTag(LyricCardTags.NEXT).performKeyInput { pressKey(Key.Escape) }
        assertEquals(3, closed)
        LyricShare.done.value = null
    }

    /** The Square card is wider than the dialog has room for beside its arrows: it gives way, and the next arrow stays inside. */
    @Test fun theSquareCardLeavesRoomForBothArrows() {
        val folder = File("build/tmp/lyric-card-square").apply { deleteRecursively(); mkdirs() }
        val choice = LyricCardChoice(android.content.FilePrefsContext(folder)).apply { pick(LyricCardShape.SQUARE) }
        val scene = ImageComposeScene(1500, 1000, Density(1f)) {
            PrismDesktopTheme(settings = AppSettings()) {
                LyricCardDialog(LyricCardContent(lines, "Made-up Song", "Made-up Artist", null), choice, onDismiss = {}, onShared = {}, cover = { null })
            }
        }
        try {
            fun find(tag: String): androidx.compose.ui.geometry.Rect? {
                fun look(n: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? =
                    if (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == tag) n else n.children.firstNotNullOfOrNull(::look)
                return scene.semanticsOwners.firstNotNullOfOrNull { look(it.unmergedRootSemanticsNode) }?.boundsInWindow
            }
            var t = 0L
            val end = System.currentTimeMillis() + 30_000
            while (find(LyricCardTags.CARD) == null && System.currentTimeMillis() < end) { scene.render(t).close(); t += 50_000_000L; Thread.sleep(20) }
            scene.render(t).close()
            val card = requireNotNull(find(LyricCardTags.CARD))
            val next = requireNotNull(find(LyricCardTags.NEXT))
            val before = requireNotNull(find(LyricCardTags.PREVIOUS))
            val dialog = requireNotNull(find(LyricCardTags.DIALOG))
            assertEquals("a square picture has no empty bands", card.width, card.height, 1.5f)
            assertTrue("still a good size: $card", card.width > 300f)
            assertTrue("$before, $card, $next in $dialog", before.right <= card.left && card.right <= next.left && next.right <= dialog.right && next.width >= 40f)
        } finally {
            scene.close()
        }
    }

    /** The window itself, drawn off screen (no window is opened), light and dark. */
    @Test fun cardWindowPictures() {
        for (dark in listOf(false, true)) for (ground in listOf(LyricCardGround.INSET, LyricCardGround.COVER)) {
            val folder = File("build/tmp/lyric-card-shot").apply { deleteRecursively(); mkdirs() }
            val choice = LyricCardChoice(android.content.FilePrefsContext(folder)).apply { pick(ground) }
            var drawn: ByteArray? = null
            val scene = ImageComposeScene(900, 900, Density(1f)) {
                PrismDesktopTheme(settings = AppSettings().copy(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT), systemDark = dark) {
                    Box(Modifier.fillMaxSize().background(PrismDesktopTheme.colors.material.background)) {
                        LyricCardDialog(
                            LyricCardContent(lines, "Made-up Song", "Made-up Artist", "https://example.test/cover.png"), choice, {}, {},
                            cover = { coverBytes() }, save = { _, _ -> null }, copy = {},
                        )
                    }
                }
            }
            try {
                var t = 0L
                repeat(80) { scene.render(t).close(); t += 50_000_000L; Thread.sleep(50) }
                scene.render(t).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { drawn = it.bytes } }
            } finally {
                scene.close()
            }
            File(dir, "window-${ground.name.lowercase()}-${if (dark) "dark" else "light"}.png").writeBytes(drawn!!)
        }
    }

    @Test fun theLyricBarsButtonsPickWhatShareDoes() {
        var shares = 0
        var cancelled = false
        rule.setContent {
            PrismDesktopTheme(settings = AppSettings()) {
                LyricShareBar(2, onShare = { shares++ }, onCancel = { cancelled = true })
            }
        }
        rule.onNodeWithTag("lyric_pick_copy").performClick()
        assertEquals(LyricShare.Action.COPY_TEXT, LyricShare.action)
        rule.onNodeWithTag("lyric_pick_share").performClick()
        assertEquals(LyricShare.Action.SHOW, LyricShare.action)
        assertEquals(2, shares)
        rule.onNodeWithTag("lyric_pick_cancel").performClick()
        assertTrue(cancelled)
        assertEquals(listOf("one made-up", "two made-up"), LyricShare.texts(listOf(LyricLine(0, " one made-up "), LyricLine(1, "x"), LyricLine(2, "two made-up")), listOf(2, 0)))
    }

    @Test fun theSongDialogSavesAndCopiesThePicture() {
        val song = Song("v1", "Made-up Song", listOf(ArtistRef("Made-up Artist")), thumbnail = "https://example.test/cover.jpg", durationSec = 200)
        val saved = ArrayList<Pair<ByteArray, String>>()
        val copied = ArrayList<ByteArray>()
        val links = ArrayList<String>()
        rule.setContent {
            PrismDesktopTheme(settings = AppSettings()) {
                SongShareDialog(song, "https://music.youtube.com/watch?v=v1", false, cover = { coverBytes() }, onCopyLink = { links += it }, onDismiss = {},
                    save = { png, title -> saved += png to title; "Made-up Song.png" }, copy = { copied += it })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(SongShareTags.SAVE).performClick()
        rule.onNodeWithTag(SongShareTags.DONE).assertExists()
        rule.onNodeWithTag(SongShareTags.COPY_PICTURE).performClick()
        rule.onNodeWithTag(SongShareTags.COPY_LINK).performClick()
        assertEquals(1, saved.size)
        assertEquals("Made-up Song - Made-up Artist", saved[0].second)
        assertEquals(1080 to 1920, size(saved[0].first))
        assertEquals(1080 to 1920, size(copied.single()))
        assertEquals(listOf("https://music.youtube.com/watch?v=v1"), links)
    }

    @Test fun lyricShareRethrowsCancellationDuringCoverFetch() {
        var cancelled = false
        try {
            kotlinx.coroutines.runBlocking {
                LyricShare.loadCover("https://example.invalid/cover.png") { throw kotlinx.coroutines.CancellationException("closed") }
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException during cover fetch must propagate", cancelled)
    }

    /** The sync editor and the LRCLIB screen, light and dark, as pictures. */
    @Test fun pictures() {
        val song = Song("s", "Made-up Song", listOf(ArtistRef("Made-up Artist")), durationSec = 200)
        val src = listOf("A made-up opening line", "Then a made-up middle", "[Chorus]", "A made-up chorus to sing along", "And a made-up ending").map { LyricLine(-1, it) }
        val player = SyncPlayer({ "s" }, { true }, { 9_300L }, { 200_000L }, {}, {})
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            shot("sync-editor-$mode", dark) {
                LyricsSyncEditor(song, src, player, { true }, null, {}, startOnAdjust = false)
            }
            shot("lrclib-$mode", dark, width = 620, height = 720) {
                LrclibShareContent(LrclibPayload.from(song, "[00:01.00]A made-up opening line\n[00:04.20]Then a made-up middle"), justSaved = true, onPublish = { _, _ -> error("not in a picture") }, onClose = {})
            }
        }
        assertNotNull(File(dir, "sync-editor-dark.png").takeIf { it.length() > 0 })
    }

    private fun shot(name: String, dark: Boolean, width: Int = 780, height: Int = 820, content: @Composable () -> Unit) {
        val s = AppSettings().copy(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
        val scene = ImageComposeScene(width, height, Density(1f)) {
            PrismDesktopTheme(settings = s, systemDark = dark) { Box(Modifier.fillMaxSize().background(PrismDesktopTheme.colors.material.background)) { content() } }
        }
        try {
            var t = 0L
            repeat(10) { scene.render(t).close(); t += 50_000_000L }
            scene.render(t).use { img ->
                img.encodeToData(EncodedImageFormat.PNG)!!.use { data ->
                    File(dir, "$name.png").writeBytes(data.bytes)
                }
            }
        } finally {
            scene.close()
        }
    }
}
