@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.prism.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.ui.components.Artwork
import com.prism.music.ui.player.SungLine
import com.prism.music.ui.player.rememberLyricsLook
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.ui.theme.PrismIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import com.prism.music.ui.components.framesWhileShown
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.alpha

/**
 * Now playing (TV): full screen, the cover on the left and the song on the right: title, artist, progress, then the
 * transport row (shuffle, previous, play/pause, next, repeat) and the row under it (lyrics, queue, video, like, more).
 * Focus opens on play/pause; Up/Down move between the two rows; Back returns where it was opened from.
 */
@Composable
fun TvNowPlayingScreen(
    now: TvNow,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onVideo: () -> Unit,
    onLike: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color? = null,
    /** Seeks by this many ms: the progress line takes focus and ← → move along it (1.8.3, D29). Null: only a line. */
    onSeek: ((Long) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().testTag(TAG_PLAYER)) {
        TvMeshBackdrop(now.art)
        // Reddit (1.8.1): a two-line title with every row could run past a TV's foot, with large text or a TV that draws
        // bigger than most. The cover keeps to the room there is; the column's gaps give way, then the column itself.
        Row(Modifier.fillMaxSize().padding(TvSafe), verticalAlignment = Alignment.CenterVertically) {
            Artwork(now.art, Modifier.sizeIn(maxWidth = 340.dp, maxHeight = 340.dp).aspectRatio(1f), shape = RoundedCornerShape(18.dp), size = 1080)
            Spacer(Modifier.width(52.dp))
            TvFitColumn(Modifier.weight(1f).fillMaxHeight()) {
                Text(now.title, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold), color = scheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TvFitGap(6.dp)
                Text(now.artist, style = MaterialTheme.typography.headlineSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now.album != null) Text(now.album, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvFitGap(32.dp)
                // Up from the controls lands on it; ← → seek, OK pauses; Down goes back to the controls. A live
                // stream has nothing to seek in: a plain line.
                if (onSeek != null && now.total.isNotEmpty()) TvSeekLine(
                    now, onSeek, onPlayPause,
                    // The line's ring needs room around it: drawn that much wider, so the bar lines up with the title.
                    Modifier.testTag("$TAG_PLAYER/progress").layout { m, c ->
                        val extra = 12.dp.roundToPx()
                        val w = c.maxWidth + 2 * extra
                        val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                        layout(c.maxWidth, p.height) { p.place(-extra, 0) }
                    },
                ) else TvProgress(now.fraction, now.played, now.total, Modifier.testTag("$TAG_PLAYER/progress"))
                TvFitGap(20.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvIconButton(PrismIcons.Shuffle, tr(R.string.shuffle), onShuffle, Modifier.tvItem("$TAG_PLAYER/shuffle"), on = now.shuffle)
                    TvIconButton(PrismIcons.Previous, tr(R.string.previous_song), onPrevious, Modifier.tvItem("$TAG_PLAYER/previous"))
                    TvIconButton(
                        if (now.playing) PrismIcons.Pause else PrismIcons.Play, tr(if (now.playing) R.string.widget_pause else R.string.widget_play),
                        onPlayPause, Modifier.tvItem("$TAG_PLAYER/playpause", entry = true), big = true,
                    )
                    TvIconButton(PrismIcons.Next, tr(R.string.next_song), onNext, Modifier.tvItem("$TAG_PLAYER/next"))
                    TvIconButton(
                        PrismIcons.Repeat, tr(when (now.repeat) { 1 -> R.string.repeat_one; 2 -> R.string.repeat_all; else -> R.string.repeat_off }),
                        onRepeat, Modifier.tvItem("$TAG_PLAYER/repeat"), on = now.repeat != 0,
                    )
                }
                TvFitGap(20.dp)
                // Down from the controls lands on this row's first button, every time (as the design's path).
                val rowStart = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                Row(Modifier.layoutId(TV_FIT_WIDE).focusProperties { onEnter = { if (byDpad()) rowStart.requestFocus() } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (now.hasLyrics) TvButton(tr(R.string.lyrics), onLyrics, Modifier.focusRequester(rowStart).tvItem("$TAG_PLAYER/lyrics"), icon = PrismIcons.Lyrics)
                    TvButton(tr(R.string.queue), onQueue, (if (now.hasLyrics) Modifier else Modifier.focusRequester(rowStart)).tvItem("$TAG_PLAYER/queue"), icon = PrismIcons.Queue)
                    if (now.hasVideo) TvButton(tr(R.string.video), onVideo, Modifier.tvItem("$TAG_PLAYER/video"), icon = PrismIcons.Video)
                    TvIconButton(if (now.liked) PrismIcons.HeartFilled else PrismIcons.Heart, tr(if (now.liked) R.string.liked else R.string.widget_like), onLike, Modifier.tvItem("$TAG_PLAYER/like"), on = now.liked)
                    TvIconButton(PrismIcons.More, tr(R.string.more), onMore, Modifier.tvItem("$TAG_PLAYER/more"))
                }
                if (now.next != null) {
                    TvFitGap(28.dp)
                    Text(tr(R.string.tv_up_next_line, now.next), Modifier.testTag("$TAG_PLAYER/upnext"), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Now playing (TV), the Modern layout (Settings → Player → Player layout), in two halves. Left: the cover with the
 * title and artist under it (like and more beside them), the progress, the transport row, and a small bar (lyrics,
 * video, queue). Right: [side], the lyrics, the queue or the stats. Focus opens on play/pause; Right from the controls
 * reaches the right half.
 */
@Composable
fun TvModernPlayerScreen(
    now: TvNow,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    onVideo: () -> Unit,
    onLike: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color? = null,
    /** Seeks by this many ms: the progress line takes focus and ← → move along it (1.8.3, D29). Null: only a line. */
    onSeek: ((Long) -> Unit)? = null,
    /** The right half: lyrics and the queue. Null: the controls sit alone in the middle. */
    side: (@Composable () -> Unit)? = null,
    /** What's showing beside the player (its button in the bar is lit). */
    sideTab: TvSideTab? = null,
    /** The quality label under the bar (as the phone's): OK shows or hides the stats. Null: no label. */
    onQuality: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().testTag(TAG_PLAYER)) {
        TvDriftingBackdrop(now.art)
        Row(Modifier.fillMaxSize().padding(TvSafe), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            val left = if (side != null) Modifier.weight(LEFT_SHARE) else Modifier.width(380.dp)
            // Every part keeps its size whatever has focus: the cover takes the height the rest leaves, and the bar sits at
            // the foot with a clear gap above it.
            Column(left.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Artwork(
                        now.art, Modifier.sizeIn(maxWidth = MAX_COVER, maxHeight = MAX_COVER).fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true),
                        shape = RoundedCornerShape(18.dp), size = 1080,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TvIconButton(if (now.liked) PrismIcons.HeartFilled else PrismIcons.Heart, tr(if (now.liked) R.string.liked else R.string.widget_like), onLike, Modifier.size(SMALL_BUTTON).tvItem("$TAG_PLAYER/like"), on = now.liked)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // A long title scrolls, as on the phone.
                        Text(now.title, Modifier.basicMarquee(), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = scheme.onBackground, maxLines = 1)
                        Text(now.artist, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TvIconButton(PrismIcons.More, tr(R.string.more), onMore, Modifier.size(SMALL_BUTTON).tvItem("$TAG_PLAYER/more"))
                }
                Spacer(Modifier.height(10.dp))
                // Up from the controls lands on it; ← → seek, OK pauses; Down goes back to the controls. A live
                // stream has nothing to seek in: a plain line.
                if (onSeek != null && now.total.isNotEmpty()) TvStyledSeekLine(
                    now, onSeek, onPlayPause,
                    // The line's ring needs room around it: drawn that much wider, so the bar lines up with the title.
                    Modifier.testTag("$TAG_PLAYER/progress").layout { m, c ->
                        val extra = 12.dp.roundToPx()
                        val w = c.maxWidth + 2 * extra
                        val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                        layout(c.maxWidth, p.height) { p.place(-extra, 0) }
                    },
                ) else TvProgress(now.fraction, now.played, now.total, Modifier.testTag("$TAG_PLAYER/progress"))
                // The times, with Best part (or the quality) between them, as on the phone.
                if (onSeek != null && now.total.isNotEmpty()) TvTimesRow(now, statsOpen = sideTab == TvSideTab.STATS, onQuality)
                Spacer(Modifier.height(CONTROLS_GAP))
                // Shuffle, previous, play/pause, next, repeat.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    TvIconButton(PrismIcons.Shuffle, tr(R.string.shuffle), onShuffle, Modifier.size(SMALL_BUTTON).tvItem("$TAG_PLAYER/shuffle"), on = now.shuffle)
                    TvIconButton(PrismIcons.Previous, tr(R.string.previous_song), onPrevious, Modifier.tvItem("$TAG_PLAYER/previous"))
                    TvIconButton(
                        if (now.playing) PrismIcons.Pause else PrismIcons.Play, tr(if (now.playing) R.string.widget_pause else R.string.widget_play),
                        onPlayPause, Modifier.size(PLAY_BUTTON).tvItem("$TAG_PLAYER/playpause", entry = true), big = true,
                    )
                    TvIconButton(PrismIcons.Next, tr(R.string.next_song), onNext, Modifier.tvItem("$TAG_PLAYER/next"))
                    TvIconButton(
                        PrismIcons.Repeat, tr(when (now.repeat) { 1 -> R.string.repeat_one; 2 -> R.string.repeat_all; else -> R.string.repeat_off }),
                        onRepeat, Modifier.size(SMALL_BUTTON).tvItem("$TAG_PLAYER/repeat"), on = now.repeat != 0,
                    )
                }
                Spacer(Modifier.height(BAR_GAP))
                // Lyrics, Video, Queue. Down from the controls lands on the bar's first button, every time.
                val rowStart = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                Row(
                    Modifier.background(TvGlassFill, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp)
                        .focusProperties { onEnter = { if (byDpad()) rowStart.requestFocus() } }.focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (now.hasLyrics) TvBarButton(PrismIcons.Lyrics, tr(R.string.lyrics), sideTab == TvSideTab.LYRICS, onLyrics, Modifier.focusRequester(rowStart).tvItem("$TAG_PLAYER/lyrics"))
                    // Dimmed when the song has no music video.
                    TvBarButton(PrismIcons.Video, tr(R.string.video), false, onVideo, (if (now.hasLyrics) Modifier else Modifier.focusRequester(rowStart)).tvItem("$TAG_PLAYER/video"), enabled = now.hasVideo)
                    TvBarButton(PrismIcons.Queue, tr(R.string.queue), sideTab == TvSideTab.UP_NEXT, onQueue, Modifier.tvItem("$TAG_PLAYER/queue"))
                }
            }
            if (side != null) {
                Spacer(Modifier.width(40.dp))
                Box(Modifier.weight(1f - LEFT_SHARE).fillMaxHeight()) { side() }
            }
        }
    }
}

// The Modern layout's measures (change these to adjust it).
/** The left half's share of the player's width. */
private const val LEFT_SHARE = 0.44f
/** The cover's largest size (it takes the room the rest leaves, up to this). */
private val MAX_COVER = 300.dp
/** The times right under the bar's focus ring (which hugs the line), never inside it. */
private val TIMES_LIFT = 2.dp
/** The finger room trimmed from above and below the phone's bar line (it keeps 11 dp each side). */
private val BAR_TRIM = 9.dp
/** The room between the times row and the playback buttons. */
private val CONTROLS_GAP = 14.dp
/** The room between the playback buttons and the bar under them. */
private val BAR_GAP = 28.dp
private val PLAY_BUTTON = 64.dp
private val SMALL_BUTTON = 44.dp

/**
 * A button in the player's bottom bar (the phone's): lit on a soft disc when [on], with a short line of the theme's light
 * under it; dimmed when not [enabled]. [badge]: a small mark on it (Repeat one's "1").
 */
@Composable
private fun TvBarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    on: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val mark by androidx.compose.animation.core.animateFloatAsState(if (on && enabled) 1f else 0f, label = "barMark")
    val light = tvLight()
    // Dimmed through the icon's own color, not a layer over the button (a layer clips the button's focus growth and ring).
    val ink = scheme.onSurface.copy(alpha = when { !enabled -> 0.3f; on -> 1f; else -> 0.75f })
    Box(Modifier.size(width = 64.dp, height = 60.dp), contentAlignment = Alignment.Center) {
        androidx.tv.material3.IconButton(
            onClick = onClick,
            modifier = modifier.size(48.dp),
            scale = androidx.tv.material3.IconButtonDefaults.scale(focusedScale = 1.08f),
            colors = androidx.tv.material3.IconButtonDefaults.colors(
                containerColor = if (on && enabled) Color.White.copy(alpha = 0.16f) else Color.Transparent,
                contentColor = ink,
                focusedContainerColor = scheme.onSurface, focusedContentColor = scheme.surface,
            ),
            border = androidx.tv.material3.IconButtonDefaults.border(focusedBorder = tvFocusBorder(CircleShape, TV_RING_THIN)),
        ) {
            androidx.tv.material3.Icon(icon, label, Modifier.size(24.dp))
        }
        if (badge != null) Text(badge, Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 2.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurface)
        if (mark > 0f) Box(
            Modifier.align(Alignment.BottomCenter).size(width = 18.dp * mark, height = 3.dp).background(light, CircleShape),
        )
    }
}

/**
 * The player's background as the phone draws it: the cover's color mesh, drifting and breathing slowly at the phone's
 * Background speed (brought from the phone with its look); still at speed 0 or with Reduce motion. Only the finished
 * picture moves (a transform a frame), so the TV's GPU isn't asked to draw the mesh again.
 */
@Composable
private fun TvDriftingBackdrop(art: String?) {
    val s = LocalAppSettings.current
    val move = com.prism.music.ui.player.meshDrift(s.meshSpeed).takeUnless { s.reduceMotion }
    val drift = androidx.compose.runtime.remember { com.prism.music.ui.player.DriftPhase() }
    if (move != null) androidx.compose.runtime.LaunchedEffect(move.loopMs) {
        try {
            while (true) androidx.compose.animation.core.withInfiniteAnimationFrameNanos { drift.advance(it, move.loopMs) }
        } finally { drift.hold() }
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val m = move ?: return@graphicsLayer
                val t = drift.value
                val sc = m.scale + 0.04f * kotlin.math.sin(t * 2)
                scaleX = sc; scaleY = sc
                translationX = size.width * m.reachX * kotlin.math.cos(t)
                translationY = size.height * m.reachY * kotlin.math.sin(t)
            },
        ) { TvMeshBackdrop(art) }
    }
}

/**
 * The progress bar as the phone draws it (its style, color, thickness and knob, brought from the phone with its look),
 * with the TV's remote keys: focused, ← → seek and OK pauses, ringed in the split light.
 */
@Composable
private fun TvStyledSeekLine(now: TvNow, onSeek: (Long) -> Unit, onPlayPause: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring = tvRing()
    Box(
        modifier
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val repeats = e.nativeKeyEvent.repeatCount
                val step = tvSeekStep(repeats)
                when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionLeft -> { if (step) onSeek(-tvSeekStepMs(repeats)); true }
                    androidx.compose.ui.input.key.Key.DirectionRight -> { if (step) onSeek(tvSeekStepMs(repeats)); true }
                    androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter -> { if (repeats == 0) onPlayPause(); true }
                    else -> false
                }
            }
            .focusable(interactionSource = interaction)
            .then(if (focused) Modifier.border(TV_RING_THIN, ring, TvShapes.card) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) { TvPhoneBar(now) }
}

/** The phone's progress bar for [now], drawn from the phone's settings. */
@Composable
private fun TvPhoneBar(now: TvNow) {
    val c = com.prism.music.ui.theme.LocalContainer.current
    val settings = LocalAppSettings.current
    val scheme = MaterialTheme.colorScheme
    val style = settings.scrubberStyle
    val song by c.player.currentSong.collectAsState()
    val fill = com.prism.music.ui.player.scrubberFill(settings.scrubberColor, song?.let { com.prism.music.data.PlaylistCovers.artOf(it) })
    // Waveform: the song's outline once it's been scanned, a calm one till then (as on the phone).
    val waveStamp by c.waves.stamp.collectAsState()
    val scanned by androidx.compose.runtime.produceState<FloatArray?>(null, style, song?.id, waveStamp) {
        val id = song?.id
        value = if (style != com.prism.music.data.prefs.ScrubberStyle.WAVE || id == null) null
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.waves.get(id) }
    }
    val wave = com.prism.music.ui.player.waveformFor(style, scanned)
    val waved = wave != null
    val thick = if (waved) 1f else settings.scrubberThickness
    val knob = when (settings.scrubberThumb) {
        com.prism.music.data.prefs.ScrubberThumb.AUTO ->
            if (style == com.prism.music.data.prefs.ScrubberStyle.THUMB || style == com.prism.music.data.prefs.ScrubberStyle.RIBBONS) com.prism.music.data.prefs.ScrubberThumb.DOT
            else com.prism.music.data.prefs.ScrubberThumb.NONE
        else -> settings.scrubberThumb
    }
    // Ribbons drift while the song plays (still with Reduce motion), as on the phone.
    val ribbonPhase = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val ribbons = style == com.prism.music.data.prefs.ScrubberStyle.RIBBONS && !waved
    if (ribbons && now.playing && !settings.reduceMotion) {
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        androidx.compose.runtime.LaunchedEffect(lifecycle) { lifecycle.framesWhileShown { ribbonPhase.floatValue += it } }
    }
    val height = if (waved) 22.dp else com.prism.music.ui.player.barHeights(style, thick).first
    Column(Modifier.fillMaxWidth()) {
        com.prism.music.ui.player.ThinSlider(
            value = now.fraction, onValueChange = {},
            // The phone's bar keeps room above and below its line for a finger; a remote needs none, so the focus ring
            // hugs the line (the room is trimmed off what's laid out, not drawn over).
            modifier = Modifier.layout { m, c ->
                val p = m.measure(c)
                val trim = BAR_TRIM.roundToPx().coerceAtMost(p.height / 2)
                layout(p.width, p.height - 2 * trim) { p.place(0, -trim) }
            },
            idleHeight = height, activeHeight = height,
            thumb = knob != com.prism.music.data.prefs.ScrubberThumb.NONE, thumbShape = knob,
            spectrum = true, fill = fill, wave = wave,
            ribbons = if (ribbons) ({ ribbonPhase.floatValue }) else null,
        )
    }
}

/**
 * Under the bar: the time played and the length or time left (as the phone shows them), and between them "Best part"
 * while the song's best part is ahead (OK jumps to it), else the stream's quality ("Opus 135 kbps": OK shows the stats).
 */
@Composable
private fun TvTimesRow(now: TvNow, statsOpen: Boolean, onQuality: (() -> Unit)?) {
    val c = com.prism.music.ui.theme.LocalContainer.current
    val settings = LocalAppSettings.current
    val scheme = MaterialTheme.colorScheme
    val song by c.player.currentSong.collectAsState()
    val times = settings.player.times
    val elapsed = times == com.prism.music.data.prefs.PlayerTimes.BOTH || times == com.prism.music.data.prefs.PlayerTimes.ELAPSED
    val left = times == com.prism.music.data.prefs.PlayerTimes.BOTH || times == com.prism.music.data.prefs.PlayerTimes.LEFT
    val total = c.player.duration.takeIf { it > 0 } ?: ((song?.durationSec ?: 0) * 1000L)
    val rest = "−" + tvTime(total - c.player.position)
    Box(Modifier.fillMaxWidth().offset(y = TIMES_LIFT)) {
        Row(Modifier.fillMaxWidth().align(Alignment.Center), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val ink = scheme.onSurfaceVariant
            if (elapsed) Text(now.played, style = MaterialTheme.typography.labelLarge, color = ink) else Spacer(Modifier.width(1.dp))
            if (left) Text(if (settings.showTrackLength) now.total else rest, style = MaterialTheme.typography.labelLarge, color = ink)
        }
        Box(Modifier.align(Alignment.Center)) {
            if (!TvBestPartChip() && settings.showQuality && onQuality != null) {
                val stats by c.nerdStats.collectAsState()
                val text = com.prism.music.ui.player.qualityText(stats)
                if (text.isNotBlank()) TvPlayerChip(text, null, lit = false, selected = statsOpen, onClick = onQuality, modifier = Modifier.tvItem("$TAG_PLAYER/quality"))
            }
        }
    }
}

/**
 * "Best part" while the song's best part is still ahead (the phone's window: its first 30 s, or 15 s from when it became
 * known, never past 45 s): a glass tag ringed in the split light; OK jumps there. False (nothing drawn) otherwise.
 */
@Composable
private fun TvBestPartChip(): Boolean {
    val c = com.prism.music.ui.theme.LocalContainer.current
    val pc = c.player
    val settings = LocalAppSettings.current
    val song by pc.currentSong.collectAsState()
    val best by c.bestParts.current.collectAsState()
    val part = best?.takeIf { it.songId == song?.id }
    val start = part?.startMs ?: return false
    if (!settings.bestPartButton || pc.lyricPosition >= start || pc.lyricPosition >= com.prism.music.ui.player.BestPartButton.LATEST_MS) return false
    val shift = pc.lyricShift.collectAsState()
    val position = com.prism.music.ui.player.rememberPositionState(fast = false)
    val known = part.knownAtMs
    val shows by androidx.compose.runtime.remember(start, known) {
        androidx.compose.runtime.derivedStateOf { com.prism.music.ui.player.BestPartButton.shows(position.value + shift.value, start, known) }
    }
    if (!shows) return false
    TvPlayerChip(
        tr(if (part.mine) R.string.your_best_part else R.string.best_part), if (part.mine) PrismIcons.FlameFilled else PrismIcons.Flame,
        lit = true, selected = false, onClick = { pc.seekToLyric(start) }, modifier = Modifier.tvItem("$TAG_PLAYER/bestpart"),
    )
    return true
}

/**
 * A small tag under the bar (Best part, the quality): quiet text at rest, [lit] ringed in the split light, [selected] on
 * a soft fill; focused, white with the ring, as every focused thing on the TV.
 */
@Composable
private fun TvPlayerChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    lit: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring = tvRing()
    val ink = when { focused -> scheme.surface; lit || selected -> scheme.onSurface; else -> scheme.onSurfaceVariant }
    val fill = when { focused -> scheme.onSurface; selected -> Color.White.copy(alpha = 0.14f); lit -> Color.White.copy(alpha = 0.08f); else -> Color.Transparent }
    Row(
        modifier
            .background(fill, CircleShape)
            .then(if (focused || lit) Modifier.border(if (focused) TV_RING_THIN else 1.dp, ring, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            androidx.tv.material3.Icon(icon, null, Modifier.size(14.dp), tint = ink)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = ink, maxLines = 1)
    }
}

/** Which list is beside the player. */
enum class TvSideTab { LYRICS, UP_NEXT, STATS }

/**
 * The player's right half: the lyrics, the queue or the stats (picked with the bar's buttons and ⋯), and [footer] under
 * them (the next song), left out while the queue shows, which lists it already.
 */
@Composable
fun TvPlayerSide(
    tab: TvSideTab,
    lyrics: @Composable () -> Unit,
    queue: @Composable () -> Unit,
    stats: @Composable () -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                TvSideTab.LYRICS -> lyrics()
                TvSideTab.UP_NEXT -> queue()
                TvSideTab.STATS -> stats()
            }
        }
        if (footer != null && tab != TvSideTab.UP_NEXT) footer()
    }
}

