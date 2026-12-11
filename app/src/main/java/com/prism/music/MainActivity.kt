package com.prism.music

import androidx.compose.runtime.mutableIntStateOf

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.foundation.layout.consumeWindowInsets

import com.prism.music.ui.components.coveredByPlayer
import com.prism.music.ui.components.quietGraphicsLayers
import com.prism.music.ui.components.tabTint
import com.prism.music.ui.tour.TourAnchor
import com.prism.music.ui.tour.tourAnchor
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import com.prism.music.ui.components.customizable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.ExperimentalSharedTransitionApi
import com.prism.music.ui.collectionComposable
import com.prism.music.ui.LocalCollectionTransition
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.prism.music.data.model.Song
import com.prism.music.data.model.hiRes
import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.MiniPlayerStyle
import com.prism.music.data.prefs.NavBarStyle
import com.prism.music.data.prefs.NavLabels
import com.prism.music.data.prefs.NavTab
import com.prism.music.download.SmartDownloadWorker
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.Routes
import com.prism.music.ui.player.MiniPlayer
import com.prism.music.ui.player.NowPlayingScreen
import com.prism.music.ui.screens.ArtistScreen
import com.prism.music.ui.screens.BrowseScreen
import com.prism.music.ui.screens.CatalogueScreen
import com.prism.music.ui.screens.CollectionScreen
import com.prism.music.ui.screens.CollectionType
import com.prism.music.ui.screens.EqualizerScreen
import com.prism.music.ui.screens.HomeScreen
import com.prism.music.ui.screens.LibraryScreen
import com.prism.music.ui.screens.LoginScreen
import com.prism.music.ui.screens.ReplayScreen
import com.prism.music.ui.screens.SearchScreen
import com.prism.music.ui.screens.SettingsScreen
import com.prism.music.ui.screens.WelcomeScreen
import com.prism.music.ui.theme.BackdropScreen
import com.prism.music.ui.theme.GlassSurface
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.LocalHazeState
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.theme.PrismTheme
import com.prism.music.ui.theme.ScreenBackdrop
import com.prism.music.ui.theme.hairline
import com.prism.music.ui.theme.ink3
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.selected
import com.prism.music.ui.theme.glassSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The app's screen. Declared in the manifest as [PrismActivity], so that ".MainActivity" can be the classic app-icon
 * alias (#20) and home-screen icons made before stay valid.
 */
/** How .prismlook files are sent (a zip: the Look's code and any photos or font it carries). */
private const val LOOK_MIME = "application/zip"

open class MainActivity : ComponentActivity() {
    // Prism's language, when picked in Prism (below Android 13; AppLanguage).
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(com.prism.music.AppLanguage.wrap(base))

    // Each time Prism comes to the front (at most hourly): it can stay alive for days, with Home never built again (1.8.1.1).
    override fun onResume() {
        super.onResume()
    }
    private val deepLink = MutableStateFlow<Uri?>(null)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { splash ->
                val saved = container.settings.current
                val dark = when (saved.themeMode) {
                    com.prism.music.data.prefs.ThemeMode.DARK -> true
                    com.prism.music.data.prefs.ThemeMode.LIGHT -> false
                    else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                }
                val accent = com.prism.music.ui.theme.seedFor(saved, dark, null)
                if (saved.reduceMotion) splash.remove()
                else {
                    val startColor = androidx.core.content.ContextCompat.getColor(this, R.color.splash_bg)
                    val tint = android.animation.ValueAnimator.ofArgb(startColor, accent.toArgb()).apply {
                        duration = 180L
                        addUpdateListener { splash.setBackgroundColor(it.animatedValue as Int) }
                    }
                    tint.start()
                    splash.animate().alpha(0f).setDuration(180L).withEndAction { tint.cancel(); splash.remove() }.start()
                }
            }
        }
        // Prism TV (1.8.0): on a TV, Prism's screens are TvActivity's (made for a remote); whatever opened this one (a
        // link, the media notification, an old shortcut) opens that instead.
        if (com.prism.music.ui.tv.TvDevice.isTv(this)) {
            // Added to its flags, not in their place: a shared file's or link's read permission comes with them.
            startActivity(Intent(intent).setComponent(android.content.ComponentName(this, TvActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
            return
        }
        val c = container
        c.player.connect()
        // The downloads start in the background (their index and cache come off the disk) while the first frame draws;
        // screens read c.downloadState meanwhile, so they never wait for them (1.7.9.3: Home's first frame waited 3.4 s
        // on a slow phone). Media3's download manager still answers on the main thread.
        c.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { c.downloads } }
        // Not asked here any more (a prompt before the welcome screen, with no reason given): the tour or the first
        // download asks, through this.
        if (c.returningUser == null) c.returningUser = c.settings.current.let { it.onboarded || it.isLoggedIn }
        // 1.8.8: a new install is given First steps (once), never the history pager.
        com.prism.music.ui.tour.FirstSteps.load(this, c.returningUser == true)
        c.notificationPrompt = { if (Build.VERSION.SDK_INT >= 33) runOnUiThread { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) } }
        SmartDownloadWorker.schedule(this, c.settings.current.smartDownloads)
        // Tidies the smart-download queue (it only adds more if it's been a while).
        if (c.settings.current.smartDownloads) SmartDownloadWorker.runNow(this, force = false)
        // Lossless files added while Prism is closed are picked up by LosslessSyncWorker, scheduled by LosslessSync
        // while the lossless add-on is on.
        if (c.settings.current.isLoggedIn) c.library.syncInBackground()
        // A link, Look or Blend shared to Prism is handled once. Android hands the activity the intent it was first
        // started with again when it comes back after being closed (state restored, opened from Recents, after an
        // update), which showed a shared Look's dialog again on every restart (found in 1.7.7's release check).
        val fresh = savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        deepLink.value = if (fresh) linkIn(intent) else null
        if (intent.action != Intent.ACTION_MAIN) setIntent(Intent(this, javaClass).setAction(Intent.ACTION_MAIN))
        setContent {
            CompositionLocalProvider(
                LocalContainer provides c,
                com.prism.music.ui.player.LocalPip provides inPip.value,
                com.prism.music.ui.theme.LocalWindowLayout provides com.prism.music.ui.theme.rememberWindowLayout(),
            ) {
                PrismRoot(deepLink)
            }
        }
        quietGraphicsLayers()
    }

    // ---------------------------------------------------------------- Picture-in-picture

    /** True while Prism is shown as a picture-in-picture window (a music video floating over other apps). */
    private val inPip = androidx.compose.runtime.mutableStateOf(false)
    /** A music video is playing on the open player, so leaving Prism floats it. */
    private var pipEligible = false
    private var pipAspect = android.util.Rational(16, 9)

    private val pipSupported by lazy { packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    /** Settings → Controls & gestures → Picture-in-picture: "Only with its button" (#167) never floats the video by itself. */
    private val pipOnLeave: Boolean get() = container.settings.current.behavior.pip == com.prism.music.data.prefs.PipMode.AUTO

    private fun pipParams(): android.app.PictureInPictureParams = android.app.PictureInPictureParams.Builder()
        .setAspectRatio(pipAspect)
        .apply { if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(pipEligible && pipOnLeave); setSeamlessResizeEnabled(true) } }
        .build()

    /** The player says whether a music video is playing on it, and its shape ([width] × [height], 0 if unknown). */
    fun setPipEligible(eligible: Boolean, width: Int = 0, height: Int = 0) {
        if (!pipSupported) return
        pipEligible = eligible
        // Android only takes ratios between 1:2.39 and 2.39:1.
        if (width > 0 && height > 0) pipAspect = android.util.Rational(width, height).let { r ->
            when {
                r.toFloat() > 2.39f -> android.util.Rational(239, 100)
                r.toFloat() < 1 / 2.39f -> android.util.Rational(100, 239)
                else -> r
            }
        }
        // Android 12+ floats the video by itself when the listener goes Home.
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    /** Floats the music video now (the player's PiP button). False if Android or the listener's settings won't allow it. */
    fun enterPip(): Boolean = pipSupported && runCatching { enterPictureInPictureMode(pipParams()) }.getOrDefault(false)

    /** A touch or key: the listener is here (desk mode's ambient screen waits, or goes). */
    override fun onUserInteraction() {
        super.onUserInteraction()
        com.prism.music.ui.tv.Idle.touched()
    }

    /** Every touch: on slow phones background song scans wait while the listener scrolls (#343). */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        com.prism.music.playback.MixTempo.touched(ev.actionMasked)
        return super.dispatchTouchEvent(ev)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Before Android 12 there's no auto-enter: going Home with a video playing floats it here.
        if (Build.VERSION.SDK_INT < 31 && pipEligible && pipOnLeave) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkIn(intent)?.let { deepLink.value = it }
    }

    /** While casting, the volume keys turn the speaker or TV up and down (with Prism open; elsewhere, the media session does). */
    private var castVolumeKeyAt = 0L

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val cast = container.cast
        if (cast.casting && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            // #534: one step per press, and a held key no faster than the phone's own volume climbs.
            val now = android.os.SystemClock.uptimeMillis()
            if (com.prism.music.playback.RemoteVolume.takesKey(event.repeatCount, now, castVolumeKeyAt)) {
                castVolumeKeyAt = now
                val up = keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
                cast.setVolume(com.prism.music.playback.RemoteVolume.stepped(cast.volume ?: 50, if (up) 1 else -1))
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (container.cast.casting && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) return true
        return super.onKeyUp(keyCode, event)
    }

    /** A music.youtube.com link opened in Prism, or a YouTube / YouTube Music link shared to it. */
    private fun linkIn(intent: Intent?): Uri? {
        // A friend's Blend code, shared to Prism from a chat: Blend asks whether to make it.
        val blendCode = if (intent?.action == Intent.ACTION_SEND) com.prism.music.data.blend.BlendCode.findIn(intent.getStringExtra(Intent.EXTRA_TEXT)) else null
        if (blendCode != null) {
            container.blends.pending.value = blendCode
            return Uri.parse("prismglass://blends")
        }
        // An audio file opened with Prism from a file manager (1.8.5): it plays on its own, from the file, and the
        // player opens. The opener's read grant comes with the intent; nothing is copied. Prism's own files and providers
        // are never opened this way (another app could name them).
        intent?.data?.takeIf {
            com.prism.music.data.local.OpenedAudio.accepts(intent.action, it, intent.type ?: runCatching { contentResolver.getType(it) }.getOrNull()) &&
                !com.prism.music.data.local.OpenedAudio.prismsOwn(this, it)
        }?.let { file ->
            container.scope.launch(Dispatchers.IO) {
                val song = com.prism.music.data.local.OpenedAudio.read(applicationContext, file)
                withContext(Dispatchers.Main) {
                    container.player.playQueue(listOf(song), 0, com.prism.music.playback.QueueSource(com.prism.music.playback.QueueKind.SINGLE, song.title))
                }
            }
            return Uri.parse("prismglass://player")
        }
        return linkOf(intent)
    }

    private fun linkOf(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_SEND -> com.prism.music.data.ShareLinks.findIn(intent.getStringExtra(Intent.EXTRA_TEXT))?.let(Uri::parse).also {
            if (it == null) Toast.makeText(this, tr(R.string.that_isn_t_a_youtube_or), Toast.LENGTH_SHORT).show()
        }
        else -> intent?.data
    }
}

internal data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** [name]: the listener's own name for it (1.7.6), else its own. */
private fun NavTab.tab(name: String? = null): Tab {
    val label = name ?: label
    return when (this) {
        NavTab.HOME -> Tab(Routes.HOME, label, PrismIcons.Home, PrismIcons.HomeFilled)
        NavTab.SEARCH -> Tab(Routes.SEARCH, label, PrismIcons.Search, PrismIcons.SearchBold)
        NavTab.LIBRARY -> Tab(Routes.LIBRARY, label, PrismIcons.Library, PrismIcons.LibraryFilled)
        NavTab.REPLAY -> Tab(Routes.REPLAY, label, PrismIcons.Replay, PrismIcons.ReplayFilled)
        NavTab.SETTINGS -> Tab(Routes.SETTINGS, label, PrismIcons.Settings, PrismIcons.SettingsFilled)
        NavTab.LOCAL -> Tab(Routes.LOCAL, label, PrismIcons.Phone, PrismIcons.Phone)
        NavTab.DOWNLOADS -> Tab(Routes.DOWNLOADS, label, PrismIcons.Download, PrismIcons.DownloadDone)
        NavTab.LIKED -> Tab(Routes.liked(), label, PrismIcons.Heart, PrismIcons.HeartFilled)
        NavTab.PODCASTS -> Tab(Routes.PODCASTS, label, PrismIcons.Podcasts, PrismIcons.Podcasts)
    }
}

/** Heights of the floating chrome, so pages can leave room for it. */
private fun navHeight(style: NavBarStyle, size: com.prism.music.data.prefs.NavBarSize): Dp = when (style) {
    NavBarStyle.FLOATING -> 64.dp
    NavBarStyle.DOCKED -> (size.docked + 2).dp
    NavBarStyle.MINIMAL -> size.minimal.dp
}

/**
 * The pages' transitions with "Slide between screens" (#208): all null when it's off, and the fades apply. [rtl]
 * mirrors them, so a page always comes in from where reading goes.
 */
internal class PageSlides(on: Boolean, rtl: Boolean) {
    private val side = if (rtl) -1 else 1
    private val ms = 360
    val enter: EnterTransition? = if (!on) null else slideInHorizontally(tween(ms)) { it * side } + fadeIn(tween(ms / 2))
    val exit: ExitTransition? = if (!on) null else slideOutHorizontally(tween(ms)) { -it * side / 4 } + fadeOut(tween(ms))
    val popEnter: EnterTransition? = if (!on) null else slideInHorizontally(tween(ms)) { -it * side / 4 } + fadeIn(tween(ms))
    val popExit: ExitTransition? = if (!on) null else slideOutHorizontally(tween(ms)) { it * side } + fadeOut(tween(ms / 2, delayMillis = ms / 2))
}

private fun miniHeight(style: MiniPlayerStyle): Dp = when (style) {
    MiniPlayerStyle.CARD -> 64.dp
    MiniPlayerStyle.SLIM -> 54.dp
    MiniPlayerStyle.PILL -> 56.dp
}

@Composable
private fun rememberArtworkColor(song: Song?, settings: com.prism.music.data.prefs.AppSettings): Color? {
    val context = LocalContext.current
    var color by remember { mutableStateOf<Color?>(null) }
    val swatch = settings.artworkSwatch
    val vivid = settings.artworkVivid
    // "New albums only" (1.7.2): songs from the same album keep the color; otherwise every cover is looked at.
    // The cover picked for the song or its album (#305) gives the colors too.
    val art = song?.let { com.prism.music.data.PlaylistCovers.artOf(it) }
    val picked = song?.let { com.prism.music.data.PlaylistCovers.shared?.picked(it) }
    val key = if (settings.artworkChange == com.prism.music.data.prefs.ArtworkChange.ALBUM) (song?.album?.id ?: song?.album?.title ?: art) to picked else art
    LaunchedEffect(key, swatch, vivid) {
        val url = art ?: return@LaunchedEffect
        // One palette for both: the accent's swatch, and the light "From the cover" (#123; also what its tile in Color shows).
        val made = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context).data(hiRes(url, 160)).allowHardware(false).build()
                val bmp = (context.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val p = Palette.from(bmp).generate()
                // A tint on a speck of the picture isn't the cover's color (#236): swatches under 2% of it are left out.
                val total = p.swatches.sumOf { it.population }.coerceAtLeast(1)
                val stops = com.prism.music.ui.theme.SpectrumPresets.fromCover(
                    listOfNotNull(p.vibrantSwatch, p.lightVibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.lightMutedSwatch, p.dominantSwatch)
                        .filter { it.population * 50 >= total }.map { it.rgb or (0xFF shl 24) },
                )
                com.prism.music.ui.theme.pickSwatch(p, swatch, vivid)?.let { Color(it) } to stops
            }.getOrNull()
        } ?: return@LaunchedEffect
        made.first?.let { color = it }
        // The cover light fades as the accent does (#254), unless motion is reduced (Performance mode too) or "At once".
        val stops = com.prism.music.ui.theme.SpectrumPresets
        val old = stops.coverStops
        val ms = if (settings.reduceMotion) 0 else settings.artworkChange.ms
        if (ms <= 0 || old.size < 2 || settings.spectrumPreset != stops.COVER) { stops.coverStops = made.second; return@LaunchedEffect }
        val start = androidx.compose.runtime.withFrameMillis { it }
        while (true) {
            val t = ((androidx.compose.runtime.withFrameMillis { it } - start) / ms.toFloat()).coerceIn(0f, 1f)
            stops.coverStops = stops.fadeStops(old, made.second, androidx.compose.animation.core.FastOutSlowInEasing.transform(t))
            if (t >= 1f) break
            // About 25 a second, not every frame: everything drawn in the light redraws with each step.
            kotlinx.coroutines.delay(40)
        }
        stops.coverStops = made.second
    }
    return color
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PrismRoot(deepLink: MutableStateFlow<Uri?>) {
    val c = LocalContainer.current
    val settings by c.settings.flow.collectAsState()
    val song by c.player.currentSong.collectAsState()
    val artColor = rememberArtworkColor(song, settings)
    val context = LocalContext.current

    PrismTheme(settings, artColor) {
        // System bar icons follow Prism's theme, not the phone's (they differ when Appearance isn't "System").
        val dark = com.prism.music.ui.theme.LocalIsDark.current
        val rootView = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(dark) {
            (rootView.context as? android.app.Activity)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, rootView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        // Settings → Layout & navigation → "Hide the status bar" (#115), and again each time Prism comes back to the front.
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        androidx.compose.runtime.DisposableEffect(settings.hideStatusBar, settings.hideStatusBarPlayer, lifecycle) {
            val bars = com.prism.music.ui.components.SystemBars
            bars.apply(rootView, bars.hidden(settings))
            val watcher = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) bars.apply(rootView, bars.hidden(c.settings.current))
            }
            lifecycle.addObserver(watcher)
            onDispose { lifecycle.removeObserver(watcher) }
        }
        // Settings → Controls & gestures → "Lock to portrait" (#190): phones stay upright; tablets keep their own layouts;
        // nothing is forced in a car (#582). A full-screen video still turns sideways (it sets its own and puts this back after).
        com.prism.music.ui.PortraitLockEffect(settings.behavior.lockPortrait)
        // Settings → Car → "Keep the screen on in the car" (#616): for a car without Android Auto, marked by its Bluetooth.
        com.prism.music.ui.CarScreenOnEffect(settings.behavior.carScreenOn, settings.behavior.carDeviceKey)
        // Settings → Performance → "Smoother scrolling" (#336): the screen's fastest mode while Prism is open. `settings` is
        // the effective one, so Performance mode reads it as off; battery saver does too.
        com.prism.music.ui.SmoothScrollingEffect(settings.behavior.smoothScrolling)
        val navController = rememberNavController()
        var playerOpen by rememberSaveable { mutableStateOf(false) }
        val navigator = remember(navController) {
            Navigator(navController, openPlayer = { playerOpen = true }, playMix = { mix ->
                c.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    val r = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.radio(mix.seedVideoId, mix.id, mix.params, keepFirst = true) } }.getOrNull()
                    if (r == null || r.songs.isEmpty()) {
                        Toast.makeText(context, tr(R.string.couldn_t_start, mix.title), Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    // Stations like "Listen together" open on a live stream: found out now (the stream is resolved anyway), it starts as one.
                    val first = r.songs.first()
                    val live = first.isLive || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { c.streams.isLive(first.id) }.getOrDefault(false) } ?: false
                    }
                    val songs = if (live && !first.isLive) listOf(first.copy(isLive = true)) + r.songs.drop(1) else r.songs
                    c.queue.counterparts.putAll(r.counterparts)
                    c.player.playQueue(songs, 0, com.prism.music.playback.QueueSource(com.prism.music.playback.QueueKind.RADIO, mix.title))
                }
            })
        }
        // Playback that should be watched (a music video picked from a list) brings the player up.
        LaunchedEffect(Unit) { c.player.showPlayer.collect { playerOpen = true } }
        com.prism.music.ui.components.LyricsToFilesHost()
        val haze = rememberHazeState()
        val backStack by navController.currentBackStackEntryAsState()
        val route = backStack?.destination?.route
        val glassPageRegistry = remember(navController) { com.prism.music.ui.theme.GlassPageRegistry { navController.currentBackStackEntry?.id } }
        val collectionDestination = route?.substringBefore('/') in setOf("artist", "album", "playlist", "mix")
        val basePageColor = MaterialTheme.colorScheme.background
        val previewRoute = backStack?.arguments?.getString("id")?.let { id -> when (route?.substringBefore('/')) {
            "artist" -> Routes.artist(id)
            "album" -> Routes.album(id)
            "playlist" -> Routes.playlist(id)
            else -> null
        } }
        val previewUrl = previewRoute?.let { navigator.collectionPreview(it)?.thumbnail }
        val previewPalette = androidx.compose.runtime.key(backStack?.id, previewUrl) { com.prism.music.ui.components.rememberArtPalette(previewUrl) }
        val registeredTarget = backStack?.id?.let { glassPageRegistry.colors[it]?.second }
        val appearanceTarget = registeredTarget ?: previewPalette?.let { com.prism.music.ui.components.collectionTarget(it, dark) }
            ?: if (collectionDestination) (if (dark) Color(0xFF202020) else Color(0xFF555555)) else basePageColor
        val rootAppearance = com.prism.music.ui.theme.rememberRootAppearance(backStack?.id, appearanceTarget, settings.reduceMotion)

        // The artist picker right after the welcome screen is part of setting up too: no tab bar or rail over it (its
        // Done button sat under the tab bar on phones, which it measures itself against when it's opened from Settings).
        val onboardingPicker = (route?.startsWith(Routes.PICK_ARTISTS) == true || route?.startsWith(Routes.ACCOUNT) == true) &&
            backStack?.arguments?.getBoolean("onboarding") == true
        val showChrome = route != Routes.LOGIN && route != Routes.LOGIN_ADD && route != Routes.DISCORD_LOGIN &&
            route != Routes.SPOTIFY_BEFORE && route != Routes.SPOTIFY_LOGIN && route != Routes.WELCOME && !onboardingPicker
        val window = com.prism.music.ui.theme.LocalWindowLayout.current
        val portraitTablet = !window.landscape && window.widthDp >= 600 && window.heightDp >= 480 &&
            androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600
        val tabletLayout = showChrome && (com.prism.music.ui.theme.AdaptivePlayerPolicy.tablet(window.widthDp, window.heightDp) || portraitTablet) && !window.tabletop && window.hinge == null
        val tabletPortrait = tabletLayout && !window.landscape
        val tabs = (listOf(NavTab.HOME, NavTab.LIBRARY, if (tabletLayout) NavTab.PODCASTS else settings.navTabs.firstOrNull { it !in listOf(NavTab.HOME, NavTab.LIBRARY, NavTab.SEARCH) } ?: NavTab.REPLAY, NavTab.SEARCH)).map { it.tab(settings.tabNames[it]) }

        val together by c.together.state.collectAsState()
        val inSession = together is com.prism.music.playback.together.TogetherState.Hosting || together is com.prism.music.playback.together.TogetherState.Guest
        // Wide windows (tablets, foldables, a phone on its side) put the tabs in a rail down the start edge.
        // #264 (1.8.0): on a tablet the listener picks bottom or side; phones (compact) always have the tabs at the bottom.
        val useRail = tabletLayout || (showChrome && window.rail && settings.behavior.tabBarPosition != com.prism.music.data.prefs.TabBarPosition.BOTTOM)
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val cutoutStart = WindowInsets.displayCutout.union(WindowInsets.navigationBars).asPaddingValues().calculateStartPadding(layoutDirection)
        val cutoutEnd = WindowInsets.displayCutout.union(WindowInsets.navigationBars).asPaddingValues().calculateEndPadding(layoutDirection)
        val tabletPrefs = remember(rootView.context) { rootView.context.getSharedPreferences("prism_tablet_layout", android.content.Context.MODE_PRIVATE) }
        var sidebarExpanded by rememberSaveable { mutableStateOf(tabletPrefs.getBoolean("expanded", true)) }
        var sidebarPinned by rememberSaveable { mutableStateOf(tabletPrefs.getBoolean("pinned", true)) }
        val canExpandRail = window.width == com.prism.music.ui.theme.WidthClass.EXPANDED && !window.shortLandscape
        val expandedRail = canExpandRail && sidebarExpanded
        val sidebarProgress by animateFloatAsState(if (expandedRail) 1f else 0f,
            animationSpec = if (settings.reduceMotion) snap() else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "tabletSidebar")
        val pinProgress by animateFloatAsState(if (sidebarPinned) 1f else 0f,
            animationSpec = if (settings.reduceMotion) snap() else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "tabletPin")
        val railWidth = com.prism.music.ui.theme.PrismMotionPolicy.width(RAIL_WIDTH.value, com.prism.music.ui.theme.LargePanePolicy.sidebarWidth(window.widthDp.toFloat()), sidebarProgress).dp
        val pinnedWidth = com.prism.music.ui.theme.PrismMotionPolicy.width(RAIL_WIDTH.value, railWidth.value, pinProgress).dp
        val tabletSettingsNav = rememberNavController()
        val tabletScope = androidx.compose.runtime.rememberCoroutineScope()
        var tabletHandleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        var tabletHandleProgress by remember { mutableStateOf<Float?>(null) }
        var tabletHandleGeneration by remember { mutableIntStateOf(0) }
        var tabletAccountOpen by rememberSaveable { mutableStateOf(false) }
        var tabletSettingsRequest by rememberSaveable { mutableStateOf<String?>(null) }
        val openTabletAccount: () -> Unit = { tabletAccountOpen = true }
        val closeTabletAccount: () -> Unit = {
            tabletAccountOpen = false
            tabletSettingsRequest = null
        }
        SideEffect {
            navigator.routeInterceptor = if (tabletLayout) { destination ->
                if (isTabletSettingsRoute(destination) && !destination.contains("onboarding=true")) {
                    tabletSettingsRequest = destination
                    tabletAccountOpen = true
                    true
                } else false
            } else null
        }
        // If a settings page is already on the main stack after a rotation, migrate it once.
        LaunchedEffect(tabletLayout, route) {
            if (tabletLayout && !tabletAccountOpen && (route == Routes.SETTINGS || route?.startsWith("settings/") == true)) {
                val entry = navController.currentBackStackEntry
                val destination = route?.let { pattern -> com.prism.music.ui.filledRoute(pattern) { entry?.arguments?.get(it)?.toString() } }
                if (navController.previousBackStackEntry != null && destination != null && navController.popBackStack()) {
                    tabletSettingsRequest = destination
                    tabletAccountOpen = true
                }
            }
        }
        var tabletPlayerExpanded by rememberSaveable { mutableStateOf(true) }
        val tabletPlayerState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        val tabletSettingsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        LaunchedEffect(tabletLayout, tabletPortrait, playerOpen, tabletAccountOpen) {
            tabletHandleGeneration++
            tabletHandleJob?.cancel()
            tabletHandleProgress = null
        }
        val tabletMode = when {
            !tabletLayout -> "none"
            playerOpen && song != null -> "immersive"
            tabletAccountOpen && tabletPlayerExpanded && song != null && !tabletPortrait -> "account-expanded"
            tabletAccountOpen -> "account"
            tabletPlayerExpanded && song != null && !tabletPortrait -> "expanded"
            else -> "minimized"
        }
        val tabletMotion = updateTransition(tabletMode, label = "tablet layout")
        // Retargetable springs for tablet pane geometry only. Clamp the spatial bounds, not the spring velocity.
        val accountSpring by tabletMotion.animateFloat(transitionSpec = { if (settings.reduceMotion) snap() else spring(dampingRatio = .88f, stiffness = Spring.StiffnessMediumLow) }, label = "account width") { if (it == "account" || it == "account-expanded") 1f else 0f }
        val rightSpring by tabletMotion.animateFloat(transitionSpec = { if (settings.reduceMotion) snap() else spring(dampingRatio = .86f, stiffness = Spring.StiffnessMediumLow) }, label = "right width") { if (it == "expanded" || it == "account-expanded" || it == "immersive") 1f else 0f }
        val immersiveSpring by tabletMotion.animateFloat(transitionSpec = { if (settings.reduceMotion) snap() else spring(dampingRatio = .9f, stiffness = Spring.StiffnessMediumLow) }, label = "immersive width") { if (it == "immersive") 1f else 0f }
        val accountProgress = accountSpring.coerceIn(0f, 1f)
        val rightProgress = tabletHandleProgress ?: rightSpring.coerceIn(0f, 1f)
        val immersiveAnimated = immersiveSpring.coerceIn(0f, 1f)
        val tabletImmersiveBack = remember { androidx.compose.animation.core.Animatable(1f) }
        var tabletImmersiveTracking by remember { mutableStateOf(false) }
        val immersiveProgress = if (tabletImmersiveTracking) tabletImmersiveBack.value else immersiveAnimated
        val paneAvailable = (window.widthDp.dp - cutoutStart - cutoutEnd).coerceAtLeast(0.dp)
        val dockedWidth = com.prism.music.ui.theme.AdaptivePlayerPolicy.playerWidth(paneAvailable.value).dp
        val accountWidth = if (tabletPortrait) com.prism.music.ui.theme.AdaptivePlayerPolicy.portraitSettingsWidth(paneAvailable.value).dp else dockedWidth
        val tabletDockedLogical = tabletLayout && !tabletPortrait && tabletPlayerExpanded && song != null
        val sliding = com.prism.music.ui.theme.AdaptivePlayerPolicy.slidingWorkspace(paneAvailable.value, accountProgress, rightProgress)
        val playerShift = if (tabletPortrait) 0.dp else sliding.playerShift.dp
        val tabletHeaderMiniWidth = if (tabletPortrait) {
            (paneAvailable * .34f).coerceIn(180.dp, 300.dp) * (1f - .25f * accountProgress)
        } else if (tabletDockedLogical) dockedWidth
        else com.prism.music.ui.theme.AdaptivePlayerPolicy.compressedPlayerWidth(dockedWidth.value, accountProgress).dp
        val tabletStatusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val tabletPaneTop = tabletStatusTop + 8.dp
        val tabletPeek = tabletDockedLogical && !playerOpen && (tabletAccountOpen || accountProgress > .02f)
        val tabletShowMini = !tabletDockedLogical && !playerOpen && rightProgress <= .025f
        val tabletMiniAmount = if (tabletLayout && song != null && !tabletDockedLogical && !playerOpen) (1f - rightProgress).coerceIn(0f, 1f) else 0f
        val tabletRightWidth = dockedWidth * rightProgress
        val tabletPlayerCorner = lerp(26.dp, 22.dp, rightProgress) * (1f - immersiveProgress)
        val railInset = if (tabletLayout) cutoutStart + (if (tabletPortrait) 0.dp else sliding.leading.dp) else if (useRail) cutoutStart + pinnedWidth else 0.dp
        // Room the pages leave at the bottom for the bar, the mini player and the system's own bar.
        val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val activePrimary = navController.currentBackStack.value.mapNotNull { entry ->
            tabs.firstOrNull { it.route != Routes.SEARCH && isSelected(it, entry.destination.route) }
        }.lastOrNull() ?: tabs.first()
        // A presentation choice, not a property of any destination. Search/player only mask it.
        var barCompact by rememberSaveable { mutableStateOf(false) }
        val playerCover = remember { com.prism.music.ui.components.PlayerCover() }
        val selection = remember { com.prism.music.ui.components.SongSelection() }
        var searchExpanded by rememberSaveable { mutableStateOf(false) }
        var searchVoice by rememberSaveable { mutableStateOf(false) }
        var searchFocus by rememberSaveable { mutableStateOf(false) }
        val searchActive = route?.substringBefore('?') == Routes.SEARCH
        val sharedSearch = !useRail && settings.navStyle == NavBarStyle.FLOATING
        val searchSession = remember { PrismSearchSession() }
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        val keyboardVisible = WindowInsets.isImeVisible
        val searchChrome = searchExpanded || searchActive
        LaunchedEffect(searchActive) { if (searchActive) searchExpanded = false }
        val chromeSong = song != null && !(searchActive && keyboardVisible)
        var tabletPanel by rememberSaveable { mutableStateOf(tabletPrefs.getString("panel", "none")?.takeIf { it in setOf("none", "queue", "lyrics") } ?: "none") }
        var retainedTabletPanel by rememberSaveable { mutableStateOf(if (tabletPanel == "none") "queue" else tabletPanel) }
        val canShowTabletPanel = useRail && !tabletLayout && window.widthDp >= 840 && song != null && !playerOpen && !searchActive && !keyboardVisible && !selection.selecting
        val tabletPanelTarget = canShowTabletPanel && tabletPanel != "none"
        val tabletPanelAnimation = animateFloatAsState(if (tabletPanelTarget) 1f else 0f,
            animationSpec = if (settings.reduceMotion) snap() else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "tabletPanel")
        val tabletPanelBack = remember { androidx.compose.animation.core.Animatable(1f) }
        var tabletPanelTracking by remember { mutableStateOf(false) }
        val tabletPanelProgress = if (tabletPanelTracking) tabletPanelBack.value else tabletPanelAnimation.value
        val tabletPanelWidth = com.prism.music.ui.theme.LargePanePolicy.panelWidth(window.widthDp.toFloat()).dp
        val dockFraction = com.prism.music.ui.theme.LargePanePolicy.dockFraction(window.widthDp.toFloat(), railInset.value, tabletPanelWidth.value)
        val tabletPanelInset = if (tabletLayout) cutoutEnd + (if (tabletPortrait) 0.dp else sliding.trailing.dp) else if (useRail) tabletPanelWidth * tabletPanelProgress * dockFraction else 0.dp
        // Header reserves the SAME right slot in both presentations; browsing alone reflows.
        val tabletPreview = tabletLayout && tabletPortrait && tabletAccountOpen && !playerOpen
        val tabletChromeShift = if (tabletPortrait) accountWidth * accountProgress else sliding.leading.dp
        val tabletChromeStart = cutoutStart + if (tabletDockedLogical || tabletPortrait) 0.dp else sliding.leading.dp
        val tabletHeaderWidth = (window.widthDp.dp - tabletChromeStart - cutoutEnd - 32.dp).coerceAtLeast(0.dp)
        val tabletTopRoom = if (tabletLayout) 8.dp else 0.dp
        val tabletContentInset = com.prism.music.ui.theme.AdaptivePlayerPolicy.contentInset((window.widthDp.dp - railInset - tabletPanelInset - 16.dp).value).dp
        val tabletBottomRoom = com.prism.music.ui.theme.AdaptivePlayerPolicy.bottomRoom(tabletHeaderWidth.value, tabletHeaderMiniWidth.value, song != null, tabletMiniAmount).dp
        val changeTabletPanel: (String) -> Unit = { kind ->
            if (kind != "none") retainedTabletPanel = kind
            tabletPanel = if (kind == tabletPanel) "none" else kind
            tabletPrefs.edit().putString("panel", tabletPanel).apply()
        }
        val compactEligible = settings.navHideOnScroll && !useRail && showChrome
        val compactChrome = compactEligible && barCompact
        LaunchedEffect(settings.navHideOnScroll) { if (!settings.navHideOnScroll) barCompact = false }
        val chromeMotion = if (settings.reduceMotion) snap<Float>() else spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)
        val compactProgress = animateFloatAsState(if (compactChrome) 1f else 0f, chromeMotion, label = "chromeCompact")
        val searchAnimated = animateFloatAsState(if (searchChrome) 1f else 0f,
            if (tabletLayout && !settings.reduceMotion) spring(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow) else chromeMotion, label = "chromeSearch")
        val searchBack = remember { androidx.compose.animation.core.Animatable(1f) }
        var searchTracking by remember { mutableStateOf(false) }
        var searchRouteExit by remember { mutableStateOf<androidx.compose.runtime.State<Float>?>(null) }
        val searchProgress = remember(searchAnimated, searchBack, tabletLayout) { derivedStateOf {
            if (searchTracking) searchBack.value else if (tabletLayout) searchAnimated.value else searchRouteExit?.value ?: searchAnimated.value
        } }
        val miniProgress = animateFloatAsState(if (chromeSong) 1f else 0f, chromeMotion, label = "chromeMini")
        // Same motion and geometry as the visible chrome. Read the animated values only in the consuming page.
        val bottomPadding by remember(navInset, useRail, tabletLayout, tabletBottomRoom, settings.navStyle, settings.navBarSize, settings.miniPlayerStyle, song != null, inSession, compactProgress, searchProgress, miniProgress) {
            derivedStateOf {
                (if (tabletLayout) 0.dp else navInset) + (if (tabletLayout) tabletBottomRoom else if (!useRail && settings.navStyle == NavBarStyle.FLOATING) {
                    PrismChromeGeometry.bounds(360f, compactProgress.value, searchProgress.value, miniProgress.value).height.dp + 16.dp
                } else {
                    (if (useRail) 16.dp else navHeight(settings.navStyle, settings.navBarSize) + (if (settings.navStyle == NavBarStyle.DOCKED) 0.dp else 16.dp)) +
                        (if (song != null) miniHeight(settings.miniPlayerStyle) + 8.dp else 0.dp)
                }) + (if (inSession) 42.dp else 0.dp)
            }
        }
        val searchBodyPadding by animateDpAsState(if (chromeSong) 144.dp else 80.dp,
            if (settings.reduceMotion) snap() else spring(dampingRatio = .9f, stiffness = Spring.StiffnessMediumLow), label = "searchInsets")
        val activateSearch: (Boolean) -> Unit = { voice ->
            searchVoice = voice
            searchFocus = !voice
            if (!searchActive) {
                searchExpanded = true
                navController.navigate(Routes.SEARCH) { launchSingleTop = true }
            }
        }
        val searchKeyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val searchFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val closeSearch: () -> Unit = {
            searchKeyboardController?.hide()
            searchFocusManager.clearFocus()
            searchExpanded = false
            searchVoice = false; searchFocus = false
            if (searchActive) navController.popBackStack()
        }
        androidx.activity.compose.PredictiveBackHandler(!tabletLayout && searchExpanded && !searchActive && !playerOpen && !keyboardVisible) { events ->
            searchBack.snapTo(searchAnimated.value)
            val startProgress = searchBack.value
            searchTracking = true
            try {
                events.collect { event -> if (!settings.reduceMotion) searchBack.snapTo(startProgress * (1f - event.progress.coerceIn(0f, 1f))) }
                searchExpanded = false
                searchBack.animateTo(0f, if (settings.reduceMotion) snap() else spring(dampingRatio = 1f))
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { searchBack.animateTo(1f, if (settings.reduceMotion) snap() else spring(dampingRatio = 1f)) }
                throw cancel
            } finally { searchTracking = false }
        }

        // Decided once: the tab Prism opens on is the root every other tab sits on, and the welcome
        // screen is a real destination, so signing in from it navigates inside a graph that already exists.
        val root = remember { (settings.startTab.takeIf { it != NavTab.SEARCH && it in settings.navTabs } ?: NavTab.HOME).tab().route }
        val start = remember { if (!settings.onboarded && !settings.isLoggedIn) Routes.WELCOME else root }
        val goRoot: () -> Unit = {
            navController.navigate(root) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }

        // Reuse Prism's root nested-scroll connection for all browsing containers. Only consumed
        // user input counts: flings, overscroll, programmatic scroll and layout changes do not.
        val scrollContractThreshold = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }
        val scrollDirection = remember(scrollContractThreshold) { PrismScrollDirection(scrollContractThreshold) }
        val browsing = route != null && !route.startsWith("settings") && route !in listOf(
            Routes.EQ, Routes.BACKGROUNDS, Routes.LOOK_SCAN, Routes.BLEND_SCAN, Routes.ACCOUNT,
            Routes.RECOGNIZE, Routes.IMPORT, Routes.IMPORT_REVIEW, Routes.PICK_ARTISTS, Routes.DESIGN_GALLERY,
        )
        val allowScroll by rememberUpdatedState(compactEligible && browsing && !searchChrome && !keyboardVisible &&
            !playerOpen && !playerCover.leaving && !playerCover.settled && !selection.selecting)
        val barScroll = remember(scrollDirection) {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    scrollDirection.consume(consumed.x, consumed.y, source == NestedScrollSource.UserInput, allowScroll, barCompact)
                        ?.let { barCompact = it }
                    return Offset.Zero
                }
                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                    scrollDirection.reset()
                    return androidx.compose.ui.unit.Velocity.Zero
                }
            }
        }
        // Reset only gesture evidence, never the presentation, on page and overlay changes.
        LaunchedEffect(backStack?.id, allowScroll) { scrollDirection.reset() }
        val barT by compactProgress

        LaunchedEffect(Unit) {
            c.player.errors.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
        LaunchedEffect(Unit) {
            c.together.events.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
        LaunchedEffect(Unit) {
            c.cast.events.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
        LaunchedEffect(Unit) {
            c.handoff.events.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
        com.prism.music.ui.components.HandoffDialogs()
        // Desk mode (#265, 1.8.0, off unless switched on): the ambient screen while charging and playing.
        com.prism.music.ui.tv.AmbientHost(onTv = false)
        LaunchedEffect(Unit) {
            deepLink.collect { uri -> if (uri != null) { handleDeepLink(uri, navigator, c); deepLink.value = null } }
        }

        var tabMotion by remember { mutableStateOf<Triple<String?, String, Int>?>(null) }
        LaunchedEffect(route, tabMotion) {
            val intent = tabMotion ?: return@LaunchedEffect
            if (route?.substringBefore('?') == intent.second.substringBefore('?')) {
                kotlinx.coroutines.delay(400)
                if (tabMotion == intent) tabMotion = null
            }
        }
        val selectTab: (String) -> Unit = select@{ r ->
            if (r == Routes.SEARCH) {
                if (searchActive) com.prism.music.ui.screens.SearchTabRetap.trigger()
                else if (tabletLayout) { searchExpanded = !searchExpanded }
                else if (useRail) activateSearch(false)
                else if (searchExpanded) closeSearch() else searchExpanded = true
                return@select
            }
            searchExpanded = false
            val currentTab = activePrimary.route
            val onRoot = route?.substringBefore('?') == r.substringBefore('?') && !searchActive
            if (r == currentTab && onRoot) return@select
            if (r == currentTab) {
                if (!navController.popBackStack(r, inclusive = false, saveState = false)) goRoot()
            } else {
                val from = tabs.indexOfFirst { it.route == currentTab }
                val to = tabs.indexOfFirst { it.route == r }
                tabMotion = Triple(route, r, PrismChromeGeometry.direction(from, to, false))
                navController.popBackStack(currentTab, inclusive = false, saveState = false)
                navController.navigate(r) {
                    popUpTo(root) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }

        // "Customize this" (1.7.3): the element tapped and, for a Home section, which one.
        var customizing by remember { mutableStateOf<Pair<com.prism.music.ui.components.CustomizeTarget, String?>?>(null) }
        // What's under the full player holds its purely visual motion still while the player hides it.
        val hiddenByPlayer = remember(playerCover) { { playerCover.hides } }
        // The playing bars stand still while the song is paused (#302); read where they're drawn.
        val musicPlaying = c.player.isPlaying.collectAsState()
        val playingNow = remember(musicPlaying) { { musicPlaying.value } }
        // What the song rows mark (liked, downloaded, video saved): collected here once, not by every row in view.
        val rowMarks = com.prism.music.ui.components.rememberRowMarks(c.library.likedIds, c.downloadState, c.downloadStandIns, c.videoState) { s -> c.downloads.playsFromPhone(s) }
        // Select many (1.8.3): the songs picked in a list, one selection for the app; Back ends it.
        androidx.activity.compose.BackHandler(selection.selecting && !playerOpen) { selection.clear() }
        CompositionLocalProvider(
            com.prism.music.ui.components.LocalRowMarks provides rowMarks,
            com.prism.music.ui.components.LocalSongSelection provides selection,
            com.prism.music.ui.components.LocalPlayerCover provides playerCover,
            com.prism.music.ui.components.LocalMusicPlaying provides playingNow,
            LocalNavigator provides navigator,
            LocalHazeState provides haze,
            com.prism.music.ui.theme.LocalRootAppearance provides rootAppearance,
            com.prism.music.ui.theme.LocalTabletOpticalMask provides tabletLayout,
            com.prism.music.ui.theme.LocalGlassPageRegistry provides glassPageRegistry,
            com.prism.music.ui.theme.LocalChromeStart provides (if (tabletLayout) 0.dp else railInset),
            com.prism.music.ui.screens.LocalTabletSettingsWorkspace provides false,
            com.prism.music.ui.components.LocalCustomize provides { t, k -> customizing = t to k },
        ) {
            // While the full player is open it covers everything else, so TalkBack shouldn't reach the screen, tabs and
            // mini player under it (they're only drawn, not hidden, to keep the player's slide smooth).
            val covered = playerOpen && song != null
            val underPlayer = Modifier.coveredByPlayer(covered && (!tabletLayout || tabletPortrait || immersiveProgress >= .98f))
            // "Hide it on the player" (Reddit, 1.7.9.1): the status bar goes as the player opens and comes back as it closes.
            LaunchedEffect(covered, settings.hideStatusBarPlayer) {
                val bars = com.prism.music.ui.components.SystemBars
                bars.playerUp = covered
                if (settings.hideStatusBarPlayer) bars.apply(rootView, bars.hidden(c.settings.current))
            }
            val edgeEnabled = showChrome && !tabletLayout && !selection.selecting &&
                ((!useRail && settings.navStyle == NavBarStyle.FLOATING && (!searchActive || sharedSearch) && (!keyboardVisible || searchActive)) ||
                    (useRail && song != null && !keyboardVisible && !playerOpen))
            val edgeModifier = if (searchActive) Modifier.imePadding() else Modifier
            val edgeInset = if (searchActive) (navInset - WindowInsets.ime.asPaddingValues().calculateBottomPadding()).coerceAtLeast(0.dp) else navInset
            val edgeBounds = if (useRail) Modifier.padding(start = railInset, end = tabletPanelInset) else Modifier
            val tabletEdgeHeight = com.prism.music.ui.theme.ScrollOpticsPolicy.bottomHeight(miniHeight(settings.miniPlayerStyle).value + 8f, edgeInset.value, inSession && route != Routes.TOGETHER).dp
            val workspaceGround = if (tabletLayout) androidx.compose.ui.graphics.lerp(rootAppearance.background.value, if (dark) Color.White else Color.Black, .045f) else if (dark) Color(0xFF101012) else Color(0xFFE5E5EA)
            Box(Modifier.fillMaxSize().background(if (tabletLayout) workspaceGround else MaterialTheme.colorScheme.background).then(if (tabletLayout) Modifier.clipToBounds() else Modifier)) {
                Box(
                    Modifier.fillMaxSize().then(underPlayer).nestedScroll(barScroll)
                        .pointerInput(scrollDirection) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                scrollDirection.reset()
                                try {
                                    do { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final) } while (e.changes.any { it.pressed })
                                } finally { scrollDirection.reset() }
                            }
                        }
                        // The page is copied only when glass will sample it (#343), on the background behind it (1.8.7).
                        .glassSource(haze, com.prism.music.ui.theme.glassSamplesThePage(Build.VERSION.SDK_INT, settings.liquidGlass, settings.frostedGlass), if (tabletLayout) workspaceGround else rootAppearance.background.value)
                        .then(if (settings.swipeTabs && !useRail && !searchChrome) swipeBetweenTabs(tabs, route, selectTab) else Modifier),
                ) {
                  CompositionLocalProvider(com.prism.music.ui.components.LocalHiddenByPlayer provides hiddenByPlayer) {
                    // The same cross-fade both ways, and for the back gesture too: left to its default,
                    // a predictive back (swipe from the edge) shrinks the page like a card instead.
                    // "Fades between screens" off (#227): pages swap at once, so a tap can't land on the one fading out.
                    val fadeMs = if (settings.behavior.screenFades) 700 else 0
                    // "Slide between screens" (#208, 1.7.9.2): a new page comes in from the side and Back takes it
                    // away the same way (from the left in right-to-left languages); the page underneath moves a little.
                    val motionOn = settings.behavior.screenFades && settings.behavior.pageSlide && !settings.reduceMotion
                    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                    fun tabIndex(r: String?) = tabs.indexOfFirst { it.route != Routes.SEARCH && it.route.substringBefore('?') == r?.substringBefore('?') }
                    fun direction(from: String?, to: String?, pop: Boolean): Int {
                        val a = tabIndex(from); val b = tabIndex(to)
                        val intent = tabMotion
                        if (a < 0 && intent != null && from == intent.first && to?.substringBefore('?') == intent.second.substringBefore('?')) return intent.third
                        return PrismChromeGeometry.direction(a, b, pop)
                    }
                    fun entering(from: String?, to: String?, pop: Boolean): EnterTransition {
                        if (settings.reduceMotion) return EnterTransition.None
                        if (to == Routes.SEARCH) return if (tabletLayout) fadeIn(tween(220)) else slideInVertically(tween(300)) { it } + fadeIn(tween(180))
                        if (from == Routes.SEARCH && pop) return fadeIn(tween(240))
                        if (!motionOn) return if (fadeMs == 0) EnterTransition.None else fadeIn(tween(240))
                        val d = direction(from, to, pop) * if (rtl) -1 else 1
                        val collection = if (pop) from else to
                        if (collection?.substringBefore('/') in setOf("artist", "album", "playlist")) {
                            return slideInHorizontally(tween(320)) { it * d / 6 } + fadeIn(tween(320), initialAlpha = if (pop) 1f else 0f)
                        }
                        return slideInHorizontally(tween(320)) { if (pop) (it * d * .15f).toInt() else it * d } + fadeIn(tween(180), initialAlpha = if (pop) 1f else 0f)
                    }
                    fun exiting(from: String?, to: String?, pop: Boolean): ExitTransition {
                        if (settings.reduceMotion) return ExitTransition.None
                        if (from == Routes.SEARCH && pop) return if (tabletLayout) fadeOut(tween(220)) else slideOutVertically(tween(300)) { it } + fadeOut(tween(240))
                        if (to == Routes.SEARCH) return fadeOut(tween(240))
                        if (!motionOn) return if (fadeMs == 0) ExitTransition.None else fadeOut(tween(240))
                        val d = direction(from, to, pop) * if (rtl) -1 else 1
                        val collection = if (pop) from else to
                        if (collection?.substringBefore('/') in setOf("artist", "album", "playlist")) {
                            return if (pop) slideOutHorizontally(tween(320)) { -it * d / 6 } + fadeOut(tween(320))
                            else fadeOut(tween(320), targetAlpha = 1f)
                        }
                        return slideOutHorizontally(tween(320)) { if (pop) -it * d else (-it * d * .15f).toInt() } + fadeOut(tween(240), targetAlpha = if (pop) 0f else 1f)
                    }
                    SharedTransitionLayout(Modifier.fillMaxSize().then(if (tabletLayout)
                        Modifier.padding(start = railInset + 8.dp, end = tabletPanelInset + 8.dp, top = tabletPaneTop, bottom = navInset + 8.dp)
                            .offset(x = if (tabletPortrait) accountWidth * accountProgress else 0.dp)
                            .consumeWindowInsets(PaddingValues(top = tabletPaneTop, bottom = navInset + 8.dp))
                            .clip(RoundedCornerShape(22.dp))
                            .coveredByPlayer(tabletPreview)
                            .background(MaterialTheme.colorScheme.background)
                        else Modifier.padding(end = tabletPanelInset))) {
                    CompositionLocalProvider(LocalCollectionTransition provides this.takeIf { motionOn },
                        com.prism.music.ui.theme.LocalTabletBrowsingChrome provides if (tabletLayout) com.prism.music.ui.theme.TabletBrowsingChrome(tabletTopRoom, tabletContentInset) else null) {
                    NavHost(
                        navController, startDestination = start,
                        enterTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeIn(tween(360)) else entering(initialState.destination.route, targetState.destination.route, false) },
                        exitTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeOut(tween(360), targetAlpha = 1f) else exiting(initialState.destination.route, targetState.destination.route, false) },
                        popEnterTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeIn(tween(360), initialAlpha = 1f) else entering(initialState.destination.route, targetState.destination.route, true) },
                        popExitTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeOut(tween(360)) else exiting(initialState.destination.route, targetState.destination.route, true) },
                        predictivePopEnterTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeIn(tween(360), initialAlpha = 1f) else entering(initialState.destination.route, targetState.destination.route, true) },
                        predictivePopExitTransition = { if (motionOn && navigator.linked(initialState.id, targetState.id)) fadeOut(tween(360, easing = androidx.compose.animation.core.CubicBezierEasing(.65f, 0f, 1f, 1f))) else exiting(initialState.destination.route, targetState.destination.route, true) },
                    ) {
                        collectionComposable(Routes.WELCOME) {
                            WelcomeScreen(
                                onSignIn = { navController.navigate(Routes.LOGIN) },
                                // A Prism Account (on this phone), then a few artists, so the mixes and Release Radar have
                                // something to start from.
                                onAccount = { navController.navigate(Routes.ACCOUNT + "?onboarding=true") },
                                onSkip = { navController.navigate(Routes.PICK_ARTISTS + "?onboarding=true") },
                            )
                        }
                        collectionComposable(
                            Routes.ACCOUNT + "?onboarding={onboarding}",
                            listOf(navArgument("onboarding") { type = NavType.BoolType; defaultValue = false }),
                        ) {
                            val onboarding = it.arguments?.getBoolean("onboarding") == true
                            ScreenBackdrop(BackdropScreen.SETTINGS) {
                                com.prism.music.ui.screens.PrismAccountScreen(onboarding, if (onboarding) 0.dp else bottomPadding) {
                                    if (onboarding) navController.navigate(Routes.PICK_ARTISTS + "?onboarding=true") else navController.popBackStack()
                                }
                            }
                        }
                        collectionComposable(
                            Routes.PICK_ARTISTS + "?onboarding={onboarding}",
                            listOf(navArgument("onboarding") { type = NavType.BoolType; defaultValue = false }),
                        ) {
                            val onboarding = it.arguments?.getBoolean("onboarding") == true
                            ScreenBackdrop(BackdropScreen.HOME) {
                                com.prism.music.ui.screens.PickArtistsScreen(onboarding, if (onboarding) 0.dp else bottomPadding) {
                                    if (onboarding) { c.settings.setOnboarded(true); goRoot() } else navController.popBackStack()
                                }
                            }
                        }
                        collectionComposable(Routes.NEW_RELEASES) { ScreenBackdrop(BackdropScreen.HOME) { com.prism.music.ui.screens.NewReleasesScreen(bottomPadding) } }
                        collectionComposable(Routes.EXCLUSIONS) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.screens.ExclusionsScreen(bottomPadding) } }
                        // 1.8.1: Bring your history, and its "Needs a look".
                        collectionComposable(Routes.BRING_HISTORY) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.screens.BringHistoryScreen(bottomPadding) } }
                        collectionComposable(Routes.IMPORT_REVIEW) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.screens.ImportReviewScreen(bottomPadding) } }
                        collectionComposable(
                            Routes.RECOGNIZE + "?start={start}",
                            listOf(navArgument("start") { type = NavType.BoolType; defaultValue = false }),
                        ) {
                            ScreenBackdrop(BackdropScreen.SEARCH) { com.prism.music.ui.screens.RecognizeScreen(it.arguments?.getBoolean("start") == true, bottomPadding) }
                        }
                        collectionComposable(Routes.RECOGNIZED) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.RecognizedScreen(bottomPadding) } }
                        collectionComposable(Routes.BLENDS) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.BlendsScreen(bottomPadding) } }
                        collectionComposable(Routes.BLEND_SCAN) {
                            com.prism.music.ui.screens.BlendScanScreen { code ->
                                navController.popBackStack()
                                c.blends.pending.value = code
                            }
                        }
                        collectionComposable("blend/{who}", listOf(navArgument("who") { type = NavType.StringType })) {
                            ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.BlendScreen(it.arguments?.getString("who")!!, bottomPadding) }
                        }
                        collectionComposable("mix/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            Beside { CollectionScreen(CollectionType.MIX, it.arguments?.getString("id")!!, null, bottomPadding) }
                        }
                        collectionComposable(Routes.HOME) { ScreenBackdrop(BackdropScreen.HOME, tabletScrollsUnderChrome = true) { HomeScreen(bottomPadding) } }
                        collectionComposable(Routes.SEARCH) {
                            val visibility = com.prism.music.ui.LocalCollectionVisibility.current
                            if (visibility != null) {
                                val motion = visibility.transition
                                val exit = motion.animateFloat(transitionSpec = { if (settings.reduceMotion) snap() else tween(300) }, label = "Search chrome exit") {
                                    if (it == androidx.compose.animation.EnterExitState.PostExit) 0f else 1f
                                }
                                val exiting = motion.currentState == androidx.compose.animation.EnterExitState.Visible &&
                                    (motion.targetState == androidx.compose.animation.EnterExitState.PostExit || exit.value < .999f)
                                SideEffect { if (exiting) searchRouteExit = exit else if (searchRouteExit === exit) searchRouteExit = null }
                                androidx.compose.runtime.DisposableEffect(exit) { onDispose { if (searchRouteExit === exit) searchRouteExit = null } }
                            }
                            ScreenBackdrop(BackdropScreen.SEARCH) {
                            SearchScreen(bottomPadding = if (sharedSearch) searchBodyPadding else bottomPadding,
                                initialFocus = searchFocus, initialVoice = searchVoice,
                                showMini = !playerOpen && !useRail, onOpenPlayer = { playerOpen = true }, onActivated = { searchFocus = false; searchVoice = false },
                                external = if (sharedSearch || tabletLayout) searchSession else null)
                        } }
                        collectionComposable(Routes.LIBRARY) { ScreenBackdrop(BackdropScreen.LIBRARY) { LibraryScreen(bottomPadding) } }
                        collectionComposable(Routes.REPLAY) { ScreenBackdrop(BackdropScreen.REPLAY) { ReplayScreen(bottomPadding) } }
                        collectionComposable(Routes.SETTINGS) { ScreenBackdrop(BackdropScreen.SETTINGS) { SettingsScreen(bottomPadding) } }
                        collectionComposable(
                            Routes.BACKGROUNDS + "?player={player}",
                            listOf(navArgument("player") { type = NavType.BoolType; defaultValue = false }),
                        ) {
                            val player = it.arguments?.getBoolean("player") == true
                            ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.screens.BackgroundsScreen(bottomPadding, forPlayer = player) }
                        }
                        collectionComposable(
                            "settings/{section}?find={find}",
                            listOf(
                                navArgument("section") { type = NavType.StringType },
                                navArgument("find") { type = NavType.StringType; nullable = true; defaultValue = null },
                            ),
                        ) {
                            ScreenBackdrop(BackdropScreen.SETTINGS) {
                                // 1.8.4: a page of the map by its key, or an old page's key (an alias), resolved by Settings itself.
                                SettingsScreen(bottomPadding, key = it.arguments?.getString("section"), find = it.arguments?.getString("find"))
                            }
                        }
                        collectionComposable(Routes.EQ) { ScreenBackdrop(BackdropScreen.SETTINGS) { EqualizerScreen(bottomPadding) } }
                        collectionComposable(Routes.CATALOGUE + "?find={find}", listOf(navArgument("find") { type = NavType.StringType; nullable = true; defaultValue = null })) { ScreenBackdrop(BackdropScreen.HOME) { CatalogueScreen(bottomPadding) } }
                        collectionComposable(Routes.MOODS) { ScreenBackdrop(BackdropScreen.SEARCH) { com.prism.music.ui.screens.MoodsScreen(bottomPadding) } }
                        collectionComposable(Routes.EXPLORE) { ScreenBackdrop(BackdropScreen.SEARCH) { com.prism.music.ui.screens.ExploreScreen(bottomPadding) } }
                        collectionComposable(Routes.IMPORT) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.ImportScreen(bottomPadding) } }
                        collectionComposable(Routes.DESIGN_GALLERY) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.components.DesignGallery(bottomPadding) } }
                        collectionComposable(Routes.SUPPORTERS) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.screens.settings.SupportersScreen(bottomPadding) } }
                        // 1.8.8: the Guide and its topics. HOOK (part B): onFirstSteps = start First steps again.
                        collectionComposable(Routes.GUIDE) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.tour.GuideScreen(bottomPadding, onFirstSteps = { com.prism.music.ui.tour.FirstSteps.start(context) { com.prism.music.ui.tour.FirstSteps.quickPick?.let { c.player.cue(it) } } }) } }
                        collectionComposable(Routes.guideTopic("{topic}")) { ScreenBackdrop(BackdropScreen.SETTINGS) { com.prism.music.ui.tour.GuideTopicScreen(bottomPadding, it.arguments?.getString("topic")) } }
                        collectionComposable(Routes.TOGETHER) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.TogetherScreen(bottomPadding) } }
                        collectionComposable(Routes.PODCASTS) { ScreenBackdrop(BackdropScreen.LIBRARY, tabletScrollsUnderChrome = true) { com.prism.music.ui.screens.PodcastsScreen(bottomPadding) } }
                        collectionComposable(Routes.UPLOADS) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.UploadsScreen(bottomPadding) } }
                        collectionComposable(Routes.SAVED) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.SavedWhilePlayingScreen(bottomPadding) } }
                        collectionComposable("podcast/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            Beside { com.prism.music.ui.screens.PodcastScreen(it.arguments?.getString("id")!!, bottomPadding) }
                        }
                        collectionComposable(Routes.DOWNLOADS) { Beside { CollectionScreen(CollectionType.DOWNLOADS, "downloads", null, bottomPadding) } }
                        collectionComposable("folder/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.FolderScreen(it.arguments?.getString("id")!!, bottomPadding) }
                        }
                        collectionComposable(Routes.LOCAL) { ScreenBackdrop(BackdropScreen.LIBRARY) { com.prism.music.ui.screens.LocalMusicScreen(bottomPadding) } }
                        collectionComposable(Routes.LOGIN) {
                            LoginScreen(
                                onDone = goRoot,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        collectionComposable(Routes.DISCORD_LOGIN) {
                            com.prism.music.ui.screens.DiscordLoginScreen(onBack = { navController.popBackStack() })
                        }
                        collectionComposable(Routes.SPOTIFY_BEFORE) {
                            com.prism.music.ui.screens.SpotifyBeforeScreen(
                                onSignIn = { navController.navigate(Routes.SPOTIFY_LOGIN) },
                                onBack = { navController.popBackStack() },
                            )
                        }
                        collectionComposable(Routes.SPOTIFY_LOGIN) {
                            com.prism.music.ui.screens.SpotifyLoginScreen(
                                // Signed in: back past "Before you sign in" to where the listener came from.
                                onDone = { if (!navController.popBackStack(Routes.SPOTIFY_BEFORE, inclusive = true)) navController.popBackStack() },
                                onBack = { navController.popBackStack() },
                            )
                        }
                        collectionComposable(Routes.LOGIN_ADD) {
                            LoginScreen(
                                onDone = goRoot,
                                onBack = { navController.popBackStack() },
                                addAccount = true,
                            )
                        }
                        collectionComposable("album/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            Beside { CollectionScreen(CollectionType.ALBUM, it.arguments?.getString("id")!!, null, bottomPadding) }
                        }
                        collectionComposable("playlist/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            val id = it.arguments?.getString("id")!!
                            // A playlist made in Prism (kept on the phone) opens on the same page, from the phone.
                            val type = if (com.prism.music.data.PrismLibrary.isPrismList(id)) CollectionType.PRISM else CollectionType.PLAYLIST
                            // A tag found by Search (1.8.3) comes as a playlist: its own page.
                            if (id.startsWith(com.prism.music.ui.screens.TAG_PAGE)) Beside { CollectionScreen(CollectionType.TAG, id.removePrefix(com.prism.music.ui.screens.TAG_PAGE), null, bottomPadding) }
                            else Beside { CollectionScreen(type, id, null, bottomPadding) }
                        }
                        collectionComposable("tag/{name}", listOf(navArgument("name") { type = NavType.StringType })) {
                            Beside { CollectionScreen(CollectionType.TAG, it.arguments?.getString("name")!!, null, bottomPadding) }
                        }
                        collectionComposable("library-search?q={q}", listOf(navArgument("q") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                            Beside { com.prism.music.ui.screens.LibrarySearchScreen(it.arguments?.getString("q").orEmpty(), bottomPadding) }
                        }
                        collectionComposable("liked?genre={genre}", listOf(navArgument("genre") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                            Beside { CollectionScreen(CollectionType.LIKED, "liked", it.arguments?.getString("genre"), bottomPadding) }
                        }
                        collectionComposable("artist/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            Beside { ArtistScreen(it.arguments?.getString("id")!!, bottomPadding) }
                        }
                        collectionComposable(
                            "browse/{id}?params={params}&title={title}",
                            listOf(
                                navArgument("id") { type = NavType.StringType },
                                navArgument("params") { type = NavType.StringType; defaultValue = "" },
                                navArgument("title") { type = NavType.StringType; defaultValue = "" },
                            ),
                        ) {
                            Beside {
                                BrowseScreen(
                                    it.arguments?.getString("id")!!,
                                    it.arguments?.getString("params")?.takeIf { p -> p.isNotBlank() },
                                    it.arguments?.getString("title") ?: "",
                                    bottomPadding,
                                )
                            }
                        }
                    }
                    }
                    }
                  }
                    if (edgeEnabled) {
                        val edgeHeight = if (useRail) tabletEdgeHeight else com.prism.music.ui.theme.ChromeEdgeHeight(compactProgress, searchProgress, miniProgress, edgeInset, inSession && route != Routes.TOGETHER)
                        com.prism.music.ui.theme.ChromeEdgeTint(rootAppearance.background, edgeHeight, Modifier.align(Alignment.BottomCenter).then(edgeModifier).then(edgeBounds))
                    }
                }
                if (edgeEnabled && !playerCover.hides && !settings.performanceMode && com.prism.music.ui.theme.glassSamplesThePage(Build.VERSION.SDK_INT, settings.liquidGlass, settings.frostedGlass)) {
                    val edgeHeight = if (useRail) tabletEdgeHeight else com.prism.music.ui.theme.ChromeEdgeHeight(compactProgress, searchProgress, miniProgress, edgeInset, inSession && route != Routes.TOGETHER)
                    com.prism.music.ui.theme.ChromeEdgeBlur(haze, edgeHeight, Modifier.align(Alignment.BottomCenter).then(edgeModifier).then(edgeBounds))
                }

                // The medium-window legacy rail remains available; expanded tablets have distinct chrome.
                CompositionLocalProvider(com.prism.music.ui.components.LocalHiddenByPlayer provides hiddenByPlayer) {
                if (tabletLayout) {
                    val bottomBarModifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(underPlayer)
                        .padding(start = tabletChromeStart, end = cutoutEnd).navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 10.dp)
                        .offset(x = if (tabletDockedLogical || tabletPortrait) tabletChromeShift else 0.dp)
                        .coveredByPlayer(tabletPreview)
                    com.prism.music.ui.theme.AdaptiveGlassContent(rootAppearance.background.value) {
                        if (!selection.selecting) Box(bottomBarModifier) {
                            TabletWorkspaceHeader(playerWidth = tabletHeaderMiniWidth, reservePlayer = song != null,
                                showMini = tabletShowMini && !selection.selecting && !playerOpen && !keyboardVisible,
                                nav = {
                                    TabletWorkspaceNavigation(tabs, activePrimary.route, settings.reduceMotion,
                                        searching = searchChrome, searchActive = searchActive, searchFraction = searchProgress.value, session = searchSession,
                                        activationAllowed = !searchTracking, initialFocus = searchFocus, initialVoice = searchVoice,
                                        onActivated = { searchFocus = false; searchVoice = false },
                                        onMenu = { if (tabletAccountOpen) closeTabletAccount() else openTabletAccount() },
                                        onSelect = selectTab, onSearch = { if (searchChrome) closeSearch() else searchExpanded = true },
                                        onOpenSearch = { voice -> if (!searchTracking) activateSearch(voice) }, onCloseSearch = closeSearch)
                                }, mini = {
                                    MiniPlayer(Modifier.fillMaxWidth(), chromeHeight = com.prism.music.ui.theme.AdaptivePlayerPolicy.CAPSULE_HEIGHT.dp, tabletDock = true, tabletCompressed = tabletAccountOpen, tabletCompression = accountProgress) {
                                        tabletHandleGeneration++; tabletHandleJob?.cancel(); tabletHandleProgress = null
                                        if (tabletAccountOpen) closeTabletAccount()
                                        if (tabletPortrait) playerOpen = true else tabletPlayerExpanded = true
                                    }
                                })
                        }
                    }
                    // The inactive preview is a sibling over browsing and chrome. The click is consumed
                    // on release, so the gesture that restores focus cannot activate a child control.
                    if (tabletPreview) {
                        Box(Modifier.align(Alignment.CenterStart).fillMaxSize()
                            .padding(start = cutoutStart + accountWidth * accountProgress + 8.dp,
                                end = cutoutEnd + if (tabletDockedLogical) 52.dp else 0.dp)
                            .clickable(interactionSource = null, indication = null,
                                onClickLabel = "Restore browsing", onClick = closeTabletAccount))
                    }
                    if (accountProgress > .001f) {
                        // One independently rounded Settings pane, measured at the final width. The NavHost below
                        // owns the settings stack; selecting a preference never replaces the browsing destination.
                        Box(Modifier.align(Alignment.CenterStart).then(underPlayer)
                            .padding(start = cutoutStart + 8.dp, top = tabletPaneTop, bottom = navInset + 8.dp + if (tabletPortrait) tabletBottomRoom else 0.dp)
                            .fillMaxHeight().width(accountWidth * accountProgress).clip(RoundedCornerShape(22.dp))
                            .background(if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))) {
                            tabletSettingsState.SaveableStateProvider("tablet-settings") {
                            TabletSettingsPane(tabletSettingsNav, Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                                .width(accountWidth).fillMaxHeight().consumeWindowInsets(PaddingValues(top = tabletPaneTop, bottom = navInset + 8.dp)),
                                settings.reduceMotion, closeTabletAccount, requestedRoute = tabletSettingsRequest, onRequestHandled = { tabletSettingsRequest = null }, onExternal = { destination ->
                                    closeTabletAccount(); navigator.go(destination)
                                }, openPlayer = { closeTabletAccount(); if (tabletPortrait) playerOpen = true else tabletPlayerExpanded = true })
                            }
                        }
                    }
                    if (inSession && route != Routes.TOGETHER && !playerOpen) TogetherPill(together,
                        Modifier.align(Alignment.BottomCenter).padding(start = railInset, end = tabletPanelInset).navigationBarsPadding().padding(bottom = tabletBottomRoom + 8.dp)) { navigator.go(Routes.TOGETHER) }
                    androidx.activity.compose.BackHandler(tabletAccountOpen && !playerOpen && !keyboardVisible && !searchChrome) {
                        if (tabletSettingsNav.previousBackStackEntry == null || !tabletSettingsNav.popBackStack()) closeTabletAccount()
                    }
                    androidx.activity.compose.PredictiveBackHandler(playerOpen && song != null && tabletHandleProgress == null) { events ->
                        tabletImmersiveBack.snapTo(immersiveAnimated)
                        val startProgress = tabletImmersiveBack.value
                        tabletImmersiveTracking = true
                        try {
                            events.collect { event -> if (!settings.reduceMotion) tabletImmersiveBack.snapTo(startProgress * (1f - event.progress.coerceIn(0f, 1f))) }
                            playerOpen = false
                            tabletImmersiveBack.animateTo(0f, if (settings.reduceMotion) snap() else spring(dampingRatio = .9f, stiffness = Spring.StiffnessMediumLow))
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                tabletImmersiveBack.animateTo(startProgress, if (settings.reduceMotion) snap() else spring(dampingRatio = .9f, stiffness = Spring.StiffnessMediumLow))
                            }
                            throw cancel
                        } finally { tabletImmersiveTracking = false }
                    }
                }
                if (useRail && !tabletLayout) {
                    NavRail(
                        tabs, route, settings, { destination ->
                            if (expandedRail && !sidebarPinned) { sidebarExpanded = false; tabletPrefs.edit().putBoolean("expanded", false).apply() }
                            selectTab(destination)
                        },
                        Modifier.align(Alignment.CenterStart).then(underPlayer).padding(start = cutoutStart).fillMaxHeight(),
                        width = railWidth, expandable = canExpandRail, expanded = expandedRail, pinned = sidebarPinned,
                        onToggle = { sidebarExpanded = !sidebarExpanded; tabletPrefs.edit().putBoolean("expanded", sidebarExpanded).apply() },
                        onPin = { sidebarPinned = !sidebarPinned; tabletPrefs.edit().putBoolean("pinned", sidebarPinned).apply() },
                        panelAvailable = canShowTabletPanel, panel = tabletPanel, onPanel = changeTabletPanel,
                        expandedWidth = com.prism.music.ui.theme.LargePanePolicy.sidebarWidth(window.widthDp.toFloat()).dp,
                        onDestination = { destination ->
                            if (expandedRail && !sidebarPinned) { sidebarExpanded = false; tabletPrefs.edit().putBoolean("expanded", false).apply() }
                            navigator.go(destination)
                        },
                    )
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(underPlayer)
                            .padding(start = railInset, end = tabletPanelInset).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(inSession && route != Routes.TOGETHER, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                            TogetherPill(together, Modifier.padding(bottom = 8.dp)) { navigator.go(Routes.TOGETHER) }
                        }
                        AnimatedVisibility(song != null && !playerOpen && !selection.selecting, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                            MiniPlayer(Modifier.widthIn(max = 720.dp).customizable(com.prism.music.ui.components.CustomizeTarget.MINI_PLAYER)) { playerOpen = true }
                        }
                    }
                }
                // Independent supporting pane: the same native Queue/Lyrics components as the wide player.
                // Keep its last content mounted through the width animation and predictive cancellation.
                if (useRail && !tabletLayout && tabletPanelProgress > .005f && song != null) {
                    val panelSong = song
                    GlassSurface(Modifier.align(Alignment.CenterEnd).then(underPlayer).fillMaxHeight().width(tabletPanelWidth * tabletPanelProgress).clipToBounds(),
                        shape = RoundedCornerShape(0.dp), adaptive = true, refract = false, elevation = 0.dp) {
                        Column(Modifier.fillMaxHeight().width(tabletPanelWidth).statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (retainedTabletPanel == "lyrics") "Lyrics" else "Queue", modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge, maxLines = 1)
                                androidx.compose.material3.IconButton(onClick = { changeTabletPanel("none") }) { Icon(PrismIcons.Close, "Close panel") }
                            }
                            androidx.compose.animation.Crossfade(retainedTabletPanel, Modifier.weight(1f).fillMaxWidth(),
                                animationSpec = if (settings.reduceMotion) snap() else tween(com.prism.music.ui.theme.PrismMotionPolicy.PANEL_MS), label = "tabletPanelContent") { kind ->
                                if (kind == "lyrics" && panelSong != null) {
                                    val lyrics = com.prism.music.ui.player.rememberLyricsState(panelSong, opened = true)
                                    com.prism.music.ui.player.LyricsPanel(lyrics, musicPlaying.value, controlsOpen = true,
                                        onRevealControls = {}, onHideControls = {}, modifier = Modifier.fillMaxSize(), lyricsGround = false)
                                } else com.prism.music.ui.player.InlineQueue(onRevealPlayer = {}, onHidePlayer = {}, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                androidx.activity.compose.PredictiveBackHandler(tabletPanelTarget && !selection.selecting) { events ->
                    tabletPanelBack.snapTo(tabletPanelAnimation.value)
                    val startProgress = tabletPanelBack.value
                    tabletPanelTracking = true
                    try {
                        events.collect { event -> if (!settings.reduceMotion) tabletPanelBack.snapTo(startProgress * (1f - event.progress.coerceIn(0f, 1f))) }
                        changeTabletPanel("none")
                        tabletPanelBack.animateTo(0f, if (settings.reduceMotion) snap() else spring(dampingRatio = 1f))
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            tabletPanelBack.animateTo(1f, if (settings.reduceMotion) snap() else spring(dampingRatio = 1f))
                        }
                        throw cancel
                    } finally { tabletPanelTracking = false }
                }
                // Select many: its bar in the place of the mini player and tabs while songs are picked.
                val picking = selection.selecting && showChrome
                if (picking) com.prism.music.ui.components.SelectionBar(
                    selection,
                    Modifier.align(Alignment.BottomCenter).then(underPlayer).padding(start = if (useRail) railInset else 0.dp, end = if (tabletLayout) tabletPanelInset else 0.dp)
                        .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                )
                // Floating chrome: mini player + tab bar
                if (showChrome && !useRail && !picking && (!searchActive || sharedSearch)) {
                    val docked = settings.navStyle == NavBarStyle.DOCKED
                    val keyboard = WindowInsets.ime
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(underPlayer)
                            .graphicsLayer { alpha = if (!searchActive && com.prism.music.ui.theme.hiddenByKeyboard(keyboard.getBottom(this), size.height)) 0f else 1f }
                            .then(if (docked) Modifier else Modifier.navigationBarsPadding().then(if (searchActive) Modifier.imePadding() else Modifier).padding(horizontal = 12.dp, vertical = 8.dp)),
                    ) {
                        AnimatedVisibility(inSession && route != Routes.TOGETHER, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                            TogetherPill(together, Modifier.padding(bottom = 8.dp)) { navigator.go(Routes.TOGETHER) }
                        }
                        // "Joined to the tab bar" (1.7.6): one piece of glass, the mini player on top of the tabs.
                        if (settings.navStyle == NavBarStyle.FLOATING) {
                            com.prism.music.ui.theme.AdaptiveGlassContent(rootAppearance.background.value) {
                            PrismGlassChrome(tabs, activePrimary, settings, compactChrome, searchChrome, compactProgress, searchProgress, miniProgress,
                                onExpand = { scrollDirection.reset(); barCompact = false }, onSelect = selectTab,
                                onSearch = { if (searchChrome) closeSearch() else searchExpanded = true }, onActivateSearch = activateSearch,
                                onOpenPlayer = { playerOpen = true }, searchActive = searchActive,
                                searchSession = searchSession, initialFocus = searchFocus, initialVoice = searchVoice,
                                onActivated = { searchVoice = false; searchFocus = false })
                            }
                        } else {
                        val joined = settings.miniPlayerJoined && settings.navStyle == NavBarStyle.FLOATING
                        if (!joined) AnimatedVisibility(song != null && !playerOpen, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                            // Spectrum's bar (the Card style over the docked tab bar) sits right on the tab bar, edge to edge.
                            val flush = docked && settings.miniPlayerStyle == MiniPlayerStyle.CARD && !(settings.liquidGlass || settings.frostedGlass)
                            MiniPlayer(
                                (if (flush) Modifier else Modifier.padding(bottom = 8.dp).then(if (docked) Modifier.padding(horizontal = 10.dp) else Modifier))
                                    .customizable(com.prism.music.ui.components.CustomizeTarget.MINI_PLAYER),
                            ) { playerOpen = true }
                        }
                        val joinedMini: (@Composable () -> Unit)? = if (!joined) null else ({
                            AnimatedVisibility(song != null && !playerOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                MiniPlayer(Modifier.customizable(com.prism.music.ui.components.CustomizeTarget.MINI_PLAYER), bare = true) { playerOpen = true }
                            }
                        })
                        Box(Modifier.customizable(com.prism.music.ui.components.CustomizeTarget.TAB_BAR)) { TabBar(tabs, activePrimary.route, barT, settings, joinedMini, selectTab) }
                        }
                    }
                }
                }

                // "Cover flies into place" (#199): the player fades in while the mini player's cover flies to its spot.
                val flight = !tabletLayout && settings.view.coverFlight && !settings.reduceMotion
                // #223: and back the same way, when it's the player's cover that's showing. Watched through derivedStateOf as
                // the cover's place changes with every frame of a drag, and this scope mustn't recompose for each one.
                val coverKnown by remember { androidx.compose.runtime.derivedStateOf { com.prism.music.ui.player.CoverFlight.player != null } }
                val flyBack = !tabletLayout && com.prism.music.ui.player.CoverFlight.returnsWith(settings.view.coverFlight, settings.view.coverFlightBack, settings.reduceMotion) && coverKnown
                LaunchedEffect(playerOpen) {
                    if (!playerOpen) {
                        if (flyBack) com.prism.music.ui.player.CoverFlight.flyBack(song?.id)
                        com.prism.music.ui.player.CoverFlight.player = null
                        com.prism.music.ui.player.CoverFlight.clearFullCredits()
                    // #562: over a canvas that is up for this song, no flight: the player fades in as it does over a video.
                    } else if (flight) com.prism.music.ui.player.CoverFlight.open(song?.id)
                }
                // #354: what the player shows for this song, ready before it's opened.
                val artAhead = song?.takeIf { !playerOpen }?.let { c.covers.art(it) }
                if (artAhead != null) {
                    val warmContext = androidx.compose.ui.platform.LocalContext.current
                    LaunchedEffect(artAhead, settings.fullBleedArtwork, settings.player.background, settings.player.blur) {
                        // Not as the song starts, whose own start comes first, nor for a song skipped straight past.
                        kotlinx.coroutines.delay(1_500)
                        runCatching {
                            com.prism.music.ui.player.warmPlayerArt(
                                warmContext, artAhead, settings.fullBleedArtwork,
                                meshToo = settings.player.background != com.prism.music.data.prefs.PlayerBackground.GRADIENT,
                                blurStrength = settings.player.blur,
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    (playerOpen || (tabletLayout && (if (tabletPortrait) immersiveProgress > .025f else rightProgress > .005f || immersiveProgress > .025f))) && song != null,
                    modifier = if (tabletLayout) Modifier.align(Alignment.BottomEnd)
                        .padding(end = (cutoutEnd + 8.dp) * (1f-immersiveProgress),
                            top = tabletPaneTop * (1f-immersiveProgress),
                            bottom = (navInset + 10.dp) * (1f-immersiveProgress))
                        .offset(x = playerShift * (1f - immersiveProgress))
                        .clip(RoundedCornerShape(tabletPlayerCorner))
                        .tabletPaneBounds(if (tabletPortrait) tabletHeaderMiniWidth else dockedWidth, rightProgress, immersiveProgress) else Modifier,
                    enter = if (tabletLayout) EnterTransition.None else if (flight) fadeIn(tween(com.prism.music.ui.player.CoverFlight.FLIGHT_MS))
                        else com.prism.music.ui.player.playerSlideIn(settings.reduceMotion),
                    exit = if (tabletLayout) ExitTransition.None else if (flyBack) fadeOut(tween(com.prism.music.ui.player.CoverFlight.FLIGHT_MS))
                        else com.prism.music.ui.player.playerSlideOut(settings.reduceMotion),
                ) {
                    // Settled once it's done sliding in; no longer the moment it starts to leave.
                    val settled = transition.currentState == androidx.compose.animation.EnterExitState.Visible &&
                        transition.targetState == androidx.compose.animation.EnterExitState.Visible
                    val leaving = transition.targetState != androidx.compose.animation.EnterExitState.Visible
                    androidx.compose.runtime.SideEffect { playerCover.settled = settled && (!tabletLayout || immersiveProgress >= .999f); playerCover.leaving = leaving && (!tabletLayout || playerOpen) }
                    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { playerCover.settled = false; playerCover.leaving = false } }
                    Box(Modifier.customizable(com.prism.music.ui.components.CustomizeTarget.PLAYER)) {
                        if (tabletLayout) {
                            val docked = !tabletPortrait && immersiveProgress < .94f
                            val paneWindow = if (docked) window.copy(widthDp = dockedWidth.value.toInt().coerceAtMost(599), landscape = false, tabletop = false, hinge = null) else if (tabletPortrait) window.copy(widthDp = window.widthDp.coerceAtMost(839), landscape = false) else window
                            CompositionLocalProvider(com.prism.music.ui.theme.LocalWindowLayout provides paneWindow) {
                                Box(Modifier.fillMaxSize()) {
                                    tabletPlayerState.SaveableStateProvider("tablet-player") {
                                        Box(Modifier.fillMaxSize().coveredByPlayer(tabletPeek)) {
                                        NowPlayingScreen(docked = docked, adaptivePane = true, tabletPortrait = tabletPortrait,
                                            onImmersiveToggle = if (tabletPortrait) null else ({ tabletHandleGeneration++; tabletHandleJob?.cancel(); tabletHandleProgress = null; if (tabletAccountOpen) closeTabletAccount(); playerOpen = !playerOpen }),
                                            onCollapse = { tabletHandleGeneration++; tabletHandleJob?.cancel(); tabletHandleProgress = null; if (playerOpen) playerOpen = false else tabletPlayerExpanded = false })
                                        }
                                    }
                                    if (docked && !tabletAccountOpen && (tabletDockedLogical || tabletHandleProgress != null)) {
                                        TabletDockedHandle(
                                            Modifier.align(Alignment.TopCenter),
                                            enabled = tabletDockedLogical && !playerOpen,
                                            travelDp = (window.heightDp.dp - tabletPaneTop - navInset - 62.dp).coerceAtLeast(120.dp),
                                            onStart = { tabletHandleGeneration++; tabletHandleJob?.cancel(); tabletHandleProgress = rightProgress },
                                            onDelta = { delta -> tabletHandleProgress = ((tabletHandleProgress ?: rightProgress) - delta).coerceIn(0f, 1f) },
                                            onFinish = { dismiss ->
                                                val from = tabletHandleProgress ?: rightProgress
                                                val generation = ++tabletHandleGeneration
                                                tabletHandleJob?.cancel()
                                                if (dismiss) tabletPlayerExpanded = false
                                                tabletHandleJob = tabletScope.launch {
                                                    try {
                                                        androidx.compose.animation.core.animate(from, if (dismiss) 0f else 1f,
                                                            animationSpec = if (settings.reduceMotion) snap() else spring(dampingRatio = .9f, stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                                                            tabletHandleProgress = value.coerceIn(0f, 1f)
                                                        }
                                                        // Wait for the ordinary logical-state spring to meet the drag endpoint
                                                        // before relinquishing the interactive override.
                                                        while (kotlin.math.abs(rightSpring - (if (dismiss) 0f else 1f)) > .01f) androidx.compose.runtime.withFrameNanos { }
                                                    } finally { if (generation == tabletHandleGeneration) tabletHandleProgress = null }
                                                }
                                            }, onExit = { tabletHandleGeneration++; tabletHandleJob?.cancel(); tabletHandleProgress = null; tabletPlayerExpanded = false })
                                    }
                                    // A peek is a single restoration target; transport underneath cannot take taps.
                                    if (tabletPeek) {
                                        Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null,
                                            onClickLabel = "Restore expanded player", onClick = closeTabletAccount))
                                    }
                                }
                            }
                        } else NowPlayingScreen { playerOpen = false }
                    }
                }
                // Register after the adjacent panes so their internal Back handlers cannot steal Search's Back.
                // The platform IME handles Back first while visible; dismissing it does not close the route.
                androidx.activity.compose.PredictiveBackHandler(tabletLayout && searchChrome && !playerOpen && !keyboardVisible) { events ->
                    searchBack.snapTo(searchAnimated.value.coerceIn(0f, 1f))
                    val startProgress = searchBack.value
                    searchTracking = true
                    val settle = if (settings.reduceMotion) snap<Float>() else spring<Float>(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow)
                    try {
                        events.collect { event -> if (!settings.reduceMotion) searchBack.snapTo(startProgress * (1f - event.progress.coerceIn(0f, 1f))) }
                        closeSearch()
                        searchBack.animateTo(0f, settle)
                        // Avoid handing back to the ordinary spring until it also reaches the endpoint.
                        kotlinx.coroutines.withTimeoutOrNull(700) {
                            while (searchAnimated.value > .015f) androidx.compose.runtime.withFrameNanos { }
                        }
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            searchBack.animateTo(searchAnimated.value.coerceIn(0f, 1f), settle)
                        }
                        throw cancel
                    } finally { searchTracking = false }
                }
                com.prism.music.ui.player.CoverFlightLayer(song?.let { com.prism.music.data.PlaylistCovers.artOf(it) })
                com.prism.music.ui.player.CreditFlightLayer(song)

                // Looks (1.7.3): "Undo" after each change to the look, and "Customize this" while it's on.
                // Over the player it sits at the top, under "Customize this": lower down it covered the Play button.
                if (!(playerOpen && song != null)) com.prism.music.ui.components.ScheduleKeptBar(
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = bottomPadding + 8.dp),
                )
                com.prism.music.ui.components.CustomizingPill(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp))
                customizing?.let { (target, key) ->
                    // Going to the whole settings page leaves the player (it would cover the page).
                    com.prism.music.ui.screens.CustomizeSheet(target, key, onLeave = { playerOpen = false }) { customizing = null }
                }

                // The tour (1.7): the whole of it after setting up a new install or the first time a release with tours
                // runs; later releases show only what's new since the last one seen. Settings → About takes it again.
                var tour by remember { mutableStateOf<com.prism.music.ui.tour.TourPlan?>(null) }
                val firstSteps = com.prism.music.ui.tour.FirstSteps
                LaunchedEffect(showChrome) {
                    if (showChrome && tour == null) {
                        kotlinx.coroutines.delay(600) // after the first page has drawn
                        // 1.8.8: a new install's First steps (plan-tour.md §3 B), on the coach, in place of the pager.
                        if (firstSteps.pending) {
                            if (com.prism.music.ui.tour.Coach.run == null) {
                                playerOpen = false
                                firstSteps.start(context) { firstSteps.quickPick?.let { c.player.cue(it) } }
                            }
                        } else tour = com.prism.music.ui.tour.pendingTour(context, c.returningUser == true)
                    }
                }
                tour?.let { plan ->
                    com.prism.music.ui.tour.TourOverlay(plan, onOpen = { r -> playerOpen = false; navigator.go(r) }, onDone = { tour = null })
                }
                // The coach (1.8.8): a tour that has the person do things, over everything. Nothing while none runs.
                val coachActions = remember(navigator) { com.prism.music.ui.tour.CoachActions(go = { r -> navigator.go(r) }, setPlayerOpen = { playerOpen = it }, tab = selectTab) }
                // The page showing with its arguments ("settings/looks", not "settings/{section}…"), for the steps' checks.
                val place = route?.let { r -> com.prism.music.ui.filledRoute(r) { a -> @Suppress("DEPRECATION") backStack?.arguments?.get(a)?.toString() } }
                com.prism.music.ui.tour.CoachHost(place, playerOpen && song != null, coachActions)
                // A step that opened the player with no song in it (none came): closed again when the tour ends.
                com.prism.music.ui.tour.CoachPlayerReset(playerOpen, { c.player.currentSong.value != null }) { playerOpen = false }
                // First steps' last step: Settings opens Looks; then its closing card.
                LaunchedEffect(place) { firstSteps.redirect(place)?.let { navigator.go(it) } }
                if (firstSteps.closing) com.prism.music.ui.tour.FirstStepsClosing(
                    onGuide = { firstSteps.closing = false; playerOpen = false; navigator.go(firstSteps.guideRoute) },
                    onDone = { firstSteps.closing = false },
                )
                // What's new's "Show me" (1.8.8): the chip back to the next card, over the coach. Nothing otherwise.
                com.prism.music.ui.tour.BackToWhatsNew { tour = it }

            }
        }
    }
}

