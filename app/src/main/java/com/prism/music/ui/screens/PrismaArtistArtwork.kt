package com.prism.music.ui.screens

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.prism.music.ui.collectionArtworkMotion
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.prism.music.ui.theme.boxBlur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Original aspect ratio, plus a continuous mirror. No changes to Prism's Now Playing artwork. */
internal data class PrismaArtistArt(val bitmap: ImageBitmap, val originalHeight: Int, val originalWidth: Int, val byteCount: Int, val darkTop: Boolean)
private val artistCache = object : LruCache<String, PrismaArtistArt>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: PrismaArtistArt): Int = value.byteCount
}

@Composable
internal fun rememberPrismaArtistArt(url: String?, ratio: Float, resizing: Boolean = false): PrismaArtistArt? {
    val context = LocalContext.current.applicationContext
    // Key the state as well as its coroutine: another artist cannot briefly inherit this artist's processed bitmap.
    return key(url, if (resizing) 0f else ratio) {
        val cacheKey = "$ratio:$url"
        val value by produceState<PrismaArtistArt?>(url?.let { artistCache.get(cacheKey) }, url, ratio) {
            val source = url ?: return@produceState
            artistCache.get(cacheKey)?.let { value = it; return@produceState }
            if (!resizing && value != null) return@produceState
            // During animated pane reflow, cancel before any decoding/crop work. The cached
            // immediate thumbnail remains the fallback until the final geometry settles.
            if (resizing) kotlinx.coroutines.delay(140)
            val loaded = withContext(Dispatchers.Default) {
                try {
                    suspend fun decode(url: String): Bitmap? {
                        val request = ImageRequest.Builder(context).data(url).size(960, 1800)
                            .scale(coil3.size.Scale.FIT).allowHardware(false).build()
                        return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
                    }
                    // Google thumbnail parameters may request a square crop. Ask only for width;
                    // keep the original URL as a fallback for providers that reject the resize.
                    val preferred = heroImageUrl(source)
                    val bitmap = decode(preferred) ?: (if (preferred != source) decode(source) else null)
                        ?: return@withContext null
                    ensureActive()
                    val art = buildArtistTransition(bitmap, ratio) { ensureActive() }
                    artistCache.put(cacheKey, art)
                    art
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            if (loaded != null || !resizing) value = loaded
        }
        value
    }
}

private fun mix(a: Int, b: Int, f: Float): Int {
    fun component(shift: Int): Int {
        val x = a ushr shift and 255; val y = b ushr shift and 255
        return (x + (y - x) * f).roundToInt().coerceIn(0,255)
    }
    return (component(24) shl 24) or (component(16) shl 16) or (component(8) shl 8) or component(0)
}

private fun buildArtistTransition(decoded: Bitmap, ratio: Float, checkpoint: () -> Unit): PrismaArtistArt {
    val scale = minOf(1f, 960f / decoded.width, 1800f / decoded.height)
    val input = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt().coerceAtLeast(1), (decoded.height * scale).roundToInt().coerceAtLeast(1), true) else decoded
    var luma = 0.0
    for (y in 0..3) for (x in 0..7) {
        val c = input.getPixel((x * (input.width - 1) / 7), (y * (input.height - 1) / 20))
        luma += ((c ushr 16 and 255) * .2126 + (c ushr 8 and 255) * .7152 + (c and 255) * .0722) / 255.0
    }
    val darkTop = luma / 32.0 < .53
    val width = input.width.coerceAtLeast(1)
    val height = (width * ratio).roundToInt().coerceAtLeast(1)
    val extension = (width * 1.1f).roundToInt().coerceAtLeast(1)
    val total = height + extension
    val combined = Bitmap.createBitmap(width, total, Bitmap.Config.ARGB_8888)
    // The shader mirrors the source at its true lower edge, without scaling or a second crop.
    val canvas = Canvas(combined)
    // Identical center-crop geometry to the immediate thumbnail; square covers remain complete.
    val original = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val zoom = maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
    val left = (width - input.width * zoom) / 2f
    val top = (height - input.height * zoom) / 2f
    Canvas(original).drawBitmap(input, null, RectF(left, top, left + input.width * zoom, top + input.height * zoom), Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.drawRect(0f, 0f, width.toFloat(), total.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(original, Shader.TileMode.CLAMP, Shader.TileMode.MIRROR)
    })
    original.recycle()
    checkpoint()
    val sw = minOf(width, 256)
    val sh = (total.toFloat() * sw / width).roundToInt().coerceAtLeast(2)
    val small = Bitmap.createScaledBitmap(combined, sw, sh, true)
    val mid = boxBlur(small, 3, (sw / 32).coerceAtLeast(2))
    val far = boxBlur(small, 3, (sw / 7).coerceAtLeast(3))
    val midFull = Bitmap.createScaledBitmap(mid, width, total, true)
    val farFull = Bitmap.createScaledBitmap(far, width, total, true)
    val sharp = IntArray(width); val m = IntArray(width); val f = IntArray(width)
    for (y in 0 until total) {
        if (y % 32 == 0) checkpoint()
        val t = y.toFloat() / height
        val a = ArtistTransitionGeometry.moderate(t)
        val b = ArtistTransitionGeometry.strong(t)
        if (a == 0f && b == 0f) continue
        combined.getPixels(sharp, 0, width, 0, y, width, 1)
        midFull.getPixels(m, 0, width, 0, y, width, 1)
        farFull.getPixels(f, 0, width, 0, y, width, 1)
        for (x in sharp.indices) sharp[x] = mix(mix(sharp[x], m[x], a), f[x], b)
        combined.setPixels(sharp, 0, width, 0, y, width, 1)
    }
    listOf(midFull, farFull, mid, far, small).distinct().filter { it !== combined }.forEach { it.recycle() }
    if (input !== decoded) input.recycle()
    return PrismaArtistArt(combined.asImageBitmap(), height, width, combined.allocationByteCount, darkTop)
}

/** Same edge-to-edge bounds for immediate thumbnail and processed hero; extension never affects measurement. */
@Composable
internal fun CollectionArtwork(art: PrismaArtistArt?, url: String?, heroHeight: Dp, background: Color,
                               modifier: Modifier = Modifier, scrollProgress: () -> Float = { 0f }) {
    val scroll = rememberUpdatedState(scrollProgress)
    val dynamicBlur = remember {
        dev.chrisbanes.haze.blur.HazeBlurStyle {
            blurRadius(com.prism.music.ui.theme.ScrollOpticsPolicy.heroBlur(scroll.value()).dp)
            noiseFactor(0f)
            colorEffects(emptyList())
            backgroundColor(Color.Transparent)
        }
    }
    val blurEnabled by remember { derivedStateOf { val v = scroll.value(); v > 0f && v < 1f } }
    val useDynamicBlur = android.os.Build.VERSION.SDK_INT >= 31 && !com.prism.music.ui.theme.LocalAppSettings.current.performanceMode

    var headerPx by remember { mutableIntStateOf(0) }
    Box(modifier.clipToBounds().background(background).onSizeChanged { headerPx = it.height }) {
        // The mirror remains decorative; only the physical hero participates in the shared transition.
        if (art != null) ComposeCanvas(Modifier.matchParentSize()) {
            val hero = heroHeight.toPx().coerceAtLeast(1f)
            val imageHeight = (art.bitmap.height.toFloat() / art.originalHeight * hero).roundToInt().coerceAtLeast(1)
            if (size.width > 0f && size.height > hero) clipRect(top = hero) {
                drawImage(art.bitmap, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), imageHeight))
            }
        }
        if (art == null && url != null) {
            // Only the clipped top of this flipped thumbnail is visible below the hero.
            // It shares the same URL/cache and disappears as soon as the processed mirror is available.
            AsyncImage(url, null, contentScale = ContentScale.Crop,
                modifier = Modifier.offset(y = heroHeight).fillMaxWidth().requiredHeight(heroHeight)
                    .graphicsLayer { scaleY = -1f }.blur(24.dp))
        }
        Box(Modifier.fillMaxWidth().height(heroHeight).collectionArtworkMotion(destination = true).clipToBounds()) {
        Box(Modifier.matchParentSize().then(if (useDynamicBlur && blurEnabled && (art != null || url != null))
            Modifier.hazeBlur(input = dev.chrisbanes.haze.HazeInput.Content, style = dynamicBlur,
                performanceMode = dev.chrisbanes.haze.HazePerformanceMode.Default) else Modifier)) {
        if (art == null && url == null) Box(Modifier.matchParentSize().background(
            Brush.verticalGradient(listOf(background, androidx.compose.ui.graphics.lerp(background, com.prism.music.ui.theme.LocalUserAccent.current, .12f), background))))
        if (art == null && url != null) {
            AsyncImage(url, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(heroHeight))
        }
        if (art != null) ComposeCanvas(Modifier.matchParentSize()) {
            if (size.width <= 0f || size.height <= 0f) return@ComposeCanvas
            val hero = heroHeight.toPx().coerceAtLeast(1f)
            val imageHeight = (art.bitmap.height.toFloat() / art.originalHeight * hero).roundToInt().coerceAtLeast(1)
            clipRect { drawImage(art.bitmap, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), imageHeight)) }
        }
        }
        // The upper gradient is part of the actual shared artwork. When Navigation Compose
        // lifts it to its shared overlay, the gradient no longer stays behind the raw image.
        ComposeCanvas(Modifier.matchParentSize()) {
            val hero = heroHeight.toPx().coerceAtLeast(1f)
            drawCollectionFade(hero, if (headerPx > 0) headerPx.toFloat() else hero * 1.30f, background, 10.dp.toPx())
        }
        }
        // The decorative extension stays in the page, with a matching continuation of the
        // gradient. Neither region double-composites the fade over the other.
        ComposeCanvas(Modifier.matchParentSize()) {
            val hero = heroHeight.toPx().coerceAtLeast(1f)
            if (size.height > hero) clipRect(top = hero) { drawCollectionFade(hero, size.height, background, 10.dp.toPx()) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCollectionFade(hero: Float, header: Float, background: Color, guard: Float) {
    val end = ArtistTransitionGeometry.fadeEnd(hero, header, guard)
    if (end <= 0f) { drawRect(background); return }
    val stops = ArtistTransitionGeometry.headerFadeStops(hero, header, guard)
    drawRect(Brush.verticalGradient(
        0f to Color.Transparent, stops.start to Color.Transparent,
        stops.title to background.copy(alpha = .35f), stops.seam to background.copy(alpha = .76f),
        stops.end to background, endY = end,
    ))
}

/** A tapped result already knows its thumbnail and title; use them while the full page loads. */
@Composable
internal fun CollectionLoadingHero(item: com.prism.music.data.model.BrowseItem?, ratio: Float?, wideCollection: Boolean = false) {
    val palette = androidx.compose.runtime.key(item?.id, item?.thumbnail) { com.prism.music.ui.components.rememberArtPalette(item?.thumbnail) }
    val background = com.prism.music.ui.components.rememberCollectionBackground(palette, com.prism.music.ui.theme.LocalIsDark.current)
    com.prism.music.ui.components.CollectionColors(palette, background) {
        BoxWithConstraints(Modifier.fillMaxSize().then(Modifier.background(background))) {
            val viewport = com.prism.music.ui.theme.LocalCollectionViewport.current
            val window = com.prism.music.ui.theme.LocalWindowLayout.current
            val tabletChrome = com.prism.music.ui.theme.LocalTabletBrowsingChrome.current
            val wideHeader = wideCollection && viewport?.let { it.large && it.widthDp >= 480f } == true && com.prism.music.ui.theme.AdaptivePlayerPolicy.tablet(window.widthDp, window.heightDp)
            if (wideHeader) {
                // Read the outer BoxWithConstraints scope before entering RowScope.
                val coverSize = com.prism.music.ui.theme.AdaptivePlayerPolicy.collectionHeader(maxWidth.value).dp
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = maxOf(64.dp, tabletChrome?.topRoom ?: 0.dp), start = 24.dp, end = 24.dp, bottom = 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.Top, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                    com.prism.music.ui.components.Artwork(item?.thumbnail, Modifier.size(coverSize).collectionArtworkMotion(destination = true), com.prism.music.ui.theme.LocalUi.current.shape(16.dp), size = 900, contentScale = ContentScale.Fit)
                    Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                        androidx.compose.material3.Text(item?.title.orEmpty(), style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
                        androidx.compose.material3.Text(item?.subtitle.orEmpty(), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                        com.prism.music.ui.components.LoadingState(Modifier.padding(16.dp))
                    }
                }
            } else {
            val side = viewport?.sideBySide == true && ratio != ArtistTransitionGeometry.ARTIST_HEIGHT_RATIO
            val immersiveRatio = ratio.takeUnless { side }
            val paneWidth = if (side) com.prism.music.ui.theme.LargePanePolicy.collectionSideWidth(maxWidth.value).dp else maxWidth
            val cinematic = ratio == ArtistTransitionGeometry.ARTIST_HEIGHT_RATIO && viewport?.large == true && com.prism.music.ui.theme.AdaptivePlayerPolicy.tablet(window.widthDp, window.heightDp)
            val hero = if (cinematic && viewport != null) com.prism.music.ui.theme.AdaptivePlayerPolicy.cinematicHeight(viewport.widthDp, viewport.heightDp).dp else if (immersiveRatio != null) viewport?.hero(immersiveRatio) ?: (maxWidth * immersiveRatio) else minOf(248.dp, (paneWidth - 48.dp).coerceAtLeast(1.dp))
            if (immersiveRatio != null) {
                val art = rememberPrismaArtistArt(item?.thumbnail, if (cinematic) hero.value / maxWidth.value.coerceAtLeast(1f) else viewport?.artRatio(immersiveRatio) ?: immersiveRatio, viewport?.large == true)
                CollectionArtwork(art, item?.thumbnail, hero, background, Modifier.fillMaxWidth().height(hero * 1.30f))
            }
            val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val body = if (immersiveRatio != null) Modifier.padding(top = hero * (if (cinematic) .78f else .80f)) else Modifier.statusBarsPadding().padding(top = if (side) statusTop + 104.dp else maxOf(64.dp, tabletChrome?.topRoom ?: 0.dp))
            Column(Modifier.width(paneWidth).then(body), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                if (immersiveRatio == null) {
                    com.prism.music.ui.components.Artwork(item?.thumbnail, Modifier.size(hero).collectionArtworkMotion(destination = true), com.prism.music.ui.theme.LocalUi.current.shape(16.dp), size = 900, contentScale = ContentScale.Fit)
                    if (side) Spacer(Modifier.height(20.dp))
                }
                if (item != null) androidx.compose.material3.Text(item.title, modifier = Modifier.padding(horizontal = 20.dp), style = androidx.compose.material3.MaterialTheme.typography.headlineMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (item != null) androidx.compose.material3.Text(item.subtitle, modifier = Modifier.padding(8.dp), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                com.prism.music.ui.components.LoadingState(Modifier.padding(16.dp))
            }
            }
        }
    }
}