/** A gap in a [TvFitColumn]: this high when there's room, less when there isn't. */
@Composable
private fun TvFitGap(height: androidx.compose.ui.unit.Dp) = Spacer(Modifier.height(height).layoutId(TV_FIT_GAP))

private const val TV_FIT_GAP = "gap"

/** A row of buttons in a [TvFitColumn]: it keeps its whole width, and the column is drawn smaller for it if it must be. */
private const val TV_FIT_WIDE = "wide"

/** How far a [TvFitColumn]'s gaps may close (a share of their height), before the column itself is drawn smaller. */
private const val TV_FIT_MIN_GAP = 0.35f

/**
 * A column centered in the height it's given, its parts at their own heights. Short of room, its gaps ([TvFitGap]) close
 * first; if that's not enough, the whole column is drawn smaller to fit (and for a row of buttons too wide for it,
 * [TV_FIT_WIDE], whose last ones would be squeezed off). So nothing runs off the screen or into the next part, at any TV
 * size or text size, and with room to spare it's a plain column.
 */
@Composable
private fun TvFitColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val widest = measurables.filter { it.layoutId == TV_FIT_WIDE }.maxOfOrNull { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) } ?: 0
        val narrowed = if (widest > width) width.toFloat() / widest else 1f
        val room = constraints.maxHeight
        val inner = (width / narrowed).toInt()
        val parts = measurables.map { m -> (m.layoutId == TV_FIT_GAP) to m.measure(androidx.compose.ui.unit.Constraints(maxWidth = inner)) }
        val solid = parts.filterNot { it.first }.sumOf { it.second.height }
        val gaps = parts.filter { it.first }.sumOf { it.second.height }
        val fit = tvFit(solid, gaps, (room / narrowed).toInt())
        val scale = fit.scale * narrowed
        layout(width, room) {
            var y = (room - (solid + gaps * fit.gaps) * scale) / 2f
            for ((gap, p) in parts) {
                if (gap) { y += p.height * fit.gaps * scale; continue }
                if (scale >= 1f) p.placeRelative(0, y.toInt())
                else p.placeRelativeWithLayer(0, y.toInt()) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                }
                y += p.height * scale
            }
        }
    }
}