/** Above the mini player while a Listen Together session is on: who with, and a way back to it. */
@Composable
private fun TogetherPill(state: com.prism.music.playback.together.TogetherState, modifier: Modifier, onClick: () -> Unit) {
    val (icon, text) = when (state) {
        is com.prism.music.playback.together.TogetherState.Hosting ->
            PrismIcons.Radio to tr(R.string.hosting_code, state.code) + when (state.guests.size) { 0 -> ""; 1 -> tr(R.string.t_1_listening); else -> tr(R.string.listening_3, state.guests.size) }
        is com.prism.music.playback.together.TogetherState.Guest ->
            PrismIcons.Groups to tr(R.string.with, state.hostName) + when {
                !state.listenHere -> tr(R.string.adding_songs)
                !state.inSync -> tr(R.string.out_of_step_2)
                else -> ""
            }
        else -> return
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        GlassSurface(Modifier.height(34.dp), shape = RoundedCornerShape(17.dp), elevation = 4.dp) {
            Row(
                Modifier.fillMaxHeight().clickable(onClickLabel = tr(R.string.open_listen_together), onClick = onClick).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

private val RAIL_WIDTH = com.prism.music.ui.theme.PrismMotionPolicy.SIDEBAR_COLLAPSED_DP.dp
private val RAIL_MARGIN = 12.dp

/** A page that draws its own background, kept clear of the navigation rail (the [ScreenBackdrop] pages do it themselves). */
@Composable
private fun Beside(content: @Composable () -> Unit) {
    val start = com.prism.music.ui.theme.LocalChromeStart.current
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(start = start)) {
        val window = com.prism.music.ui.theme.LocalWindowLayout.current
        val viewport = com.prism.music.ui.theme.CollectionViewport(maxWidth.value, maxHeight.value,
            window.rail && !window.shortLandscape, window.landscape)
        CompositionLocalProvider(com.prism.music.ui.theme.LocalChromeStart provides 0.dp,
            com.prism.music.ui.theme.LocalCollectionViewport provides viewport.takeIf { it.large }) { content() }
    }
}

/**
 * The tabs on wide windows: a floating glass column down the start edge, the tab bar's twin (same tabs, icons and
 * label setting), so a tablet or a phone on its side keeps its height for the page.
 */
@Composable
private fun NavRail(tabs: List<Tab>, route: String?, settings: AppSettings, onSelect: (String) -> Unit, modifier: Modifier,
    width: Dp, expandable: Boolean, expanded: Boolean, pinned: Boolean, onToggle: () -> Unit, onPin: () -> Unit,
    panelAvailable: Boolean, panel: String, onPanel: (String) -> Unit,
    expandedWidth: Dp, onDestination: (String) -> Unit,
) {
    val fraction = ((width.value - RAIL_WIDTH.value) / (expandedWidth.value - RAIL_WIDTH.value)).coerceIn(0f, 1f)
    var libraryExpanded by rememberSaveable { mutableStateOf(true) }
    var playlistsExpanded by rememberSaveable { mutableStateOf(true) }
    val c = com.prism.music.ui.theme.LocalContainer.current
    val localLists by c.prismLibrary.lists.collectAsState()
    val savedLists by c.prismLibrary.playlists.collectAsState()
    val remoteLists by c.library.playlists.collectAsState()
    val sidebarLists = remember(localLists, savedLists, remoteLists) {
        (localLists.map { it.item() } + savedLists.map { it.item() } + remoteLists.filterIsInstance<com.prism.music.data.model.PlaylistItem>())
            .filterNot { it.id == "LM" }.distinctBy { it.id.removePrefix("VL") }
    }
    GlassSurface(modifier.width(width).clipToBounds(), shape = RoundedCornerShape(0.dp), adaptive = true, refract = false, elevation = 0.dp) {
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().testTag(NAV_TABS_TAG).padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (expandable) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = onToggle) {
                    Icon(if (expanded) PrismIcons.ArrowBack else PrismIcons.ArrowForward,
                        if (expanded) "Collapse sidebar" else "Expand sidebar", tint = scheme.onSurface)
                }
                if (fraction > .65f) androidx.compose.material3.IconButton(onClick = onPin, modifier = Modifier.graphicsLayer { alpha = fraction }) {
                    Icon(if (pinned) PrismIcons.PinFilled else PrismIcons.Pin, if (pinned) "Unpin sidebar" else "Pin sidebar", tint = scheme.onSurface)
                }
            }
            // A search affordance invokes the existing Search route; no duplicate search engine.
            Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                .background(scheme.onSurface.copy(alpha = .06f)).clickable { onSelect(Routes.SEARCH) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) { Icon(PrismIcons.Search, "Search music") }
                Text("Search music", Modifier.weight(1f).graphicsLayer { alpha = fraction }, maxLines = 1)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            tabs.filterNot { it.route == Routes.SEARCH }.forEach { tab ->
                val selected = isSelected(tab, route)
                val fg = if (selected) scheme.primary else scheme.onSurface
                val indicator by animateColorAsState(if (selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent,
                    animationSpec = if (settings.reduceMotion) snap() else tween(180), label = "railTab")
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(indicator).then(tabMark(tab.route))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = tab.label) { onSelect(tab.route) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                        Icon(if (selected) tab.selectedIcon else tab.icon, tab.label, tint = fg, modifier = Modifier.size(24.dp).then(if (selected) Modifier.tabTint(settings.shapes.tabTint) else Modifier))
                    }
                    Text(tab.label, color = fg, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                        modifier = Modifier.weight(1f).graphicsLayer { alpha = com.prism.music.ui.theme.PrismMotionPolicy.labelAlpha(fraction) })
                }
            }
            if (fraction > .6f) {
                Row(Modifier.fillMaxWidth().height(44.dp).clickable { libraryExpanded = !libraryExpanded }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Library", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Icon(if (libraryExpanded) PrismIcons.ArrowBack else PrismIcons.ArrowForward, if (libraryExpanded) "Collapse Library" else "Expand Library", Modifier.size(16.dp))
                }
                AnimatedVisibility(libraryExpanded, enter = if (settings.reduceMotion) EnterTransition.None else androidx.compose.animation.expandVertically() + fadeIn(), exit = if (settings.reduceMotion) ExitTransition.None else androidx.compose.animation.shrinkVertically() + fadeOut()) {
                    Column {
                        listOf("Liked songs" to Routes.liked(), "Downloads" to Routes.DOWNLOADS, "Local music" to Routes.LOCAL).forEach { (label, destination) ->
                            Text(label, Modifier.fillMaxWidth().height(44.dp).clickable { onDestination(destination) }.padding(start = 24.dp, top = 12.dp), maxLines = 1)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(44.dp).clickable { playlistsExpanded = !playlistsExpanded }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlists", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Icon(if (playlistsExpanded) PrismIcons.ArrowBack else PrismIcons.ArrowForward, if (playlistsExpanded) "Collapse playlists" else "Expand playlists", Modifier.size(16.dp))
                }
                AnimatedVisibility(playlistsExpanded, enter = if (settings.reduceMotion) EnterTransition.None else androidx.compose.animation.expandVertically() + fadeIn(), exit = if (settings.reduceMotion) ExitTransition.None else androidx.compose.animation.shrinkVertically() + fadeOut()) {
                    Column {
                        sidebarLists.forEach { item ->
                            Text(item.title, Modifier.fillMaxWidth().height(44.dp).clickable { onDestination(Routes.playlist(item.id)) }.padding(start = 24.dp, top = 12.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (panelAvailable) {
                listOf("queue" to PrismIcons.Queue, "lyrics" to PrismIcons.Lyrics).forEach { (kind, icon) ->
                    val label = if (kind == "queue") "Queue" else "Lyrics"
                    Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (panel == kind) scheme.primary.copy(alpha = .16f) else Color.Transparent)
                        .clickable(onClickLabel = label) { onPanel(kind) }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(23.dp), tint = if (panel == kind) scheme.primary else scheme.onSurface) }
                        Text(label, Modifier.weight(1f).graphicsLayer { alpha = com.prism.music.ui.theme.PrismMotionPolicy.labelAlpha(fraction) }, maxLines = 1,
                            color = if (panel == kind) scheme.primary else scheme.onSurface)
                    }
                }
            }
            }
            Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).clickable { onDestination(Routes.SETTINGS) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) { Icon(PrismIcons.Settings, "Settings") }
                Text("Settings & accounts", Modifier.weight(1f).graphicsLayer { alpha = fraction }, maxLines = 1)
            }
        }
    }
}

