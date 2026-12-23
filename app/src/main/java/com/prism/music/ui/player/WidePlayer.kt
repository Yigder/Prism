package com.prism.music.ui.player

import com.prism.music.R
import com.prism.music.tr
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import com.prism.music.data.prefs.PlayerPart
import com.prism.music.data.prefs.shows
import com.prism.music.data.prefs.showsMenuButton
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.prism.music.data.canvas.CanvasArtwork
import com.prism.music.data.model.Song
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Routes
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalWindowLayout
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.theme.rememberHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the second pane of a wide player shows. */
enum class PlayerPane(val label: String) { LYRICS(tr(R.string.lyrics)), QUEUE(tr(R.string.up_next)), STATS(tr(R.string.stats)) }

/**
 * 1.9.2 S3: the upright player's gestures for the two-pane player's cover, made where the upright ones are
 * ([NowPlayingScreen]): the rules are not written twice. [swipe] is how far the cover follows a sideways swipe,
 * [gestures] the drags, taps and holds (video: the music video; onButtons: a tap there shows or hides its buttons).
 */
internal class CoverActions(
    val swipe: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    val seekFlash: () -> SeekFlash?,
    val gestures: (video: Boolean, onButtons: (() -> Unit)?) -> Modifier,
)

/**
 * The player on a wide window (a tablet, an unfolded foldable, a phone on its side): the cover and controls on one
 * side and lyrics, the queue or stream stats on the other, both always in view, so nothing collapses into a header.
 * A foldable half-open like a laptop (tabletop) gets the cover above the fold and the controls below it.
 */