/** How a [TvFitColumn] fits: its gaps at this share of their height, and the whole at this scale. */
internal data class TvFit(val gaps: Float, val scale: Float)

/** [solid] parts and [gaps] (px) into [room]: gaps close down to [TV_FIT_MIN_GAP] first, then the whole shrinks. */
internal fun tvFit(solid: Int, gaps: Int, room: Int): TvFit {
    if (solid + gaps <= room) return TvFit(1f, 1f)
    val share = if (gaps > 0) ((room - solid).toFloat() / gaps).coerceAtLeast(TV_FIT_MIN_GAP) else 1f
    if (share >= 1f || solid + gaps * share <= room) return TvFit(share.coerceAtMost(1f), 1f)
    return TvFit(share, room / (solid + gaps * share))
}

/**
 * The queue (TV): a panel over the player's right side, the playing song first, the rest under "Up next". Focus
 * opens on the next song; OK plays it, holding OK opens its menu (play next, remove); Back or Left closes the panel.
 */
@Composable
fun BoxScope.TvQueuePanel(source: String?, songs: List<TvSong>, current: Int, onSong: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color.Transparent, scheme.background.copy(alpha = 0.85f)))))
    Column(
        modifier.align(Alignment.CenterEnd).fillMaxHeight().width(460.dp).tvGlass(TvShapes.panelStart, TvPanelOverPage).padding(vertical = 27.dp, horizontal = 24.dp).testTag(TAG_QUEUE),
    ) {
        Text(tr(R.string.up_next), style = MaterialTheme.typography.headlineSmall, color = scheme.onSurface)
        if (source != null) Text(tr(R.string.tv_playing_from, source), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        // Opens at the playing song, so the next one (focus's place) is drawn however far down the queue it is.
        val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = current.coerceIn(0, (songs.size - 1).coerceAtLeast(0)))
        LazyColumn(Modifier.rememberedFocus(), state = list, contentPadding = PaddingValues(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(songs) { i, s ->
                TvSongRow(
                    s.title, s.artist, s.length, { onSong(i) },
                    // The next song; on the last song, that one (focus is never left behind the panel).
                    modifier = Modifier.tvItem("$TAG_QUEUE/$i", entry = i == (current + 1).coerceAtMost(songs.lastIndex)),
                    art = s.art, playing = i == current,
                )
            }
        }
    }
}

