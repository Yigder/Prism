package com.prism.desktop

/** Permanent desktop workspace. Never let adjacent panes overlap in docked mode. */
internal object DesktopWorkspacePolicy {
    const val RAIL = 58f
    const val PLAYER_HEIGHT = 76f
    const val BOTTOM_RESERVE = 84f
    fun canDock(width: Float, height: Float, sidebar: Float): Boolean =
        height >= 340f && width - sidebar >= 568f
    fun sidebarWidth(preferred: Float, expansion: Float, window: Float): Float =
        (RAIL + (preferred.coerceIn(180f, 340f) - RAIL) * expansion.coerceIn(0f, 1f))
            .coerceAtMost((window - 240f).coerceAtLeast(RAIL))
    fun geometry(width: Float, preferredSidebar: Float, sidebarExpansion: Float, preferredPanel: Float, panelProgress: Float, fullscreen: Float): LargePanePolicy.Shell {
        val side = sidebarWidth(preferredSidebar, sidebarExpansion, width)
        return LargePanePolicy.shell(width, side, 1f - fullscreen.coerceIn(0f, 1f), preferredPanel, panelProgress, fullscreen)
    }
}