@Composable
internal fun WidePlayerContent(
    song: Song,
    isPlaying: Boolean,
    buffering: Boolean,
    /** Read only in the scrubber (and Previous's 3 s rule), so the player isn't recomposed as the song plays. */
    position: androidx.compose.runtime.State<Long>,
    hasNext: Boolean,
    hasPrevious: Boolean,
    videoMode: Boolean,
    videoAvailable: Boolean,
    lyricsState: LyricsState,
    covered: Boolean,
    canvas: CanvasArtwork?,
    canvasSaved: Boolean,
    artRequest: ImageRequest,
    volume: PlayerVolume,
    /** Null: the second pane is closed (#891, a tablet only). */
    pane: PlayerPane?,
    onPane: (PlayerPane) -> Unit,
    dismissGesture: Modifier,
    onMore: () -> Unit,
    onArtFailed: () -> Unit = {},
    onLyricsSource: () -> Unit,
    onCollapse: () -> Unit,
    onSing: () -> Unit = {},
    onSingNeedsDownload: () -> Unit = onSing,
    /** The bottom row's buttons that open something over the player. */
    onButton: (com.prism.music.data.prefs.PlayerButton) -> Unit = {},
    /** The video's Full screen button. */
    onFullscreen: (() -> Unit)? = null,
    coverActions: CoverActions? = null,
    paneClosable: Boolean = false,
    onPaneRest: () -> Unit = { onPane(PlayerPane.LYRICS) },
    onPaneClose: () -> Unit = {},
    /** Half-open like a laptop: the lyrics stand above the fold, where the cover is otherwise. */
    tableLyrics: Boolean = false,
    onTableLyrics: (Boolean) -> Unit = {},
) {
    // #891: the tab (or Lyrics button) of the pane on show closes it.
    val tapPane = { p: PlayerPane -> if (paneClosable && p == pane) onPaneClose() else onPane(p) }
    val c = LocalContainer.current
    val pc = c.player
    val settings by c.settings.flow.collectAsState()
    val window = LocalWindowLayout.current
    val density = LocalDensity.current
    val tabletop = window.tabletop && window.hinge != null
    val lyricsLit = pane == PlayerPane.LYRICS && (!tabletop || tableLyrics)
    // Above the fold the cover is what rests there, so picking the lyrics has to ask for them.
    val openLyrics = { onPane(PlayerPane.LYRICS); onTableLyrics(true) }
    val toggleLyrics = {
        if (!tabletop) tapPane(PlayerPane.LYRICS) else if (lyricsLit) onTableLyrics(false) else openLyrics()
    }

    val pastStart by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { position.value > 3000 } }
    val deck: @Composable (short: Boolean) -> Unit = { short ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // What's on the player (1.8.0) hides parts here too.
            if (settings.shows(PlayerPart.PROGRESS)) {
                PlayheadScrubber(position, pc.shownDuration) {
                    if (!BestPartChip() && settings.showQuality) QualityLabel(Modifier.align(Alignment.Center), selected = pane == PlayerPane.STATS) {
                        if (pane == PlayerPane.STATS) onPaneRest() else onPane(PlayerPane.STATS)
                    }
                }
                Spacer(Modifier.height(2.dp))
            } else LoopChip()
            TransportRow(
                isPlaying, buffering, previousEnabled = hasPrevious || pastStart, nextEnabled = hasNext, compact = short, episode = song.isEpisode,
                skips = settings.shows(PlayerPart.PREV_NEXT),
            )
            if (!short) {
                // The volume shares its line with where the sound goes and the sleep timer, so the cover gets the room.
                Spacer(Modifier.height(4.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val outputMax = maxWidth * 0.38f
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val bar = settings.shows(PlayerPart.VOLUME)
                        if (bar) Box(Modifier.weight(1f)) { VolumeRow(volume) }
                        if (settings.showOutputDevice) Box(Modifier.padding(start = if (bar) 12.dp else 0.dp).widthIn(max = outputMax)) { OutputCaption() }
                        SleepBadge(Modifier.padding(start = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(if (short) 2.dp else 4.dp))
            if (settings.shows(PlayerPart.BUTTONS)) PlayerActionRow(
                lyricsOpen = lyricsLit, queueOpen = pane == PlayerPane.QUEUE, videoMode, videoAvailable,
                onToggleLyrics = toggleLyrics,
                onToggleQueue = { if (pane == PlayerPane.QUEUE) onPaneRest() else onPane(PlayerPane.QUEUE) },
                onVideoMode = { pc.setVideoMode(it) },
                episode = song.isEpisode,
                onButton = onButton,
            )
        }
    }

    val hinge = window.hinge
    if (tabletop && hinge != null) {
        // Half-open like a laptop: the cover (or video) stands up above the fold, everything you touch lies below it.
        val foldTop = with(density) { hinge.top.toDp() }
        val foldBottom = with(density) { hinge.bottom.toDp() }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(foldTop).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), contentAlignment = Alignment.Center) {
                when {
                    pane == PlayerPane.QUEUE -> InlineQueue(onRevealPlayer = {}, onHidePlayer = {}, modifier = Modifier.fillMaxSize(), onClose = onPaneRest, onCollapse = onCollapse)
                    pane == PlayerPane.STATS -> NerdStatsPanel(Modifier.fillMaxSize())
                    lyricsLit -> LyricsPanel(lyricsState, isPlaying && !covered, controlsOpen = true, onRevealControls = {}, onHideControls = {}, modifier = Modifier.fillMaxSize(), lyricsGround = false, onChangeSource = onLyricsSource)
                    else -> Box(Modifier.fillMaxHeight().then(dismissGesture), contentAlignment = Alignment.Center) {
                        WideCover(song, videoMode, isPlaying, covered, canvas, canvasSaved, artRequest, lyricsState = lyricsState, onOpenLyrics = openLyrics, onFullscreen = onFullscreen, actions = coverActions, onArtFailed = onArtFailed)
                    }
                }
            }
            Spacer(Modifier.height(foldBottom - foldTop))
            Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 32.dp, vertical = 8.dp)) {
                PlayerCredits(song, onMore, onCollapse)
                Spacer(Modifier.height(4.dp))
                CurrentLyricStrip(lyricsState, isPlaying && !covered, onClick = openLyrics)
                deck(true)
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
    // Closed, the tabs sit on their own line above the cover, so the pane can be brought back.
    if (pane == null) PaneTabs(null, tapPane, Modifier.align(Alignment.End).padding(top = 8.dp, end = 24.dp))
    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        // ---------------- The cover and the controls
        // A small phone on its side: a little more for this side, so the title has room beside the cover.
        val narrow = window.shortLandscape && window.widthDp < 720
        val side = if (pane == null) Modifier.widthIn(max = 640.dp).fillMaxWidth() else Modifier.weight(if (narrow) 0.54f else if (window.shortLandscape) 0.5f else 0.46f)
        BoxWithConstraints(side.fillMaxHeight().padding(horizontal = if (narrow) 16.dp else 24.dp)) {
            val short = maxHeight < 520.dp
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(if (short) 14.dp else 16.dp).then(dismissGesture)) {
                    if (com.prism.music.ui.theme.LocalAppSettings.current.player.handle) Box(
                        Modifier.align(Alignment.Center).size(38.dp, 5.dp).clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.6f)),
                    )
                }
                if (short) {
                    // A phone on its side: a cover as tall as the room over the controls, beside the title. The title keeps
                    // at least 120 dp; with less than that beside the heart and ⋯, they go on their own line under it.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val side = minOf(maxHeight, maxWidth - 12.dp - 120.dp)
                        val rest = maxWidth - 12.dp - side
                        // Very large text: two lines and the buttons under them still fit this low a row.
                        val scale = minOf(density.fontScale, ((maxHeight - 46.dp) / 52.dp).coerceAtLeast(1f))
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            WideCover(song, videoMode, isPlaying, covered, canvas, canvasSaved, artRequest, maxSide = side, lyricsState = lyricsState, onOpenLyrics = { onPane(PlayerPane.LYRICS) }, onFullscreen = onFullscreen, actions = coverActions, onArtFailed = onArtFailed)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f)) {
                                val stacked = rest < 220.dp
                                val held = if (stacked && scale < density.fontScale) androidx.compose.ui.unit.Density(density.density, scale) else density
                                androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides held) {
                                    PlayerCredits(song, onMore, onCollapse, stacked = stacked)
                                }
                            }
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        WideCover(song, videoMode, isPlaying, covered, canvas, canvasSaved, artRequest, maxSide = minOf(maxWidth, maxHeight), lyricsState = lyricsState, onOpenLyrics = { onPane(PlayerPane.LYRICS) }, onFullscreen = onFullscreen, actions = coverActions, onArtFailed = onArtFailed)
                    }
                    Spacer(Modifier.height(8.dp))
                    PlayerCredits(song, onMore, onCollapse)
                }
                Spacer(Modifier.height(4.dp))
                deck(short)
                Spacer(Modifier.height(if (short) 4.dp else 6.dp))
            }
        }

        // ---------------- Lyrics / Up next / Stats
        if (pane != null) Column(Modifier.weight(if (window.shortLandscape) 0.5f else 0.54f).fillMaxHeight().padding(start = 8.dp, end = 24.dp, top = 8.dp).testTag("sidePane")) {
            // A phone on its side: the tabs stop growing where the three still fit this narrow pane on one line.
            val tabs = if (window.shortLandscape && density.fontScale > 1.3f) androidx.compose.ui.unit.Density(density.density, 1.3f) else density
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides tabs) {
                PaneTabs(pane, tapPane, Modifier.padding(bottom = 6.dp))
            }
            Crossfade(pane, Modifier.weight(1f).fillMaxWidth(), animationSpec = tween(220), label = "pane") { p ->
                Box(Modifier.fillMaxSize().testTag("sidePane/$p")) { when (p) {
                    PlayerPane.LYRICS -> Column(Modifier.fillMaxSize()) {
                        LyricsPanel(lyricsState, isPlaying && !covered, controlsOpen = true, onRevealControls = {}, onHideControls = {}, modifier = Modifier.weight(1f).fillMaxWidth(), lyricsGround = false, onChangeSource = onLyricsSource)
                        KaraokePanel(song, Modifier.padding(bottom = 6.dp))
                        LyricsButtonsRow(song, lyricsState, onChangeSource = onLyricsSource, onNeedsDownload = onSingNeedsDownload)
                        Spacer(Modifier.height(10.dp))
                    }
                    PlayerPane.QUEUE -> InlineQueue(onRevealPlayer = {}, onHidePlayer = {}, modifier = Modifier.fillMaxSize(), onCollapse = onCollapse)
                    PlayerPane.STATS -> NerdStatsPanel(Modifier.fillMaxSize())
                } }
            }
        }
    }
    }
}

