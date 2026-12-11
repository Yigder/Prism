package com.prism.music

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.prism.music.ui.LocalNavigator
import com.prism.music.ui.Navigator
import com.prism.music.ui.Routes
import com.prism.music.ui.screens.ProfilePicture
import com.prism.music.ui.screens.rememberVoiceSearch
import com.prism.music.ui.screens.settings.SettingsMap
import com.prism.music.ui.screens.settings.SettingsRootGroup
import com.prism.music.ui.theme.AdaptivePlayerPolicy
import com.prism.music.ui.theme.GlassSurface
import com.prism.music.ui.theme.LocalContainer
import com.prism.music.ui.theme.PrismIcons
import kotlin.math.abs

/** The reserved header slots are independent of the player's vertical presentation. */
@Composable
internal fun TabletWorkspaceHeader(
    playerWidth: Dp,
    reservePlayer: Boolean,
    showMini: Boolean,
    nav: @Composable () -> Unit,
    mini: @Composable () -> Unit,
) {
    Layout(content = { Box { nav() }; Box { if (showMini) mini() } }, modifier = Modifier.fillMaxWidth()) { children, constraints ->
        val width = constraints.maxWidth
        val slots = AdaptivePlayerPolicy.bottomSlots(width.toDp().value, playerWidth.value, reservePlayer)
        val nWidth = slots.nav.dp.roundToPx().coerceIn(0, width)
        val mWidth = slots.mini.dp.roundToPx().coerceIn(0, width)
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val n = children[0].measure(loose.copy(minWidth = nWidth, maxWidth = nWidth))
        val m = children[1].measure(loose.copy(minWidth = mWidth, maxWidth = mWidth))
        val miniY = if (slots.stacked && showMini) n.height + slots.gap.dp.roundToPx() else 0
        val h = maxOf(n.height, if (showMini) miniY + m.height else 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, h) {
            n.placeRelative(0, 0)
            if (showMini) m.placeRelative((width - m.width).coerceAtLeast(0), miniY)
        }
    }
}

/** The player is measured at its stable full height. Only the outer visible window contracts;
 * this prevents invalid/negative intermediate constraints in the shared player internals. */
// The layer clips hit testing as well as drawing to the measured visible viewport,
// even though the stable child is still measured at its full height.
internal fun Modifier.tabletPaneBounds(dockedWidth: Dp, dockProgress: Float, immersiveProgress: Float): Modifier = clipToBounds().layout { measurable, constraints ->
    val maxW = constraints.maxWidth
    val maxH = constraints.maxHeight
    val w = (dockedWidth.roundToPx() + (maxW - dockedWidth.roundToPx()) * immersiveProgress.coerceIn(0f, 1f)).roundToInt().coerceIn(constraints.minWidth, maxW)
    val visible = AdaptivePlayerPolicy.paneVisibleHeight(maxH.toFloat(), AdaptivePlayerPolicy.CAPSULE_HEIGHT.dp.roundToPx().toFloat(), maxOf(dockProgress, immersiveProgress)).roundToInt().coerceIn(constraints.minHeight, maxH)
    val child = measurable.measure(constraints.copy(minWidth = w, maxWidth = w, minHeight = maxH, maxHeight = maxH))
    layout(w, visible) { child.placeRelative(0, 0) }
}