// The music video (its controls, the seek line, the queue over it): TvVideo.kt.

/**
 * Sing (TV): karaoke night. The lyrics screen with the voice taken out: the song's key under the title and a
 * "Vocals out" mark; the lyrics as large as they go. Only on TVs fast enough (Sing's speed check), else it says so.
 */
@Composable
fun TvSingScreen(now: TvNow, lyrics: TvLyrics, clock: State<Long>, key: String, modifier: Modifier = Modifier, accent: Color? = null) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize()) {
        TvLyricsScreen(now, lyrics, clock, accent = accent)
        Row(Modifier.align(Alignment.TopEnd).padding(TvSafe), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvChip(tr(R.string.tv_vocals_out), PrismIcons.Mic, scheme.primary, scheme.onPrimary)
            TvChip(tr(R.string.tv_key_line, key), null, scheme.surfaceVariant, scheme.onSurface)
        }
    }
}

/** A small rounded label (not focusable): "Vocals out", "Key: +2". */
@Composable
fun TvChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, fill: Color, ink: Color) {
    Row(Modifier.background(fill, RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { androidx.tv.material3.Icon(icon, null, Modifier.size(18.dp), tint = ink); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

/** One action in a side panel (the player's ⋯). */
data class TvAction(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val onClick: () -> Unit)

/**
 * A panel of actions over the right side of a screen (the player's ⋯: go to the album, the artist, Sing…). Focus
 * opens on the first; Back or Left closes it (the caller's BackHandler).
 */
@Composable
fun BoxScope.TvActionPanel(title: String, actions: List<TvAction>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color.Transparent, scheme.background.copy(alpha = 0.85f)))))
    Column(
        modifier.align(Alignment.CenterEnd).fillMaxHeight().width(400.dp).tvGlass(TvShapes.panelStart, TvPanelOverPage).padding(vertical = 27.dp, horizontal = 24.dp).testTag(TAG_ACTIONS),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        // A list that scrolls: a choice can be long (Settings' 32 languages), and every one must be reachable.
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
            itemsIndexed(actions) { i, a -> TvButton(a.label, a.onClick, Modifier.fillMaxWidth().tvItem("$TAG_ACTIONS/$i", entry = i == 0), icon = a.icon) }
        }
    }
}

const val TAG_ACTIONS = "tv_actions"
const val TAG_PLAYER = "tv_player"
const val TAG_LYRICS = "tv_lyrics"
const val TAG_QUEUE = "tv_queue"
const val TAG_VIDEO = "tv_video"