/**
 * The cover (or the canvas, or the music video) at up to [maxSide], with the listener's cover gestures ([actions]).
 * Without them (the live view): double-tap a half to seek, swipe to skip.
 */
@Composable
internal fun WideCover(
    song: Song,
    videoMode: Boolean,
    isPlaying: Boolean,
    covered: Boolean,
    canvas: CanvasArtwork?,
    canvasSaved: Boolean,
    artRequest: ImageRequest,
    maxSide: Dp = Dp.Unspecified,
    lyricsState: LyricsState? = null,
    onOpenLyrics: () -> Unit = {},
    /** The video's own buttons (1.9.2 S1): none without it, or over the other device's live view (it has no video). */
    onFullscreen: (() -> Unit)? = null,
    actions: CoverActions? = null,
    onArtFailed: () -> Unit = {},
) {
    val c = LocalContainer.current
    val pc = c.player
    // 1.9.1: the other device's cover in the live view: its gestures act there.
    val away = com.prism.music.ui.player.live.LocalAwayPlayer.current
    val settings by c.settings.flow.collectAsState()
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val swipe = remember { Animatable(0f) }
    var seekFlash by remember { mutableStateOf<SeekFlash?>(null) }
    LaunchedEffect(seekFlash?.at) { if (seekFlash != null) { delay(750); seekFlash = null } }
    var canvasCover by remember(canvas) { mutableFloatStateOf(0f) }
    val seekStep = settings.doubleTapSeekSeconds
    val shape = RoundedCornerShape(settings.player.artCorners.dp)
    val buttons = onFullscreen.takeIf { videoMode && away == null }
    // "The video's buttons wait for a tap" (#293), as in the upright player.
    val hides = buttons != null && settings.view.videoButtonsHide
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(tapped) { if (tapped) { delay(5000); tapped = false } }
    val sized = if (maxSide != Dp.Unspecified) Modifier.size(maxSide) else Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)
    val own = if (actions != null) Modifier else Modifier
            .pointerInput(seekStep, hides) {
                if (seekStep <= 0 && !hides) return@pointerInput
                val seek: (Offset) -> Unit = seek@{ at ->
                    val ahead = at.x > size.width / 2
                    if (away != null && away.now.durationMs <= 0) return@seek
                    haptics.gestureEnd()
                    val by = if (ahead) seekStep * 1000L else -seekStep * 1000L
                    if (away != null) away.seekBy(by) else pc.seekBy(by)
                    seekFlash = SeekFlash(ahead, if (seekFlash?.ahead == ahead) seekFlash!!.steps + 1 else 1, System.nanoTime(), seekStep)
                }
                val toggle: (Offset) -> Unit = { tapped = !tapped }
                detectTapGestures(onDoubleTap = seek.takeIf { seekStep > 0 }, onTap = toggle.takeIf { hides })
            }
            .pointerInput(Unit) {
                var total = 0f
                val threshold = 72.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                    onDragEnd = {
                        if (total <= -threshold) { haptics.gestureEnd(); if (away != null) away.next() else pc.next() }
                        else if (total >= threshold) { haptics.gestureEnd(); if (away != null) away.previous() else pc.previous() }
                        scope.launch { swipe.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                    },
                ) { _, d ->
                    if ((abs(total) < threshold) != (abs(total + d) < threshold)) haptics.threshold()
                    total += d
                    scope.launch { swipe.snapTo(total * 0.35f) }
                }
            }
    val followed = actions?.swipe ?: swipe
    Box(
        sized
            .offset { IntOffset(followed.value.roundToInt(), 0) }
            .testTag("wideCover")
            .then(actions?.gestures?.invoke(videoMode, if (hides) ({ tapped = !tapped }) else null) ?: own),
        contentAlignment = Alignment.Center,
    ) {
        if (videoMode) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).shadow(10.dp, shape).clip(shape).background(Color.Black).testTag("wideVideo")) {
                MusicVideoSurface(Modifier.fillMaxSize(), fill = false)
                val shown = buttons != null && (!hides || tapped)
                val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(180), label = "videoChips")
                // 1.8.9.5 (L1): "Lyrics on music videos" over the picture, above the buttons while they show; a tap shows the lyrics pane.
                if (lyricsState != null) VideoCaption(lyricsState, isPlaying && !covered, controlsShown = shown || alpha > 0f, onOpenLyrics, Modifier.align(Alignment.BottomCenter))
                if (buttons != null && (shown || alpha > 0f)) VideoButtons({ alpha }, buttons, Modifier.align(Alignment.BottomEnd), touch = 48.dp)
            }
        } else {
            Box(Modifier.fillMaxSize().shadow(10.dp, shape).clip(shape).background(Color.Black.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                if (song.isLocal || away != null && song.thumbnail == null) com.prism.music.ui.components.LocalCoverFill(song)
                else Icon(PrismIcons.Song, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(40.dp))
                AsyncImage(artRequest, null, onError = { onArtFailed() }, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - canvasCover })
                canvas?.let { clip -> CanvasPlayer(clip, canvasSaved, isPlaying, Modifier.fillMaxSize(), onCoverChanged = { canvasCover = it }, hold = covered) }
            }
        }
        (if (actions != null) actions.seekFlash() else seekFlash)?.let { f -> SeekLabel(f, Modifier.align(if (f.ahead) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 18.dp)) }
    }
}