/** Press feedback is a separate rounded foreground, never a render-effect/ripple layer on the lens. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.tabletCapsuleClick(label: String, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    val press = this.background(ink.copy(alpha = if (down && enabled) .075f else 0f), RoundedCornerShape(50))
    return if (onLongClick == null) press.clickable(interactionSource = source, indication = null, enabled = enabled, onClickLabel = label, onClick = onClick)
    else press.combinedClickable(interactionSource = source, indication = null, enabled = enabled, onClickLabel = label, onClick = onClick, onLongClick = onLongClick)
}

/** One optical track: Search is its final equal-width cell and morphs in place. */
@Composable
internal fun TabletWorkspaceNavigation(
    tabs: List<Tab>, selected: String, reduced: Boolean,
    searching: Boolean, searchActive: Boolean, searchFraction: Float, session: PrismSearchSession,
    activationAllowed: Boolean, initialFocus: Boolean, initialVoice: Boolean, onActivated: () -> Unit,
    onMenu: () -> Unit, onSelect: (String) -> Unit, onSearch: () -> Unit,
    onOpenSearch: (Boolean) -> Unit, onCloseSearch: () -> Unit,
) {
    val main = tabs.filterNot { it.route == Routes.SEARCH }
    val search = tabs.first { it.route == Routes.SEARCH }
    val track = main + search
    val fraction = searchFraction.coerceIn(0f, 1f)
    val motion = if (reduced) snap<Float>() else spring<Float>(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow)
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val voice = rememberVoiceSearch { session.query.value = it }
    LaunchedEffect(voice.message) { voice.message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() } }
    val routeReady = TabletSearchMorph.readyForRoute(fraction)
    val inputReady = TabletSearchMorph.readyForInput(fraction)
    val openSearch by rememberUpdatedState(onOpenSearch)
    val activated by rememberUpdatedState(onActivated)
    // First move the lens/field; then enter the existing Search destination and request IME.
    // Pending activation is cancelled by Back/dismissal, not by IME visibility changes.
    LaunchedEffect(searching, searchActive, routeReady, activationAllowed) {
        if (searching && !searchActive && routeReady && activationAllowed) openSearch(false)
    }
    LaunchedEffect(searchActive, inputReady, initialFocus, initialVoice, activationAllowed) {
        if (!searchActive) {
            if (voice.listening) voice.toggle()
            session.focused.value = false
        } else if (inputReady && activationAllowed && (initialFocus || initialVoice)) {
            withFrameNanos { }
            if (initialVoice) voice.toggle() else { runCatching { focusRequester.requestFocus() }; keyboard?.show() }
            activated()
        }
    }
    fun submit() { session.submit(); focus.clearFocus(); keyboard?.hide() }
    fun choose(route: String) { if (route == Routes.SEARCH) onSearch() else onSelect(route) }
    val chooseCurrent by rememberUpdatedState<(String) -> Unit>({ choose(it) })
    val enabled = !searching && TabletSearchMorph.closed(fraction)
    val canDrag by rememberUpdatedState(enabled)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val actualTarget = main.indexOfFirst { it.route == selected }.coerceAtLeast(0)
    var pressed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var point by remember { mutableFloatStateOf(actualTarget.toFloat()) }
    val expansion by animateFloatAsState(if (pressed && enabled) 1f else 0f, motion, label = "tabletLensSwell")
    val center by animateFloatAsState(if (pressed) point else actualTarget.toFloat(), if (dragging) snap() else motion, label = "tabletLensPosition")

    BoxWithConstraints(Modifier.fillMaxWidth().height(AdaptivePlayerPolicy.CAPSULE_HEIGHT.dp).testTag(NAV_TABS_TAG)) {
        GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(50), adaptive = true) {}
        val menuW = 48.dp.coerceAtMost(maxWidth / 3)
        Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(menuW).fillMaxHeight().tabletCapsuleClick("Account and settings", onClick = onMenu), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    repeat(3) { Box(Modifier.width(19.dp).height(2.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape)) }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val available = maxWidth
                val slots = TabletSearchMorph.slots(available.value, track.size, fraction)
                val cell = slots.cell.dp
                val mainW = slots.navigation.dp
                val searchW = slots.search.dp
                val lensVisibility = TabletSearchMorph.lensVisibility(fraction)
                if (cell >= 20.dp && lensVisibility > .001f) {
                    val normalW = PrismaLens.expandedWidth(cell.value, AdaptivePlayerPolicy.CAPSULE_HEIGHT, expansion).dp.coerceAtMost(available)
                    val h = PrismaLens.expandedHeight(cell.value, AdaptivePlayerPolicy.CAPSULE_HEIGHT, expansion).dp
                    val index = TabletSearchMorph.lensIndex(if (dragging) point else center, track.lastIndex, fraction)
                    val morph = TabletSearchMorph.field(fraction)
                    val w = lerp(normalW, (searchW - 8.dp).coerceAtLeast(0.dp), morph).coerceAtMost(available)
                    val trackCenter = cell * (index + .5f)
                    val fieldCenter = mainW + searchW / 2
                    val x = (lerp(trackCenter, fieldCenter, morph) - w / 2).coerceIn(0.dp, (available - w).coerceAtLeast(0.dp))
                    Box(Modifier.align(Alignment.CenterStart).offset(x = x).wrapContentSize(Alignment.CenterStart, unbounded = true).size(w, h)) {
                        GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(50), tint = Color.Transparent,
                            adaptive = true, navigationLens = true, elevation = 0.dp, lensVisibility = lensVisibility) {}
                    }
                }
                // Pointer detector exists only in the closed track. During search it cannot compete
                // with field selection, IME interaction, or the neighbouring browsing/player pane.
                val lensGesture = if (enabled) Modifier.pointerInput(track, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (!canDrag) return@awaitEachGesture
                        fun logical(x: Float) = if (rtl) size.width - x else x
                        point = PrismaLens.target(PrismaLens.position(logical(down.position.x), size.width.toFloat(), track.size), track.size).toFloat()
                        pressed = true
                        var valid = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!canDrag || event.changes.count { it.pressed } > 1) { valid = false; break }
                                val dx = ch.position.x - down.position.x
                                val dy = ch.position.y - down.position.y
                                if (!dragging && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) { valid = false; break }
                                if (!dragging && abs(dx) > viewConfiguration.touchSlop && abs(dx) > abs(dy)) dragging = true
                                if (dragging) { point = PrismaLens.position(logical(ch.position.x), size.width.toFloat(), track.size); ch.consume() }
                                if (!ch.pressed) {
                                    if (valid && dragging) chooseCurrent(track[PrismaLens.target(point, track.size)].route)
                                    break
                                }
                            }
                        } finally { pressed = false; dragging = false }
                    }
                } else Modifier
                Row(Modifier.matchParentSize().then(lensGesture), verticalAlignment = Alignment.CenterVertically) {
                    if (mainW > 1.dp) Row(Modifier.width(mainW).fillMaxHeight().clipToBounds()
                        .graphicsLayer { alpha = TabletSearchMorph.navigationAlpha(fraction) }, verticalAlignment = Alignment.CenterVertically) {
                        main.forEachIndexed { index, tab ->
                            val active = if (pressed && enabled) index == PrismaLens.target(point, track.size) else index == actualTarget && fraction < .30f
                            Box(Modifier.weight(1f).fillMaxHeight().tabletCapsuleClick(tab.label, enabled = enabled) { choose(tab.route) }, contentAlignment = Alignment.Center) {
                                val ink = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Icon(if (active) tab.selectedIcon else tab.icon, contentDescription = null, modifier = Modifier.size(23.dp), tint = ink)
                                    if (cell >= 42.dp) Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall, color = ink)
                                }
                            }
                        }
                    }
                    Box(Modifier.width(searchW).fillMaxHeight().clipToBounds()) {
                        val fieldAlpha = TabletSearchMorph.fieldAlpha(fraction)
                        if (fieldAlpha > .001f && searchW >= 96.dp) {
                            Row(Modifier.matchParentSize().graphicsLayer { alpha = fieldAlpha }, verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(36.dp))
                                Box(Modifier.weight(1f)) {
                                    if (session.query.value.isEmpty()) Text(if (voice.listening) "Listening…" else "Search music", maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    BasicTextField(value = session.query.value, onValueChange = { session.query.value = it }, singleLine = true,
                                        enabled = searchActive && activationAllowed,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged { session.focused.value = it.isFocused })
                                }
                                if (searchW >= 210.dp && session.query.value.isNotEmpty()) Box(Modifier.size(40.dp).tabletCapsuleClick("Clear search", enabled = searchActive) { session.query.value = "" }, contentAlignment = Alignment.Center) {
                                    Icon(PrismIcons.Close, "Clear search", Modifier.size(18.dp))
                                }
                                if (searchW >= 250.dp) Box(Modifier.size(42.dp).tabletCapsuleClick(if (voice.listening) "Cancel voice search" else "Voice search", enabled = searchActive) { focus.clearFocus(); keyboard?.hide(); voice.toggle() }, contentAlignment = Alignment.Center) {
                                    Icon(if (voice.listening) PrismIcons.Close else PrismIcons.Mic, if (voice.listening) "Cancel voice search" else "Voice search", Modifier.size(20.dp))
                                }
                                Box(Modifier.width(48.dp.coerceAtMost(searchW)).fillMaxHeight().testTag("prism:tablet-close-search")
                                    .tabletCapsuleClick("Close search", enabled = searching) { if (voice.listening) voice.toggle(); onCloseSearch() }, contentAlignment = Alignment.Center) {
                                    Icon(PrismIcons.Close, "Close search", Modifier.size(23.dp))
                                }
                            }
                        }
                        val itemAlpha = TabletSearchMorph.searchItemAlpha(fraction)
                        val itemSelected = if (pressed && enabled) PrismaLens.target(point, track.size) == track.lastIndex else searching
                        val ink = if (itemSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        if (itemAlpha > .001f) {
                            Box(Modifier.align(Alignment.CenterEnd).width(cell.coerceAtMost(searchW)).fillMaxHeight()
                                .graphicsLayer { alpha = itemAlpha }.testTag("prism:tablet-search-tab")
                                .tabletCapsuleClick(search.label, enabled = enabled || searching && !searchActive) {
                                    if (searching) onCloseSearch() else onSearch()
                                }, contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Spacer(Modifier.size(23.dp))
                                    if (cell >= 42.dp) Text(search.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall, color = ink)
                                }
                            }
                        }
                        // One moving icon, rather than a second copy in the expanded field.
                        val iconMotion = ((fraction - .30f) / .38f).coerceIn(0f, 1f)
                        val iconSize = lerp(23.dp, 20.dp, iconMotion)
                        val itemCenter = searchW - cell.coerceAtMost(searchW) / 2
                        val iconX = lerp((itemCenter - 23.dp / 2).coerceAtLeast(0.dp), 8.dp, iconMotion)
                        val iconY = lerp(if (cell >= 42.dp) (-8).dp else 0.dp, 0.dp, iconMotion)
                        Icon(if (itemSelected && iconMotion < .5f) search.selectedIcon else search.icon, null,
                            Modifier.align(Alignment.CenterStart).offset(x = iconX, y = iconY).size(iconSize),
                            tint = androidx.compose.ui.graphics.lerp(ink, MaterialTheme.colorScheme.onSurface, iconMotion))
                    }
                }
            }
        }
    }
}