/** The coach's marks on the tabs it points at (1.8.8), in the bar, the minimal bar and the rail alike. */
private fun tabMark(route: String): Modifier = Modifier.tourAnchor(
    when (route) { Routes.SETTINGS -> TourAnchor.SETTINGS_TAB; Routes.LIBRARY -> TourAnchor.LIBRARY_TAB; else -> null },
)

internal fun isSelected(tab: Tab, route: String?): Boolean =
    route == tab.route || (tab.route == Routes.SETTINGS && route?.startsWith("settings/") == true) ||
        // A page with optional arguments ("liked?genre={genre}") is its tab's own route.
        (route != null && '?' in route && route.substringBefore('?') == tab.route)

/** The tabs' own row (bar or rail), for in-app tests: a page's chip can carry a tab's name too ("Replay", 1.8.5). */
const val NAV_TABS_TAG = "nav:tabs"

/** @param compact 0 = full bar, 1 = slim bar (while scrolling down). */
@Composable
private fun TabBar(
    tabs: List<Tab>, route: String?, compact: Float, settings: AppSettings,
    /** The mini player joined on top of a floating bar, in the same glass (1.7.6). */
    joined: (@Composable () -> Unit)? = null,
    onSelect: (String) -> Unit,
) {
    val barSize = settings.navBarSize
    val tint = navFill(settings.navBarFill)
    when (settings.navStyle) {
        NavBarStyle.FLOATING -> {
            val full = 64.dp
            val height = full
            val tabsRow: @Composable () -> Unit = {
                Row(Modifier.testTag(NAV_TABS_TAG).fillMaxWidth().height(height).padding(lerp(6.dp, 4.dp, compact)), verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEach { tab -> TabItem(tab, isSelected(tab, route), settings.navLabels, compact, Modifier.weight(1f).fillMaxHeight()) { onSelect(tab.route) } }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column {
                    if (joined != null) GlassSurface(Modifier.fillMaxWidth().padding(bottom = 4.dp), shape = RoundedCornerShape(28.dp), tint = tint, adaptive = true) { joined() }
                    com.prism.music.ui.theme.AdaptiveGlassContent { PrismaFloatingTabs(tabs, route, height, compact, settings, tint, onSelect) }
                }
            }
        }
        // Spectrum's bar (1.7): flat, a hairline on top, the split-light line over the current tab. Glass, if it's on.
        NavBarStyle.DOCKED -> {
            val scheme = MaterialTheme.colorScheme
            val row: @Composable () -> Unit = {
                Row(
                    Modifier.testTag(NAV_TABS_TAG).fillMaxWidth().navigationBarsPadding().height(lerp(barSize.docked.dp, barSize.docked.dp - 12.dp, compact)).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab -> TabItem(tab, isSelected(tab, route), settings.navLabels, compact, Modifier.weight(1f).fillMaxHeight(), line = true) { onSelect(tab.route) } }
                }
            }
            if (settings.liquidGlass || settings.frostedGlass) GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(0.dp), elevation = 0.dp, tint = tint, refract = false, adaptive = true) { row() }
            else Box(
                Modifier.fillMaxWidth().background(if (tint.isSpecified) tint else scheme.background)
                    .drawBehind { drawLine(scheme.hairline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx() * 0.75f) },
            ) { row() }
        }
        NavBarStyle.MINIMAL -> {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                GlassSurface(Modifier.height(barSize.minimal.dp), shape = RoundedCornerShape((barSize.minimal / 2).dp), tint = tint, adaptive = true) {
                    Row(Modifier.testTag(NAV_TABS_TAG).fillMaxHeight().padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        tabs.forEach { tab -> MinimalTab(tab, isSelected(tab, route), (barSize.minimal - 10).dp) { onSelect(tab.route) } }
                    }
                }
            }
        }
    }
}