/** Lyrics · Up next · Stats over the second pane, in the player's white-on-dark. */
@Composable
internal fun PaneTabs(pane: PlayerPane?, onPane: (PlayerPane) -> Unit, modifier: Modifier, panes: List<PlayerPane> = PlayerPane.entries) {
    val haptics = rememberHaptics()
    Row(modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f)).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(3.dp)) {
        panes.forEach { p ->
            val on = p == pane
            Box(
                Modifier.testTag("paneTab/$p").clip(RoundedCornerShape(50))
                    .background(if (on) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                    .then(if (on) Modifier.border(1.2.dp, com.prism.music.ui.theme.PrismTokens.spectrum, RoundedCornerShape(50)) else Modifier)
                    .clickable(onClickLabel = p.label) { haptics.tick(); onPane(p) }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(
                    p.label, color = Color.White.copy(alpha = if (on) 1f else 0.65f),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** Title and artist (each opens its page), like (unless the buttons row has it), and the song's menu. */
@Composable
internal fun PlayerCredits(song: Song, onMore: () -> Unit, onCollapse: () -> Unit, stacked: Boolean = false) {
    val c = LocalContainer.current
    val nav = LocalNavigator.current
    val liked by c.library.likedIds.collectAsState()
    val settings by c.settings.flow.collectAsState()
    val heart = (com.prism.music.data.prefs.PlayerButton.LIKE !in settings.player.buttons || !settings.shows(PlayerPart.BUTTONS)) && settings.shows(PlayerPart.LIKE)
    // With the ⋯ button hidden (1.8.0), a long press on the title or the artist opens the menu.
    val menuHeld: (() -> Unit)? = if (settings.shows(PlayerPart.MENU)) null else onMore
    // Scroll long titles only while playing (C25: a paused player draws nothing).
    val playing by c.player.isPlaying.collectAsState()
    val scrolls = playerTitleScrolls(open = true, covered = false, setting = settings.player.titleScroll, playing = playing)
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.testTag("playerWords")) {
            // #328: the title, artists and album of the version picked to play in its place, if any.
            @Suppress("NAME_SHADOWING") val song = com.prism.music.data.SongVersions.shownOf(song)
            if (settings.shows(PlayerPart.TITLE)) PlayerMarquee(
                song.title, MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp), Color.White, scrolls,
                Modifier.testTag("playerTitle").combinedClickable(enabled = song.album?.id != null || menuHeld != null, onLongClick = menuHeld) {
                    song.album?.id?.let { onCollapse(); nav.go(Routes.album(it)) }
                },
            )
            val linked = com.prism.music.ui.components.openableArtists(song)
            var pickArtist by remember(song.id) { mutableStateOf(false) }
            if (settings.shows(PlayerPart.ARTIST)) Box {
                PlayerMarquee(
                    // #289: each name its own link, if asked for.
                    artistLinkText(song.artistText, linked, settings.view.artistLinks) { a -> onCollapse(); nav.go(Routes.artist(a)) },
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.W500, fontSize = 17.sp, lineHeight = 22.sp),
                    Color.White.copy(alpha = 0.6f), scrolls,
                    Modifier.testTag("playerArtist").combinedClickable(enabled = linked.isNotEmpty() || menuHeld != null, onLongClick = menuHeld) {
                        if (linked.size > 1) pickArtist = true else linked.firstOrNull()?.let { onCollapse(); nav.go(Routes.artist(it)) }
                    },
                    delayMs = 5500,
                )
                DropdownMenu(pickArtist, { pickArtist = false }) {
                    linked.forEach { a ->
                        DropdownMenuItem({ Text(a.name) }, { pickArtist = false; onCollapse(); nav.go(Routes.artist(a)) }, leadingIcon = { Icon(PrismIcons.Person, null) })
                    }
                }
            }
        }
    }
    val glyphs: @Composable () -> Unit = {
        val isLiked = song.id in liked
        if (heart) {
            CircleGlyph(if (isLiked) PrismIcons.HeartFilled else PrismIcons.Heart, if (isLiked) tr(R.string.remove_from_liked) else tr(R.string.widget_like), isLiked) { c.library.toggleLike(song) }
            Spacer(Modifier.width(8.dp))
        }
        if (settings.showsMenuButton(wide = true)) CircleGlyph(PrismIcons.More, tr(R.string.song_options), onClick = onMore)
    }
    if (stacked) Column(Modifier.fillMaxWidth()) {
        words(Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) { glyphs() }
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        words(Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        glyphs()
    }
}
