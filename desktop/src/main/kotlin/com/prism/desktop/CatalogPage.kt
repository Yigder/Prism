package com.prism.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.model.*
import com.prism.music.ui.theme.ShelfDensityPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image as SkiaImage

internal enum class CatalogRoot { HOME, SEARCH, PODCASTS }
internal data class CatalogDestination(val root: CatalogRoot, val item: BrowseItem? = null) {
    val key get() = root.name + ":" + (item?.id ?: "root")
}
internal data class CatalogResult(val title: String, val subtitle: String = "", val art: String? = null, val shelves: List<Shelf> = emptyList(), val tracks: List<Song> = emptyList(), val album: Boolean = false, val artist: Boolean = false)

/** Root-specific navigation and fetched data survive switching sidebar destinations. */
internal class CatalogueSession(root: CatalogRoot) {
    val stackState=mutableStateOf(listOf(CatalogDestination(root)))
    val forwardState=mutableStateOf(true)
    val queryState=mutableStateOf("")
    val submittedState=mutableStateOf("")
    val filterState=mutableStateOf(SearchFilter.TOP)
    val reloadState=mutableIntStateOf(0)
    var appliedSidebarSequence=0
    val cache=mutableStateMapOf<String,CatalogResult>()
    val paletteCache=mutableStateMapOf<String,Color>()
    val destinationTones=mutableStateMapOf<String,Color>()
}