/**
 * Swipe between tabs (1.7.6, off by default): a sideways swipe across a tab's own page that nothing on it took (a
 * carousel, a pager, a slider take theirs) goes to the tab beside it. Watched after the page has had the touch, so it
 * never takes a swipe from what's under the finger.
 */
private fun swipeBetweenTabs(tabs: List<Tab>, route: String?, onSelect: (String) -> Unit): Modifier = Modifier.pointerInput(tabs, route) {
    val here = tabs.indexOfFirst { route == it.route || route?.substringBefore('?') == it.route }
    if (here < 0) return@pointerInput
    val far = 96.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Final)
        var dx = 0f
        var dy = 0f
        var taken = false
        while (true) {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (event.changes.size > 1) taken = true
            if (change.isConsumed) taken = true
            dx += change.position.x - change.previousPosition.x
            dy += change.position.y - change.previousPosition.y
            if (!change.pressed) break
        }
        if (taken || abs(dx) < far || abs(dx) < abs(dy) * 2.5f) return@awaitEachGesture
        val next = here + if (dx < 0) 1 else -1
        tabs.getOrNull(next)?.let { onSelect(it.route) }
    }
}

/** The tab bar's own background (1.7.6), the mini player's too: unspecified keeps the glass as it is. */
@Composable
internal fun navFill(fill: com.prism.music.data.prefs.NavBarFill): Color {
    val scheme = MaterialTheme.colorScheme
    val dark = com.prism.music.ui.theme.LocalIsDark.current
    return when (fill) {
        com.prism.music.data.prefs.NavBarFill.GLASS -> Color.Unspecified
        com.prism.music.data.prefs.NavBarFill.LIGHT -> scheme.surfaceContainerHigh.copy(alpha = if (dark) 0.28f else 0.34f)
        com.prism.music.data.prefs.NavBarFill.SOLID -> scheme.surfaceContainerHigh
    }
}

