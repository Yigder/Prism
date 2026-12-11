package com.prism.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.AppSettings
import com.prism.music.ui.Routes
import com.prism.music.ui.player.MiniPlayer
import com.prism.music.ui.theme.GlassSurface
import com.prism.music.ui.theme.PrismIcons

/** Root-owned query and focus. The existing SearchScreen owns providers, filters, results and history. */
@Stable
class PrismSearchSession {
    val query = mutableStateOf("")
    val focused = mutableStateOf(false)
    var submitCount by mutableIntStateOf(0)
        private set
    fun submit() { if (query.value.isNotBlank()) submitCount++ }
}

/** One mini-player and one bottom geometry. The expanding field is anchored on the right,
 * and the tab capsule on the left. All positions derive from the same two progress values. */
@Composable
internal fun PrismGlassChrome(
    tabs: List<Tab>, active: Tab, settings: AppSettings, compact: Boolean, searching: Boolean,
    compactProgress: State<Float>, searchProgress: State<Float>, miniProgress: State<Float>, onExpand: () -> Unit, onSelect: (String) -> Unit,
    onSearch: () -> Unit, onActivateSearch: (Boolean) -> Unit, onOpenPlayer: () -> Unit,
    searchActive: Boolean, searchSession: PrismSearchSession, initialFocus: Boolean, initialVoice: Boolean,
    onActivated: () -> Unit,
) {
    val mini = miniProgress.value.coerceIn(0f, 1f)
    val c = PrismChromeGeometry.compactForDisplay(compactProgress.value, searchProgress.value, mini)
    val s = searchProgress.value.coerceIn(0f, 1f)
    val displayedSearch = PrismChromeGeometry.searchForDisplay(compactProgress.value, s, mini)
    val tint = navFill(settings.navBarFill)
    val barHeight = 64.dp
    val gap = 8.dp
    val totalHeight = PrismChromeGeometry.bounds(360f, compactProgress.value, s, mini).height.dp
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val voice = com.prism.music.ui.screens.rememberVoiceSearch { searchSession.query.value = it }
    LaunchedEffect(voice.message) { voice.message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() } }
    LaunchedEffect(searchActive, initialFocus, initialVoice) {
        if (!searchActive) { if (voice.listening) voice.toggle(); searchSession.focused.value = false; return@LaunchedEffect }
        if (initialFocus || initialVoice) {
            delay(if (settings.reduceMotion) 30 else 320)
            if (initialVoice) voice.toggle() else { runCatching { focusRequester.requestFocus() }; keyboard?.show() }
            onActivated()
        }
    }
    fun submit() { searchSession.submit(); focus.clearFocus(); keyboard?.hide() }
    BoxWithConstraints(Modifier.fillMaxWidth().height(totalHeight)) {
        val geometry = PrismChromeGeometry.bounds(maxWidth.value, compactProgress.value, s, mini)
        val available = (maxWidth - barHeight - gap).coerceAtLeast(0.dp)
        val navWidth = geometry.navWidth.dp
        val searchWidth = geometry.searchWidth.dp
        val rowY = totalHeight - barHeight
        if (navWidth > 1.dp) {
            Box(Modifier.offset(y = rowY).width(navWidth).height(barHeight)
                .testTag(if (compact && !searching) "prism:compact-nav" else "prism:expanded-nav")
) {
                PrismaFloatingTabs(tabs.filterNot { it.route == Routes.SEARCH }, active.route, barHeight,
                    PrismChromeGeometry.horizontalProgress(compactProgress.value), settings, tint, onSelect,
                    onExpand = onExpand, compactTarget = compact, searchMorph = displayedSearch, searchInteractionBlocked = searching)
            }
        }
        if (mini > .005f) {
            MiniPlayer(Modifier.offset(x = geometry.miniX.dp, y = geometry.miniY.dp).width(geometry.miniWidth.dp).then(if (mini < .999f) Modifier.graphicsLayer { alpha = mini } else Modifier),
                compactProgress = PrismChromeGeometry.horizontalProgress(c), chromeHeight = geometry.miniHeight.dp, onOpen = onOpenPlayer)
        }
        if (searchWidth > 1.dp) {
            Box(Modifier.offset(x = available - searchWidth, y = rowY).width(searchWidth).height(barHeight)) {
                GlassSurface(Modifier.fillMaxSize(), shape = RoundedCornerShape(50), tint = tint, elevation = 2.dp, adaptive = true) {
                    if (searchWidth > 100.dp) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp).graphicsLayer { alpha = ((searchWidth.value - 100f) / 56f).coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(PrismIcons.Search, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(10.dp))
                        if (searchActive) {
                            Box(Modifier.weight(1f)) {
                                if (searchSession.query.value.isEmpty()) Text(if (voice.listening) "Listening…" else "Search music", maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                BasicTextField(value = searchSession.query.value, onValueChange = { searchSession.query.value = it }, singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged { searchSession.focused.value = it.isFocused }
                                        .onPreviewKeyEvent { e ->
                                            val enter = e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                                            if (enter && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) submit()
                                            enter
                                        })
                            }
                            if (searchSession.query.value.isNotEmpty()) Box(Modifier.size(40.dp).clip(CircleShape).clickable { searchSession.query.value = "" }, contentAlignment = Alignment.Center) {
                                Icon(PrismIcons.Close, "Clear search", Modifier.size(20.dp))
                            }
                        } else Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(32.dp)).clickable { onActivateSearch(false) }, contentAlignment = Alignment.CenterStart) {
                            Text("Search music", maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable {
                            if (!searchActive) onActivateSearch(true) else { focus.clearFocus(); keyboard?.hide(); voice.toggle() }
                        }, contentAlignment = Alignment.Center) {
                            Icon(if (voice.listening) PrismIcons.Close else PrismIcons.Mic, if (voice.listening) "Cancel listening" else "Voice search",
                                Modifier.size(24.dp).graphicsLayer { if (voice.listening) { scaleX = 1f + voice.level * .12f; scaleY = scaleX } },
                                tint = if (voice.listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
        GlassSurface(Modifier.offset(x = maxWidth - barHeight, y = rowY).size(barHeight), shape = RoundedCornerShape(50), tint = tint, elevation = 2.dp, adaptive = true) {
            Box(Modifier.fillMaxSize().testTag("prism:search-toggle").clip(CircleShape).clickable(onClickLabel = if (searching) "Close search" else "Search") { if (voice.listening) voice.toggle(); onSearch() }, contentAlignment = Alignment.Center) {
                Icon(PrismIcons.Search, if (searching) null else "Search", Modifier.size(26.dp).graphicsLayer { alpha = 1f - displayedSearch; rotationZ = 45f * displayedSearch })
                Icon(PrismIcons.Close, if (searching) "Close search" else null, Modifier.size(26.dp).graphicsLayer { alpha = displayedSearch; rotationZ = -45f * (1f - displayedSearch) })
            }
        }
    }
}