@Composable internal fun CataloguePage(catalog: DesktopCatalog, root: CatalogRoot, player: DesktopPlayerConnection, favorites: Set<String>, toggleFavorite: (String) -> Unit, reduced: Boolean, sidebarQuery: String = "", sidebarSequence: Int = 0, session: CatalogueSession) {
    var stack by session.stackState
    var forward by session.forwardState
    val destination = stack.last()
    var query by session.queryState
    var submitted by session.submittedState
    var filter by session.filterState
    var reload by session.reloadState
    val stateHolder = rememberSaveableStateHolder()
    // Back/forward retain the fetched page and scroll position during the session.
    val cache=session.cache
    val queryKey = destination.key + if (destination.item == null && root == CatalogRoot.SEARCH) ":$submitted:$filter" else ""
    var result by remember(queryKey, reload) { mutableStateOf(cache[queryKey]) }
    var error by remember(queryKey, reload) { mutableStateOf<String?>(null) }
    var loading by remember(queryKey, reload) { mutableStateOf(result == null) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(sidebarSequence, root) {
        if(root==CatalogRoot.SEARCH && sidebarSequence>session.appliedSidebarSequence && sidebarQuery.isNotBlank()) {
            session.appliedSidebarSequence=sidebarSequence
            stack=listOf(CatalogDestination(root));query=sidebarQuery;submitted=sidebarQuery;reload++
        }
    }
    LaunchedEffect(query, root, destination.item) {
        suggestions = emptyList()
        if(root == CatalogRoot.SEARCH && destination.item == null && query.isNotBlank() && query != submitted) {
            delay(300)
            suggestions = try { withContext(Dispatchers.IO) { catalog.music.searchSuggestions(query).take(8) } } catch(e: CancellationException) { throw e } catch(_: Exception) { emptyList() }
        }
    }
    LaunchedEffect(queryKey, reload) {
        if (result != null) { loading = false; return@LaunchedEffect }
        if (destination.item == null && root == CatalogRoot.SEARCH && submitted.isBlank()) { loading = false; return@LaunchedEffect }
        loading = true
        try {
            val loaded = withContext(Dispatchers.IO) {
                val music = catalog.music
                when(val item = destination.item) {
                    is AlbumItem -> music.album(item.id).let { CatalogResult(it.title,it.subtitle,it.thumbnail,tracks=it.songs,album=true) }
                    is PlaylistItem -> if(item.isMix) music.next(item.seedVideoId, item.id.removePrefix("VL"), item.params).let { CatalogResult(item.title,item.subtitle,item.thumbnail,tracks=it.songs) } else music.playlistAll(item.id.removePrefix("VL"),limit=2000).let { CatalogResult(it.title,it.subtitle,it.thumbnail,tracks=it.songs) }
                    is ArtistItem -> music.artist(item.id).let { CatalogResult(it.name,it.subscribers.orEmpty(),it.thumbnail,it.shelves,artist=true) }
                    is PodcastItem -> music.podcast(item.id).let { CatalogResult(it.title,it.author?.name.orEmpty(),it.thumbnail,tracks=it.episodes.map { e -> e.song }) }
                    is MoodItem -> CatalogResult(item.title,shelves=music.browseShelves(item.id,item.params))
                    is SongItem -> CatalogResult(item.title,tracks=listOf(item.song))
                    null -> when(root) {
                        CatalogRoot.HOME -> CatalogResult("Home",shelves=music.fullHome(pages=2))
                        CatalogRoot.PODCASTS -> CatalogResult("Podcasts",shelves=music.podcastsHome())
                        CatalogRoot.SEARCH -> if(filter == SearchFilter.TOP) music.searchTop(submitted).let { top ->
                            CatalogResult("Search",shelves=listOfNotNull(top.top?.let { Shelf("Top result",items=listOf(it)) })+top.sections.map { (kind,rows) -> Shelf(kind.label,items=rows) })
                        } else CatalogResult("Search",shelves=listOf(Shelf(filter.label,items=music.search(submitted,filter).items)))
                    }
                }
            }
            cache[queryKey] = loaded
            result = loaded
        } catch(e: CancellationException) { throw e } catch(e: Exception) { error = "Unable to load music (${e.javaClass.simpleName}). Check the connection and try again." }
        finally { loading = false }
    }
    // Cache the artwork-derived tone per destination; reject stale effects on navigation.
    val paletteCache=session.paletteCache
    val destinationTones=session.destinationTones
    val artUrl = result?.art ?: destination.item?.thumbnail
    LaunchedEffect(queryKey, artUrl) {
        if (destination.item != null) {
            val provisional = artUrl?.let { paletteCache[it] } ?: Color(0xFF353438)
            destinationTones[queryKey]=provisional
            if (artUrl != null && artUrl !in paletteCache) {
                val tone = withContext(Dispatchers.IO) { DesktopArtworkTone.from(catalog.artwork(artUrl)) }
                if (tone != null) { paletteCache[artUrl] = tone; destinationTones[queryKey]=tone }
            }
        }
    }
    fun play(songs: List<Song>, index: Int = 0) {
        val chosen=songs.getOrNull(index) ?: return
        val keys=catalog.rememberSongs(songs)
        val actual=keys.indexOf("ytm:${chosen.id}")
        if(actual>=0) player.playQueue(keys,actual)
    }
    fun open(item: BrowseItem) {
        if(item is SongItem) play(listOf(item.song)) else {forward=true;stack=stack+CatalogDestination(root,item)}
    }
    val standardBackground=MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize().clipToBounds()) {
        if(destination.item != null) Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically) {
            DesktopControl("‹","Back",{forward=false;stack=stack.dropLast(1)})
            Text(destination.item.title,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f),fontWeight=FontWeight.Medium,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=14.sp)
        } else {
            Text(when(root){CatalogRoot.HOME->"Home";CatalogRoot.PODCASTS->"Podcasts";else->"Search"},fontSize=32.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(bottom=16.dp))
        }
        if(destination.item==null && root==CatalogRoot.SEARCH) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                OutlinedTextField(query,{query=it},singleLine=true,placeholder={Text("Search YouTube Music")},modifier=Modifier.weight(1f))
                Button(onClick={submitted=query.trim();suggestions=emptyList();reload++},enabled=query.isNotBlank()) { Text("Search") }
            }
            LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) { items(SearchFilter.entries) { f -> FilterChip(selected=filter==f,onClick={filter=f;submitted=query.trim();suggestions=emptyList()},label={Text(f.label)}) } }
            if(suggestions.isNotEmpty()) Column { suggestions.forEach { value -> Text(value,Modifier.fillMaxWidth().clickable { query=value;submitted=value;suggestions=emptyList() }.padding(9.dp)) } }
        }
        AnimatedContent(targetState=queryKey,transitionSpec={
            val direction=if(forward)1 else -1
            if(reduced) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
            else (androidx.compose.animation.slideInHorizontally(tween(280)){it*direction/8}+fadeIn(tween(220))) togetherWith
                (androidx.compose.animation.slideOutHorizontally(tween(280)){-it*direction/8}+fadeOut(tween(180)))
        },modifier=Modifier.weight(1f).fillMaxWidth().clipToBounds()) { key ->
            stateHolder.SaveableStateProvider(key) {
                val model=cache[key] ?: result?.takeIf { key==queryKey }
                val preview=destination.item.takeIf { key==queryKey }
                val isCollection=key.substringAfter(':').substringBefore(':')!="root"
                val tone=if(isCollection) destinationTones[key] ?: Color(0xFF353438) else standardBackground
                val ground=if(isCollection) lerp(tone,Color(0xFF101012),.62f) else tone
                DesktopEnvironment(ground) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(ground).then(if(isCollection) Modifier.background(Brush.verticalGradient(0f to tone,.38f to ground,1f to ground)) else Modifier)) {
                when {
                    model!=null -> {
                      val scroll=rememberLazyListState()
                      LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(horizontal=if(isCollection)16.dp else 0.dp,vertical=if(isCollection)8.dp else 0.dp),verticalArrangement=Arrangement.spacedBy(0.dp)) {
                        if(key.substringAfter(':').substringBefore(':')!="root") item {
                            if(model.artist) DesktopArtistHero(catalog,model.art,model.title,model.subtitle,scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset)
                            else CollectionHeading(catalog,model.art,model.title,model.subtitle,if(model.tracks.isEmpty()) null else ({
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Button(onClick={play(model.tracks)},enabled=key==queryKey,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.onSurface,contentColor=MaterialTheme.colorScheme.background),shape=RoundedCornerShape(24.dp),contentPadding=PaddingValues(horizontal=24.dp,vertical=10.dp)) { Text("▶   Play",fontWeight=FontWeight.Medium) }
                                    DesktopControl("⇄","Shuffle collection",{play(model.tracks.shuffled())},enabled=key==queryKey)
                                }
                            }))
                        }
                        itemsIndexed(model.tracks,key={i,s->"track:$i:${s.id}"}) { index,song ->
                            OnlineTrackRow(catalog,song,if(model.album)index+1 else null,index < model.tracks.lastIndex,favorites,toggleFavorite,{play(model.tracks,index)},{catalog.rememberSongs(listOf(song)).firstOrNull()?.let(player::addNext)},key==queryKey)
                        }
                        model.shelves.forEachIndexed { index,shelf ->
                            item(key="shelf:$index") {
                                BoxWithConstraints(Modifier.fillMaxWidth().padding(top=12.dp,bottom=16.dp)) {
                                    val hero=shelf.startsRadios || (shelf.rows && shelf.title.contains("quick",ignoreCase=true))
                                    val allArtists=shelf.items.isNotEmpty() && shelf.items.all { it is ArtistItem }
                                    val wide=hero || (shelf.items.isNotEmpty() && shelf.items.all { it is SongItem && it.song.isVideo })
                                    val kind=if(wide)ShelfDensityPolicy.Kind.WIDE else if(allArtists)ShelfDensityPolicy.Kind.ARTIST else ShelfDensityPolicy.Kind.SQUARE
                                    val shelfWidth=maxWidth.value
                                    val cardWidth=ShelfDensityPolicy.shelf(shelfWidth,kind,shelf.items.size,androidx.compose.ui.platform.LocalDensity.current.fontScale).width.dp
                                    Column {
                                        Text(shelf.title.ifBlank { if(hero)"Quick picks" else "More music" },fontSize=23.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(bottom=12.dp))
                                        shelf.strapline?.takeIf { it.isNotBlank() }?.let { Text(it,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp,modifier=Modifier.padding(bottom=8.dp)) }
                                        if(shelf.rows && !hero && shelf.items.isNotEmpty() && shelf.items.all { it is SongItem }) {
                                            val songs=shelf.items.filterIsInstance<SongItem>().map { it.song }
                                            val columns=songs.chunked(ShelfDensityPolicy.SONG_ROWS)
                                            val width=ShelfDensityPolicy.shelf(shelfWidth,ShelfDensityPolicy.Kind.SONGS,columns.size,androidx.compose.ui.platform.LocalDensity.current.fontScale).width.dp
                                            LazyRow(horizontalArrangement=Arrangement.spacedBy(ShelfDensityPolicy.GAP.dp)) {
                                                itemsIndexed(columns) { column, tracks ->
                                                    Column(Modifier.width(width)) {
                                                        tracks.forEachIndexed { row,song ->
                                                            OnlineTrackRow(catalog,song,null,row<tracks.lastIndex,favorites,toggleFavorite,
                                                                {play(songs,column*ShelfDensityPolicy.SONG_ROWS+row)},
                                                                {catalog.rememberSongs(listOf(song)).firstOrNull()?.let(player::addNext)},key==queryKey)
                                                        }
                                                    }
                                                }
                                            }
                                        } else LazyRow(horizontalArrangement=Arrangement.spacedBy(ShelfDensityPolicy.GAP.dp)) {
                                            itemsIndexed(shelf.items,key={i,v->"$i:${v.id}"}) { _,v ->
                                                Column(Modifier.width(cardWidth).clip(RoundedCornerShape(12.dp)).clickable(enabled=key==queryKey) { open(v) }) {
                                                    if(wide) Box(Modifier.fillMaxWidth().aspectRatio(16f/9f).clip(RoundedCornerShape(12.dp))) {
                                                        RemoteArtwork(catalog,v.thumbnail,Modifier.matchParentSize())
                                                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.85f)))))
                                                        Column(Modifier.align(Alignment.BottomStart).padding(14.dp).fillMaxWidth(.82f)) { Text(v.title,color=Color.White,fontSize=19.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis);Text(v.subtitle,color=Color.White.copy(alpha=.8f),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis) }
                                                        Text("▶",color=Color.White,fontSize=18.sp,modifier=Modifier.align(Alignment.BottomEnd).padding(12.dp))
                                                    } else {
                                                        RemoteArtwork(catalog,v.thumbnail,Modifier.fillMaxWidth().aspectRatio(1f),round=v is ArtistItem);Text(v.title.ifBlank { "Untitled" },modifier=Modifier.padding(top=7.dp),fontSize=15.sp,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium);Text(v.subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if(model.tracks.isEmpty() && model.shelves.isEmpty()) item { Text("No results available.") }
                      }
                    }
                    loading -> Column(Modifier.fillMaxSize()) {
                        if(preview is ArtistItem) DesktopArtistHero(catalog,preview.thumbnail,preview.title,preview.subtitle,0,0)
                        else if(preview!=null) CollectionHeading(catalog,preview.thumbnail,preview.title,preview.subtitle,null)
                        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) { CircularProgressIndicator() }
                    }
                    error!=null -> Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.Center) { Text(error.orEmpty());TextButton(onClick={cache.remove(queryKey);reload++}){Text("Retry")} }
                    else -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Text("Search for music, artists, albums or playlists") }
                }
                }
                }
            }
        }
    }
}