/**
 * One tab: ink when it's the current one, quiet otherwise. [line]: Spectrum's mark, the split-light line along the
 * top of the current tab, instead of a tinted capsule behind it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TabItem(tab: Tab, selected: Boolean, labels: NavLabels, compact: Float, modifier: Modifier, line: Boolean = false, externalIndicator: Boolean = false, enabled: Boolean = true, clickLabel: String = tab.label, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val adaptive = com.prism.music.ui.theme.LocalAdaptiveGlassDark.current != null
    val fg = if (selected && adaptive) scheme.primary else if (selected || adaptive) scheme.onSurface else scheme.ink3
    // Aura × Spectrum: the current tab is lifted on the glass, with a short line of split light under it.
    val lifted = com.prism.music.ui.components.frostFill(2.6f)
    val indicator by animateColorAsState(if (selected && !line && !externalIndicator) lifted else Color.Transparent, label = "tab")
    val mark by animateFloatAsState(if (selected) 1f else 0f, tween(com.prism.music.ui.theme.PrismTokens.Motion.STANDARD), label = "tabLine")
    val dark = com.prism.music.ui.theme.LocalIsDark.current
    // Holding the Settings tab switches "Customize this" on and off (1.7.3).
    val c = LocalContainer.current
    val click = Modifier.combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClickLabel = clickLabel,
        onLongClickLabel = if (tab.route == Routes.SETTINGS) tr(R.string.customize_this) else null,
        onLongClick = if (tab.route == Routes.SETTINGS) ({ c.customizing.value = !c.customizing.value }) else null,
        onClick = onClick,
    ).semantics { this.selected = selected }.then(tabMark(tab.route))
    val icon = if (selected) tab.selectedIcon else tab.icon
    // The current tab's icon in ink, the accent or the light (1.7.7).
    val tabTint = com.prism.music.ui.theme.LocalAppSettings.current.shapes.tabTint
    // u/BigCat211221 (1.8.8.5): Tabs & mini player → "Hide the tab's line".
    val lineHidden = com.prism.music.ui.theme.LocalAppSettings.current.shapes.tabLineHidden
    val spectrumLine = if (lineHidden || externalIndicator) Modifier else Modifier.drawWithContent {
        drawContent()
        if (mark > 0f) {
            // Docked: a longer line along the top; floating: a short one under the label.
            val w = (if (line) 28.dp else 16.dp).toPx() * mark
            val x = (size.width - w) / 2
            val y = if (line) 0f else size.height - 5.dp.toPx()
            drawRoundRect(
                com.prism.music.ui.theme.PrismTokens.spectrum(dark, x, x + w),
                Offset(x, y), androidx.compose.ui.geometry.Size(w, 2.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()),
            )
        }
    }
    when (labels) {
        NavLabels.ALWAYS -> Column(
            modifier.clip(RoundedCornerShape(26.dp)).background(indicator).then(spectrumLine).then(click),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, tab.label, tint = fg, modifier = Modifier.size(24.dp + (if (selected) 2.dp * compact else 0.dp)).then(if (selected && !adaptive) Modifier.tabTint(tabTint) else Modifier))
            // #237: a long name ("Liked songs") gets smaller rather than cut off, kept clear of the rounded corners, and
            // its line keeps its full height with big text; the bar slimming down only hides it.
            run {
                val style = MaterialTheme.typography.labelSmall
                val lineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { style.lineHeight.toDp() }.coerceAtLeast(16.dp)
                Box(Modifier.padding(top = 2.dp * (1f - compact)).height(lerp(lineHeight, 0.dp, compact)).clipToBounds().graphicsLayer { alpha = (1f - compact * 1.6f).coerceIn(0f, 1f) }) {
                    Text(
                        tab.label, color = fg, style = style, maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        autoSize = com.prism.music.ui.components.FitAutoSize(minFontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = style.fontSize),
                        modifier = Modifier.padding(horizontal = 6.dp).wrapContentHeight(unbounded = true),
                    )
                }
            }
        }
        // The picked tab's name under its icon, as "Always" places it (#291: it grew into a capsule with the name beside
        // the icon, which a long name pushed off the tab); the other tabs show their icons alone.
        NavLabels.SELECTED -> Column(
            modifier.then(spectrumLine).then(click),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(indicator), contentAlignment = Alignment.Center) {
                // 24 dp as in the other label styles (#272: 22 here made every icon a little smaller with "Selected").
                Icon(icon, tab.label, tint = fg, modifier = Modifier.size(24.dp + (if (selected) 2.dp * compact else 0.dp)).then(if (selected && !adaptive) Modifier.tabTint(tabTint) else Modifier))
            }
            AnimatedVisibility(selected && compact < 0.5f, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(
                    tab.label, color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    autoSize = com.prism.music.ui.components.FitAutoSize(minFontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = MaterialTheme.typography.labelSmall.fontSize),
                    modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 6.dp),
                )
            }
        }
        NavLabels.NEVER -> Box(modifier.then(spectrumLine).then(click), contentAlignment = Alignment.Center) {
            Box(Modifier.size(52.dp, 40.dp).clip(CircleShape).background(indicator), contentAlignment = Alignment.Center) {
                Icon(icon, tab.label, tint = fg, modifier = Modifier.size(24.dp + (if (selected) 2.dp * compact else 0.dp)).then(if (selected && !adaptive) Modifier.tabTint(tabTint) else Modifier))
            }
        }
        // Words only (1.7.6): the tabs' names, no icons; the current one bolder.
        // Five or six tabs: the names get smaller rather than cut short.
        NavLabels.WORDS -> Box(modifier.then(spectrumLine).then(click), contentAlignment = Alignment.Center) {
            Box(Modifier.height(40.dp).clip(CircleShape).background(indicator).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                Text(
                    tab.label, color = fg, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    autoSize = com.prism.music.ui.components.FitAutoSize(minFontSize = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                    // I12 (1.8.8.5, Reddit): with no icon, the name takes "The tab you're on" (it stayed ink).
                    modifier = if (selected && !adaptive) Modifier.tabTint(tabTint) else Modifier,
                )
            }
        }
    }
}

@Composable
internal fun MinimalTab(tab: Tab, selected: Boolean, height: Dp = 44.dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // I12 (1.8.8.5, Reddit): "The tab you're on" here too (it stayed an ink pill): the accent fills the pill, the light
    // paints the icon on it.
    val tint = com.prism.music.ui.theme.LocalAppSettings.current.shapes.tabTint
    val accent = tint == com.prism.music.data.prefs.TabTint.ACCENT
    val bg by animateColorAsState(if (selected) (if (accent) scheme.primary else scheme.onSurface) else Color.Transparent, label = "minTab")
    Box(
        Modifier.size(54.dp, height).clip(CircleShape).background(bg).then(tabMark(tab.route))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = tab.label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (selected) tab.selectedIcon else tab.icon, tab.label,
            tint = if (!selected) scheme.onSurfaceVariant else if (accent) scheme.onPrimary else scheme.surface,
            modifier = Modifier.size(23.dp).then(if (selected && tint == com.prism.music.data.prefs.TabTint.LIGHT) Modifier.tabTint(tint) else Modifier),
        )
    }
}

/** Opens music.youtube.com links shared into the app. */
private fun handleDeepLink(uri: Uri, nav: Navigator, c: AppContainer) {
    val v = uri.getQueryParameter("v")
    val list = uri.getQueryParameter("list")
    val path = uri.pathSegments
    when {
        // A Prism TV's QR code, read by the phone's camera (1.8.0): pairs with that TV (and offers it the sign-in).
        uri.scheme == "prismglass" && uri.host == "pair" -> c.handoff.pairFromLink(uri)
        // Back from Last.fm's page in the browser, with the token it gave for this listener (#133).
        uri.scheme == "prismglass" && uri.host == "lastfm" -> {
            // Last.fm's own page (Devices & connections), where its sign-in started (1.8.0: no longer on Recommendations).
            nav.go(Routes.settings(com.prism.music.ui.screens.SettingsSection.LASTFM.key))
            uri.getQueryParameter("token")?.takeIf { it.isNotBlank() }?.let { token ->
                c.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    val ok = c.lastFm.finishSignIn(token)
                    android.widget.Toast.makeText(
                        c.app, if (ok) tr(R.string.connected_to_last_fm_as, c.lastFm.user.value) else tr(R.string.last_fm_didn_t_connect_try),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        // Back from Spotify's authorize page (1.8.1): the code already reached Prism on the phone's loopback address, so
        // this only brings its page back (where the connection shows).
        uri.scheme == "prismglass" && uri.host == "spotify" -> nav.go(Routes.settings(com.prism.music.ui.screens.SettingsSection.SPOTIFY.key))
        // A widget's cover or title: the player.
        uri.scheme == "prismglass" && uri.host == "player" -> nav.openPlayer()
        // Release Radar's notification.
        uri.scheme == "prismglass" && uri.host == "releases" -> nav.go(Routes.NEW_RELEASES)
        uri.scheme == "prismglass" && uri.host == "blends" -> nav.go(Routes.BLENDS)
        // Bring your history's matching notification (1.8.1).
        uri.scheme == "prismglass" && uri.host == "bring" -> nav.go(Routes.BRING_HISTORY)
        // A Look shared to Prism: Appearance → Looks, which shows it first.
        uri.scheme == "prismglass" && uri.host == "looks" -> nav.go(Routes.settings(com.prism.music.ui.screens.SettingsSection.LOOKS.key))
        // The Quick Settings tile: straight to listening.
        uri.scheme == "prismglass" && uri.host == "recognize" -> nav.go(Routes.RECOGNIZE + "?start=true")
        uri.scheme == "prismglass" && uri.host == "recognized" -> nav.go(Routes.RECOGNIZED)
        // App icon shortcuts (AppShortcuts).
        uri.scheme == "prismglass" && uri.host == "search" -> nav.go(Routes.SEARCH)
        uri.scheme == "prismglass" && uri.host == "liked" -> nav.go(Routes.liked())
        uri.scheme == "prismglass" && uri.host == "downloads" -> nav.go(Routes.DOWNLOADS)
        // A playlist pinned to the Home screen (#407; Samsung Routines and launchers run it too): it starts playing.
        uri.scheme == "prismglass" && uri.host == AppShortcuts.PLAY_HOST -> AppShortcuts.startFrom(uri) { target, title ->
            com.prism.music.ui.components.playPlayable(c, c.app, target, title, shuffle = false)
        }
        // The 1 December notification: that year's Rewind.
        uri.scheme == "prismglass" && uri.host == "rewind" -> {
            path.firstOrNull()?.toIntOrNull()?.let { c.rewindRequest.value = it }
            nav.go(Routes.REPLAY)
        }
        // The monthly recap's notification and Home's card (1.8.5): that month's story; a milestone's notice: Replay.
        uri.scheme == "prismglass" && uri.host == "recap" -> {
            path.firstOrNull()?.let { runCatching { java.time.YearMonth.parse(it) }.getOrNull() }?.let { c.recapRequest.value = it }
            nav.go(Routes.REPLAY)
        }
        uri.scheme == "prismglass" && uri.host == "replay" -> nav.go(Routes.REPLAY)
        // A handoff pairing code's notification: Prism Connect's settings, where the code shows.
        uri.scheme == "prismglass" && uri.host == "connect" -> nav.go(Routes.settings(com.prism.music.ui.screens.SettingsSection.CONNECT.key))
        uri.scheme == "prismglass" && uri.host == "mix" && path.isNotEmpty() -> nav.go(Routes.mix(path[0]))
        v != null -> {
            nav.openPlayer()
            launchSingle(c, v)
        }
        list != null -> nav.go(Routes.playlist(list))
        path.firstOrNull() == "browse" && path.size > 1 -> {
            val id = path[1]
            if (id.startsWith("MPRE")) nav.go(Routes.album(id))
            else if (id.startsWith("MPSP")) nav.go(Routes.podcast(id))
            else nav.go(Routes.browse(id, null, ""))
        }
        path.firstOrNull() == "channel" && path.size > 1 -> nav.go(Routes.artist(path[1]))
    }
}

private fun launchSingle(c: AppContainer, videoId: String) = c.scope.launch {
    val r = runCatching { c.ytm.next(videoId) }.getOrNull()
    val song = r?.songs?.firstOrNull { it.id == videoId } ?: Song(videoId, tr(R.string.loading_2))
    withContext(Dispatchers.Main) { c.player.playSingle(song) }
}
