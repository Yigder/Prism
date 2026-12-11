package com.prism.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.data.model.Song
import com.prism.music.playback.QueueKind
import com.prism.music.playback.QueueSource
import com.prism.music.ui.components.*
import com.prism.music.ui.collectionArtworkMotion
import com.prism.music.ui.theme.*
import dev.chrisbanes.haze.hazeSource

/** Local files use their native queue and tracks, while sharing the collection header presentation. */
@Composable
internal fun LocalCollectionDetails(
    title: String, subtitle: String, art: String?, songs: List<Song>, artist: Boolean,
    onBack: () -> Unit, locate: LocateState?, favorite: Boolean = false, onFavorite: () -> Unit = {},
    content: @Composable (header: @Composable () -> Unit, list: LazyListState, modifier: Modifier) -> Unit,
) {
    val c = LocalContainer.current
    val dark = LocalIsDark.current
    val appearance = LocalAppSettings.current
    val palette = androidx.compose.runtime.key(art) { rememberArtPalette(art) }
    val bg = rememberCollectionBackground(palette, dark)
    val viewport = LocalCollectionViewport.current
    val window = LocalWindowLayout.current
    val tabletChrome = com.prism.music.ui.theme.LocalTabletBrowsingChrome.current
    val tablet = viewport?.large == true && AdaptivePlayerPolicy.tablet(window.widthDp, window.heightDp)
    val wideAlbum = tablet && !artist && (viewport?.widthDp ?: 0f) >= 480f
    val ratio = if (artist && tablet && viewport != null) AdaptivePlayerPolicy.cinematicHeight(viewport.widthDp, viewport.heightDp) / viewport.widthDp.coerceAtLeast(1f)
        else if (artist) ArtistTransitionGeometry.ARTIST_HEIGHT_RATIO else ArtistTransitionGeometry.ALBUM_HEIGHT_RATIO
    val transition = if (wideAlbum) null else rememberPrismaArtistArt(art, ratio)
    val list = rememberLazyListState()
    val haze = dev.chrisbanes.haze.rememberHazeState()
    val sample = glassSamplesThePage(android.os.Build.VERSION.SDK_INT, appearance.liquidGlass, appearance.frostedGlass)
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val queue = QueueSource(QueueKind.LIBRARY, title)
    val kind = if (artist) tr(R.string.artist) else tr(R.string.album)
    val share = ShareTarget(title, subtitle, kind, art, null, round = artist, songs = songs)
    var menu by remember(title, artist) { mutableStateOf(false) }
    var sharing by remember(title, artist) { mutableStateOf(false) }
    val play: () -> Unit = { if (songs.isNotEmpty()) c.player.playQueue(songs, 0, queue) }
    val shuffle: () -> Unit = { if (songs.isNotEmpty()) c.player.playQueue(songs, 0, queue, shuffle = true) }
    CollectionColors(palette, bg) {
    BoxWithConstraints(Modifier.fillMaxSize().background(bg)) {
        val seam = if (art == null || wideAlbum) (statusTop + 90.dp).value else maxWidth.value * ratio
        val heroPx = with(density) { seam.dp.toPx() }
        val scrollProgress = { ScrollOpticsPolicy.heroProgress(if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else heroPx, heroPx) }
        val solid by remember(list, heroPx) { derivedStateOf { ScrollOpticsPolicy.topFade(scrollProgress()) } }
        val scrolled = solid >= .5f
        val ink = if (scrolled) MaterialTheme.colorScheme.onSurface else if (transition?.darkTop ?: dark) Color.White else Color(0xFF1C1418)
        val header: @Composable () -> Unit = {
            if (wideAlbum) {
                val cover = AdaptivePlayerPolicy.collectionHeader(maxWidth.value).dp
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = maxOf(64.dp, tabletChrome?.topRoom ?: 0.dp), start = 20.dp, end = 20.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(art, Modifier.size(cover).collectionArtworkMotion(destination = true), LocalUi.current.albumArt, size = 900, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PlayShufflePills(songs.isNotEmpty(), play, shuffle, onMore = { menu = true })
                    }
                }
            } else {
            var titleHeight by remember(title) { mutableStateOf(64.dp) }
            Box(Modifier.fillMaxWidth()) {
                CollectionArtwork(transition, art, seam.dp, bg, Modifier.matchParentSize(), scrollProgress = scrollProgress)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(ArtistTransitionGeometry.titleTop(seam, titleHeight.value, (statusTop + 68.dp).value).dp))
                    Text(title, Modifier.fillMaxWidth().padding(horizontal = 20.dp).onSizeChanged { with(density) { titleHeight = it.height.toDp() } },
                        style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (artist) Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        HeroButton(PrismIcons.Shuffle, tr(R.string.shuffle), onClick = shuffle)
                        PlayCapsule(play)
                        HeroButton(if (favorite) PrismIcons.StarFilled else PrismIcons.Star,
                            if (favorite) tr(R.string.remove_from_favorites) else tr(R.string.add_to_favorites),
                            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, onClick = onFavorite)
                    } else PlayShufflePills(songs.isNotEmpty(), play, shuffle, onMore = { menu = true })
                }
            }
            }
        }
        content(header, list, if (sample) Modifier.hazeSource(haze).background(bg) else Modifier.background(bg))
        // One native header, pinned above the scrolling picture/content.
        if (tabletChrome == null) ScrollEdge({ solid }, statusTop + 94.dp, maxHeight) { m -> Box(m.background(bg)) }
        CompositionLocalProvider(LocalHeaderHaze provides haze.takeIf { sample }, LocalHeaderInk provides ink) {
            StatusBarIcons(lightBar = if (scrolled) collectionInk(bg) == Color.Black else !(transition?.darkTop ?: dark))
            if (tabletChrome != null) CollectionBottomActions(Modifier.align(Alignment.BottomCenter), onBack = onBack,
                onShare = { sharing = true }, onMore = { menu = true })
            else Row(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CollectionBack(label = tr(R.string.back), onClick = onBack)
                Text(title, Modifier.weight(1f).padding(horizontal = 12.dp).graphicsLayer { alpha = solid }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                CollectionHeaderCapsule { fg ->
                    CollectionHeaderGlyph(PrismIcons.Share, tr(R.string.share), fg) { sharing = true }
                    if (artist || scrolled) CollectionHeaderGlyph(PrismIcons.More, tr(R.string.more), fg) { menu = true }
                }
            }
        }
    }
    if (menu) PlayActionsSheet(
        Playable.Page(title, subtitle, art, album = !artist, share = share) { songs to queue },
        extra = buildList {
            locate?.go?.let { go -> add(SheetItem(PrismIcons.Song, tr(R.string.go_to_the_playing_song)) { go() }) }
            if (artist) add(SheetItem(if (favorite) PrismIcons.StarFilled else PrismIcons.Star, if (favorite) tr(R.string.remove_from_favorites) else tr(R.string.add_to_favorites), onClick = onFavorite))
        },
    ) { menu = false }
    if (sharing) ShareSheet(share) { sharing = false }
    }
}