@Composable private fun DesktopArtistHero(catalog:DesktopCatalog,art:String?,title:String,subtitle:String,first:Int,offset:Int) {
    val ground=MaterialTheme.colorScheme.background
    val density=androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
        val hero=(maxWidth/2.4f).coerceIn(120.dp,380.dp)
        val progress=if(first>0)1f else (offset/with(density){hero.toPx()}).coerceIn(0f,1f)
        Box(Modifier.fillMaxWidth().height(hero).clip(RoundedCornerShape(12.dp))) {
            RemoteArtwork(catalog,art,Modifier.matchParentSize().then(if(progress>0f) Modifier.blur((28f*progress).dp) else Modifier))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent,.45f to ground.copy(alpha=.20f),1f to ground)))
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(title,fontSize=32.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
            }
        }
    }
}

/** Extract a stable, darkened artwork tone once per opened destination. */
internal object DesktopArtworkTone {
    fun from(bytes:ByteArray?):Color? = bytes?.let { data -> runCatching {
        val bitmap=javax.imageio.ImageIO.read(data.inputStream()) ?: return@runCatching null
        try {
            var r=0L;var g=0L;var b=0L;var n=0
            for(y in 0 until bitmap.height step (bitmap.height/16).coerceAtLeast(1)) for(x in 0 until bitmap.width step (bitmap.width/16).coerceAtLeast(1)) {
                val rgb=bitmap.getRGB(x,y);r+=(rgb shr 16) and 255;g+=(rgb shr 8) and 255;b+=rgb and 255;n++
            }
            if(n==0)null else Color((r/n/255f*.55f).coerceIn(.05f,.4f),(g/n/255f*.55f).coerceIn(.05f,.4f),(b/n/255f*.55f).coerceIn(.05f,.4f))
        } finally { bitmap.flush() }
    }.getOrNull() }
}