/** Temporary profile/category sidebar. Existing Settings pages remain the single owners of preferences. */
@Composable
internal fun TabletProfileSidebar(modifier: Modifier, route: String?, section: String? = null, onClose: () -> Unit, onDestination: (String) -> Unit) {
    val profile by LocalContainer.current.account.profile.collectAsState()
    val current = SettingsMap.resolve(section, null)?.page
    Column(modifier.padding(horizontal = 10.dp, vertical = 12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Profile & settings", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onDestination(Routes.ACCOUNT) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfilePicture(Modifier.size(38.dp)); Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(profile?.name ?: "Your profile", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text("Prism Account", maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Icon(PrismIcons.ChevronRight, null, Modifier.size(16.dp))
        }
        SidebarRow("Accounts & settings search", PrismIcons.Search, route == Routes.SETTINGS) { onDestination(Routes.SETTINGS) }
        SettingsMap.groups.forEach { (group, pages) ->
            Text(if (group == SettingsRootGroup.MAKE_IT_YOURS) "Appearance" else group.title, Modifier.padding(start = 9.dp, top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            pages.forEach { page -> SidebarRow(page.title, page.icon, current == page && route?.startsWith("settings/") == true) { onDestination(Routes.settings(page.key)) } }
        }
        Text("Utilities", Modifier.padding(start = 9.dp, top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SidebarRow("Replay", PrismIcons.Replay, route == Routes.REPLAY) { onDestination(Routes.REPLAY) }
        SidebarRow("Listen Together", PrismIcons.Groups, route == Routes.TOGETHER) { onDestination(Routes.TOGETHER) }
    }
}

@Composable
private fun SidebarRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    val ink = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .12f) else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(19.dp), tint = ink); Spacer(Modifier.width(8.dp))
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = ink)
    }
}

