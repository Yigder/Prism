package com.prism.music.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import java.util.function.Consumer
import java.util.WeakHashMap

internal val LocalMenuMaterial = compositionLocalOf { false }

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.activity()
    else -> null
}

/** Reference-counted live blur of the app content only, when the window compositor disables its blur.
 * Never records bitmaps or tries to draw an out-of-window Haze node. All calls are on the UI thread. */
@RequiresApi(31)
private object MenuUnderlay {
    private val roots = WeakHashMap<View, MutableMap<Any, Int>>()
    fun set(root: View, owner: Any, radius: Int) {
        val leases = roots.getOrPut(root) { mutableMapOf() }
        val before = leases.values.maxOrNull() ?: 0
        if (radius > 0) leases[owner] = radius else leases.remove(owner)
        val after = leases.values.maxOrNull() ?: 0
        if (before != after) root.setRenderEffect(if (after == 0) null else RenderEffect.createBlurEffect(after.toFloat(), after.toFloat(), Shader.TileMode.CLAMP))
        if (leases.isEmpty()) roots.remove(root)
    }
}

/** Use compositor blur when supported, live in-process underlay otherwise. Radius updates do not recreate listeners. */
@Composable
internal fun MenuWindowBlur(radius: Float, enabled: Boolean, scrim: Float = 0f): Boolean {
    val view = LocalView.current
    val density = LocalDensity.current
    val pixels = with(density) { radius.dp.roundToPx() }.coerceAtLeast(0)
    val radiusNow = rememberUpdatedState(pixels)
    val window = remember(view) { generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window }
    val root = remember(view) { view.context.activity()?.findViewById<View>(android.R.id.content)?.takeIf { it.rootView !== view.rootView } }
    val wm = remember(view) { view.context.getSystemService(WindowManager::class.java) }
    val owner = remember { Any() }
    DisposableEffect(window) {
        val oldDim = window?.attributes?.dimAmount ?: 0f
        val oldFlags = window?.attributes?.flags ?: 0
        onDispose {
            window?.setDimAmount(oldDim)
            window?.setFlags(oldFlags, WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }
    SideEffect {
        window?.let { w ->
            val amount = scrim.coerceIn(0f, 1f)
            if (w.attributes.dimAmount != amount) w.setDimAmount(amount)
            val flag = WindowManager.LayoutParams.FLAG_DIM_BEHIND
            val active = (w.attributes.flags and flag) != 0
            if (amount > 0f && !active) w.addFlags(flag)
            else if (amount == 0f && active) w.clearFlags(flag)
        }
    }
    var systemBlur by remember(view) { mutableStateOf(false) }
    DisposableEffect(view, window, wm, enabled) {
        if (Build.VERSION.SDK_INT < 31 || !enabled) {
            systemBlur = false
            onDispose { }
        } else {
            val oldFlags = window?.attributes?.flags ?: 0
            val oldRadius = window?.attributes?.blurBehindRadius ?: 0
            val listener = Consumer<Boolean> { active -> systemBlur = active && window != null }
            systemBlur = wm?.isCrossWindowBlurEnabled == true && window != null
            wm?.addCrossWindowBlurEnabledListener(view.context.mainExecutor, listener)
            onDispose {
                wm?.removeCrossWindowBlurEnabledListener(listener)
                root?.let { MenuUnderlay.set(it, owner, 0) }
                window?.let { w ->
                    w.attributes = w.attributes.apply { blurBehindRadius = oldRadius }
                    w.setFlags(oldFlags, WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                }
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 31 && enabled) SideEffect {
        val px = radiusNow.value
        window?.let { w ->
            val wanted = if (systemBlur) px else 0
            if (w.attributes.blurBehindRadius != wanted) w.attributes = w.attributes.apply { blurBehindRadius = wanted }
            val flag = WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            val active = (w.attributes.flags and flag) != 0
            if (wanted > 0 && !active) w.addFlags(flag)
            else if (wanted == 0 && active) w.clearFlags(flag)
        }
        root?.let { MenuUnderlay.set(it, owner, if (systemBlur) 0 else px) }
    }
    return enabled && Build.VERSION.SDK_INT >= 31 && pixels > 0 && (systemBlur || root != null)
}
