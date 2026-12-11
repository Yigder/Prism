package com.prism.music.ui.player

import android.content.Context
import android.content.res.Configuration
import com.prism.music.R
import com.prism.music.tr
import com.prism.music.ui.theme.PrismIcons
import com.prism.music.ui.tv.TvDevice

/** The local device's form factor, not the width of the docked player or browsing pane. */
internal fun isTabletPlaybackDevice(context: Context): Boolean {
    val deviceContext = context.applicationContext ?: context
    val configuration = deviceContext.resources.configuration
    return configuration.smallestScreenWidthDp != Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED &&
        configuration.smallestScreenWidthDp >= 600 && !TvDevice.isTv(deviceContext)
}

internal fun localPlaybackName(context: Context, accountName: String): String {
    val tablet = isTabletPlaybackDevice(context)
    val first = accountName.trim().split(" ").firstOrNull()?.takeIf { it.isNotBlank() }
    return if (first == null) tr(if (tablet) R.string.playback_this_tablet else R.string.this_phone)
    else tr(if (tablet) R.string.playback_named_tablet else R.string.s_phone, first)
}

internal fun localPlaybackIcon(context: Context) =
    if (isTabletPlaybackDevice(context)) PrismIcons.Tablet else PrismIcons.Phone