private const val TABLET_SETTINGS_ROOT = "tablet-settings-root"

/** The settings pane owns its own navigation stack; auth and full-page music utilities keep their existing root routes. */
internal fun isTabletSettingsRoute(route: String): Boolean {
    val base = route.substringBefore('?')
    return base == Routes.SETTINGS || base.startsWith("settings/") || base in setOf(
        Routes.ACCOUNT, Routes.BACKGROUNDS, Routes.EQ, Routes.EXCLUSIONS, Routes.BRING_HISTORY,
        Routes.IMPORT_REVIEW, Routes.PICK_ARTISTS, Routes.SUPPORTERS, Routes.GUIDE, Routes.DESIGN_GALLERY,
    ) || base.startsWith("guide/")
}

@Composable
internal fun TabletSettingsPane(
    controller: NavHostController,
    modifier: Modifier,
    reduced: Boolean,
    onClose: () -> Unit,
    requestedRoute: String?,
    onRequestHandled: () -> Unit,
    onExternal: (String) -> Unit,
    openPlayer: () -> Unit,
) {
    val external by rememberUpdatedState(onExternal)
    val player by rememberUpdatedState(openPlayer)
    val nav = remember(controller) { Navigator(controller, openPlayer = { player() }) }
    SideEffect {
        nav.routeInterceptor = { route ->
            if (isTabletSettingsRoute(route) || route in setOf(Routes.REPLAY, Routes.TOGETHER)) false else { external(route); true }
        }
    }
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    LaunchedEffect(requestedRoute, route) {
        if (requestedRoute != null && route != null) {
            nav.go(requestedRoute)
            onRequestHandled()
        }
    }
    val window = com.prism.music.ui.theme.LocalWindowLayout.current
    val dark = com.prism.music.ui.theme.LocalIsDark.current
    val context = LocalContext.current
    val c = LocalContainer.current
    val background = if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    BoxWithConstraints(modifier) {
        val paneWindow = window.copy(widthDp = maxWidth.value.toInt().coerceIn(1, 599), heightDp = maxHeight.value.toInt().coerceAtLeast(1), landscape = false, tabletop = false, hinge = null)
        CompositionLocalProvider(
            LocalNavigator provides nav,
            com.prism.music.ui.theme.LocalWindowLayout provides paneWindow,
            com.prism.music.ui.screens.LocalTabletSettingsWorkspace provides true,
            com.prism.music.ui.theme.LocalTabletBrowsingChrome provides null,
            com.prism.music.ui.theme.LocalChromeStart provides 0.dp,
            com.prism.music.ui.theme.LocalRootAppearance provides null,
            com.prism.music.ui.theme.LocalGlassPageRegistry provides null,
            com.prism.music.ui.theme.LocalAdaptiveGlassDark provides dark,
            com.prism.music.ui.theme.LocalGlassBackdrop provides background,
        ) {
            Column(Modifier.fillMaxSize()) {
                if (route != null && route != TABLET_SETTINGS_ROOT && route != Routes.SETTINGS && !route.startsWith("settings/")) Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(48.dp).clickable(onClickLabel = "Back in settings") {
                        if (controller.previousBackStackEntry == null || !controller.popBackStack()) onClose()
                    }, contentAlignment = Alignment.Center) { Icon(PrismIcons.ArrowBack, "Back", Modifier.size(21.dp)) }
                    Spacer(Modifier.weight(1f))

                }
                NavHost(controller, startDestination = TABLET_SETTINGS_ROOT,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    enterTransition = { if (reduced) EnterTransition.None else slideInHorizontally(spring(dampingRatio = .90f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(180)) },
                    exitTransition = { if (reduced) ExitTransition.None else slideOutHorizontally(spring(dampingRatio = .90f, stiffness = Spring.StiffnessMediumLow)) { -it / 4 } + fadeOut(tween(150)) },
                    popEnterTransition = { if (reduced) EnterTransition.None else slideInHorizontally(spring(dampingRatio = .90f, stiffness = Spring.StiffnessMediumLow)) { -it / 4 } + fadeIn(tween(180)) },
                    popExitTransition = { if (reduced) ExitTransition.None else slideOutHorizontally(spring(dampingRatio = .90f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut(tween(150)) },
                ) {
                    composable(TABLET_SETTINGS_ROOT) {
                        TabletProfileSidebar(Modifier.fillMaxSize(), route = null, onClose = onClose, onDestination = nav::go)
                    }
                    composable(Routes.SETTINGS) { com.prism.music.ui.screens.SettingsScreen(8.dp) }
                    composable("settings/{section}?find={find}", arguments = listOf(
                        navArgument("section") { type = NavType.StringType },
                        navArgument("find") { type = NavType.StringType; nullable = true; defaultValue = null },
                    )) { e -> com.prism.music.ui.screens.SettingsScreen(8.dp, e.arguments?.getString("section"), e.arguments?.getString("find")) }
                    composable(Routes.ACCOUNT + "?onboarding={onboarding}", arguments = listOf(navArgument("onboarding") { type = NavType.BoolType; defaultValue = false })) {
                        com.prism.music.ui.screens.PrismAccountScreen(false, 8.dp) { controller.popBackStack() }
                    }
                    composable(Routes.BACKGROUNDS + "?player={player}", arguments = listOf(navArgument("player") { type = NavType.BoolType; defaultValue = false })) { e ->
                        com.prism.music.ui.screens.BackgroundsScreen(8.dp, forPlayer = e.arguments?.getBoolean("player") == true)
                    }
                    composable(Routes.REPLAY) { com.prism.music.ui.screens.ReplayScreen(8.dp) }
                    composable(Routes.TOGETHER) { com.prism.music.ui.screens.TogetherScreen(8.dp) }
                    composable(Routes.EQ) { com.prism.music.ui.screens.EqualizerScreen(8.dp) }
                    composable(Routes.EXCLUSIONS) { com.prism.music.ui.screens.ExclusionsScreen(8.dp) }
                    composable(Routes.BRING_HISTORY) { com.prism.music.ui.screens.BringHistoryScreen(8.dp) }
                    composable(Routes.IMPORT_REVIEW) { com.prism.music.ui.screens.ImportReviewScreen(8.dp) }
                    composable(Routes.PICK_ARTISTS + "?onboarding={onboarding}", arguments = listOf(navArgument("onboarding") { type = NavType.BoolType; defaultValue = false })) {
                        com.prism.music.ui.screens.PickArtistsScreen(false, 8.dp) { controller.popBackStack() }
                    }
                    composable(Routes.SUPPORTERS) { com.prism.music.ui.screens.settings.SupportersScreen(8.dp, showBack = false) }
                    composable(Routes.DESIGN_GALLERY) { com.prism.music.ui.components.DesignGallery(8.dp) }
                    composable(Routes.GUIDE) {
                        com.prism.music.ui.tour.GuideScreen(8.dp, onFirstSteps = { com.prism.music.ui.tour.FirstSteps.start(context) { com.prism.music.ui.tour.FirstSteps.quickPick?.let { c.player.cue(it) } } })
                    }
                    composable("guide/{topic}", arguments = listOf(navArgument("topic") { type = NavType.StringType })) { e ->
                        com.prism.music.ui.tour.GuideTopicScreen(8.dp, e.arguments?.getString("topic"))
                    }
                }
            }
        }
    }
}

/** A small hit region, not a full-width gesture layer over Lyrics/Queue. The shell drives the actual pane progress. */
@Composable
internal fun TabletDockedHandle(modifier: Modifier, enabled: Boolean, travelDp: Dp, onStart: () -> Unit,
    onDelta: (Float) -> Unit, onFinish: (Boolean) -> Unit, onExit: () -> Unit) {
    val start by rememberUpdatedState(onStart)
    val delta by rememberUpdatedState(onDelta)
    val finish by rememberUpdatedState(onFinish)
    // Pointer positions are converted to a stable root coordinate space because the handle itself moves.
    val coordinates = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Box(modifier.onGloballyPositioned { coordinates[0] = it }.size(width = 96.dp, height = 40.dp)
        .tabletCapsuleClick("Minimize player", enabled = enabled, onClick = onExit)
        .semantics { contentDescription = "Minimize player" }
        .pointerInput(enabled, travelDp) {
            if (!enabled) return@pointerInput
            var distance = 0f
            var rootY: Float? = null
            val travel = travelDp.toPx().coerceAtLeast(1f)
            val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = { position -> distance = 0f; rootY = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(position)?.y; velocity.resetTracking(); start() },
                onDragCancel = { finish(false) },
                onDragEnd = { finish(distance >= maxOf(72.dp.toPx(), travel * .23f) || (distance >= 24.dp.toPx() && velocity.calculateVelocity().y > 700.dp.toPx())) },
            ) { change, amount ->
                val point = coordinates[0]?.takeIf { it.isAttached }?.localToRoot(change.position)
                val movement = point?.y?.let { y -> rootY?.let { y - it } } ?: amount
                rootY = point?.y
                velocity.addPosition(change.uptimeMillis, point ?: change.position)
                change.consume()
                val next = (distance + movement).coerceIn(0f, travel)
                delta((next - distance) / travel)
                distance = next
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp, 4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .65f), CircleShape))
    }
}