@Composable private fun CollectionHeading(catalog:DesktopCatalog,art:String?,title:String,subtitle:String,actions:(@Composable ()->Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=12.dp)) {
        val size=(maxWidth*.30f).coerceIn(88.dp,244.dp)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)) {
            RemoteArtwork(catalog,art,Modifier.size(size))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) { Text(title,fontSize=32.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis);Text(subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=15.sp); actions?.invoke() }
        }
    }
}

@Composable private fun OnlineTrackRow(catalog:DesktopCatalog,song:Song,number:Int?,divider:Boolean,favorites:Set<String>,toggle:(String)->Unit,play:()->Unit,next:()->Unit,active:Boolean=true) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val artistColumn=number==null && maxWidth>=720.dp
        var menu by remember(song.id){mutableStateOf(false)}
        Row(Modifier.fillMaxWidth().desktopContextAction(active){menu=true}.heightIn(min=52.dp).insetSeparator(divider, MaterialTheme.colorScheme.background, if(number!=null)46.dp else 60.dp, 8.dp).clickable(enabled=active,onClick=play).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(number!=null) Text(number.toString(),Modifier.width(28.dp),color=MaterialTheme.colorScheme.onSurfaceVariant) else RemoteArtwork(catalog,song.thumbnail,Modifier.size(42.dp))
            Column(Modifier.weight(1f)) { Text(song.title,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis); if(number==null && !artistColumn) Text(song.artistText,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis) }
            if(artistColumn) Text(song.artistText,Modifier.weight(.65f),color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(song.explicit) Text("E",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=11.sp)
            Text(formatDuration(song.durationSec),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp)
            Box {
                DesktopControl("···","Track actions",{menu=true},enabled=active,size=36)
                DropdownMenu(menu && active,{menu=false}) {
                    DropdownMenuItem(text={Text("Play next")},onClick={menu=false;next()})
                    DropdownMenuItem(text={Text(if("ytm:${song.id}" in favorites)"Remove favorite" else "Add to favorites")},onClick={menu=false;catalog.rememberSongs(listOf(song)).firstOrNull()?.let(toggle)})
                }
            }
        }
    }
}

