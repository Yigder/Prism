package com.prism.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.music.data.local.LocalQuality
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.ThemeMode
import com.prism.music.ui.player.ArtworkMesh
import com.prism.music.ui.player.ArtworkMeshBackdrop
import com.prism.music.ui.player.HeroReflection
import com.prism.music.ui.player.HeroReflectionLayer
import com.prism.music.ui.player.LocalPlayerBackdropBright
import com.prism.music.ui.player.LocalQualityPager
import com.prism.music.ui.player.buildHeroReflection
import com.prism.music.ui.player.heroBottomFadeBrush
import com.prism.music.ui.player.meshOf
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.theme.PrismTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders a real Jetpack Compose side-by-side contact sheet comparing the old 2-stop linear full-bleed fade
 * against the new blurred vertical reflection + eased S-curve fade, alongside the updated minimalist
 * Dolby Atmos and 24-bit Hi-Res Lossless pager (with the lighter app bodySmall font).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w1560dp-h860dp-xxhdpi")
class HeroReflectionPreviewTest {
    @get:Rule val compose = createComposeRule()

    private fun loadCoverBitmap(): Bitmap {
        val customPath = System.getProperty("preview.cover")
        if (!customPath.isNullOrBlank()) {
            val f = File(customPath)
            if (f.exists()) {
                val full = BitmapFactory.decodeFile(f.absolutePath)
                if (full != null) {
                    if (full.height > full.width * 1.4f) {
                        // Crop strictly the crisp, unfaded album art band below the status bar and above the old fade.
                        val topOffset = (full.height * 0.062f).toInt()
                        val bottomLimit = (full.height * 0.390f).toInt()
                        val cropSide = minOf(full.width, (bottomLimit - topOffset).coerceAtLeast(64))
                        return Bitmap.createBitmap(full, 0, topOffset, cropSide, cropSide)
                    }
                    return full
                }
            }
        }
        // Fallback synthetic high-contrast cover (red stripe + black/white bars, similar to Duality) for CI runs.
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint()
        p.color = 0xFF101010.toInt()
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        p.color = 0xFFE5E5E5.toInt()
        for (y in 0 until size step 14) c.drawRect(size * 0.16f, y.toFloat(), size.toFloat(), (y + 6).toFloat(), p)
        p.color = 0xFFE61919.toInt()
        c.drawRect(0f, 0f, size * 0.16f, size.toFloat(), p)
        return bmp
    }

