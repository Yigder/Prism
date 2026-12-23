package com.prism.music.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.prism.music.R
import com.prism.music.data.local.LocalLossless
import com.prism.music.data.local.LocalQuality
import com.prism.music.data.local.OwnFiles
import com.prism.music.data.prefs.PlayerBackground
import com.prism.music.data.stream.CachedFormat
import com.prism.music.playback.NerdStats
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.theme.rememberHaptics
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import kotlin.math.abs
import kotlin.math.roundToInt

/** Whether the rendered backdrop directly behind the player scrubber/badge is bright enough for dark/black icons. */
val LocalPlayerBackdropBright = compositionLocalOf { false }

/**
 * Observes only the quality-relevant fields of [NerdStats] so periodic 1 Hz buffer/bandwidth updates
 * do not recompose the Now Playing scrubber or quality badge.
 */
@Composable
fun rememberQualityNerdStats(): NerdStats {
    val c = com.prism.music.ui.theme.LocalContainer.current
    val initial = c.nerdStats.value
    val stats by remember(c) {
        c.nerdStats.map {
            NerdStats(
                source = it.source,
                itag = it.itag,
                codec = it.codec,
                streamBitrateKbps = it.streamBitrateKbps,
            )
        }.distinctUntilChanged()
    }.collectAsState(
        initial = NerdStats(
            source = initial.source,
            itag = initial.itag,
            codec = initial.codec,
            streamBitrateKbps = initial.streamBitrateKbps,
        ),
    )
    return stats
}

private val DarkInkColor = Color(0xFF111111)
private const val BRIGHT_LUMINANCE_THRESHOLD = 0.34
private val SOURCE_CODEC_REGEX = Regex("\\b(MP3|AAC|Opus|Ogg|Vorbis|M4A|WMA)\\b", RegexOption.IGNORE_CASE)
private val SOURCE_KBPS_REGEX = Regex("(\\d+)\\s*kbps", RegexOption.IGNORE_CASE)

/**
 * Resolves the single high-quality local tier ([LocalQuality.ATMOS] or [LocalQuality.LOSSLESS]) to display
 * as a standalone borderless logo when only one of the two is available for the current song.
 * Returns null when both exist (the two-dot swipeable pager is shown instead) or when neither is active.
 */
fun singleQualityFor(
    qualities: LocalLossless.SongQualities,
    active: LocalQuality?,
    videoMode: Boolean,
    skipping: Boolean = false,
): LocalQuality? {
    if (videoMode || skipping || qualities.hasBothAtmosAndLossless) return null
    return when {
        active == LocalQuality.ATMOS -> LocalQuality.ATMOS
        active == LocalQuality.LOSSLESS -> LocalQuality.LOSSLESS
        active == null && qualities.atmos != null && qualities.lossless == null -> LocalQuality.ATMOS
        active == null && qualities.lossless != null && qualities.atmos == null -> LocalQuality.LOSSLESS
        else -> null
    }
}

/** Label text beside the Lossless wave logo: `"Hi-Res Lossless"` for 24-bit+ lossless, `"Lossless"` for 16-bit. */
fun losslessBadgeText(hiRes: Boolean): String = if (hiRes) "Hi-Res Lossless" else "Lossless"

/**
 * Minimalist quality badge info for lossy playback — both YouTube Music streams/cache/downloads
 * (`isLocal = false`, broadcast waves icon) and local lossy files like MP3/AAC/Ogg (`isLocal = true`,
 * vertical waveform bars icon). Always ordered **Codec first, Bitrate second**.
 */
data class LossyQualityBadge(
    val isLocal: Boolean,
    val codec: String,
    val bitrateKbps: Int,
) {
    val bitrateText: String? get() = bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" }
    val displayText: String get() = listOfNotNull(codec.takeIf { it.isNotBlank() }, bitrateText).joinToString(" · ")
}

