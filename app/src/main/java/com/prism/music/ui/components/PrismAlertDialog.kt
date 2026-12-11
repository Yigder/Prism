package com.prism.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.prism.music.ui.theme.LocalAppSettings
import com.prism.music.data.prefs.PerformancePart
import kotlinx.coroutines.launch

/** Native dialog window gets the same independently configured live underlay as sheets.
 * Back/outside dismissal releases the underlay during the short exit; callers still own action lifecycles. */
@Composable
internal fun PrismAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val settings = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val progress = remember { Animatable(if (settings.reduceMotion) 1f else 0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(settings.reduceMotion) { if (!closing) {
        if (settings.reduceMotion) progress.snapTo(1f) else progress.animateTo(1f, tween(180))
    } }
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    MenuAppearance(surface, if (settings.performanceMode) 1f else settings.menuTint) {
    AlertDialog(
        onDismissRequest = {
            if (!closing) {
                closing = true
                scope.launch {
                    if (settings.reduceMotion) progress.snapTo(0f) else progress.animateTo(0f, tween(150))
                    dismiss()
                }
            }
        },
        confirmButton = confirmButton, dismissButton = dismissButton, title = title,
        text = {
            MenuWindowBlur(settings.menuBlur * progress.value,
                !settings.performancePauses(PerformancePart.GLASS), scrim = .16f * progress.value)
            CompositionLocalProvider(LocalMenuMaterial provides true) { text?.invoke() }
        },
        containerColor = surface.copy(alpha = if (settings.performanceMode) 1f else settings.menuTint * (.85f + .15f * progress.value)),
        tonalElevation = 0.dp,
    )
    }
}
