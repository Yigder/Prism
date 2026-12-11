package com.prism.music

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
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
        val slots = AdaptivePlayerPolicy.headerSlots(width.toDp().value, playerWidth.value, reservePlayer)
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
internal fun Modifier.tabletPaneBounds(dockedWidth: Dp, dockProgress: Float, immersiveProgress: Float): Modifier = layout { measurable, constraints ->
    val maxW = constraints.maxWidth
    val maxH = constraints.maxHeight
    val w = (dockedWidth.roundToPx() + (maxW - dockedWidth.roundToPx()) * immersiveProgress.coerceIn(0f, 1f)).roundToInt().coerceIn(constraints.minWidth, maxW)
    val visible = AdaptivePlayerPolicy.paneVisibleHeight(maxH.toFloat(), 52.dp.roundToPx().toFloat(), maxOf(dockProgress, immersiveProgress)).roundToInt().coerceIn(constraints.minHeight, maxH)
    val child = measurable.measure(constraints.copy(minWidth = w, maxWidth = w, minHeight = maxH, maxHeight = maxH))
    layout(w, visible) { child.placeRelative(0, 0) }
}

/** Single optical capsule. Its elastic selection lens is a sibling of the capsule, not another source. */
@Composable
internal fun TabletWorkspaceNavigation(
    tabs: List<Tab>, selected: String, reduced: Boolean,
    searchActive: Boolean, searchFraction: Float, session: PrismSearchSession,
    initialFocus: Boolean, initialVoice: Boolean, onActivated: () -> Unit,
    onMenu: () -> Unit, onSelect: (String) -> Unit, onSearch: () -> Unit, onCloseSearch: () -> Unit,
) {
    val main = tabs.filterNot { it.route == Routes.SEARCH }
    val fraction = searchFraction.coerceIn(0f, 1f)
    val motion = if (reduced) snap<Float>() else spring<Float>(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow)
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val voice = rememberVoiceSearch { session.query.value = it }
    LaunchedEffect(voice.message) { voice.message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() } }
    val readyForInput = fraction >= .65f
    LaunchedEffect(searchActive, readyForInput, initialFocus, initialVoice) {
        if (!searchActive) {
            if (voice.listening) voice.toggle()
            session.focused.value = false
        } else if (readyForInput && (initialFocus || initialVoice)) {
            withFrameNanos { }
            if (initialVoice) voice.toggle() else { runCatching { focusRequester.requestFocus() }; keyboard?.show() }
            onActivated()
        }
    }
    fun submit() { session.submit(); focus.clearFocus(); keyboard?.hide() }
    BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp).testTag(NAV_TABS_TAG)) {
        GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(26.dp), adaptive = true) {}
        val menuW = 44.dp.coerceAtMost(maxWidth / 3)
        val available = (maxWidth - menuW).coerceAtLeast(0.dp)
        val closedSearch = 48.dp.coerceAtMost(available)
        val searchW = lerp(closedSearch, available, fraction)
        val mainW = (available - searchW).coerceAtLeast(0.dp)
        Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(menuW).fillMaxHeight().clickable(onClickLabel = "Account and settings", onClick = onMenu), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    repeat(3) { Box(Modifier.width(19.dp).height(2.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape)) }
                }
            }
            if (main.isNotEmpty() && mainW > 1.dp) {
                val actualTarget = main.indexOfFirst { it.route == selected }.coerceAtLeast(0)
                var pressed by remember { mutableStateOf(false) }
                var dragging by remember { mutableStateOf(false) }
                var point by remember { mutableFloatStateOf(actualTarget.toFloat()) }
                val enabled = fraction < .02f && !searchActive
                val canDrag by rememberUpdatedState(enabled)
                val select by rememberUpdatedState(onSelect)
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val expansion by animateFloatAsState(if (pressed && enabled) 1f else 0f, motion, label = "tabletLensSwell")
                val center by animateFloatAsState(if (pressed) point else actualTarget.toFloat(), if (dragging) snap() else motion, label = "tabletLensPosition")
                BoxWithConstraints(Modifier.width(mainW).fillMaxHeight()) {
                    val cell = maxWidth / main.size
                    if (cell >= 20.dp && fraction < .99f) {
                        val w = PrismaLens.expandedWidth(cell.value, 52f, expansion).dp.coerceAtMost(maxWidth)
                        val h = PrismaLens.expandedHeight(cell.value, 52f, expansion).dp
                        val x = (cell * ((if (dragging) point else center) + .5f) - w / 2).coerceIn(0.dp, (maxWidth-w).coerceAtLeast(0.dp))
                        Box(Modifier.align(Alignment.CenterStart).offset(x = x).wrapContentSize(Alignment.CenterStart, unbounded = true).size(w,h)) {
                            GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(50), tint = Color.Transparent,
                                adaptive = true, navigationLens = true, elevation = 0.dp, lensVisibility = 1f-fraction) {}
                        }
                    }
                    Row(Modifier.matchParentSize().clipToBounds().pointerInput(main, rtl) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (!canDrag) return@awaitEachGesture
                            fun logical(x: Float) = if (rtl) size.width - x else x
                            point = PrismaLens.target(PrismaLens.position(logical(down.position.x), size.width.toFloat(), main.size),main.size).toFloat()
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
                                    if (dragging) { point = PrismaLens.position(logical(ch.position.x),size.width.toFloat(),main.size); ch.consume() }
                                    if (!ch.pressed) {
                                        if (valid && dragging) select(main[PrismaLens.target(point,main.size)].route)
                                        break
                                    }
                                }
                            } finally { pressed = false; dragging = false }
                        }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        main.forEachIndexed { index, tab ->
                            val active = if (pressed && enabled) index == PrismaLens.target(point, main.size) else index == actualTarget
                            Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = enabled, onClickLabel = tab.label) { onSelect(tab.route) }, contentAlignment = Alignment.Center) {
                                if (cell >= 42.dp) Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
            Row(Modifier.width(searchW).fillMaxHeight().clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
                if (searchActive && searchW >= 120.dp) {
                    Icon(PrismIcons.Search, null, Modifier.padding(start = 8.dp).size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (session.query.value.isEmpty()) Text(if (voice.listening) "Listening…" else "Search music", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(value = session.query.value, onValueChange = { session.query.value = it }, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged { session.focused.value = it.isFocused })
                    }
                    if (searchW >= 210.dp && session.query.value.isNotEmpty()) Box(Modifier.size(40.dp).clickable { session.query.value = "" }, contentAlignment = Alignment.Center) {
                        Icon(PrismIcons.Close, "Clear search", Modifier.size(18.dp))
                    }
                    if (searchW >= 250.dp) Box(Modifier.size(42.dp).clickable { focus.clearFocus(); keyboard?.hide(); voice.toggle() }, contentAlignment = Alignment.Center) {
                        Icon(if (voice.listening) PrismIcons.Close else PrismIcons.Mic, if (voice.listening) "Cancel voice search" else "Voice search", Modifier.size(20.dp))
                    }
                } else Spacer(Modifier.weight(1f))
                Box(Modifier.width(closedSearch).fillMaxHeight().clickable(onClickLabel = if (searchActive) "Close search" else "Search") {
                    if (searchActive) { if (voice.listening) voice.toggle(); onCloseSearch() } else onSearch()
                }, contentAlignment = Alignment.Center) {
                    Icon(if (searchActive) PrismIcons.Close else PrismIcons.Search, if (searchActive) "Close search" else "Search", Modifier.size(23.dp))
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
            Box(Modifier.size(44.dp).clickable(onClickLabel = "Close sidebar", onClick = onClose), contentAlignment = Alignment.Center) { Icon(PrismIcons.Close, "Close", Modifier.size(20.dp)) }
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