private fun normalizeLossyCodec(raw: String): String = when (raw.lowercase()) {
    "opus" -> "Opus"
    "vorbis" -> "Vorbis"
    "ogg" -> "Ogg"
    "mp3" -> "MP3"
    "aac" -> "AAC"
    "m4a" -> "AAC"
    else -> raw
}

/**
 * Resolves the minimalist lossy badge (YT stream or local MP3/AAC/Ogg) when Atmos / Lossless logos
 * are not active. Always places Codec first and Bitrate next (e.g. `Opus · 256 kbps`, `MP3 · 320 kbps`).
 */
fun lossyBadgeFor(
    stats: NerdStats,
    qualities: LocalLossless.SongQualities,
    active: LocalQuality?,
    videoMode: Boolean,
    skipping: Boolean = false,
    showStreamQuality: Boolean = true,
): LossyQualityBadge? {
    if (videoMode || skipping || !showStreamQuality) return null
    if (qualities.hasBothAtmosAndLossless || singleQualityFor(qualities, active, videoMode, skipping) != null) return null
    val src = stats.source
    val isLocal = active == LocalQuality.LOSSY ||
        src.startsWith(OwnFiles.SOURCE) ||
        src.startsWith("On this phone") ||
        src.startsWith("Your file")
    val codec = stats.codec.takeIf { it.isNotBlank() }?.let(::codecName)?.takeIf { it != "—" }
        ?: (if (isLocal) qualities.lossy?.format?.takeIf { it.isNotBlank() } else null)
        ?: SOURCE_CODEC_REGEX.find(src)?.groupValues?.getOrNull(1)?.let(::normalizeLossyCodec)
        ?: stats.itag.takeIf { it > 0 }?.let { CachedFormat.codecOf(it) }
        ?: ""
    val bitrate = stats.streamBitrateKbps.takeIf { it > 0 }
        ?: (if (isLocal) qualities.lossy?.bitrateKbps?.takeIf { it > 0 } else null)
        ?: SOURCE_KBPS_REGEX.find(src)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        ?: 0
    if (codec.isBlank() && bitrate <= 0) return null
    return LossyQualityBadge(isLocal = isLocal, codec = codec, bitrateKbps = bitrate)
}

/**
 * Estimates whether the rendered player backdrop behind the scrubber and quality badge is bright,
 * factoring in the active [PlayerBackground], artwork bitmap pixels in the lower-center zone,
 * scrim darkening, and blackout veil.
 */