    @Composable
    private fun PlayerMock(
        label: String,
        cover: ImageBitmap,
        blurBackdrop: ImageBitmap,
        reflection: HeroReflection?,
        useReflection: Boolean,
        activeQuality: LocalQuality,
        hiResLossless: Boolean,
    ) {
        val heroHeight = 385.dp
        val beforeFade = 0.24f
        val afterFade = 0.32f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Box(
                Modifier
                    .width(356.dp)
                    .height(750.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                    .background(Color(0xFF0A090B)),
            ) {
                com.prism.music.ui.player.FullArtworkBlurBackdrop(blurBackdrop, Modifier.fillMaxSize())
                if (useReflection) {
                    HeroReflectionLayer(
                        reflection = reflection,
                        heroHeight = heroHeight,
                        heroFade = afterFade,
                        fit = false,
                        alpha = { 1f },
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val brush = if (useReflection) {
                                heroBottomFadeBrush(size.height * (1f - afterFade), size.height)
                            } else {
                                Brush.verticalGradient(
                                    listOf(Color.Black, Color.Transparent),
                                    startY = size.height * (1f - beforeFade),
                                    endY = size.height,
                                )
                            }
                            drawRect(brush, blendMode = BlendMode.DstIn)
                        },
                ) {
                    Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }

                // Player controls positioned like NowPlayingScreen (title right below full-bleed cover)
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Ocean Drive", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text("Duke Dumont", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.68f))
                        }
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                            Icon(PrismIcons.Heart, null, Modifier.size(19.dp), tint = Color.White)
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                            Icon(PrismIcons.More, null, Modifier.size(19.dp), tint = Color.White)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "We're running all the red lights down  ›",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    // Seek bar + timestamps
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(0.42f).height(5.dp).background(Color(0xFFCFA75D)))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1:28", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                        Text("-1:57", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                    }
                    Spacer(Modifier.height(6.dp))
                    LocalQualityPager(
                        active = activeQuality,
                        hiResLossless = hiResLossless,
                        switching = false,
                        onSelect = {},
                    )
                    Spacer(Modifier.height(14.dp))
                    // Transport row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(PrismIcons.Shuffle, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                        Icon(PrismIcons.Previous, null, Modifier.size(32.dp), tint = Color.White)
                        Box(Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)), contentAlignment = Alignment.Center) {
                            Icon(PrismIcons.Pause, null, Modifier.size(28.dp), tint = Color.White)
                        }
                        Icon(PrismIcons.Next, null, Modifier.size(32.dp), tint = Color.White)
                        Icon(PrismIcons.Repeat, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                    }
                    Spacer(Modifier.height(18.dp))
                    // Bottom action capsule
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf(PrismIcons.Lyrics, PrismIcons.Queue, PrismIcons.Heart).forEach {
                            Icon(it, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.72f))
                        }
                    }
                }
            }
        }
    }

    @Test fun rendersBeforeAndAfterHeroReflection() {
        val coverBmp = loadCoverBitmap()
        val small = Bitmap.createScaledBitmap(coverBmp, 160, 160, true)
        val blurBackdrop = com.prism.music.ui.theme.boxBlur(Bitmap.createScaledBitmap(coverBmp, 128, 128, true), 3, 12).asImageBitmap()
        val reflection = buildHeroReflection(small)
        assertNotNull(reflection)
        val coverImg = coverBmp.asImageBitmap()
        val settings = AppSettings(themeMode = ThemeMode.DARK, reduceMotion = true)

        compose.setContent {
            CompositionLocalProvider(
                LocalAppSettings provides settings,
                LocalPlayerBackdropBright provides false,
            ) {
                PrismTheme(settings, artworkColor = null) {
                    Row(
                        Modifier
                            .testTag("previewSheet")
                            .background(Color(0xFF141418))
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        PlayerMock("Before (Linear Fade)", coverImg, blurBackdrop, reflection, useReflection = false, activeQuality = LocalQuality.ATMOS, hiResLossless = false)
                        PlayerMock("After (Reflection + Atmos)", coverImg, blurBackdrop, reflection, useReflection = true, activeQuality = LocalQuality.ATMOS, hiResLossless = false)
                        PlayerMock("After (Reflection + Hi-Res Font)", coverImg, blurBackdrop, reflection, useReflection = true, activeQuality = LocalQuality.LOSSLESS, hiResLossless = true)
                    }
                }
            }
        }

        val rendered = compose.onNodeWithTag("previewSheet").captureToImage().asAndroidBitmap()
        assertTrue(rendered.width > 1000 && rendered.height > 600)
        val outDir = File("build/player-previews").apply { mkdirs() }
        val outFile = File(outDir, "hero-reflection-preview.png")
        outFile.outputStream().use { rendered.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val copyTo = System.getProperty("preview.out")
        if (!copyTo.isNullOrBlank()) {
            File(copyTo).parentFile?.mkdirs()
            outFile.copyTo(File(copyTo), overwrite = true)
        }
    }

    @Test fun reflectBlurPresetBehaviorAndPreview() {
        val bg = com.prism.music.data.prefs.PlayerBackground.REFLECT_BLUR
        assertTrue(bg in com.prism.music.data.prefs.PlayerBackground.entries)
        assertTrue(bg.resolve(phoneDark = true) == bg && bg.resolve(phoneDark = false) == bg)
        assertTrue(bg.label == "Reflect blur")
        val perf = AppSettings(
            performanceMode = true,
            player = com.prism.music.data.prefs.PlayerPrefs(background = bg),
        ).effective()
        assertTrue(perf.player.background == com.prism.music.data.prefs.PlayerBackground.MESH)

        val settingsOut = System.getProperty("preview.settings.out") ?: return
        val coverBmp = loadCoverBitmap()
        val small = Bitmap.createScaledBitmap(coverBmp, 160, 160, true)
        val blurBackdrop = com.prism.music.ui.theme.boxBlur(Bitmap.createScaledBitmap(coverBmp, 128, 128, true), 3, 12).asImageBitmap()
        val reflection = buildHeroReflection(small)!!
        val coverImg = coverBmp.asImageBitmap()
        val mesh = meshOf(Bitmap.createScaledBitmap(coverBmp, 128, 128, true), "duality".hashCode())!!
        val bakedMesh = com.prism.music.ui.player.bakeMeshBlur(mesh, 260, 390, 180, 48f, 1f)
        val settings = AppSettings(
            themeMode = ThemeMode.DARK,
            reduceMotion = true,
            player = com.prism.music.data.prefs.PlayerPrefs(background = bg),
        )

        compose.setContent {
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    Column(
                        Modifier
                            .testTag("settingsPreview")
                            .width(412.dp)
                            .background(Color(0xFF101014))
                            .padding(20.dp),
                    ) {
                        Text(
                            "Settings  ›  Player  ›  Background",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                        Text(
                            "Background",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(
                                Triple("Color mesh", false, 0),
                                Triple("Blurred cover", false, 1),
                                Triple("Reflect blur", true, 2),
                            ).forEach { (title, selected, kind) ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(166.dp)
                                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) Color(0xFFD9B468) else Color.White.copy(alpha = 0.12f),
                                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                            )
                                            .background(Color(0xFF0A090B)),
                                    ) {
                                        when (kind) {
                                            0 -> Image(bakedMesh, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            1 -> com.prism.music.ui.player.FullArtworkBlurBackdrop(blurBackdrop, Modifier.fillMaxSize())
                                            else -> {
                                                com.prism.music.ui.player.FullArtworkBlurBackdrop(blurBackdrop, Modifier.fillMaxSize())
                                                HeroReflectionLayer(
                                                    reflection = reflection,
                                                    heroHeight = 86.dp,
                                                    heroFade = 0.42f,
                                                    fit = false,
                                                    alpha = { 1f },
                                                )
                                            }
                                        }
                                        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Bottom) {
                                            Box(Modifier.fillMaxWidth(0.72f).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
                                            Spacer(Modifier.height(4.dp))
                                            Box(Modifier.fillMaxWidth(0.46f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
                                            Spacer(Modifier.height(7.dp))
                                            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)))
                                            Spacer(Modifier.height(7.dp))
                                            Box(Modifier.size(14.dp).align(Alignment.CenterHorizontally).clip(CircleShape).background(Color.White))
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) Color(0xFFD9B468) else Color.White.copy(alpha = 0.78f),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        listOf("Show background" to "50%", "Softness" to "100%").forEach { (name, pct) ->
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(name, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                Text(pct, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.65f))
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                                Box(Modifier.fillMaxWidth(0.5f).height(4.dp).background(Color(0xFFD9B468)))
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
        }

        val rendered = compose.onNodeWithTag("settingsPreview").captureToImage().asAndroidBitmap()
        val f = File(settingsOut)
        f.parentFile?.mkdirs()
        f.outputStream().use { rendered.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun rendersBadgesAndTightLayoutPreview() {
        val outPath = System.getProperty("preview.badges.out") ?: return
        val coverBmp = loadCoverBitmap()
        val small = Bitmap.createScaledBitmap(coverBmp, 160, 160, true)
        val blurBackdrop = com.prism.music.ui.theme.boxBlur(Bitmap.createScaledBitmap(coverBmp, 128, 128, true), 3, 12).asImageBitmap()
        val reflection = buildHeroReflection(small)!!
        val coverImg = coverBmp.asImageBitmap()
        val settings = AppSettings(themeMode = ThemeMode.DARK, reduceMotion = true)

        @Composable
        fun TightPlayerMock(
            label: String,
            bestPartOn: Boolean,
            badgeContent: @Composable () -> Unit,
        ) {
            // Reclaimed ~34dp lets the cover extend further down while Title/Artist/Lyrics/Scrubber sit cleanly lower.
            val heroHeight = 420.dp
            val afterFade = 0.32f
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Box(
                    Modifier
                        .width(356.dp)
                        .height(750.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                        .background(Color(0xFF0A090B)),
                ) {
                    com.prism.music.ui.player.FullArtworkBlurBackdrop(blurBackdrop, Modifier.fillMaxSize())
                    HeroReflectionLayer(
                        reflection = reflection,
                        heroHeight = heroHeight,
                        heroFade = afterFade,
                        fit = false,
                        alpha = { 1f },
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(heroHeight)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    heroBottomFadeBrush(size.height * (1f - afterFade), size.height),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    ) {
                        Image(coverImg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }

                    // Lowered, tighter controls stack with zero phantom gap under timestamps
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ocean Drive", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text("Duke Dumont", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.68f))
                            }
                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                Icon(PrismIcons.Heart, null, Modifier.size(19.dp), tint = Color.White)
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                Icon(PrismIcons.More, null, Modifier.size(19.dp), tint = Color.White)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "We're running all the red lights down  ›",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.90f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        // Seek bar + tight timestamps + optional Best part chip
                        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(0.32f).height(5.dp).background(Color(0xFFCFA75D)))
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("0:14", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                                Text("-3:11", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                            }
                            if (bestPartOn) {
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(1.dp, com.prism.music.ui.theme.PrismTokens.spectrumRing(), CircleShape)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(PrismIcons.Flame, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(12.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Best part", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.92f))
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val p = measurable.measure(constraints)
                                    val liftPx = (if (bestPartOn) (-6).dp else 7.dp).roundToPx()
                                    val h = (p.height - liftPx).coerceAtLeast(0)
                                    layout(p.width, h) { p.placeRelative(0, -liftPx) }
                                },
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Box(Modifier.padding(bottom = 8.dp)) {
                                badgeContent()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        // Transport row
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(PrismIcons.Shuffle, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                            Icon(PrismIcons.Previous, null, Modifier.size(32.dp), tint = Color.White)
                            Box(Modifier.size(58.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)), contentAlignment = Alignment.Center) {
                                Icon(PrismIcons.Pause, null, Modifier.size(28.dp), tint = Color.White)
                            }
                            Icon(PrismIcons.Next, null, Modifier.size(32.dp), tint = Color.White)
                            Icon(PrismIcons.Repeat, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                        }
                        Spacer(Modifier.height(12.dp))
                        // Volume bar
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(PrismIcons.VolumeDown, null, Modifier.size(15.dp), tint = Color.White.copy(alpha = 0.50f))
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))) {
                                Box(Modifier.fillMaxWidth(0.55f).height(4.dp).background(Color(0xFFCFA75D)))
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(PrismIcons.VolumeUp, null, Modifier.size(15.dp), tint = Color.White.copy(alpha = 0.50f))
                        }
                        Spacer(Modifier.height(12.dp))
                        // Bottom action capsule
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(PrismIcons.Lyrics, PrismIcons.Queue, PrismIcons.Radio, PrismIcons.Heart).forEach {
                                Icon(it, null, Modifier.size(19.dp), tint = Color.White.copy(alpha = 0.72f))
                            }
                        }
                    }
                }
            }
        }

        compose.setContent {
            CompositionLocalProvider(
                LocalAppSettings provides settings,
                LocalPlayerBackdropBright provides false,
            ) {
                PrismTheme(settings, artworkColor = null) {
                    Row(
                        Modifier
                            .testTag("badgesPreviewSheet")
                            .background(Color(0xFF141418))
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TightPlayerMock("YT Stream (Opus · 256 kbps)", bestPartOn = false) {
                            com.prism.music.ui.player.LossyQualityBadgeView(
                                badge = com.prism.music.ui.player.LossyQualityBadge(isLocal = false, codec = "Opus", bitrateKbps = 256),
                                onClick = {},
                            )
                        }
                        TightPlayerMock("Local Lossy (MP3 · 320 kbps)", bestPartOn = false) {
                            com.prism.music.ui.player.LossyQualityBadgeView(
                                badge = com.prism.music.ui.player.LossyQualityBadge(isLocal = true, codec = "MP3", bitrateKbps = 320),
                                onClick = {},
                            )
                        }
                        TightPlayerMock("Compact Atmos ↔ Hi-Res", bestPartOn = false) {
                            LocalQualityPager(
                                active = LocalQuality.ATMOS,
                                hiResLossless = true,
                                switching = false,
                                onSelect = {},
                            )
                        }
                        TightPlayerMock("Best Part On + Badge Room", bestPartOn = true) {
                            LocalQualityPager(
                                active = LocalQuality.LOSSLESS,
                                hiResLossless = true,
                                switching = false,
                                onSelect = {},
                            )
                        }
                    }
                }
            }
        }

        val rendered = compose.onNodeWithTag("badgesPreviewSheet").captureToImage().asAndroidBitmap()
        val f = File(outPath)
        f.parentFile?.mkdirs()
        f.outputStream().use { rendered.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun immersiveExitPillAndTutorialBehaviorAndPreview() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("immersive_hints", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(!com.prism.music.ui.player.ImmersiveHints.hasSeenExitSwipe(ctx))
        com.prism.music.ui.player.ImmersiveHints.markExitSwipeSeen(ctx)
        assertTrue(com.prism.music.ui.player.ImmersiveHints.hasSeenExitSwipe(ctx))

        var exited = false
        var dismissed = false
        val coverBmp = loadCoverBitmap()
        val coverImg = coverBmp.asImageBitmap()
        val settings = AppSettings(themeMode = ThemeMode.DARK, reduceMotion = true)

        compose.setContent {
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    Row(
                        Modifier
                            .testTag("immersiveExitPreview")
                            .background(Color(0xFF141418))
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        listOf("First-Time Tutorial" to true, "Swiped Up Exit Button" to false).forEach { (title, tutorial) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
                                Box(
                                    Modifier
                                        .width(356.dp)
                                        .height(750.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                                        .background(Color.Black),
                                ) {
                                    Image(coverImg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    0f to Color.Black.copy(alpha = 0.28f),
                                                    0.5f to Color.Black.copy(alpha = 0.35f),
                                                    1f to Color.Black.copy(alpha = 0.80f),
                                                ),
                                            ),
                                    )
                                    Column(
                                        Modifier
                                            .align(Alignment.Center)
                                            .padding(horizontal = 28.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            "We're running all the\nred lights down",
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 24.dp, vertical = 32.dp),
                                    ) {
                                        if (tutorial) {
                                            com.prism.music.ui.player.ImmersiveExitTutorial(
                                                reduceMotion = true,
                                                onDismiss = { dismissed = true },
                                            )
                                        } else {
                                            com.prism.music.ui.player.ImmersiveExitPill(
                                                directReady = false,
                                                pullAlpha = 1f,
                                                onClick = { exited = true },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val rendered = compose.onNodeWithTag("immersiveExitPreview").captureToImage().asAndroidBitmap()
        assertTrue(rendered.width > 600 && rendered.height > 600)
        compose.onNodeWithTag("immersiveTutorialGotIt").performClick()
        compose.onNodeWithTag("immersiveExitButton").performClick()
        assertTrue(dismissed)
        assertTrue(exited)

        val outPath = System.getProperty("preview.immersive.out")
        if (!outPath.isNullOrBlank()) {
            val f = File(outPath)
            f.parentFile?.mkdirs()
            f.outputStream().use { rendered.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun canvasReflectionStaysVisibleAndSmoothFadePreview() {
        // Banner Canvas (!canvasBehind) keeps HeroReflectionLayer at full opacity instead of vanishing on canvasCover=1f.
        assertTrue(
            com.prism.music.ui.player.heroReflectionAlpha(
                heroVisible = 1f,
                canvasBehind = false,
                canvasBehindShown = 0f,
                collapsed = 0f,
                fullBlur = 0f,
                blackout = 0f,
            ) == 1f,
        )
        // Full-screen Canvas (canvasBehind=true) hides the reflection once shown, and shows it while loading.
        assertTrue(
            com.prism.music.ui.player.heroReflectionAlpha(
                heroVisible = 1f,
                canvasBehind = true,
                canvasBehindShown = 1f,
                collapsed = 0f,
                fullBlur = 0f,
                blackout = 0f,
            ) == 0f,
        )
        assertTrue(
            com.prism.music.ui.player.heroReflectionAlpha(
                heroVisible = 1f,
                canvasBehind = true,
                canvasBehindShown = 0f,
                collapsed = 0f,
                fullBlur = 0f,
                blackout = 0f,
            ) == 1f,
        )
        // Open lyrics/queue panels and blackout fade the reflection cleanly to zero.
        assertTrue(
            com.prism.music.ui.player.heroReflectionAlpha(
                heroVisible = 1f,
                canvasBehind = false,
                canvasBehindShown = 0f,
                collapsed = 0f,
                fullBlur = 1f,
                blackout = 0f,
            ) == 0f,
        )
        assertTrue(
            com.prism.music.ui.player.heroReflectionAlpha(
                heroVisible = 1f,
                canvasBehind = false,
                canvasBehindShown = 0f,
                collapsed = 0f,
                fullBlur = 0f,
                blackout = 1f,
            ) == 0f,
        )

        // Canvas bottom fade uses an 8-stop cosine S-curve matching heroBottomFadeBrush.
        val colors = com.prism.music.ui.player.CANVAS_FADE_COLORS
        val stops = com.prism.music.ui.player.CANVAS_FADE_STOPS
        assertTrue(colors.size == 8 && stops.size == 8)
        assertTrue(stops.first() == 0f && stops.last() == 1f)
        assertTrue(((colors.first() ushr 24) and 0xFF) == 0xFF && ((colors.last() ushr 24) and 0xFF) == 0x00)
        for (i in 1 until stops.size) {
            assertTrue(stops[i] > stops[i - 1])
            assertTrue(((colors[i] ushr 24) and 0xFF) < ((colors[i - 1] ushr 24) and 0xFF))
        }
        assertNotNull(com.prism.music.ui.player.bottomFadeShader(1000f, 0.32f, 0f))

        val outPath = System.getProperty("preview.canvas.out") ?: return
        val coverBmp = loadCoverBitmap()
        val small = Bitmap.createScaledBitmap(coverBmp, 160, 160, true)
        val blurBackdrop = com.prism.music.ui.theme.boxBlur(Bitmap.createScaledBitmap(coverBmp, 128, 128, true), 3, 12).asImageBitmap()
        val reflection = buildHeroReflection(small)!!
        val coverImg = coverBmp.asImageBitmap()
        val settings = AppSettings(themeMode = ThemeMode.DARK, reduceMotion = true)
        val heroHeight = 385.dp

        data class Panel(val title: String, val reflect: Boolean, val smooth: Boolean, val blackBg: Boolean)
        val panels = listOf(
            Panel("Before: Canvas ON (old linear fade)", reflect = false, smooth = false, blackBg = true),
            Panel("After: Canvas ON + Reflect blur", reflect = true, smooth = true, blackBg = false),
            Panel("After: Canvas ON + Black bg", reflect = false, smooth = true, blackBg = true),
        )

        compose.setContent {
            CompositionLocalProvider(LocalAppSettings provides settings) {
                PrismTheme(settings, artworkColor = null) {
                    Row(
                        Modifier
                            .testTag("canvasFixPreview")
                            .background(Color(0xFF141418))
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        panels.forEach { panel ->
                            val fade = if (panel.smooth) 0.32f else 0.24f
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(panel.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
                                Box(
                                    Modifier
                                        .width(356.dp)
                                        .height(750.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                                        .background(Color.Black),
                                ) {
                                    if (!panel.blackBg) {
                                        com.prism.music.ui.player.FullArtworkBlurBackdrop(blurBackdrop, Modifier.fillMaxSize())
                                    }
                                    if (panel.reflect) {
                                        HeroReflectionLayer(
                                            reflection = reflection,
                                            heroHeight = heroHeight,
                                            heroFade = fade,
                                            fit = false,
                                            alpha = {
                                                com.prism.music.ui.player.heroReflectionAlpha(
                                                    heroVisible = 1f,
                                                    canvasBehind = false,
                                                    canvasBehindShown = 0f,
                                                    collapsed = 0f,
                                                    fullBlur = 0f,
                                                    blackout = 0f,
                                                )
                                            },
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(heroHeight)
                                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                            .drawWithContent {
                                                drawContent()
                                                val brush = if (panel.smooth) {
                                                    heroBottomFadeBrush(size.height * (1f - fade), size.height)
                                                } else {
                                                    Brush.verticalGradient(
                                                        listOf(Color.Black, Color.Transparent),
                                                        startY = size.height * (1f - fade),
                                                        endY = size.height,
                                                    )
                                                }
                                                drawRect(brush, blendMode = BlendMode.DstIn)
                                            },
                                    ) {
                                        Image(coverImg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Column(
                                        Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("drivers license", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                Text("Olivia Rodrigo", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.68f))
                                            }
                                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                                Icon(PrismIcons.Heart, null, Modifier.size(19.dp), tint = Color.White)
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                                Icon(PrismIcons.More, null, Modifier.size(19.dp), tint = Color.White)
                                            }
                                        }
                                        Spacer(Modifier.height(14.dp))
                                        Text(
                                            "And I just can't imagine how you co...  ›",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.90f),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(Modifier.height(14.dp))
                                        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                                            Box(Modifier.fillMaxWidth(0.32f).height(5.dp).background(Color(0xFFA79ED3)))
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("1:09", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                                            Text("-2:54", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.58f))
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        LocalQualityPager(
                                            active = LocalQuality.ATMOS,
                                            hiResLossless = false,
                                            switching = false,
                                            onSelect = {},
                                        )
                                        Spacer(Modifier.height(14.dp))
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(PrismIcons.Shuffle, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                                            Icon(PrismIcons.Previous, null, Modifier.size(32.dp), tint = Color.White)
                                            Box(Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)), contentAlignment = Alignment.Center) {
                                                Icon(PrismIcons.Pause, null, Modifier.size(28.dp), tint = Color.White)
                                            }
                                            Icon(PrismIcons.Next, null, Modifier.size(32.dp), tint = Color.White)
                                            Icon(PrismIcons.Repeat, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.55f))
                                        }
                                        Spacer(Modifier.height(18.dp))
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                                .padding(horizontal = 24.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            listOf(PrismIcons.Lyrics, PrismIcons.Queue, PrismIcons.Heart).forEach {
                                                Icon(it, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.72f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val rendered = compose.onNodeWithTag("canvasFixPreview").captureToImage().asAndroidBitmap()
        val f = File(outPath)
        f.parentFile?.mkdirs()
        f.outputStream().use { rendered.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
