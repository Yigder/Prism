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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import com.prism.music.ui.theme.LocalHazeState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.Routes
import com.prism.music.ui.theme.GlassSurface
import com.prism.music.ui.theme.PrismIcons
import kotlin.math.abs
import kotlin.math.roundToInt

/** Unclipped optical lens is a sibling of the glass capsule, never a child of its clipped surface. */
@Composable
internal fun PrismaFloatingTabs(tabs: List<Tab>, route: String?, height: Dp, compact: Float, settings: AppSettings,
                               tint: Color, onSelect: (String) -> Unit, onExpand: (() -> Unit)? = null,
                               compactTarget: Boolean = false, searchMorph: Float = 0f, searchInteractionBlocked: Boolean = false) {
    val search = tabs.firstOrNull { it.route == Routes.SEARCH }
    val main = tabs.filterNot { it.route == Routes.SEARCH }
    val searching = search != null && route?.substringBefore('?') == Routes.SEARCH
    var previous by remember { mutableStateOf(main.firstOrNull()?.route) }
    LaunchedEffect(route, main) { main.firstOrNull { isSelected(it, route) }?.let { previous = it.route } }
    Row(Modifier.testTag(NAV_TABS_TAG).fillMaxWidth().height(maxOf(height, if (search != null) 64.dp else height)),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (main.isNotEmpty()) {
            val selected = main.indexOfFirst { isSelected(it, route) }
            val selectedTarget = main.indexOfFirst { it.route == previous }.coerceAtLeast(0)
            val actualTarget = if (selected >= 0) selected else selectedTarget
            var pressed by remember { mutableStateOf(false) }
            var dragging by remember { mutableStateOf(false) }
            var point by remember { mutableFloatStateOf(0f) }
            val currentSelect by rememberUpdatedState(onSelect)
            val morph = if (onExpand != null) compact.coerceIn(0f, 1f) else 0f
            val lensEnabled = morph < .01f && !compactTarget && !searchInteractionBlocked && searchMorph < .01f
            val canDrag by rememberUpdatedState(lensEnabled)
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val motion = if (settings.reduceMotion) snap<Float>() else spring<Float>(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow)
            val expansion by animateFloatAsState(if (pressed && lensEnabled) 1f else 0f, motion, label = "prismaLensExpansion")
            val center by animateFloatAsState(if (pressed) point else actualTarget.toFloat(), if (dragging) snap() else motion, label = "prismaLensCenter")
            BoxWithConstraints(Modifier.weight(1f).height(height)) {
                CompositionLocalProvider(com.prism.music.ui.theme.LocalAdaptiveGlassDark provides com.prism.music.ui.theme.LocalAdaptiveGlassDark.current) {
                com.prism.music.ui.theme.AdaptiveGlassContent {
                val cell = maxWidth / main.size
                val otherWeight = (1f - morph).coerceAtLeast(.001f)
                val selectedWeight = 1f + (main.size - 1) * morph
                val normalCell = maxWidth * (otherWeight / (selectedWeight + (main.size - 1) * otherWeight))
                val selectedCell = maxWidth - normalCell * (main.size - 1)
                val lensCell = if (morph > 0f) selectedCell else cell
                val lensCenter = if (morph > 0f) normalCell * actualTarget + selectedCell / 2 else cell * ((if (dragging) point else center) + .5f)
                // Keep all chrome optics on the stable page source, not a second capture of another glass effect.
                GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(50), tint = tint, adaptive = true) {}
                val lensVisibility = ((1f - morph) * (1f - searchMorph)).coerceIn(0f, 1f)
                if (lensVisibility > .001f && !searching) {
                    val w = PrismaLens.expandedWidth(lensCell.value, height.value, expansion).dp.coerceAtMost(maxWidth)
                    val h = PrismaLens.expandedHeight(lensCell.value, height.value, expansion).dp
                    Box(Modifier.align(Alignment.CenterStart).offset(x = (lensCenter - w / 2).coerceIn(0.dp, (maxWidth - w).coerceAtLeast(0.dp)))
                        .wrapContentSize(Alignment.CenterStart, unbounded = true).size(w, h)) {
                        if (settings.liquidGlass && android.os.Build.VERSION.SDK_INT >= 31) {
                            GlassSurface(Modifier.matchParentSize(), shape = RoundedCornerShape(50),
                                tint = Color.Transparent, elevation = 0.dp, navigationLens = true, adaptive = true,
                                lensVisibility = lensVisibility) {}
                        } else Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.onSurface.copy(alpha = .16f * lensVisibility), RoundedCornerShape(50)))
                    }
                }
                Row(Modifier.matchParentSize().pointerInput(main, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (!canDrag) return@awaitEachGesture
                        fun logical(x: Float) = if (rtl) size.width - x else x
                        point = PrismaLens.target(PrismaLens.position(logical(down.position.x), size.width.toFloat(), main.size), main.size).toFloat()
                        pressed = true
                        var valid = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!canDrag || event.changes.count { it.pressed } > 1) { valid = false; break }
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!dragging && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) { valid = false; break }
                                if (!dragging && abs(dx) > viewConfiguration.touchSlop && abs(dx) > abs(dy)) dragging = true
                                if (dragging) {
                                    point = PrismaLens.position(logical(change.position.x), size.width.toFloat(), main.size)
                                    change.consume()
                                }
                                if (!change.pressed) {
                                    if (valid && dragging) currentSelect(main[PrismaLens.target(point, main.size)].route)
                                    break
                                }
                            }
                        } finally { pressed = false; dragging = false }
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                    main.forEachIndexed { index, tab ->
                        val active = if (pressed && lensEnabled) index == PrismaLens.target(point, main.size) else index == actualTarget
                        val isCurrent = index == actualTarget
                        val visible = if (isCurrent) 1f else (1f - morph * 1.35f).coerceIn(0f, 1f)
                        val interactive = !searchInteractionBlocked && searchMorph < .01f && (isCurrent || (!compactTarget && morph < .05f))
                        // Same active tab instance slides to the center as the other cells shrink and fade.
                        // Hidden tabs have no hit target or accessibility nodes.
                        Box(Modifier.weight(if (isCurrent) selectedWeight else otherWeight).fillMaxHeight()) {
                            if (visible > 0f) TabItem(tab, active, settings.navLabels, compact,
                                Modifier.fillMaxSize().graphicsLayer { alpha = visible * (1f - searchMorph) }
                                    .then(if (isCurrent && onExpand != null && (compactTarget || morph > .01f)) Modifier.testTag("prism:expand-nav") else Modifier)
                                    .then(if (!interactive) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier),
                                externalIndicator = true, enabled = interactive,
                                clickLabel = if (isCurrent && onExpand != null && (compactTarget || morph > .01f)) "Expand navigation" else tab.label) {
                                if (isCurrent && onExpand != null && (compactTarget || morph > .01f)) onExpand() else onSelect(tab.route)
                            }
                        }
                    }
                }
                }
                }
            }
        }
        if (search != null) {
            GlassSurface(Modifier.size(64.dp), shape = RoundedCornerShape(32.dp), tint = tint, adaptive = true) {
                val navigator = com.prism.music.ui.LocalNavigator.current
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(50)).clickable(onClickLabel = if (searching) tr(R.string.close) else search.label) {
                    if (searching) {
                        val target = previous ?: main.firstOrNull()?.route
                        if (target != null) onSelect(target) else navigator.back()
                    } else onSelect(search.route)
                }, contentAlignment = Alignment.Center) {
                    Icon(if (searching) PrismIcons.Close else search.icon, if (searching) tr(R.string.close) else search.label,
                        Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