@Composable
fun rememberBackdropIsBright(
    playerBg: PlayerBackground,
    blurImage: ImageBitmap?,
    sharpImage: ImageBitmap?,
    mesh: ArtworkMesh?,
    coverGradient: CoverGradient?,
    backdropShow: Float,
    gradientDepth: Float,
    fullBlur: Float,
    canvasBehind: Boolean,
    videoBehind: Boolean,
): Boolean = remember(
    playerBg, blurImage, sharpImage, mesh, coverGradient,
    backdropShow, gradientDepth, fullBlur >= 0.5f, canvasBehind, videoBehind,
) {
    if (fullBlur >= 0.5f || canvasBehind || videoBehind) return@remember false
    when (playerBg) {
        PlayerBackground.WHITE -> true
        PlayerBackground.BLACK, PlayerBackground.THEME, PlayerBackground.FOLLOW_PHONE -> false
        PlayerBackground.BLUR, PlayerBackground.REFLECT_BLUR -> {
            val img = (if (playerBg == PlayerBackground.BLUR) sharpImage else null) ?: blurImage ?: return@remember false
            val scrim = 1.3f - 0.95f * backdropShow.coerceAtLeast(0f)
            val scrimAlpha = (0.56f * scrim).coerceIn(0f, 0.90f)
            val blackout = backdropBlackout(backdropShow)
            val combinedBlack = 1f - (1f - scrimAlpha) * (1f - blackout)
            sampleRegionLuminance(img, combinedBlack) >= BRIGHT_LUMINANCE_THRESHOLD
        }
        PlayerBackground.MESH -> {
            val img = mesh?.image ?: return@remember false
            sampleRegionLuminance(img, darkOverlayAlpha = 0.30f) >= BRIGHT_LUMINANCE_THRESHOLD
        }
        PlayerBackground.GRADIENT, PlayerBackground.ONE_COLOR -> {
            val g = coverGradient ?: return@remember false
            val base = if (playerBg == PlayerBackground.ONE_COLOR) g.lead else g.second
            val scale = (1f - gradientDepth.coerceIn(0f, 1f) * 0.65f).coerceIn(0.2f, 1f)
            val r = (((base shr 16) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
            val gr = (((base shr 8) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
            val b = ((base and 0xFF) * scale).roundToInt().coerceIn(0, 255)
            val argb = (0xFF shl 24) or (r shl 16) or (gr shl 8) or b
            ColorUtils.calculateLuminance(argb) >= BRIGHT_LUMINANCE_THRESHOLD
        }
        PlayerBackground.APPEARANCE -> false
    }
}

private fun sampleRegionLuminance(image: ImageBitmap, darkOverlayAlpha: Float): Double = runCatching {
    val bmp = image.asAndroidBitmap()
    val w = bmp.width
    val h = bmp.height
    if (w < 1 || h < 1) return@runCatching 0.0
    val keep = (1f - darkOverlayAlpha.coerceIn(0f, 1f))
    var totalLum = 0.0
    var count = 0
    for (yi in 0..3) {
        val y = ((0.62f + yi * 0.08f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        for (xi in 0..5) {
            val x = ((0.18f + xi * 0.128f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
            val p = bmp.getPixel(x, y)
            val r = (((p shr 16) and 0xFF) * keep).roundToInt().coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) * keep).roundToInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * keep).roundToInt().coerceIn(0, 255)
            totalLum += ColorUtils.calculateLuminance((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
            count++
        }
    }
    if (count > 0) totalLum / count else 0.0
}.getOrDefault(0.0)

/**
 * Renders the compact bare Dolby Atmos, 16-bit Lossless, or 24-bit Hi-Res Lossless logo with zero bars,
 * borders, pills, or backgrounds — matching Apple Music's clean typography directly on the backdrop.
 */
@Composable
private fun QualityLogoContent(
    quality: LocalQuality,
    hiResLossless: Boolean,
    useDarkIcons: Boolean,
    alpha: Float,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val inkColor = if (useDarkIcons) DarkInkColor else Color.White
    when (quality) {
        LocalQuality.ATMOS -> {
            Icon(
                painter = painterResource(
                    if (useDarkIcons) R.drawable.ic_dolby_atmos_logo_dark else R.drawable.ic_dolby_atmos_logo,
                ),
                contentDescription = "Dolby Atmos",
                tint = Color.Unspecified,
                modifier = modifier
                    .graphicsLayer { this.alpha = alpha }
                    .size(
                        width = if (compact) 76.dp else 86.dp,
                        height = if (compact) 10.9.dp else 12.3.dp,
                    ),
            )
        }
        LocalQuality.LOSSLESS -> {
            Row(
                modifier = modifier,
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(
                        if (useDarkIcons) R.drawable.ic_lossless_logo_dark else R.drawable.ic_lossless_logo,
                    ),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier
                        .graphicsLayer { this.alpha = alpha }
                        .size(
                            width = if (compact) 14.5.dp else 16.5.dp,
                            height = if (compact) 8.7.dp else 9.9.dp,
                        ),
                )
                Spacer(Modifier.width(if (compact) 4.dp else 4.5.dp))
                Text(
                    text = losslessBadgeText(hiResLossless),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = if (compact) 10.5.sp else 11.5.sp,
                        lineHeight = if (compact) 13.sp else 14.sp,
                    ),
                    color = inkColor.copy(alpha = alpha),
                    maxLines = 1,
                )
            }
        }
        LocalQuality.LOSSY -> Unit
    }
}

/**
 * Compact minimalist borderless badge for YouTube Music streams (`((•)) Opus · 256 kbps`)
 * and local lossy files (`|||ı|| MP3 · 320 kbps`). Always Codec first, Bitrate next.
 */
@Composable
fun LossyQualityBadgeView(
    badge: LossyQualityBadge,
    selected: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val brightBackdrop = LocalPlayerBackdropBright.current
    val useDarkIcons = brightBackdrop && !PlayerInk.light
    val inkColor = if (useDarkIcons) DarkInkColor else Color.White
    val primaryAlpha = if (selected) 1f else 0.90f
    val secondaryAlpha = if (selected) 0.85f else 0.68f
    val dotAlpha = if (selected) 0.65f else 0.48f
    val textStyle = MaterialTheme.typography.bodySmall.copy(
        fontSize = if (compact) 10.5.sp else 11.5.sp,
        lineHeight = if (compact) 13.sp else 14.sp,
    )
    val iconSize = if (compact) 12.dp else 13.5.dp
    val tag = if (badge.isLocal) "lossyQualityBadge/local" else "lossyQualityBadge/stream"

    Row(
        modifier
            .testTag(tag)
            .semantics {
                contentDescription = badge.displayText
                role = Role.Button
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge.isLocal) {
            Icon(
                painter = painterResource(R.drawable.ic_local_audio_wave),
                contentDescription = null,
                tint = inkColor.copy(alpha = primaryAlpha),
                modifier = Modifier.size(iconSize),
            )
        } else {
            Icon(
                imageVector = PrismIcons.Radio,
                contentDescription = null,
                tint = inkColor.copy(alpha = primaryAlpha),
                modifier = Modifier.size(iconSize),
            )
        }
        Spacer(Modifier.width(if (compact) 4.dp else 5.dp))
        if (badge.codec.isNotBlank()) {
            Text(
                text = badge.codec,
                style = textStyle,
                color = inkColor.copy(alpha = primaryAlpha),
                maxLines = 1,
            )
        }
        badge.bitrateText?.let { kbps ->
            if (badge.codec.isNotBlank()) {
                Text(
                    text = "  ·  ",
                    style = textStyle,
                    color = inkColor.copy(alpha = dotAlpha),
                    maxLines = 1,
                )
            }
            Text(
                text = kbps,
                style = textStyle.copy(fontFeatureSettings = "tnum"),
                color = inkColor.copy(alpha = secondaryAlpha),
                maxLines = 1,
            )
        }
    }
}

/**
 * Minimalist borderless quality bar right beneath the seek bar:
 * - When BOTH Dolby Atmos and Lossless files exist: shows a swipeable & tappable horizontal pager
 *   displaying the active logo (`Dolby Atmos` / `Lossless` for 16-bit / `Hi-Res Lossless` for 24-bit)
 *   with two clean dots (`• •`) centered underneath. Long-pressing opens Stats for Nerds.
 * - When ONLY ONE quality file (Atmos or Lossless/Hi-Res Lossless) exists: shows ONLY the standalone
 *   logo with NO dots and NO bars/borders around it. Tapping opens Stats for Nerds.
 * - Otherwise (YouTube stream or local MP3/AAC/Ogg when Stream quality is enabled): shows a sleek
 *   borderless icon + `Codec · Bitrate` badge (broadcast waves for YT streams, waveform bars for local lossy).
 * - Automatically adds breathing space when the "Best part" chip is active under the seek bar.
 */
@Composable
fun LocalQualityBar(
    songKey: String,
    qualities: LocalLossless.SongQualities,
    active: LocalQuality?,
    switching: Boolean,
    videoMode: Boolean,
    skipping: Boolean = false,
    statsSelected: Boolean = false,
    compact: Boolean = false,
    stats: NerdStats = NerdStats(),
    showStreamQuality: Boolean = true,
    bestPartVisible: Boolean = false,
    modifier: Modifier = Modifier,
    onSelect: (LocalQuality) -> Unit,
    onOpenStats: () -> Unit,
) {
    val showPager = qualities.hasBothAtmosAndLossless && !videoMode && !skipping
    val singleQuality = singleQualityFor(qualities, active, videoMode, skipping)
    val lossyBadge = if (!showPager && singleQuality == null) {
        lossyBadgeFor(stats, qualities, active, videoMode, skipping, showStreamQuality)
    } else null
    val visible = showPager || singleQuality != null || lossyBadge != null
    val hiResLossless = qualities.lossless?.isHiResLossless == true
    val preferred = com.prism.music.ui.theme.LocalContainer.current.localLossless.preferredQuality.value
    val effectiveActive = active ?: preferred
    val lift by animateDpAsState(
        targetValue = when {
            bestPartVisible -> if (compact) (-4).dp else (-6).dp
            showPager -> if (compact) 5.dp else 6.dp
            else -> if (compact) 6.dp else 7.dp
        },
        animationSpec = tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "qualityBarLift",
    )
    val bottomClearance = if (compact) 4.dp else 8.dp

    Box(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                if (p.height == 0) {
                    layout(p.width, 0) {}
                } else {
                    val liftPx = lift.roundToPx()
                    val h = (p.height - liftPx).coerceAtLeast(0)
                    layout(p.width, h) { p.placeRelative(0, -liftPx) }
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = expandVertically(tween(240), expandFrom = Alignment.Top, clip = false) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(200), shrinkTowards = Alignment.Top, clip = false) + fadeOut(tween(140)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = bottomClearance),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    showPager -> {
                        key(songKey) {
                            LocalQualityPager(
                                active = effectiveActive,
                                hiResLossless = hiResLossless,
                                switching = switching,
                                compact = compact,
                                onSelect = onSelect,
                                onOpenStats = onOpenStats,
                            )
                        }
                    }
                    singleQuality != null -> {
                        SingleQualityBadge(
                            quality = singleQuality,
                            hiResLossless = hiResLossless,
                            selected = statsSelected,
                            compact = compact,
                            onClick = onOpenStats,
                        )
                    }
                    lossyBadge != null -> {
                        LossyQualityBadgeView(
                            badge = lossyBadge,
                            selected = statsSelected,
                            compact = compact,
                            onClick = onOpenStats,
                        )
                    }
                }
            }
        }
    }
}

/** Standalone bare Dolby Atmos, 16-bit Lossless, or 24-bit Hi-Res Lossless logo with no dots or bars. */
@Composable
fun SingleQualityBadge(
    quality: LocalQuality,
    hiResLossless: Boolean = false,
    selected: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (quality != LocalQuality.ATMOS && quality != LocalQuality.LOSSLESS) return
    val brightBackdrop = LocalPlayerBackdropBright.current
    val useDarkIcons = brightBackdrop && !PlayerInk.light
    val alpha = if (selected) 1f else 0.92f
    val label = if (quality == LocalQuality.ATMOS) "Dolby Atmos" else losslessBadgeText(hiResLossless)
    val tag = when {
        quality == LocalQuality.ATMOS -> "singleQualityBadge/atmos"
        hiResLossless -> "singleQualityBadge/hiresLossless"
        else -> "singleQualityBadge/lossless"
    }

    Box(
        modifier
            .testTag(tag)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        QualityLogoContent(
            quality = quality,
            hiResLossless = hiResLossless,
            useDarkIcons = useDarkIcons,
            alpha = alpha,
            compact = compact,
        )
    }
}

/**
 * Swipeable and tappable 2-page quality switcher (Dolby Atmos ↔ Lossless / Hi-Res Lossless)
 * with two minimal pagination dots directly underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LocalQualityPager(
    active: LocalQuality?,
    hiResLossless: Boolean,
    switching: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onSelect: (LocalQuality) -> Unit,
    onOpenStats: () -> Unit = {},
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val brightBackdrop = LocalPlayerBackdropBright.current
    // When PlayerInk.light is true (White player background), .inked() inverts white drawables/dots to crisp black.
    val useDarkIcons = brightBackdrop && !PlayerInk.light
    val inkColor = if (useDarkIcons) DarkInkColor else Color.White

    val targetPage = if (active == LocalQuality.LOSSLESS) 1 else 0
    val pagerState = rememberPagerState(initialPage = targetPage, pageCount = { 2 })
    val latestActive by rememberUpdatedState(active)
    val latestOnSelect by rememberUpdatedState(onSelect)
    var syncingProgrammatically by remember { mutableStateOf(false) }

    // Keep pager aligned when the active quality changes externally (e.g. initial load or fallback).
    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage && !pagerState.isScrollInProgress) {
            syncingProgrammatically = true
            try {
                pagerState.animateScrollToPage(targetPage)
            } finally {
                syncingProgrammatically = false
            }
        }
    }

    // Fire quality switch when the user finishes swiping to the other page.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (settled, scrolling) ->
                if (!scrolling && !syncingProgrammatically) {
                    val settledQuality = if (settled == 0) LocalQuality.ATMOS else LocalQuality.LOSSLESS
                    if (latestActive != settledQuality) {
                        haptics.tick()
                        latestOnSelect(settledQuality)
                    }
                }
            }
    }

    fun selectPage(page: Int) {
        if (switching) return
        val nextQuality = if (page == 0) LocalQuality.ATMOS else LocalQuality.LOSSLESS
        if (latestActive == nextQuality && pagerState.currentPage == page) return
        haptics.tick()
        latestOnSelect(nextQuality)
        scope.launch {
            syncingProgrammatically = true
            try {
                pagerState.animateScrollToPage(page)
            } finally {
                syncingProgrammatically = false
            }
        }
    }

    val logoAlpha = if (switching) 0.65f else 0.96f

    Column(
        modifier = modifier.testTag("localQualityToggle"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !switching,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .width(if (compact) 184.dp else 210.dp)
                .height(if (compact) 18.dp else 20.dp),
        ) { page ->
            val pageQuality = if (page == 0) LocalQuality.ATMOS else LocalQuality.LOSSLESS
            val pageOffset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
            val pageAlpha = logoAlpha * (1f - 0.55f * pageOffset)
            val pageScale = 1f - 0.06f * pageOffset
            val pageLabel = if (page == 0) "Dolby Atmos" else losslessBadgeText(hiResLossless)

            Box(
                Modifier
                    .fillMaxSize()
                    .testTag(if (page == 0) "qualityToggle/atmos" else "qualityToggle/lossless")
                    .semantics {
                        contentDescription = pageLabel
                        role = Role.Tab
                        selected = pagerState.currentPage == page
                    }
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !switching,
                        onClick = { selectPage(1 - page) },
                        onLongClick = {
                            haptics.tick()
                            onOpenStats()
                        },
                    )
                    .graphicsLayer {
                        scaleX = pageScale
                        scaleY = pageScale
                    },
                contentAlignment = Alignment.Center,
            ) {
                QualityLogoContent(
                    quality = pageQuality,
                    hiResLossless = hiResLossless,
                    useDarkIcons = useDarkIcons,
                    alpha = pageAlpha,
                    compact = compact,
                )
            }
        }

        Spacer(Modifier.height(if (compact) 2.5.dp else 3.dp))

        // Two minimal pagination dots under the logo (Atmos = left dot, Lossless / Hi-Res Lossless = right dot).
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.5.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dotSize = if (compact) 4.dp else 4.5.dp
            for (i in 0..1) {
                val dist = abs((pagerState.currentPage + pagerState.currentPageOffsetFraction) - i).coerceIn(0f, 1f)
                val dotAlpha = 0.96f - 0.58f * dist
                Box(
                    Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(inkColor.copy(alpha = dotAlpha))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = !switching,
                        ) { selectPage(i) },
                )
            }
        }
    }
}