@Composable internal fun RemoteArtwork(catalog:DesktopCatalog,url:String?,modifier:Modifier,round:Boolean=false) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,url) {
        value=null
        value=withContext(Dispatchers.IO) { catalog.artwork(url)?.let { runCatching { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() } }
    }
    Box(modifier.clip(if(round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) { image?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) } ?: Text("♫",fontSize=25.sp,color=MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable internal fun LyricsPanel(catalog:DesktopCatalog,key:String?,position:Double,seek:(Double)->Unit) {
    var lyrics by remember(key) { mutableStateOf<DesktopLyrics?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key) {
        if(key==null || !DesktopCatalog.isOnline(key)) { error="Online lyrics are available for supported YouTube Music tracks"; return@LaunchedEffect }
        try { lyrics=catalog.lyrics(key) } catch(e:CancellationException) { throw e } catch(e:Exception) { error="Lyrics unavailable (${e.javaClass.simpleName})" }
    }
    val data=lyrics
    if(error!=null) Text(error.orEmpty(),color=MaterialTheme.colorScheme.onSurfaceVariant)
    else if(data==null) CircularProgressIndicator()
    else if(data.lines.isEmpty()) Text(data.plain.orEmpty())
    else {
        val list=rememberLazyListState()
        val active=data.indexAt((position*1000).toLong())
        LaunchedEffect(active) { if(active>=0) list.animateScrollToItem((active-1).coerceAtLeast(0)) }
        LazyColumn(state=list,verticalArrangement=Arrangement.spacedBy(14.dp)) { itemsIndexed(data.lines) { i,line -> Text(line.text,Modifier.fillMaxWidth().clickable { seek(line.ms/1000.0) },fontSize=18.sp,fontWeight=FontWeight.SemiBold,color=if(i==active)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}
